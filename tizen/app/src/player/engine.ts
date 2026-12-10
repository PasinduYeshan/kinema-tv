// AVPlay behind a small surface (Tizen only), with a stand-in for the browser
// preview that pretends to play so the controls can be laid out on the Mac.
import { avplay } from '../platform'
import type { AvTrack } from './tracks'
import { dlog, logging } from '../debugLog'

export interface EngineEvents {
  onTime(ms: number): void
  onBuffering(on: boolean): void
  /** AVPlay's buffering progress, 0–100, while it fills. */
  onBufferProgress(percent: number): void
  /** Which step of start() is running: preparing the file, jumping to the saved place, or waiting for the first frame. */
  onStep?(step: StartStep): void
  onEnded(): void
  onError(type: string): void
  onSubtitle(text: string, durationMs: unknown): void
}

export type StartStep = 'opening' | 'seeking' | 'starting'

/** A seek AVPlay never answers doesn't hold the start up longer than this. */
const SEEK_WAIT_MS = 12_000
/** Seconds of video AVPlay holds before the first frame. */
const START_BUFFER_SECONDS = 5

export interface Engine {
  /** Opens [url], prepares it, seeks to [startMs] and plays. Rejects when it can't be prepared. */
  start(url: string, startMs: number, uhd: boolean): Promise<void>
  play(): void
  pause(): void
  seekTo(ms: number): void
  readonly playing: boolean
  position(): number
  duration(): number
  tracks(): AvTrack[]
  select(type: 'AUDIO' | 'TEXT', index: number): void
  /**
   * Whether the file's own subtitle text is handed to onSubtitle. Off while
   * subtitles are off or a downloaded file is drawn instead.
   */
  showSubtitles(on: boolean): void
  /** The app is hidden: keep the place, free the decoder. */
  suspend(): void
  restore(): void
  close(): void
}

export function createEngine(events: EngineEvents): Engine {
  const av = avplay()
  return av ? new AvPlayEngine(av, events) : new PreviewEngine(events)
}

class AvPlayEngine implements Engine {
  constructor(
    private readonly av: AVPlay,
    private readonly events: EngineEvents,
  ) {}

  async start(url: string, startMs: number, uhd: boolean): Promise<void> {
    const av = this.av
    try {
      av.close()
    } catch {
      /* nothing open */
    }
    av.open(url)
    av.setDisplayRect(0, 0, 1920, 1080)
    dlog('open', { url: url.replace(/^(https?:\/\/[^/]+).*$/, '$1/…'), startMs, uhd })
    let ticks = 0
    let lastPct = -1
    av.setListener({
      onbufferingstart: () => (dlog('bufferingstart', av.getState()), this.events.onBuffering(true)),
      onbufferingprogress: (percent) => {
        if (logging && Number(percent) !== lastPct) dlog('bufferingprogress', percent)
        lastPct = Number(percent)
        this.events.onBufferProgress(Number(percent))
      },
      onbufferingcomplete: () => (dlog('bufferingcomplete', av.getState()), this.events.onBuffering(false)),
      oncurrentplaytime: (ms) => {
        if (logging && ticks++ < 5) dlog('time', ms)
        this.events.onTime(ms)
      },
      onstreamcompleted: () => this.events.onEnded(),
      onerror: (type) => (dlog('onerror', String(type)), this.events.onError(String(type))),
      onevent: (type, data) => dlog('onevent', { type, data }),
      onsubtitlechange: (duration, text) => this.events.onSubtitle(String(text), duration),
    })
    if (uhd) {
      try {
        av.setStreamingProperty('SET_MODE_4K', 'TRUE')
      } catch {
        /* a TV without 4K plays it as it can */
      }
    }
    try {
      // Start once a few seconds are in, not after AVPlay's larger default: a slow source
      // shows its first frame sooner. Firmware that refuses keeps its own amount.
      av.setBufferingParam('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', START_BUFFER_SECONDS)
      dlog('setBufferingParam ok')
    } catch (e) {
      dlog('setBufferingParam refused', String(e))
    }
    try {
      // AVPlay hands the app subtitle text only while silent mode is off.
      av.setSilentSubtitle(false)
    } catch {
      /* older firmware */
    }
    this.events.onStep?.('opening')
    dlog('prepareAsync', av.getState())
    const watch = logging ? window.setInterval(() => dlog('state', { state: av.getState(), at: av.getCurrentTime() }), 2000) : null
    try {
      await new Promise<void>((ok, fail) =>
        av.prepareAsync(
          () => (dlog('prepared', { state: av.getState(), duration: av.getDuration() }), ok()),
          (e) => (dlog('prepare failed', String((e as { name?: string })?.name ?? e)), fail(new Error(String((e as { name?: string })?.name ?? e)))),
        ),
      )
    } finally {
      if (watch != null) window.setTimeout(() => clearInterval(watch), 30_000)
    }
    if (startMs > 0) {
      this.events.onStep?.('seeking')
      await new Promise<void>((ok) => {
        const t = window.setTimeout(ok, SEEK_WAIT_MS)
        const done = () => (clearTimeout(t), ok())
        dlog('seekTo', startMs)
        av.seekTo(startMs, () => (dlog('seeked'), done()), (e: unknown) => (dlog('seek failed', String(e)), done()))
      })
    }
    this.events.onStep?.('starting')
    dlog('play', av.getState())
    av.play()
    dlog('play called', av.getState())
  }

