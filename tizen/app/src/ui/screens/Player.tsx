// Port of PlayerScreen.kt, on AVPlay. Remote keys: OK pauses and shows the controls;
// Left/Right seek 10 s; Back while playing pauses and shows the title panel, and Back
// there leaves. Near the end of an episode a card counts down to the next one; intros,
// recaps and credits get a Skip button from IntroDB's times. The track panel's
// Find more online searches OpenSubtitles; a downloaded file is drawn by the same
// subtitle element, from its cues at the engine's position.
import { useEffect, useRef, useState } from 'react'
import { episodeAfter, imdbId, ownLanguage, type PlayTarget, type TitleDetail } from '../../model/models'
import { episodeLabel, timeLeft } from '../../data/watchState'
import { streamKey, type PlayRequest } from '../../data/playback'
import { SUBTITLE_SIZES, SUBTITLE_STYLES } from '../../data/settings'
import { qualifiesWatched } from '../../rules/progress'
import { carryTracks, trackLabels, type Track } from '../../rules/tracks'
import { createEngine, type Engine, type StartStep } from '../../player/engine'
import { fetchMkvTracks, type MkvTrack } from '../../player/mkv'
import { buildTracks } from '../../player/tracks'
import { audioAtStart, subtitleAtStart } from '../../player/start'
import { cleanSubtitle, subtitleMs } from '../../player/subtitles'
import { cueAt } from '../../player/srt'
import {
  distinctFiles,
  EXTERNAL_ID_BASE,
  loadDownloaded,
  MAX_RESULTS,
  NO_KEY_MESSAGE,
  resultDetail,
  resultTitle,
  streamHash,
  subtitleQueryFor,
  type ExternalSubtitle,
  type SubtitleSearch,
} from '../../player/externalSubtitles'
import { languageName } from '../../rules/languages'
import { rankSubtitles, type Subtitle } from '../../rules/subtitles'
import { KEY } from '../../platform'
import { clock } from '../components'
import { Loader, Rebuffer } from '../components/Loader'
import { dlog } from '../../debugLog'
import { Focusable, Group, setFocus } from '../focus'
import { Icon } from '../icons'
import { useBack, useNav } from '../nav'
import { catalog, introDb, library, openSubtitles, playback, secrets, settings } from '../services'
import { SEGMENT_LABELS, SkipRule, type Segment } from '../../model/skip'
import { useStore } from '../store'
import { episodeLine, PanelAction } from './Resume'
import '../subtitleSearch.css'

type Overlay = 'none' | 'controls' | 'info' | 'tracks' | 'search' | 'upnext' | 'skip' | 'skipped'

const SEEK_STEP_MS = 10_000
const CONTROLS_TIMEOUT_MS = 5_000
const SAVE_EVERY_MS = 10_000
type StartStage = 'opening' | 'buffering' | StartStep
const START_ORDER: StartStage[] = ['opening', 'buffering', 'seeking', 'starting']
/** With no picture after this long, the loader offers another source. */
const SLOW_START_MS = 20_000
/** How long "Playing another source" stays after a fallback starts. */
const FELL_BACK_NOTE_MS = 5_000
/** Without known credit times, the next-episode card shows this long before the end. */
const UP_NEXT_BEFORE_END_MS = 30_000
const UP_NEXT_SECONDS = 10
/** How long the "Intro skipped" note stays. */
const SKIPPED_NOTE_MS = 6_000
/** How often a downloaded subtitle checks the position. */
const CUE_EVERY_MS = 200

const sameSegment = (a: Segment | null, b: Segment | null) => a === b || (a != null && b != null && a.kind === b.kind && a.startMs === b.startMs)

/** What AVPlay's error names mean to a viewer. */
function errorText(type: string): string {
  if (/NOT_SUPPORTED|UNSUPPORTED|INVALID_FORMAT|CODEC/i.test(type)) return "This TV can't play this file's video or audio. Try another source."
  if (/CONNECTION|NETWORK|TIMEOUT|DISCONNECTED/i.test(type)) return 'The stream stopped arriving. Check the connection, or try another source.'
  return "The video stopped and couldn't carry on. Try another source."
}

