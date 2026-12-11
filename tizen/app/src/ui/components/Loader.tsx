// The wait before a picture, in the manner of a streaming service: the title's still,
// dimmed, with its name in the corner and one ring counting to 100 in the middle.
// Only the last stretch (AVPlay's buffering) is a measured figure; the stages before it
// move the ring within their own band, slower as it nears the band's end, so it never
// runs ahead of what has happened. A stall in the middle of playback shows the ring alone.
import { useEffect, useRef, useState, type ReactNode } from 'react'
import type { StreamCandidate, TitleRef } from '../../model/models'
import { qualityName } from '../../model/sourceRules'
import { formatSize } from '../components'
import { playback } from '../services'
import '../loader.css'

export type LoadStage = 'finding' | 'preparing' | 'opening' | 'buffering' | 'seeking' | 'starting'

/** Each stage's share of the ring, as [from, to] percent. */
const BANDS: Record<LoadStage, [number, number]> = {
  finding: [0, 15],
  preparing: [15, 45],
  opening: [45, 60],
  buffering: [60, 80],
  seeking: [80, 90],
  starting: [90, 100],
}
const TICK_MS = 200
const REBUFFER_BANDS: Record<LoadStage, [number, number]> = { ...BANDS, buffering: [0, 100] }

/**
 * The ring's figure. Within a stage it closes a share of the gap to just short of the band's
 * end each tick; a measured [real] percent (0–100 within the stage) moves it at once. It never goes back.
 */
export function useLoadPercent(stage: LoadStage, real: number | null, bands: Record<LoadStage, [number, number]> = BANDS): number {
  const [value, setValue] = useState(bands[stage][0])
  const at = useRef(value)
  useEffect(() => {
    const [from, to] = bands[stage]
    const step = () => {
      const measured = real != null ? from + ((to - from) * Math.min(100, Math.max(0, real))) / 100 : from
      const crept = at.current + (to - 1 - at.current) * 0.06
      const next = Math.max(at.current, from, real != null ? measured : crept)
      if (Math.round(next) !== Math.round(at.current)) setValue(next)
      at.current = next
    }
    step()
    if (real != null) return
    const t = window.setInterval(step, TICK_MS)
    return () => clearInterval(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage, real])
  return Math.min(100, Math.round(value))
}

/** The percent ring. [size] is its width in pixels. */
export function Ring({ percent, size }: { percent: number; size: number }) {
  const stroke = Math.max(4, Math.round(size / 26))
  const r = (size - stroke) / 2
  const c = 2 * Math.PI * r
  return (
    <div className="ring" style={{ width: size, height: size }}>
      <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`}>
        <circle className="ring-track" cx={size / 2} cy={size / 2} r={r} strokeWidth={stroke} />
        <circle
          className="ring-fill"
          cx={size / 2}
          cy={size / 2}
          r={r}
          strokeWidth={stroke}
          strokeDasharray={c}
          strokeDashoffset={c * (1 - percent / 100)}
          transform={`rotate(-90 ${size / 2} ${size / 2})`}
        />
      </svg>
      <span className="ring-figure" style={{ fontSize: Math.round(size / 4.2) }}>
        {percent}%
      </span>
    </div>
  )
}

/** One line on the source being started: quality, HDR, audio, size and whether it is in the account. */
export function sourceLine(s: StreamCandidate): string {
  const info = playback.info(s)
  return [qualityName(playback.resolution(s)), info.hdr[0] ?? null, info.audio, info.source, formatSize(s.size)].filter(Boolean).join('  ·  ')
}

const STAGE_TEXT = (stage: LoadStage, debrid: string) =>
  ({
    finding: 'Finding the best source',
    preparing: `Preparing on ${debrid}`,
    opening: 'Opening the stream',
    buffering: 'Buffering',
    seeking: 'Going to where you left off',
    starting: 'Starting',
  })[stage]

interface Props {
  title: TitleRef
  /** Under the name, e.g. "S1 · E3 · Pilot". */
  line?: string | null
  backdrop?: string | null
  stage: LoadStage
  /** AVPlay's own buffering percent, when it gives one. */
  real?: number | null
  stream?: StreamCandidate | null
  /** The app chose the source, not the viewer. */
  picked?: boolean
  /** A second line under the stage, such as a fallback being tried. */
  note?: string | null
  /** In place of the stage's own words. */
  stageText?: string | null
  /** What Back does, shown in the bottom corner. */
  back: string
  children?: ReactNode
}

/** The full-screen wait from Play to the first frame. */
export function Loader({ title, line, backdrop, stage, real = null, stream, picked = false, note, stageText, back, children }: Props) {
  const percent = useLoadPercent(stage, real)
  const art = backdrop ?? title.background ?? null
  return (
    <div className="loader">
      {art && <img className="loader-art" src={art} alt="" decoding="async" />}
      <div className="loader-shade" />
      <div className="loader-head">
        <h1>{title.name}</h1>
        {line && <p>{line}</p>}
      </div>
      <div className="loader-center">
        <Ring percent={percent} size={168} />
        <p className="loader-stage">{stageText ?? STAGE_TEXT(stage, playback.debridName)}</p>
        {note && <p className="loader-note">{note}</p>}
        {children}
      </div>
      <div className="loader-foot">
        {stream ? (
          <span className="loader-source">
            {picked && <span className="loader-picked">Picked for you</span>}
            <span>{sourceLine(stream)}</span>
          </span>
        ) : (
          <span />
        )}
        <span className="loader-back">
          <span className="key">Back</span>
          {back}
        </span>
      </div>
    </div>
  )
}

/** A stall while playing: the ring alone over the still frame. */
export function Rebuffer({ real }: { real: number | null }) {
  const percent = useLoadPercent('buffering', real, REBUFFER_BANDS)
  return (
    <div className="rebuffer">
      <Ring percent={percent} size={132} />
    </div>
  )
}
