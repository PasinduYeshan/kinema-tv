// Shared pieces: buttons, poster cards, rows, messages.
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { imdbId, type TitleRef } from '../model/models'
import { notOutYet, shortDay, today } from '../model/release'
import { getCurrentFocusKey } from '@noriginmedia/norigin-spatial-navigation'
import { Focusable, Group, setFocus, useInitialFocus } from './focus'
import { Icon } from './icons'
import { useBack } from './nav'
import { catalog } from './services'

export function Button({
  label,
  onClick,
  onHold,
  primary,
  focusKey,
  disabled,
  icon,
}: {
  label: string
  onClick: () => void
  onHold?: () => void
  primary?: boolean
  focusKey?: string
  disabled?: boolean
  icon?: ReactNode
}) {
  return (
    <Focusable focusKey={focusKey} onClick={onClick} onHold={onHold} disabled={disabled} className={`button ${primary ? 'primary' : ''}`}>
      {icon}
      <span>{label}</span>
    </Focusable>
  )
}

/** What a poster shows about watching it: a bar for how far, a corner badge, and the line under the name. */
export interface PosterInfo {
  progress?: number | null
  badge?: string | null
  caption?: string | null
  highlight?: boolean
}

/**
 * A poster's image at the size a 264 px card needs. TMDB's w500 (what the catalog
 * gives) is over twice the pixels to fetch, decode and keep as w342; Cinemeta's
 * "small" posters are already 300 px wide.
 */
export function posterSrc(url: string): string {
  return url.replace('//image.tmdb.org/t/p/w500/', '//image.tmdb.org/t/p/w342/')
}

/** A poster that keeps focus this long starts loading its title. */
const PREFETCH_AFTER_MS = 400

export function PosterCard({
  title,
  onClick,
  onHold,
  info = {},
  focusKey,
  scroll,
  onFocus,
  onArrow,
}: {
  title: TitleRef
  onClick: () => void
  onHold?: () => void
  info?: PosterInfo
  focusKey?: string
  scroll?: (node: HTMLElement) => void
  onFocus?: () => void
  onArrow?: (direction: string) => boolean
}) {
  const outOn = notOutYet(title, today()) ? (shortDay(title.released) ?? title.year?.slice(0, 4) ?? null) : null
  const badge = info.badge ?? outOn
  const dateBadge = info.badge == null && outOn != null
  const timer = useRef<number | null>(null)
  useEffect(() => () => void (timer.current != null && clearTimeout(timer.current)), [])
  return (
    <Focusable
      focusKey={focusKey}
      className="poster"
      scroll={scroll}
      onClick={onClick}
      onHold={onHold}
      onArrow={onArrow}
      onFocus={() => {
        onFocus?.()
        if (timer.current != null) clearTimeout(timer.current)
        timer.current = window.setTimeout(() => catalog.prefetch(title), PREFETCH_AFTER_MS)
      }}
    >
      <div className="poster-art">
        <span className="poster-fallback">{title.name}</span>
        {title.poster && <img src={posterSrc(title.poster)} alt="" width={264} height={396} loading="lazy" decoding="async" />}
        {badge && <span className={`poster-badge ${info.highlight ? 'highlight' : dateBadge ? 'date' : ''}`}>{badge}</span>}
        {info.progress != null && info.progress > 0 && (
          <span className="poster-progress">
            <span style={{ width: `${Math.min(1, info.progress) * 100}%` }} />
          </span>
        )}
      </div>
      <div className="poster-name">{title.name}</div>
      <div className="poster-caption">{info.caption ?? (outOn ? comingCaption(title, outOn) : (title.year ?? ''))}</div>
    </Focusable>
  )
}