export function PlayerScreen({ request }: { request: PlayRequest }) {
  const nav = useNav()
  const prefs = useStore(settings)
  const target = request.target
  const [overlay, setOverlay] = useState<Overlay>('none')
  const [playing, setPlaying] = useState(false)
  const [position, setPosition] = useState(0)
  const [duration, setDuration] = useState(0)
  const [buffering, setBuffering] = useState(true)
  // AVPlay's percent while it fills, null until it says.
  const [bufferPercent, setBufferPercent] = useState<number | null>(null)
  // How far the start has got; it only moves on, so the ring never stalls on a stage already passed.
  const [startStep, setStartStep] = useState<StartStage>('opening')
  const advance = (to: StartStage) => setStartStep((was) => (START_ORDER.indexOf(to) > START_ORDER.indexOf(was) ? to : was))
  // Each start (a fallback too) counts; nothing on screen after SLOW_START_MS offers another source.
  const [starts, setStarts] = useState(0)
  const [slow, setSlow] = useState(false)
  const [started, setStarted] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [ended, setEnded] = useState(false)
  const [trying, setTrying] = useState<string | null>(null)
  const [fellBack, setFellBack] = useState(false)
  const [tracks, setTracks] = useState<Track[]>([])
  const [subtitle, setSubtitle] = useState<string>('')
  const [detail, setDetail] = useState<TitleDetail | null>(() => catalog.knownDetail(target.title))
  const [interaction, setInteraction] = useState(0)
  const [segments, setSegments] = useState<Segment[]>([])
  const [active, setActive] = useState<Segment | null>(null)
  const [skipShownFor, setSkipShownFor] = useState<Segment | null>(null)
  const [upNextLeft, setUpNextLeft] = useState(UP_NEXT_SECONDS)
  const [upNextDismissed, setUpNextDismissed] = useState(false)
  const [creditsDismissed, setCreditsDismissed] = useState(false)
  const autoSkipped = useRef<Segment[]>([])
  const [search, setSearch] = useState<SubtitleSearch>({ kind: 'searching' })
  // Files added from OpenSubtitles, and the one drawn (null: none, or a built-in track).
  const [added, setAdded] = useState<ExternalSubtitle[]>([])
  const [externalOn, setExternalOn] = useState<number | null>(null)
  const hash = useRef<{ url: string; value: bigint | null } | null>(null)
  const nextExternal = useRef(1)
  const external = added.find((a) => a.track.id === externalOn) ?? null
  // The track panel's list: the file's tracks, then the files added from OpenSubtitles.
  const allTracks = [...tracks, ...added.map((a) => ({ ...a.track, selected: a.track.id === externalOn }))]

  const engine = useRef<Engine | null>(null)
  const stream = useRef(request.stream)
  const url = useRef(request.url)
  const fallbacks = useRef([...request.fallbacks])
  const failed = useRef([...request.failed])
  const tried = useRef(request.triedBefore)
  const fallbackTotal = request.triedBefore + request.fallbacks.length
  const leaving = useRef(false)
  const startedRef = useRef(false)
  const selected = useRef<{ audio: number | null; subtitle: number | null }>({ audio: null, subtitle: null })
  const mkv = useRef<MkvTrack[]>([])
  const subTimer = useRef<number | null>(null)
  const abort = useRef(new AbortController())

  // Where playback starts: where it stopped last time, unless Play from beginning.
  const startAt = useRef(
    (() => {
      const saved = library.progress(target.title.id, target.season, target.episode)
      return !request.fromStart && saved && !saved.watched && saved.positionMs > 5_000 ? saved.positionMs : 0
    })(),
  )

  const next: PlayTarget | null =
    detail && target.season != null && target.episode != null
      ? ((e) => (e ? { title: target.title, season: e.season, episode: e.episode } : null))(episodeAfter(detail, target.season, target.episode))
      : null

  function save() {
    const e = engine.current
    if (!e || !startedRef.current) return
    const p = e.position()
    const d = e.duration() > 0 ? e.duration() : null
    if (p <= 0 && d == null) return
    library.record(target.title, target.season ?? null, target.episode ?? null, p, d, qualifiesWatched(p, d))
  }

  function refreshTime() {
    const e = engine.current
    if (!e) return
    setPosition(Math.max(0, e.position()))
    setDuration(Math.max(0, e.duration()))
    setPlaying(e.playing)
  }

  /** The tracks once AVPlay has them, with the start choices applied. */
  async function applyStartTracks(e: Engine) {
    const d = detail ?? (await catalog.detail(target.title).catch(() => null))
    const own = d ? ownLanguage(d) : null
    const provisional = buildTracks(e.tracks(), mkv.current, { audio: null, subtitle: null })
    const plan = request.carried ? carryTracks(request.carried, provisional) : null
    const firstAudio = provisional.find((t) => t.role === 'Audio')?.id ?? null
    const audio = audioAtStart(provisional, plan?.audio ?? null, settings.state.audioLanguage, own)
    if (audio != null && audio !== firstAudio) {
      try {
        e.select('AUDIO', audio)
      } catch {
        /* stays on AVPlay's choice */
      }
    }
    const audioLang = provisional.find((t) => t.id === audio)?.lang ?? null
    const sub = subtitleAtStart(provisional, plan?.subtitle ?? null, settings.state, audioLang)
    if (sub != null) {
      try {
        e.select('TEXT', sub)
      } catch {
        /* none shown */
      }
    }
    selected.current = { audio: audio ?? firstAudio, subtitle: sub }
    setTracks(buildTracks(e.tracks(), mkv.current, selected.current))
  }

  async function begin(link: string) {
    const e = engine.current!
    startedRef.current = false
    setStarted(false)
    setBuffering(true)
    setBufferPercent(null)
    setStartStep('opening')
    setSlow(false)
    setStarts((n) => n + 1)
    const s = stream.current
    dlog('begin', { name: s.name.split('\n')[0], size: s.size, quality: s.quality, startAt: startAt.current, picked: request.picked })
    const uhd = (s.quality ?? playback.info(s).resolution) === '2160p'
    // The MKV header names the subtitles; read alongside, never holding up the picture.
    const header = fetchMkvTracks(link, abort.current.signal).then((t) => (mkv.current = t))
    await e.start(link, startAt.current, uhd)
    await header
    if (!leaving.current) await applyStartTracks(e)
  }

  /** Leaves for the list, marking the source as failed when it wouldn't start. */
  function toSources(failedNow = false) {
    if (leaving.current) return
    leaving.current = true
    save()
    const key = streamKey(stream.current)
    const failedKeys = failedNow ? [...failed.current, key] : failed.current
    nav.replace({ name: 'sources', target, listOnly: true, switched: { stream: key, failed: failedKeys.includes(key), failedKeys } })
  }

  /** The source wouldn't start: prepare the next fallback and play it from the same place. */
  async function tryNext() {
    failed.current = [...failed.current, streamKey(stream.current)]
    for (;;) {
      const candidate = fallbacks.current.shift()
      if (!candidate) {
        setTrying(null)
        return toSources()
      }
      tried.current++
      setTrying(`That source wouldn't play on this TV. Trying another  ·  ${tried.current} of ${fallbackTotal}`)
      try {
        const resolved = await playback.resolve(target, candidate, abort.current.signal)
        if (leaving.current) return
        library.rememberRelease(target.title.id, { name: candidate.name, fileName: candidate.filename ?? resolved.fileName, size: resolved.file.size })
        stream.current = candidate
        url.current = resolved.url
        await begin(resolved.url)
        return
      } catch {
        if (leaving.current) return
        failed.current = [...failed.current, streamKey(candidate)]
      }
    }
  }

  // Start once; close and save on the way out.
  useEffect(() => {
    const e = createEngine({
      onTime: (ms) => {
        if (!startedRef.current && ms > 0) {
          startedRef.current = true
          setStarted(true)
          setBuffering(false)
          setTrying(null)
          if (tried.current > 0) setFellBack(true)
          // The first frame: the controls show briefly, saying what is playing.
          setOverlay((o) => (o === 'none' ? 'controls' : o))
        }
        setPosition(ms)
      },
      onBuffering: (on) => {
        setBuffering(on)
        // Done counts as full, so the ring keeps its place until the next step.
        setBufferPercent(on ? null : 100)
        if (on && !startedRef.current) advance('buffering')
      },
      onBufferProgress: (p) => {
        setBufferPercent(p)
        if (!startedRef.current) advance('buffering')
      },
      onStep: (step) => advance(step),
      onEnded: () => {
        library.record(target.title, target.season ?? null, target.episode ?? null, e.duration(), e.duration() > 0 ? e.duration() : null, true)
        setEnded(true)
        setPlaying(false)
        setOverlay('none')
      },
      onError: (type) => {
        if (leaving.current) return
        if (!startedRef.current) void tryNext()
        else {
          save()
          setError(errorText(type))
        }
      },
      onSubtitle: (raw, d) => {
        if (selected.current.subtitle == null) return
        const text = cleanSubtitle(raw)
        setSubtitle(text)
        if (subTimer.current != null) clearTimeout(subTimer.current)
        subTimer.current = window.setTimeout(() => setSubtitle(''), subtitleMs(d))
      },
    })
    engine.current = e
    // The page is see-through while the player shows: AVPlay draws under it.
    document.documentElement.classList.add('playing')
    document.body.classList.add('playing')
    begin(url.current).catch(() => !leaving.current && void tryNext())
    const saver = window.setInterval(() => e.playing && save(), SAVE_EVERY_MS)
    // Hidden (Home pressed, another app): keep the place and free the decoder.
    const onVisibility = () => {
      if (document.hidden) {
        save()
        e.suspend()
      } else {
        e.restore()
        refreshTime()
        setOverlay((o) => (o === 'none' ? 'controls' : o))
      }
    }
    document.addEventListener('visibilitychange', onVisibility)
    catalog
      .detail(target.title)
      .then(setDetail)
      .catch(() => undefined)
    return () => {
      document.removeEventListener('visibilitychange', onVisibility)
      clearInterval(saver)
      save()
      leaving.current = true
      abort.current.abort()
      if (subTimer.current != null) clearTimeout(subTimer.current)
      e.close()
      document.documentElement.classList.remove('playing')
      document.body.classList.remove('playing')
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    if (!fellBack) return
    const t = window.setTimeout(() => setFellBack(false), FELL_BACK_NOTE_MS)
    return () => clearTimeout(t)
  }, [fellBack])

  // The controls go after 5 s without a key, while playing.
  useEffect(() => {
    if (overlay !== 'controls' || !playing) return
    const t = window.setTimeout(() => setOverlay('none'), CONTROLS_TIMEOUT_MS)
    return () => clearTimeout(t)
  }, [overlay, playing, interaction])

  // The time moves on screen only while something shows it.
  useEffect(() => {
    if (overlay === 'none') return
    refreshTime()
    const t = window.setInterval(refreshTime, 500)
    return () => clearInterval(t)
  }, [overlay])

  // Skip times for this film or episode. They arrive while it plays; without them
  // (none known, IntroDB slow or down) nothing changes.
  useEffect(() => {
    if (prefs.skipMode === 'Off') return setSegments([])
    const ac = new AbortController()
    introDb
      .segments(target.title, target.season ?? null, target.episode ?? null, ac.signal)
      .then((s) => !ac.signal.aborted && setSegments(s))
      .catch(() => !ac.signal.aborted && setSegments([]))
    return () => ac.abort()
  }, [prefs.skipMode === 'Off']) // eslint-disable-line react-hooks/exhaustive-deps

  // Which segment is playing, checked twice a second while there are any.
  useEffect(() => {
    if (segments.length === 0) return setActive(null)
    const check = () => {
      const en = engine.current
      const d = en?.duration() ?? 0
      if (!en || d <= 0) return
      const now = SkipRule.activeAt(SkipRule.usable(segments, d), en.position())
      setActive((was) => (sameSegment(was, now) ? was : now))
    }
    check()
    const t = window.setInterval(check, 500)
    return () => clearInterval(t)
  }, [segments])

  // What a segment shows: a Skip button, or for credits the next-episode card. In
  // Skip automatically, an intro or recap is skipped the first time it plays.
  useEffect(() => {
    if (overlay === 'skip' && !sameSegment(skipShownFor, active)) return setOverlay('none')
    const s = active
    if (!s || ended || error || trying) return
    if (s.kind === 'Credits') {
      if (overlay !== 'none' || creditsDismissed) return
      if (next && prefs.autoplayNext && !upNextDismissed) return
      setSkipShownFor(s)
      return setOverlay('skip')
    }
    const auto = prefs.skipMode === 'Auto' && !autoSkipped.current.some((x) => sameSegment(x, s))
    if (auto && (overlay === 'none' || overlay === 'controls')) {
      autoSkipped.current = [...autoSkipped.current, s]
      setSkipShownFor(s)
      e()?.seekTo(s.endMs)
      setOverlay('skipped')
    } else if (overlay === 'none' && !autoSkipped.current.some((x) => sameSegment(x, s))) {
      setSkipShownFor(s)
      setOverlay('skip')
    }
  }, [active, overlay, ended, error, trying]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (overlay !== 'skipped') return
    const t = window.setTimeout(() => setOverlay('none'), SKIPPED_NOTE_MS)
    return () => clearTimeout(t)
  }, [overlay])

  // Near the end of an episode, offer the next one with a countdown, unless turned off or waved away.
  useEffect(() => {
    if (!next || !prefs.autoplayNext || upNextDismissed || ended || error) return
    const check = () => {
      const en = engine.current
      if (!en) return
      const d = en.duration()
      const nearEnd = d > UP_NEXT_BEFORE_END_MS * 4 && d - en.position() <= UP_NEXT_BEFORE_END_MS
      const credits = active?.kind === 'Credits'
      if ((credits || nearEnd) && en.playing && (overlay === 'none' || overlay === 'skip')) {
        setUpNextLeft(UP_NEXT_SECONDS)
        setOverlay('upnext')
      }
    }
    check()
    const t = window.setInterval(check, 500)
    return () => clearInterval(t)
  }, [next != null, prefs.autoplayNext, upNextDismissed, ended, error, overlay, active]) // eslint-disable-line react-hooks/exhaustive-deps

  // The countdown runs while the video plays (it stops if paused), then plays the next episode.
  useEffect(() => {
    if (overlay !== 'upnext') return
    const t = window.setInterval(() => {
      if (!engine.current?.playing) return
      setUpNextLeft((n) => Math.max(0, n - 1))
    }, 1_000)
    return () => clearInterval(t)
  }, [overlay])
  useEffect(() => {
    if (overlay === 'upnext' && upNextLeft === 0 && next) goNext(next)
  }, [overlay, upNextLeft]) // eslint-disable-line react-hooks/exhaustive-deps

  const skipSegment = (s: Segment) => {
    // Skipping credits goes to the end: the finished screen, as if they had played.
    const d = e()?.duration() ?? 0
    e()?.seekTo(s.kind === 'Credits' && d > 0 ? Math.max(0, d - 500) : s.endMs)
    setOverlay('none')
    e()?.play()
  }

  // Focus as each overlay opens.
  useEffect(() => {
    const key = ended
      ? 'end-first'
      : overlay === 'controls'
        ? 'seek'
        : overlay === 'info'
          ? 'p-resume'
          : overlay === 'tracks'
            ? 'tracks-first'
            : overlay === 'upnext'
              ? 'un-next'
              : overlay === 'skip' || overlay === 'skipped'
                ? 'skip-first'
                : null
    if (!key) return
    const t = window.setTimeout(() => setFocus(key), 30)
    return () => clearTimeout(t)
  }, [overlay, ended])
  useEffect(() => {
    if (trying || slow) window.setTimeout(() => setFocus('pick-another'), 30)
  }, [trying != null, slow]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (started || trying || starts === 0) return
    const t = window.setTimeout(() => (dlog('slow start shown'), setSlow(true)), SLOW_START_MS)
    return () => clearTimeout(t)
  }, [starts, started, trying != null]) // eslint-disable-line react-hooks/exhaustive-deps
  const waitingSlow = slow && !started && !trying
  // While it waits too long, read the player's own state each second: shown under the note.
  useEffect(() => {
    if (!waitingSlow) return
    refreshTime()
    const t = window.setInterval(refreshTime, 1_000)
    return () => clearInterval(t)
  }, [waitingSlow]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (error) window.setTimeout(() => setFocus('error-sources'), 30)
  }, [error])

  const e = () => engine.current
  const showControls = () => {
    refreshTime()
    setOverlay('controls')
    setInteraction((i) => i + 1)
  }
  const togglePause = () => {
    const x = e()
    if (!x) return
    if (x.playing) x.pause()
    else x.play()
    setPlaying(x.playing)
    setInteraction((i) => i + 1)
  }
  const seekBy = (ms: number) => {
    const x = e()
    if (!x) return
    const end = x.duration() > 0 ? x.duration() : Number.MAX_SAFE_INTEGER
    x.seekTo(Math.min(end, Math.max(0, x.position() + ms)))
    setPosition(Math.min(end, Math.max(0, x.position() + ms)))
    setInteraction((i) => i + 1)
  }
  const openInfo = () => {
    e()?.pause()
    save()
    refreshTime()
    setOverlay('info')
  }
  const exit = () => {
    if (leaving.current) return
    leaving.current = true
    save()
    nav.pop()
  }
  const toTitle = () => {
    if (leaving.current) return
    leaving.current = true
    save()
    const below = nav.stack[nav.stack.length - 2]?.route.name
    if (below === 'detail') nav.pop()
    else if (below === 'resume') {
      // In place of the Resume screen, so Back from the title never comes round to it.
      nav.pop()
      nav.replace({ name: 'detail', title: target.title })
    } else nav.replace({ name: 'detail', title: target.title })
  }
  const goNext = (n: PlayTarget) => {
    if (leaving.current) return
    leaving.current = true
    e()?.pause()
    save()
    nav.replace({ name: 'sources', target: n, carried: allTracks })
  }
  const restart = () => {
    e()?.seekTo(0)
    e()?.play()
    setEnded(false)
    setOverlay('none')
    setUpNextDismissed(false)
    setCreditsDismissed(false)
    autoSkipped.current = []
  }
  const selectAudio = (id: number) => {
    try {
      e()?.select('AUDIO', id)
      selected.current = { ...selected.current, audio: id }
      setTracks((ts) => ts.map((t) => (t.role === 'Audio' ? { ...t, selected: t.id === id } : t)))
    } catch {
      /* stays on the current track */
    }
  }
  /** Draws an added file in place of the file's own subtitles, which AVPlay stops sending. */
  const showExternal = (id: number) => {
    e()?.showSubtitles(false)
    selected.current = { ...selected.current, subtitle: null }
    if (subTimer.current != null) clearTimeout(subTimer.current)
    setSubtitle('')
    setTracks((ts) => ts.map((t) => (t.role === 'Subtitle' ? { ...t, selected: false } : t)))
    setExternalOn(id)
  }
  const selectSubtitle = (id: number | null) => {
    if (id != null && added.some((a) => a.track.id === id)) return showExternal(id)
    try {
      if (id != null) {
        e()?.showSubtitles(true)
        e()?.select('TEXT', id)
      } else e()?.showSubtitles(false)
      selected.current = { ...selected.current, subtitle: id }
      if (subTimer.current != null) clearTimeout(subTimer.current)
      setSubtitle('')
      setExternalOn(null)
      setTracks((ts) => ts.map((t) => (t.role === 'Subtitle' ? { ...t, selected: t.id === id } : t)))
    } catch {
      /* stays as it was */
    }
  }

  /** OpenSubtitles for what is playing, in the chosen languages; the file's hash ranks exact matches first. */
  async function runSearch() {
    setSearch({ kind: 'searching' })
    const signal = abort.current.signal
    try {
      if (!secrets.has('opensubtitles_key')) return setSearch({ kind: 'failed', message: NO_KEY_MESSAGE, settings: true })
      const languages = settings.state.subtitleLanguages
      const link = url.current
      let h = hash.current
      if (!h || h.url !== link) {
        h = { url: link, value: await streamHash(link, signal) }
        hash.current = h
      }
      const query = subtitleQueryFor({ imdbId: imdbId(target.title), name: target.title.name, season: target.season, episode: target.episode }, languages, h.value)
      const results = rankSubtitles(distinctFiles(await openSubtitles.search(query, true, signal)), languages).slice(0, MAX_RESULTS)
      if (!signal.aborted) setSearch({ kind: 'found', results, downloading: null, error: null })
    } catch (err) {
      if (signal.aborted) return
      setSearch({ kind: 'failed', message: err instanceof Error && err.message ? err.message : 'The search failed. Try again.', settings: false })
    }
  }

  /** Downloads a result, adds it to the Subtitles column, shows it and plays on. */
  async function addSubtitle(sub: Subtitle) {
    if (search.kind !== 'found' || search.downloading != null) return
    const found = search
    setSearch({ ...found, downloading: sub.fileId, error: null })
    const signal = abort.current.signal
    try {
      const file = await openSubtitles.download(sub.fileId, signal)
      // The same file picked again replaces its row.
      const id = added.find((a) => a.fileId === sub.fileId)?.track.id ?? EXTERNAL_ID_BASE + nextExternal.current++
      const loaded = loadDownloaded(sub, file, id)
      if (leaving.current) return
      setAdded((list) => [...list.filter((a) => a.fileId !== sub.fileId), loaded])
      showExternal(id)
      setSearch({ ...found, downloading: null, error: null })
      setOverlay('none')
      e()?.play()
    } catch (err) {
      if (signal.aborted) return
      setSearch({ ...found, downloading: null, error: err instanceof Error && err.message ? err.message : 'The download failed. Try another.' })
    }
  }

  // An added file shows the line at the engine's position, checked a few times a second.
  useEffect(() => {
    if (!external) return
    const draw = () => {
      const en = engine.current
      if (!en) return
      const cue = cueAt(external.cues, en.position())
      const text = cue ? cleanSubtitle(cue.text) : ''
      setSubtitle((was) => (was === text ? was : text))
    }
    draw()
    const t = window.setInterval(draw, CUE_EVERY_MS)
    return () => {
      clearInterval(t)
      setSubtitle('')
    }
  }, [external])

  // The search panel's focus: on its first row or button as each state arrives, not while one downloads.
  const searchShown = search.kind === 'found' ? search.results : search.kind === 'failed' ? search : search.kind
  useEffect(() => {
    if (overlay !== 'search') return
    const t = window.setTimeout(() => setFocus('ss-first'), 30)
    return () => clearTimeout(t)
  }, [overlay, searchShown])

  // Back: one press opens the title panel, controls showing or not; Back there leaves.
  useBack(() => {
    if (trying || waitingSlow) return toSources(waitingSlow)
    if (error || ended) return exit()
    if (overlay === 'controls' || overlay === 'none') return openInfo()
    if (overlay === 'tracks') return setOverlay('none')
    if (overlay === 'search') return setOverlay('tracks')
    if (overlay === 'upnext') return setUpNextDismissed(true), setOverlay('none')
    if (overlay === 'skip') return openInfo()
    if (overlay === 'skipped') return setOverlay('none')
    exit()
  })

  // Keys with nothing focused: OK, arrows and the media keys.
  useEffect(() => {
    const onKey = (ev: KeyboardEvent) => {
      // The loader's button takes OK and the arrows.
      if (trying || waitingSlow || error || ended) return
      const k = ev.keyCode
      const media = () => {
        ev.preventDefault()
        ev.stopPropagation()
      }
      if (k === KEY.playPause) {
        media()
        togglePause()
        if (overlay === 'none') showControls()
        return
      }
      if (k === KEY.play) return media(), e()?.play(), refreshTime()
      if (k === KEY.pause) return media(), e()?.pause(), showControls()
      if (k === KEY.fastForward) return media(), seekBy(SEEK_STEP_MS), showControls()
      if (k === KEY.rewind) return media(), seekBy(-SEEK_STEP_MS), showControls()
      if (k === KEY.stop) return media(), exit()
      if (overlay === 'controls') return setInteraction((i) => i + 1)
      // One button (OK presses it): Left/Right still seek and Up/Down show the controls.
      // The credits' two buttons take Left/Right to move between them.
      if ((overlay === 'skip' && active?.kind !== 'Credits') || overlay === 'skipped') {
        if (k === KEY.left || k === KEY.right) {
          media()
          seekBy(k === KEY.left ? -SEEK_STEP_MS : SEEK_STEP_MS)
          showControls()
        } else if (k === KEY.up || k === KEY.down) {
          media()
          showControls()
        }
        return
      }
      if (overlay !== 'none') return
      if (k === KEY.enter) {
        media()
        // Playing: pause and show the controls. Paused with the controls hidden: play again.
        if (e()?.playing) {
          e()?.pause()
          showControls()
        } else e()?.play()
      } else if (k === KEY.left) {
        media()
        seekBy(-SEEK_STEP_MS)
        showControls()
      } else if (k === KEY.right) {
        media()
        seekBy(SEEK_STEP_MS)
        showControls()
      } else if (k === KEY.up || k === KEY.down) {
        media()
        showControls()
      }
    }
    window.addEventListener('keydown', onKey, true)
    return () => window.removeEventListener('keydown', onKey, true)
  })

  const title = target.title.name
  const line = episodeLine(target, detail)
  const endsAt = duration > 0 ? `Ends at ${new Date(Date.now() + duration - position).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })}` : null
  const subStyle = { fontSize: Math.round(54 * SUBTITLE_SIZES[prefs.subtitleSize].scale) }
  const subLifted = overlay === 'controls'
  const playingEpisode = detail?.episodes.find((x) => x.season === target.season && x.episode === target.episode) ?? null
  const facts = [target.title.year, playingEpisode ? null : detail?.runtime, detail?.rating, detail?.genres.slice(0, 2).join(', ') || null].filter(Boolean)

  return (
    <div className="screen player">
      {subtitle && (selected.current.subtitle != null || externalOn != null) && overlay !== 'info' && (
        <div className={`subtitle ${prefs.subtitleStyle} ${subLifted ? 'lifted' : ''}`} style={subStyle}>
          {subtitle.split('\n').map((l, i) => (
            <span key={i}>{l}</span>
          ))}
        </div>
      )}
      {!started && !error && overlay !== 'info' && (
        <Loader
          title={target.title}
          line={line}
          backdrop={detail?.background}
          stage={trying ? 'preparing' : startStep}
          real={trying || startStep !== 'buffering' ? null : bufferPercent}
          stageText={!trying && startStep === 'seeking' && startAt.current > 0 ? `Going to ${clock(startAt.current)}, where you left off` : null}
          stream={trying ? null : stream.current}
          picked={!!request.picked && tried.current === 0}
          note={
            trying ??
            (waitingSlow ? `This source is slow to start. It may still come, or try another.  ·  Player ${playing ? 'playing' : 'waiting'} at ${clock(position)}` : null)
          }
          back={trying || waitingSlow ? 'Pick another source' : 'Options'}
        >
          {(trying || waitingSlow) && (
            <Group className="row">
              <Focusable focusKey="pick-another" className="button" onClick={() => toSources()} scroll="none">
                <span>Pick another source</span>
              </Focusable>
            </Group>
          )}
        </Loader>
      )}
      {started && buffering && !error && overlay !== 'info' && <Rebuffer real={bufferPercent} />}
      {fellBack && !trying && <div className="player-note">Playing another source</div>}
      {error && (
        <div className="player-center col player-error" style={{ gap: 32 }}>
          <h2 style={{ fontSize: 44 }}>Playback stopped</h2>
          <p className="muted">{error}</p>
          <Group className="row">
            <Focusable focusKey="error-sources" className="button" onClick={() => toSources(true)} scroll="none">
              <span>Other sources</span>
            </Focusable>
            <Focusable focusKey="error-back" className="button outlined" onClick={exit} scroll="none">
              <span>Back</span>
            </Focusable>
          </Group>
        </div>
      )}
      {overlay === 'controls' && !trying && !error && (
        <div className="controls">
          <div className="row" style={{ alignItems: 'flex-end', gap: 48 }}>
            <div className="col" style={{ flex: 1, gap: 4, minWidth: 0 }}>
              <span className="controls-title">{title}</span>
              {line && <span className="muted">{line}</span>}
            </div>
            {endsAt && <span style={{ fontWeight: 500 }}>{endsAt}</span>}
          </div>
          <Group className="col" style={{ gap: 28 }} focusKey="controls">
            <div className="row" style={{ gap: 32 }}>
              <span className="time">{clock(position)}</span>
              <Focusable
                focusKey="seek"
                className="seekbar"
                onClick={togglePause}
                // Focused, the bar takes Left/Right to seek and Up to hide the controls.
                onArrow={(dir) => {
                  if (dir === 'left') return seekBy(-SEEK_STEP_MS), false
                  if (dir === 'right') return seekBy(SEEK_STEP_MS), false
                  if (dir === 'up') return setOverlay('none'), false
                  // Down goes to the first button, not whichever sits nearest the bar's centre.
                  if (dir === 'down') return setFocus('c-toggle'), false
                  return true
                }}
                scroll="none"
              >
                <span className="seek-track" />
                <span className="seek-played" style={{ width: `${duration > 0 ? Math.min(100, (position / duration) * 100) : 0}%` }} />
                <span className="seek-thumb" style={{ left: `${duration > 0 ? Math.min(100, (position / duration) * 100) : 0}%` }} />
              </Focusable>
              <span className="time muted">{duration > 0 ? `-${clock(duration - position)}` : '--:--'}</span>
            </div>
            <div className="row">
              <ControlButton focusKey="c-toggle" icon={playing ? 'pause' : 'play'} onClick={togglePause} />
              <ControlButton focusKey="c-back" icon="rewind" onClick={() => seekBy(-SEEK_STEP_MS)} />
              <ControlButton focusKey="c-fwd" icon="forward" onClick={() => seekBy(SEEK_STEP_MS)} />
              <ControlButton focusKey="c-tracks" icon="captions" onClick={() => setOverlay('tracks')} />
              {next && (
                <Focusable focusKey="c-next" className="button outlined" onClick={() => goNext(next)} scroll="none">
                  <Icon name="skip_next" size={36} />
                  <span>Next episode</span>
                </Focusable>
              )}
            </div>
          </Group>
        </div>
      )}
      {overlay === 'info' && !error && !ended && (
        <div className="player-info">
          <div className="resume-panel">
            <h1 className="detail-name" style={{ maxWidth: '100%' }}>
              {title}
            </h1>
            {facts.length > 0 && <p className="muted">{facts.join('  ·  ')}</p>}
            {line && <p style={{ fontSize: 30, fontWeight: 500 }}>{line}</p>}
            {(detail?.ref && target.episode != null ? detail.episodes.find((x) => x.season === target.season && x.episode === target.episode)?.overview : detail?.description) && (
              <p className="detail-story" style={{ maxWidth: '100%' }}>
                {target.episode != null ? detail?.episodes.find((x) => x.season === target.season && x.episode === target.episode)?.overview : detail?.description}
              </p>
            )}
            <div style={{ height: 24 }} />
            {duration > 0 && (
              <div className="row" style={{ gap: 24, paddingLeft: 24 }}>
                <span className="progress-line" style={{ width: 320 }}>
                  <span style={{ width: `${Math.min(100, (position / duration) * 100)}%` }} />
                </span>
                <span className="muted small">{timeLeft(Math.max(0, duration - position))}</span>
                {endsAt && <span className="small">·  {endsAt}</span>}
              </div>
            )}
            <Group className="col" style={{ gap: 4 }} focusKey="player-actions">
              <PanelAction
                focusKey="p-resume"
                icon="play"
                label="Resume playing"
                onClick={() => {
                  e()?.play()
                  setOverlay('none')
                }}
              />
              <PanelAction focusKey="p-restart" icon="restart" label="Play from beginning" onClick={restart} />
              {next && <PanelAction focusKey="p-next" icon="skip_next" label={`Next episode  ·  ${episodeLabel(next.season, next.episode)}`} onClick={() => goNext(next)} />}
              <PanelAction focusKey="p-sources" icon="sources" label="Other sources" onClick={() => toSources()} />
              <PanelAction focusKey="p-title" icon="info" label={target.title.kind === 'Series' ? 'Episodes and more' : 'More about this film'} onClick={toTitle} />
            </Group>
          </div>
        </div>
      )}
      {overlay === 'upnext' && next && !ended && (
        <UpNextCard
          label={episodeLabel(next.season, next.episode) ?? ''}
          name={detail?.episodes.find((x) => x.season === next.season && x.episode === next.episode)?.title ?? null}
          filled={1 - upNextLeft / UP_NEXT_SECONDS}
          onPlay={() => goNext(next)}
          onCredits={() => {
            setUpNextDismissed(true)
            setCreditsDismissed(true)
            setOverlay('none')
          }}
        />
      )}
      {overlay === 'skip' && skipShownFor && !ended && (
        <Group className="player-corner row" focusKey="skip-corner">
          {skipShownFor.kind === 'Credits' ? (
            <>
              <PillButton
                focusKey="skip-credits"
                label="Watch credits"
                secondary
                onClick={() => {
                  setCreditsDismissed(true)
                  setOverlay('none')
                }}
              />
              <PillButton focusKey="skip-first" icon="forward" label={next ? 'Next episode' : SEGMENT_LABELS.Credits.skip} onClick={() => (next ? goNext(next) : skipSegment(skipShownFor))} />
            </>
          ) : (
            <PillButton focusKey="skip-first" icon="forward" label={SEGMENT_LABELS[skipShownFor.kind].skip} onClick={() => skipSegment(skipShownFor)} />
          )}
        </Group>
      )}
      {overlay === 'skipped' && skipShownFor && !ended && (
        <Group className="player-corner row skipped-note" focusKey="skipped-note">
          <span>{SEGMENT_LABELS[skipShownFor.kind].done}</span>
          <PillButton
            focusKey="skip-first"
            icon="restart"
            label={SEGMENT_LABELS[skipShownFor.kind].watch}
            onClick={() => {
              e()?.seekTo(skipShownFor.startMs)
              setOverlay('none')
            }}
          />
        </Group>
      )}
      {ended && !error && next && (
        <UpNextScreen
          finished={episodeLabel(target.season, target.episode) ?? title}
          show={title}
          label={episodeLabel(next.season, next.episode) ?? ''}
          episode={detail?.episodes.find((x) => x.season === next.season && x.episode === next.episode) ?? null}
          onPlay={() => goNext(next)}
          onBack={exit}
        />
      )}
      {ended && !error && !next && (
        <FinishedScreen
          episode={episodeLabel(target.season, target.episode)}
          name={title}
          year={target.title.year ?? null}
          poster={target.title.poster ?? null}
          background={detail?.background ?? null}
          onBack={exit}
          onAgain={restart}
        />
      )}
      {overlay === 'tracks' && (
        <TrackPanel
          tracks={allTracks}
          header={[title, line].filter(Boolean).join('  ·  ')}
          title={title}
          episodeName={playingEpisode?.title ?? null}
          styleLabel={`${SUBTITLE_STYLES[prefs.subtitleStyle]}, ${SUBTITLE_SIZES[prefs.subtitleSize].label.toLowerCase()}  ·  OK to switch`}
          onAudio={selectAudio}
          onSubtitle={selectSubtitle}
          onSearch={() => {
            setOverlay('search')
            if (search.kind !== 'found') void runSearch()
          }}
          onStyle={() => settings.update((p) => ({ ...p, subtitleStyle: p.subtitleStyle === 'Shadow' ? 'Box' : 'Shadow' }))}
        />
      )}
      {overlay === 'search' && (
        <SubtitleSearchPanel
          what={line ? `${title}  ·  ${line.split('  ·  ')[0]}` : title}
          languages={prefs.subtitleLanguages.map((c) => languageName(c) ?? c).join(', ')}
          state={search}
          onPick={(s) => void addSubtitle(s)}
          onRetry={() => void runSearch()}
          onBack={() => setOverlay('tracks')}
        />
      )}
    </div>
  )
}

