// The billboard at the top of Home, Shows and Movies: a featured title's still behind
// the top bar, its logo, a line about it, its story and its buttons. It moves on to the
// next featured title every few seconds while focus is elsewhere and its tab is shown.
import { useContext, useEffect, useMemo, useRef, useState } from 'react'
import type { LibraryData } from '../../data/library'
import { episodeLabel, resumePoint } from '../../data/watchState'
import { imdbId, type PlayTarget, type TitleDetail, type TitleRef } from '../../model/models'
import { notOutYet, today } from '../../model/release'
import { TitleLogo, screenArt } from '../components'
import { FocusActive, Focusable, Group } from '../focus'
import { Icon } from '../icons'
import { useNav } from '../nav'
import { catalog, library } from '../services'
import { lastInRow, rowArrow } from './Browse'

/** How many titles take turns, and how long each stays. */
export const HERO_TITLES = 5
const HERO_TURN_MS = 9000
/** Over this much scroll the backdrop has faded out, and the text over it sooner. */
const FADE_OVER_PX = 640
const TEXT_FADE_OVER_PX = 300

/** The billboard's main button on the tab [tab]: where focus starts on that tab. */
export const billboardStart = (tab: string) => `${tab}:hero-primary`

/** Titles fit to feature: out already, with a wide still, at most [HERO_TITLES]. */
export function featured(list: TitleRef[] | null | undefined): TitleRef[] {
  const day = today()
  return (list ?? []).filter((t) => t.background && !notOutYet(t, day)).slice(0, HERO_TITLES)
}

/** What the main button does: resume, play, or open the title page while that can't be known yet. */
function primaryOf(lib: LibraryData, t: TitleRef, d: TitleDetail | undefined): { label: string; target: PlayTarget | 'resume' | 'detail' } {
  const r = resumePoint(lib, t.id)
  if (r) return { label: ['Resume', episodeLabel(r.season, r.episode)].filter(Boolean).join(' '), target: 'resume' }
  if (!imdbId(t)) return { label: 'Open', target: 'detail' }
  if (t.kind === 'Movie') return { label: 'Play', target: { title: t } }
  const first = d?.episodes.filter((e) => e.season > 0).sort((a, b) => a.season - b.season || a.episode - b.episode)[0]
  return first ? { label: `Play ${episodeLabel(first.season, first.episode)}`, target: { title: t, season: first.season, episode: first.episode } } : { label: 'Play', target: 'detail' }
}

/** Titles to feature from two lists, taking turns: a show, a movie, and so on. */
export function alternate(a: TitleRef[], b: TitleRef[]): TitleRef[] {
  const out: TitleRef[] = []
  for (let i = 0; out.length < HERO_TITLES && (i < a.length || i < b.length); i++) {
    if (a[i]) out.push(a[i]!)
    if (b[i] && out.length < HERO_TITLES) out.push(b[i]!)
  }
  return out
}