/** A wide still at card size: Cinemeta's 480 × 270, or TMDB's w780. */
export function cardArt(url: string): string {
  return url.replace(/\/background\/(medium|large)\//, '/background/small/').replace('//image.tmdb.org/t/p/w1280/', '//image.tmdb.org/t/p/w780/')
}

/** A wide still at screen size, for a backdrop: Cinemeta's 1920 × 1080, or TMDB's w1280. */
export function screenArt(url: string): string {
  return url.replace(/\/background\/small\//, '/background/medium/').replace('//image.tmdb.org/t/p/w780/', '//image.tmdb.org/t/p/w1280/')
}

/** The title's name as artwork (a transparent logo), from metahub by IMDb ID; null without one. */
export function titleLogo(t: TitleRef): string | null {
  const id = imdbId(t)
  return id ? `https://images.metahub.space/logo/medium/${id}/img` : null
}

/** The title's logo, or its name in type when it has no logo or the logo doesn't load. */
export function TitleLogo({ title, className, lazy = false }: { title: TitleRef; className: string; lazy?: boolean }) {
  const src = titleLogo(title)
  const [failed, setFailed] = useState<string | null>(null)
  if (!src || failed === src) return <span className={`${className} as-text`}>{title.name}</span>
  return <img className={className} src={src} alt={title.name} loading={lazy ? 'lazy' : undefined} decoding="async" onError={() => setFailed(src)} />
}

/**
 * A wide card, as on Home: the title's still, with its name under it (not a logo over
 * it: many stills already carry the title). Progress and the episode go on the card,
 * the time left under the name.
 */
export function WideCard({
  title,
  onClick,
  onHold,
  info = {},
  focusKey,
  scroll,
  onFocus,
  onArrow,
}: {
  title: TitleRef
  onClick: () => void
  onHold?: () => void
  info?: PosterInfo
  focusKey?: string
  scroll?: (node: HTMLElement) => void
  onFocus?: () => void
  onArrow?: (direction: string) => boolean
}) {
  const outOn = notOutYet(title, today()) ? (shortDay(title.released) ?? title.year?.slice(0, 4) ?? null) : null
  const badge = info.badge ?? outOn
  const caption = info.caption ?? (outOn ? comingCaption(title, outOn) : null)
  const timer = useRef<number | null>(null)
  useEffect(() => () => void (timer.current != null && clearTimeout(timer.current)), [])
  const still = title.background ? cardArt(title.background) : null
  return (
    <Focusable
      focusKey={focusKey}
      className="wide-card"
      scroll={scroll}
      onClick={onClick}
      onHold={onHold}
      onArrow={onArrow}
      onFocus={() => {
        onFocus?.()
        if (timer.current != null) clearTimeout(timer.current)
        timer.current = window.setTimeout(() => catalog.prefetch(title), PREFETCH_AFTER_MS)
      }}
    >
      <div className={info.progress != null && info.progress > 0 ? 'wide-art with-progress' : 'wide-art'}>
        {still ? (
          <img className="wide-still" src={still} alt="" width={400} height={225} loading="lazy" decoding="async" />
        ) : (
          title.poster && <img className="wide-still blurred" src={posterSrc(title.poster)} alt="" loading="lazy" decoding="async" />
        )}
        {info.progress != null && info.progress > 0 && <span className="wide-fade" />}
        {badge && <span className={`poster-badge ${info.highlight ? 'highlight' : outOn && info.badge == null ? 'date' : ''}`}>{badge}</span>}
        {info.progress != null && info.progress > 0 && (
          <span className="wide-progress">
            <span style={{ width: `${Math.min(1, info.progress) * 100}%` }} />
          </span>
        )}
      </div>
      <div className="wide-name">{title.name}</div>
      {caption && <div className="wide-caption">{caption}</div>}
    </Focusable>
  )
}

/**
 * Grey stand-ins shaped like what is on its way, while a row, grid or page waits for a
 * request. One light band sweeps over each block (its ::after, moved by transform on the
 * compositor), not one per card. Nothing in them takes focus; they go when the content comes.
 */
export function SkeletonCards({ count }: { count: number }) {
  return (
    <>
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="skeleton-card">
          <div className="skeleton-art" />
          <div className="skeleton-name" />
          <div className="skeleton-caption" />
        </div>
      ))}
    </>
  )
}