/** OpenSubtitles results for what is playing, best first, at the right. OK downloads and shows one. */
function SubtitleSearchPanel({
  what,
  languages,
  state,
  onPick,
  onRetry,
  onBack,
}: {
  what: string
  languages: string
  state: SubtitleSearch
  onPick: (s: Subtitle) => void
  onRetry: () => void
  onBack: () => void
}) {
  return (
    <div className="ss-shade">
      <Group className="ss-panel" boundary focusKey="ss-panel">
        <p className="ss-title">Subtitles for {what}</p>
        <p className="muted small">From OpenSubtitles in {languages}</p>
        {state.kind === 'searching' && (
          // Holds focus while the search runs, so nothing under the panel takes the keys.
          <Focusable focusKey="ss-first" className="ss-hold" scroll="none">
            <span>Searching…</span>
          </Focusable>
        )}
        {state.kind === 'failed' && (
          <>
            <p className="ss-error">{state.message}</p>
            <div className="row ss-buttons">
              {!state.settings && (
                <Focusable focusKey="ss-first" className="button outlined" onClick={onRetry} scroll="none">
                  <span>Try again</span>
                </Focusable>
              )}
              <Focusable focusKey={state.settings ? 'ss-first' : 'ss-back'} className="button outlined" onClick={onBack} scroll="none">
                <span>Back</span>
              </Focusable>
            </div>
          </>
        )}
        {state.kind === 'found' && (
          <>
            {state.error && <p className="ss-error">{state.error}</p>}
            {state.results.length === 0 && (
              <>
                <p>No subtitles found in these languages. Add languages in Settings › Subtitles and audio.</p>
                <div className="row ss-buttons">
                  <Focusable focusKey="ss-first" className="button outlined" onClick={onBack} scroll="none">
                    <span>Back</span>
                  </Focusable>
                </div>
              </>
            )}
            <div className="ss-list">
              {state.results.map((s, i) => (
                <Focusable
                  key={s.fileId}
                  focusKey={i === 0 ? 'ss-first' : `ss-${s.fileId}`}
                  className="track-row ss-row"
                  onClick={() => state.downloading == null && onPick(s)}
                  scroll="nearest"
                >
                  <span className="col" style={{ gap: 2, minWidth: 0 }}>
                    <span className="track-primary">{resultTitle(s)}</span>
                    <span className="track-detail">{state.downloading === s.fileId ? 'Downloading…' : resultDetail(s)}</span>
                  </span>
                </Focusable>
              ))}
            </div>
          </>
        )}
      </Group>
    </div>
  )
}