/** One per tab: [tab] keeps its focus keys and row apart from the other tabs' billboards. */
export function Billboard({ tab, titles, lib }: { tab: string; titles: TitleRef[]; lib: LibraryData }) {
  const nav = useNav()
  const HERO_SHELF = `${tab}:hero`
  const HERO_START = billboardStart(tab)
  // False while its tab is hidden or a screen covers it: it doesn't take turns then.
  const shown = useRef(true)
  shown.current = useContext(FocusActive)
  const [index, setIndex] = useState(0)
  const [details, setDetails] = useState<Record<string, TitleDetail>>({})
  const inHero = useRef(false)
  const backdrop = useRef<HTMLDivElement>(null)
  const body = useRef<HTMLDivElement>(null)
  const title = titles[Math.min(index, titles.length - 1)]!
  const d = details[title.id]

  // The shown title's details (story, genres, rating, a sharper still), and the next one's ahead of its turn.
  const next = titles[(index + 1) % titles.length]
  useEffect(() => {
    const abort = new AbortController()
    for (const t of [title, next]) {
      if (!t || details[t.id]) continue
      catalog
        .detail(t, abort.signal)
        .then((got) => setDetails((all) => ({ ...all, [t.id]: got })))
        .catch(() => undefined)
    }
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [title.id, next?.id])

  // Takes turns while focus is outside the billboard.
  useEffect(() => {
    if (titles.length < 2) return
    const timer = window.setInterval(() => {
      if (!inHero.current && shown.current && !document.hidden) setIndex((i) => (i + 1) % titles.length)
    }, HERO_TURN_MS)
    return () => clearInterval(timer)
  }, [titles.length])

  // The backdrop fades as the tab scrolls down to the rows (the tabs share one scroll area).
  useEffect(() => {
    const scroller = document.getElementById('tab-content')
    if (!scroller) return
    const fade = () => {
      if (!shown.current) return
      const top = scroller.scrollTop
      if (backdrop.current) backdrop.current.style.opacity = String(Math.max(0, 1 - top / FADE_OVER_PX))
      if (body.current) body.current.style.opacity = String(Math.max(0, 1 - top / TEXT_FADE_OVER_PX))
    }
    fade()
    scroller.addEventListener('scroll', fade, { passive: true })
    return () => scroller.removeEventListener('scroll', fade)
  }, [])

  // The stills of every featured title, the shown one faded in over the one before.
  const stills = useMemo(() => titles.map((t) => ({ id: t.id, src: screenArt((details[t.id]?.background ?? t.background)!) })), [titles, details])
  const primary = primaryOf(lib, title, d)
  const saved = lib.titles.some((s) => s.title.id === title.id)
  const open = () => nav.push({ name: 'detail', title })
  const onPrimary = () => {
    const t = primary.target
    if (t === 'resume') nav.push({ name: 'resume', title })
    else if (t === 'detail') open()
    else nav.push({ name: 'sources', target: t })
  }
  const focus = {
    onFocus: () => {
      inHero.current = true
      lastInRow.set(HERO_SHELF, HERO_START)
    },
    onBlur: () => (inHero.current = false),
    onArrow: rowArrow(HERO_SHELF),
    scroll: () => document.getElementById('tab-content')?.scrollTo({ top: 0 }),
  }
  const line = [d?.rating?.replace(/^IMDb /, '★ ') ?? null, title.year ?? null, d?.genres.slice(0, 3).join(' · ') || null].filter((x): x is string => !!x)

  return (
    <section className="hero" data-shelf={HERO_SHELF}>
      <div className="hero-backdrop" ref={backdrop} aria-hidden="true">
        {stills.map((s, i) => (
          // Only the shown still and its neighbours are in the page, so a TV keeps few large images decoded.
          Math.abs(i - index) <= 1 || (index === 0 && i === titles.length - 1) ? <img key={s.id} src={s.src} alt="" decoding="async" className={i === index ? 'shown' : ''} /> : null
        ))}
      </div>
      <div className="hero-body" ref={body}>
      <TitleLogo key={title.id} title={title} className="hero-logo" />
      {line.length > 0 && (
        <div className="hero-meta">
          {line.map((part, i) => (
            <span key={part} style={{ display: 'contents' }}>
              {i > 0 && <i />}
              <span>{part}</span>
            </span>
          ))}
        </div>
      )}
      {d?.description && <p className="hero-story">{d.description}</p>}
      <Group className="hero-buttons" focusKey={`${tab}:hero-buttons`}>
        <Focusable focusKey={HERO_START} className="button primary" onClick={onPrimary} {...focus}>
          <Icon name="play" size={32} />
          <span>{primary.label}</span>
        </Focusable>
        <Focusable focusKey={`${tab}:hero-watchlist`} className="button" onClick={() => library.toggle(title)} {...focus}>
          <Icon name={saved ? 'check' : 'add'} size={32} />
          <span>{saved ? 'In watchlist' : 'Watchlist'}</span>
        </Focusable>
        <Focusable focusKey={`${tab}:hero-info`} className="round" onClick={open} {...focus}>
          <Icon name="info" size={36} />
        </Focusable>
      </Group>
      {titles.length > 1 && (
        <div className="hero-dots" aria-hidden="true">
          {titles.map((t, i) => (
            <i key={t.id} className={i === index ? 'on' : ''} />
          ))}
        </div>
      )}
      </div>
    </section>
  )
}