/** A row of poster stand-ins, the size and spacing of a row of posters ([className] adds the row's own padding). */
export function SkeletonRow({ count = 7, className = '' }: { count?: number; className?: string }) {
  return (
    <div className={`shelf-row skeleton ${className}`} aria-hidden="true">
      <SkeletonCards count={count} />
    </div>
  )
}

/** Poster stand-ins in a grid; [className] is the grid's own class, which sets the columns. */
export function SkeletonGrid({ count, className }: { count: number; className: string }) {
  return (
    <div className={`${className} skeleton`} aria-hidden="true">
      <SkeletonCards count={count} />
    </div>
  )
}

export function Loading({ text = 'Loading…' }: { text?: string }) {
  return (
    <div className="loading">
      <span className="spinner" />
      <span>{text}</span>
    </div>
  )
}

export function Message({ title, body, action, onAction, focusKey }: { title: string; body?: string | null; action?: string; onAction?: () => void; focusKey?: string }) {
  return (
    <div className="message">
      <h2>{title}</h2>
      {body && <p>{body}</p>}
      {action && onAction && (
        <Group className="row">
          <Button label={action} onClick={onAction} focusKey={focusKey} primary />
        </Group>
      )}
    </div>
  )
}

/**
 * A small centred question with two answers. The first has focus, so put the one
 * a stray OK should choose first. Back answers [onDismiss]. An OK still held from
 * the screen that opened it can't answer: a press counts only from its keydown.
 */
export function ConfirmDialog({
  icon,
  title,
  body,
  first,
  onFirst,
  second,
  onSecond,
  onDismiss,
}: {
  /** The round mark above the title. */
  icon: string
  title: string
  body: string
  first: string
  onFirst: () => void
  second: string
  onSecond: () => void
  onDismiss: () => void
}) {
  useBack(() => onDismiss())
  // Closing hands focus back to what had it, unless an action moved it on.
  const returnTo = useRef(getCurrentFocusKey())
  useEffect(
    () => () => {
      const back = returnTo.current
      window.setTimeout(() => {
        const now = getCurrentFocusKey()
        if (back && (!now || now.startsWith('dialog') || !document.querySelector('.focused'))) setFocus(back)
      }, 0)
    },
    [],
  )
  useInitialFocus('dialog-first')
  return (
    <div className="scrim">
      <Group className="dialog" boundary focusKey="dialog" remember={false}>
        <span className="dialog-icon">
          <Icon name={icon} size={40} />
        </span>
        <h2>{title}</h2>
        <p>{body}</p>
        <div className="dialog-buttons">
          <Focusable focusKey="dialog-first" className="dialog-button" onClick={onFirst} scroll="none">
            {first}
          </Focusable>
          <Focusable focusKey="dialog-second" className="dialog-button" onClick={onSecond} scroll="none">
            {second}
          </Focusable>
        </div>
      </Group>
    </div>
  )
}

/** "1.6 GB" */
export function formatSize(bytes: number | null | undefined): string | null {
  if (bytes == null || bytes <= 0) return null
  if (bytes >= 1e9) return `${(bytes / 1e9).toFixed(bytes >= 1e11 ? 0 : 1)} GB`
  return `${Math.round(bytes / 1e6)} MB`
}

/** A position as 23:41, or 1:02:11 past an hour. */
export function clock(ms: number): string {
  const t = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(t / 3600)
  const m = Math.floor((t % 3600) / 60)
  const s = t % 60
  const two = (n: number) => String(n).padStart(2, '0')
  return h > 0 ? `${h}:${two(m)}:${two(s)}` : `${m}:${two(s)}`
}

/** "In cinemas 18 Dec" for a film, "Starts 18 Dec" for a show, "Coming 2027" with only a year. */
function comingCaption(title: TitleRef, on: string): string {
  if (on.length === 4) return `Coming ${on}`
  return title.kind === 'Movie' ? `In cinemas ${on}` : `Starts ${on}`
}