/**
 * A compact button that sits over the video: see-through with a thin border at
 * rest, white when focused. filled (0 to 1) draws white across it, left to right.
 */
function PillButton({ focusKey, label, icon, secondary, filled, onClick }: { focusKey: string; label: string; icon?: string; secondary?: boolean; filled?: number; onClick: () => void }) {
  return (
    <Focusable focusKey={focusKey} className={`pill ${secondary ? 'secondary' : ''}`} onClick={onClick} scroll="none">
      {filled != null && <span className="pill-fill" style={{ transform: `scaleX(${Math.min(1, Math.max(0, filled))})` }} />}
      {icon && <Icon name={icon} size={28} />}
      <span>{label}</span>
    </Focusable>
  )
}

/** Bottom right, over the credits: the next episode, Watch credits, and Next episode filling up as the seconds run out. */
function UpNextCard({ label, name, filled, onPlay, onCredits }: { label: string; name: string | null; filled: number; onPlay: () => void; onCredits: () => void }) {
  return (
    <div className="player-corner col" style={{ alignItems: 'flex-end', gap: 28 }}>
      <div className="col" style={{ alignItems: 'flex-end', gap: 4 }}>
        <span className="muted" style={{ fontSize: 28, fontWeight: 500 }}>Up next  ·  {label}</span>
        {name && <span style={{ fontSize: 34, fontWeight: 500 }}>{name}</span>}
      </div>
      <Group className="row" focusKey="upnext-buttons">
        <PillButton focusKey="un-credits" label="Watch credits" secondary onClick={onCredits} />
        <PillButton focusKey="un-next" icon="play" label="Next episode" filled={filled} onClick={onPlay} />
      </Group>
    </div>
  )
}