  play = () => this.av.play()
  pause = () => this.av.pause()
  seekTo = (ms: number) => this.av.seekTo(Math.max(0, Math.floor(ms)))
  get playing() {
    return this.av.getState() === 'PLAYING'
  }
  position = () => this.av.getCurrentTime()
  duration = () => this.av.getDuration()
  tracks = (): AvTrack[] => {
    try {
      return this.av.getTotalTrackInfo()
    } catch {
      return []
    }
  }
  select = (type: 'AUDIO' | 'TEXT', index: number) => this.av.setSelectTrack(type, index)
  showSubtitles = (on: boolean) => {
    try {
      this.av.setSilentSubtitle(!on)
    } catch {
      /* older firmware: the screen ignores the text instead */
    }
  }
  suspend = () => {
    try {
      this.av.suspend()
    } catch {
      /* not playing */
    }
  }
  restore = () => {
    try {
      this.av.restore()
    } catch {
      /* the screen reopens it if needed */
    }
  }
  close = () => {
    try {
      this.av.stop()
    } catch {
      /* already stopped */
    }
    try {
      this.av.close()
    } catch {
      /* already closed */
    }
  }
}

/** Browser preview only: a 45-minute "video" with two audio tracks and three subtitles. */
class PreviewEngine implements Engine {
  private at = 0
  private on = false
  private timer: number | null = null
  private text = true
  constructor(private readonly events: EngineEvents) {}
  /** Pretends to prepare, then to fill its buffer, so the loader can be seen on the Mac. */
  async start(_url: string, startMs: number) {
    this.at = startMs
    const wait = (ms: number) => new Promise((r) => setTimeout(r, ms))
    this.events.onStep?.('opening')
    await wait(800)
    // As on the TV: buffering fills, and completes, before the seek and the first frame.
    this.events.onBuffering(true)
    for (let p = 0; p <= 30; p += 10) {
      this.events.onBufferProgress(p)
      await wait(180)
    }
    this.events.onBuffering(false)
    if (startMs > 0) {
      this.events.onStep?.('seeking')
      await wait(1200)
    }
    this.events.onStep?.('starting')
    await wait(1000)
    this.play()
  }
  play = () => {
    this.on = true
    if (this.timer == null)
      this.timer = window.setInterval(() => {
        if (!this.on) return
        this.at += 500
        this.events.onTime(this.at)
        if (this.text && this.at % 4000 === 0) this.events.onSubtitle(`Line at ${Math.round(this.at / 1000)} s\r<br>second line\r\u0000`, 2000)
        if (this.at >= this.duration()) this.events.onEnded()
      }, 500)
  }
  pause = () => void (this.on = false)
  seekTo = (ms: number) => void (this.at = Math.max(0, Math.min(ms, this.duration())))
  get playing() {
    return this.on
  }
  position = () => this.at
  duration = () => 45 * 60_000
  tracks = (): AvTrack[] => [
    { index: 1, type: 'AUDIO', extra_info: '{"language":"eng","channels":"6","fourCC":"audio/x-eac3"}' },
    { index: 2, type: 'AUDIO', extra_info: '{"language":"spa","channels":"2","fourCC":"audio/mpeg"}' },
    { index: 3, type: 'TEXT', extra_info: '{"track_num":"0","fourCC":"text/plain"}' },
    { index: 4, type: 'TEXT', extra_info: '{"track_num":"1","fourCC":"text/plain"}' },
  ]
  select = () => undefined
  showSubtitles = (on: boolean) => void (this.text = on)
  suspend = () => this.pause()
  restore = () => this.play()
  close = () => {
    this.on = false
    if (this.timer != null) clearInterval(this.timer)
  }
}