/** After an episode played to its end (credits watched, or autoplay off): the next one, to play or not. */
function UpNextScreen({
  finished,
  show,
  label,
  episode,
  onPlay,
  onBack,
}: {
  finished: string
  show: string
  label: string
  episode: { title?: string | null; overview?: string | null; thumbnail?: string | null } | null
  onPlay: () => void
  onBack: () => void
}) {
  return (
    <div className="end-screen row">
      <div className="end-thumb">
        {episode?.thumbnail && <img src={episode.thumbnail} alt="" />}
        <span className="badge">{label}</span>
      </div>
      <div className="col" style={{ flex: 1, gap: 20, minWidth: 0 }}>
        <span className="muted">Finished {finished}</span>
        <span style={{ fontSize: 28, fontWeight: 600 }}>Up next</span>
        <h1 className="end-title">{show}</h1>
        <span style={{ fontSize: 34, fontWeight: 500 }}>{[label, episode?.title].filter(Boolean).join('  ·  ')}</span>
        {episode?.overview && <p className="muted clamp-2">{episode.overview}</p>}
        <Group className="row" focusKey="end-actions" style={{ marginTop: 20 }}>
          <Focusable focusKey="end-first" className="button" onClick={onPlay} scroll="none">
            <Icon name="play" size={32} />
            <span>Play {label}</span>
          </Focusable>
          <Focusable focusKey="end-back" className="button outlined" onClick={onBack} scroll="none">
            <span>Back to the show</span>
          </Focusable>
        </Group>
      </div>
    </div>
  )
}

/** After a movie, or the last episode there is, played to its end. */
function FinishedScreen({
  episode,
  name,
  year,
  poster,
  background,
  onBack,
  onAgain,
}: {
  episode: string | null
  name: string
  year: string | null
  poster: string | null
  background: string | null
  onBack: () => void
  onAgain: () => void
}) {
  return (
    <div className="end-screen finished">
      {background && <img className="end-backdrop" src={background} alt="" />}
      <div className="row" style={{ gap: 72, position: 'relative', alignItems: 'center', height: '100%' }}>
        <div className="end-poster">{poster && <img src={poster} alt="" />}</div>
        <div className="col" style={{ flex: 1, gap: 20, minWidth: 0 }}>
          <span className="ok" style={{ fontSize: 30, fontWeight: 600 }}>{episode ? `Finished ${episode}` : 'Finished'}</span>
          <h1 className="end-title">{name}</h1>
          <span className="muted">{episode ? "That's every episode so far." : [year, 'Marked as watched'].filter(Boolean).join('  ·  ')}</span>
          <Group className="row" focusKey="end-actions" style={{ marginTop: 24 }}>
            <Focusable focusKey="end-first" className="button" onClick={onBack} scroll="none">
              <span>{episode ? 'Back to the show' : 'Back'}</span>
            </Focusable>
            <Focusable focusKey="end-again" className="button outlined" onClick={onAgain} scroll="none">
              <Icon name="restart" size={32} />
              <span>Watch again</span>
            </Focusable>
          </Group>
        </div>
      </div>
    </div>
  )
}

function ControlButton({ focusKey, icon, onClick }: { focusKey: string; icon: string; onClick: () => void }) {
  return (
    <Focusable focusKey={focusKey} className="control-button" onClick={onClick} scroll="none">
      <Icon name={icon} size={40} />
    </Focusable>
  )
}

/**
 * Audio and subtitles in two centred columns over the dimmed picture. OK picks a
 * track and the panel stays open, so both can be set; Back closes it.
 */
function TrackPanel({
  tracks,
  header,
  title,
  episodeName,
  styleLabel,
  onAudio,
  onSubtitle,
  onSearch,
  onStyle,
}: {
  tracks: Track[]
  header: string
  title: string
  episodeName: string | null
  styleLabel: string
  onAudio: (id: number) => void
  onSubtitle: (id: number | null) => void
  onSearch: () => void
  onStyle: () => void
}) {
  const audio = tracks.filter((t) => t.role === 'Audio')
  const subs = tracks.filter((t) => t.role === 'Subtitle')
  // Unnamed tracks read "Track n" by their place in the list, not AVPlay's index.
  const byPlace = (ts: Track[]) => ts.map((t, i) => ({ ...t, id: i + 1 }))
  const audioLabels = trackLabels('Audio', byPlace(audio), title, episodeName)
  const subLabels = trackLabels('Subtitle', byPlace(subs), title, episodeName)
  const subOn = subs.some((t) => t.selected)
  // Focus starts on the chosen subtitle (Off when none), as on Android.
  const firstSub = subs.find((t) => t.selected)
  const row = (key: string, icon: string | null, primary: string, detail: string | null, pick: () => void) => (
    <Focusable key={key} focusKey={key} className="track-row" onClick={pick} scroll="nearest">
      <span className="track-icon">{icon && <Icon name={icon} size={40} />}</span>
      <span className="col" style={{ gap: 2, minWidth: 0 }}>
        <span className="track-primary">{primary}</span>
        {detail && <span className="track-detail">{detail}</span>}
      </span>
    </Focusable>
  )
  return (
    <div className="track-panel">
      <p className="muted track-header">{header}</p>
      <Group className="track-columns" boundary focusKey="tracks-panel">
        <div className="track-column">
          <h2>Audio</h2>
          {audio.length === 0 && <p className="muted" style={{ paddingLeft: 32 }}>No audio tracks this TV can play.</p>}
          {audio.map((t, i) => row(`a-${t.id}`, t.selected ? 'check' : null, audioLabels[i]!.primary, audioLabels[i]!.detail, () => onAudio(t.id)))}
        </div>
        <div className="track-column">
          <h2>Subtitles</h2>
          {row(firstSub ? 's-off' : 'tracks-first', !subOn ? 'check' : null, 'Off', null, () => onSubtitle(null))}
          {subs.map((t, i) => row(t === firstSub ? 'tracks-first' : `s-${t.id}`, t.selected ? 'check' : null, subLabels[i]!.primary, subLabels[i]!.detail, () => onSubtitle(t.id)))}
          <span className="track-divider" />
          {row('s-search', 'search', 'Find more online', 'OpenSubtitles', onSearch)}
          {row('s-style', 'captions', 'Style', styleLabel, onStyle)}
        </div>
      </Group>
    </div>
  )
}
