// Port of DetailScreen.kt, laid out like Home's billboard: the title's still behind
// the page, its logo, Play or Continue, Trailer (the YouTube app), Watchlist, Mark
// watched (films), About (when the story is cut short), seasons and episodes (hold
// OK on one to mark it watched), then rows of titles like it and its cast.
import { useContext, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { episodeAfter, episodesIn, genreFromName, imdbId, seasonsOf, type CastMember, type EpisodeInfo, type PlayTarget, type TitleDetail, type TitleRef } from '../../model/models'
import { fullDay, notOutYet, today } from '../../model/release'
import { entry, type LibraryData } from '../../data/library'
import { episodeLabel, resumable, timeLeft } from '../../data/watchState'
import { continueEpisode, defaultSeason, type Episode } from '../../rules/progress'
import { Loading, Message, SkeletonRow, TitleLogo, screenArt } from '../components'
import { Focusable, Group, setFocus } from '../focus'
import { Icon } from '../icons'
import { EntryContext, useBack, useNav, useScreenFocus } from '../nav'
import { catalog, library } from '../services'
import { useStore } from '../store'
import { TitleShelf, lastInRow, rowArrow, scrollPoster } from './Browse'
import '../home.css'
import '../detail.css'

// ---- Trailers: the YouTube app, through tizen.application.launchAppControl. ----
// Belongs in platform/ (with its types in tizen.d.ts, and the application.launch
// privilege in config.xml); kept here, guarded, until it moves.

/** The YouTube app on Samsung TVs. */
const YOUTUBE_APP = '111299001912'
const YOUTUBE_ID = /^[A-Za-z0-9_-]{11}$/

interface AppControlApi {
  ApplicationControl: new (operation: string, uri?: string | null, mime?: string | null, category?: string | null, data?: unknown[] | null) => unknown
  ApplicationControlData: new (key: string, value: string[]) => unknown
  application: {
    launchAppControl(control: unknown, appId: string | null, ok?: () => void, fail?: (e: unknown) => void): void
    getAppInfo(appId: string): unknown
  }
}

function appControl(): AppControlApi | null {
  const t = (window as unknown as { tizen?: Partial<AppControlApi> }).tizen
  return t && typeof t.application?.launchAppControl === 'function' && typeof t.ApplicationControl === 'function' && typeof t.ApplicationControlData === 'function'
    ? (t as AppControlApi)
    : null
}

/** Whether a trailer button can open anything: on the TV, with the YouTube app there. Never in the browser. */
function trailersPlay(): boolean {
  const t = appControl()
  if (!t) return false
  try {
    t.application.getAppInfo(YOUTUBE_APP)
    return true
  } catch (e) {
    // Only a missing app hides the button; any other refusal still lets the launch try.
    return (e as { name?: string } | null)?.name !== 'NotFoundError'
  }
}

/** Plays [videoId] in the YouTube app; Back there returns to this app. Never throws. */
function openTrailer(videoId: string): void {
  const t = appControl()
  if (!t || !YOUTUBE_ID.test(videoId)) return
  try {
    const data = new t.ApplicationControlData('PAYLOAD', [JSON.stringify({ values: `v=${videoId}` })])
    const control = new t.ApplicationControl('http://tizen.org/appcontrol/operation/view', null, null, null, [data])
    t.application.launchAppControl(control, YOUTUBE_APP, () => undefined, () => undefined)
  } catch {
    /* the app couldn't be opened */
  }
}

export function DetailScreen({ title: ref }: { title: TitleRef }) {
  // What is already known draws on the first frame: a title opened before, or one
  // prefetched while its card had focus.
  const [detail, setDetail] = useState<TitleDetail | null>(() => catalog.knownDetail(ref))
  // Every provider has answered (the trailer and other TMDB parts arrive with the merge).
  const [complete, setComplete] = useState(() => catalog.hasDetail(ref))
  const [error, setError] = useState<string | null>(null)
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    if (complete) return
    setError(null)
    return catalog.onDetail(
      ref,
      (d) => {
        setDetail(d)
        if (catalog.hasDetail(ref)) setComplete(true)
      },
      (e: unknown) => setError(e instanceof Error ? e.message : "Couldn't load this title."),
    )
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ref.id, attempt])

  useScreenFocus(error && !detail ? 'retry' : null, [error])
  if (error && !detail) {
    return (
      <div className="screen">
        <Message title={`Couldn't load ${ref.name}`} body={error} action="Try again" onAction={() => setAttempt((a) => a + 1)} focusKey="retry" />
      </div>
    )
  }
  if (!detail) {
    return (
      <div className="screen detail">
        <div className="detail-hero">
          <h1 className="detail-name">{ref.name}</h1>
          {/* The facts line, the story and the buttons, in grey until the title loads. */}
          <div className="skeleton detail-skeleton" aria-hidden="true">
            <div className="skeleton-bar" style={{ width: '40%' }} />
            <div className="skeleton-bar" style={{ width: '100%' }} />
            <div className="skeleton-bar" style={{ width: '92%' }} />
            <div className="skeleton-bar" style={{ width: '58%' }} />
            <div className="row detail-buttons">
              <div className="skeleton-pill" />
              <div className="skeleton-round" />
              <div className="skeleton-round" />
              <div className="skeleton-round" />
            </div>
          </div>
        </div>
      </div>
    )
  }
  return <DetailBody d={detail} complete={complete} />
}

/** Where a series page continues: the latest unfinished episode, else the one after the latest watched. */
export function continuePoint(d: TitleDetail, lib: LibraryData): Episode | null {
  const title = d.ref
  const counts = seasonsOf(d).map((s) => ({ season: s, episodes: episodesIn(d, s).length }))
  if (title.kind !== 'Series' || !counts.length) return null
  // Every known episode, so the one after the latest watched counts as unwatched, not unknown.
  const marks = d.episodes.map((e) => ({ season: e.season, episode: e.episode, watched: entry(lib, title.id, e.season, e.episode)?.watched === true }))
  // Only episodes that still resume: one paused before a later episode was finished is left behind.
  const checkpoints = d.episodes.flatMap((e) => {
    const p = entry(lib, title.id, e.season, e.episode)
    return p && resumable(lib, title.id, p) ? [{ season: e.season, episode: e.episode, updatedAt: p.updatedAt }] : []
  })
  const point = continueEpisode(marks, checkpoints, counts)
  if (!point) return null
  // kinema-core counts episodes as 1..N per season. A season numbered otherwise can name
  // one that doesn't exist: continue from the real list, after the latest watched episode.
  if (d.episodes.some((e) => e.season === point.season && e.episode === point.episode)) return point
  const watched = (e: EpisodeInfo) => entry(lib, title.id, e.season, e.episode)?.watched === true
  const regular = d.episodes.filter((e) => e.season > 0).sort((a, b) => a.season - b.season || a.episode - b.episode)
  const last = [...regular].reverse().find(watched)
  const next = last ? episodeAfter(d, last.season, last.episode) : (regular[0] ?? null)
  return next ? { season: next.season, episode: next.episode } : null
}

/** What a round button opens over the page: the whole story. (Cast and titles like it are rows on the page.) */
type Extra = 'About'
const EXTRA_HEADINGS: Record<Extra, string> = { About: 'About' }

/**
 * The panel open on each title page, so Back from a title opened from More like
 * this comes back to it. Only the top screen is mounted, so it lives here.
 */
const openPanels = new Map<number, Extra>()

function DetailBody({ d, complete }: { d: TitleDetail; complete: boolean }) {
  const nav = useNav()
  const entryId = useContext(EntryContext)
  const [panel, setPanel] = useState<Extra | null>(() => openPanels.get(entryId) ?? null)
  // Opened with a panel (back from a title in it): the panel places focus, not the page.
  const restored = useRef(panel != null)
  useEffect(() => {
    if (panel) openPanels.set(entryId, panel)
    else openPanels.delete(entryId)
  }, [panel, entryId])
  const closePanel = () => {
    const was = panel
    setPanel(null)
    // Focus returns to the button that opened it.
    if (was) window.setTimeout(() => setFocus(`extra-${was}`), 30)
  }
  useBack(closePanel, panel != null)
  // The trailer opens in the YouTube app; without one (or without the app) there is no button.
  const trailer = useMemo(() => (d.trailer && trailersPlay() ? d.trailer : null), [d.trailer])
  // The story gets three lines; About appears only when it needs more.
  const story = useRef<HTMLParagraphElement>(null)
  const [storyCut, setStoryCut] = useState(false)
  useLayoutEffect(() => {
    const el = story.current
    setStoryCut(!!el && el.scrollHeight > el.clientHeight + 2)
  }, [d.description])
  const lib = useStore(library)
  const title = d.ref
  const seasons = useMemo(() => seasonsOf(d), [d])
  const counts = useMemo(() => seasons.map((s) => ({ season: s, episodes: episodesIn(d, s).length })), [d, seasons])
  const continueAt = useMemo(() => continuePoint(d, lib), [d, lib])
  const [season, setSeason] = useState<number | null>(() => defaultSeason(null, continueAt, counts) ?? seasons[0] ?? null)
  const inLibrary = lib.titles.some((t) => t.title.id === title.id)

  // Not out yet: no sources exist, so the page offers the date instead of Play.
  const notOut = notOutYet(title, today())
  let primary: PlayTarget | null = null
  if (!notOut && imdbId(title)) {
    if (title.kind === 'Movie') primary = { title }
    else if (continueAt) primary = { title, season: continueAt.season, episode: continueAt.episode }
    else {
      const first = d.episodes.filter((e) => e.season > 0).sort((a, b) => a.season - b.season || a.episode - b.episode)[0]
      if (first) primary = { title, season: first.season, episode: first.episode }
    }
  }
  const progress = primary ? entry(lib, title.id, primary.season, primary.episode) : undefined
  const resuming = !!progress && !progress.watched && progress.positionMs > 0
  const primaryLabel = !primary
    ? null
    : title.kind === 'Movie'
      ? resuming
        ? 'Resume'
        : 'Play'
      : `${continueAt ? 'Continue' : 'Play'} ${episodeLabel(primary.season, primary.episode)}`
  const fraction = resuming && progress?.durationMs ? Math.min(1, Math.max(0, progress.positionMs / progress.durationMs)) : null
  const left = resuming && progress?.durationMs ? timeLeft(Math.max(0, progress.durationMs - progress.positionMs)) : null

  useEffect(() => library.touch(title), [title.id]) // eslint-disable-line react-hooks/exhaustive-deps

  const play = (target: PlayTarget) => nav.push({ name: 'sources', target })
  const showEpisodes = title.kind === 'Series' && seasons.length > 0 && imdbId(title) != null
  const episodes = useMemo(() => (season != null ? episodesIn(d, season) : []), [d, season])
  const [focused, setFocused] = useState<EpisodeInfo | null>(null)
  const shown = focused && episodes.includes(focused) ? focused : (episodes.find((e) => e.season === primary?.season && e.episode === primary?.episode) ?? episodes[0] ?? null)

  // Focus starts on Play, else on the first button.
  useScreenFocus(restored.current ? null : primary ? 'play' : trailer ? 'trailer' : 'watchlist', [!!primary])

  // Down from the buttons and Up from the episodes land on the season shown;
  // tabs switch season on focus, so passing one would switch it.
  const toSeason = (direction: string) => {
    if (direction === 'down' && showEpisodes && season != null) {
      setFocus(`season-${season}`)
      return false
    }
    return true
  }
  const page = useRef<HTMLDivElement>(null)
  // The still fades as the page scrolls down to the episodes and rows.
  const backdrop = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const scroller = page.current
    if (!scroller) return
    const fade = () => {
      if (backdrop.current) backdrop.current.style.opacity = String(Math.max(0.25, 1 - scroller.scrollTop / 700))
    }
    fade()
    scroller.addEventListener('scroll', fade, { passive: true })
    return () => scroller.removeEventListener('scroll', fade)
  }, [])
  const still = d.background ?? title.background
  const open = (t: TitleRef) => nav.push({ name: 'detail', title: t })
  const watchedMovie = title.kind === 'Movie' && entry(lib, title.id)?.watched === true

  return (
    <div className="screen detail">
      <div className="detail-backdrop" ref={backdrop} aria-hidden="true">
        {still && <img src={screenArt(still)} alt="" decoding="async" />}
      </div>
      <div className="scroll" ref={page}>
        <div className="detail-hero">
          <TitleLogo key={title.id} title={title} className="detail-logo" />
          <div className="hero-meta detail-meta">
            {[
              d.rating?.replace(/^IMDb /, '★ ') ?? null,
              title.year,
              title.kind === 'Series' && seasons.some((s) => s > 0)
                ? ((n) => (n === 1 ? '1 season' : `${n} seasons`))(seasons.filter((s) => s > 0).length)
                : d.runtime,
              d.genres.slice(0, 3).join(' · ') || null,
            ]
              .filter((x): x is string => !!x)
              .map((part, i) => (
                <span key={part} style={{ display: 'contents' }}>
                  {i > 0 && <i />}
                  <span>{part}</span>
                </span>
              ))}
          </div>
          {d.description && (
            <p className="detail-story" ref={story}>
              {d.description}
            </p>
          )}
          {notOut && <ComingLine title={title} />}
          {/* How far in, on its own line above the buttons: the buttons carry one label each. */}
          {fraction != null && left && (
            <div className="row detail-progress">
              <span className="progress-line" style={{ width: 320 }}>
                <span style={{ width: `${fraction * 100}%` }} />
              </span>
              <span className="muted small">{[episodeLabel(primary?.season, primary?.episode), left].filter(Boolean).join('  ·  ')}</span>
            </div>
          )}
          <Group className="row detail-buttons" focusKey="detail-buttons" onArrow={toSeason}>
            {primary && primaryLabel && (
              <Focusable focusKey="play" className="button play" onClick={() => play(primary!)} scroll={() => page.current?.scrollTo(0, 0)}>
                <Icon name="play" size={32} />
                <span>{primaryLabel}</span>
              </Focusable>
            )}
            {trailer && <RoundAction focusKey="trailer" icon="trailer" label="Trailer" onClick={() => openTrailer(trailer)} page={page} />}
            <RoundAction focusKey="watchlist" icon={inLibrary ? 'check' : 'add'} label={inLibrary ? 'In watchlist' : 'Watchlist'} onClick={() => library.toggle(title)} page={page} />
            {title.kind === 'Movie' && primary && (
              <RoundAction
                focusKey="watched"
                icon={watchedMovie ? 'check' : 'watched'}
                label={watchedMovie ? 'Watched' : 'Mark watched'}
                onClick={() => library.setWatched(title.id, null, null, !watchedMovie)}
                page={page}
              />
            )}
            {storyCut && <RoundAction focusKey="extra-About" icon="info" label="About" onClick={() => setPanel('About')} page={page} />}
          </Group>
          {!imdbId(title) && !notOut && <p className="muted small" style={{ marginTop: 40 }}>No IMDb ID is known for this title, so sources can't be looked up.</p>}
        </div>
        {showEpisodes && (
          <div className="detail-episodes">
            <Group className="row season-tabs" focusKey="seasons" remember={false}>
              {seasons.map((s) => (
                <Focusable
                  key={s}
                  focusKey={`season-${s}`}
                  className={`season-tab ${s === season ? 'selected' : ''}`}
                  onClick={() => setSeason(s)}
                  // A tab shows its season as focus reaches it, as TV tab rows do.
                  onFocus={() => setSeason(s)}
                  onArrow={(dir) => (dir === 'down' ? (focusEpisodeRow(), false) : true)}
                  scroll={() => page.current?.querySelector('.detail-episodes')?.scrollIntoView({ block: 'start' })}
                >
                  {s === 0 ? 'Specials' : `Season ${s}`}
                </Focusable>
              ))}
            </Group>
            <EpisodeRow
              key={season ?? -1}
              title={title}
              episodes={episodes}
              lib={lib}
              start={Math.max(0, episodes.findIndex((e) => e.season === primary?.season && e.episode === primary?.episode))}
              onFocus={setFocused}
              onPlay={play}
              onUp={() => season != null && setFocus(`season-${season}`)}
              page={page}
            />
            {shown && <EpisodeDetails title={title} e={shown} lib={lib} />}
          </div>
        )}
        {!showEpisodes && title.kind === 'Series' && seasons.length === 0 &&
          (complete ? (
            <Loading text="No episodes are listed yet." />
          ) : (
            // Episodes on their way: a row of grey stills.
            <div className="episode-row skeleton" aria-hidden="true">
              {Array.from({ length: 4 }, (_, i) => (
                <div key={i} className="skeleton-episode">
                  <div className="skeleton-still" />
                  <div className="skeleton-name" />
                </div>
              ))}
            </div>
          ))}
        <div className="detail-rows">
          <SimilarRow d={d} open={open} />
          <CastRow d={d} />
        </div>
        <p className="credit" style={{ marginTop: 24 }}>
          Data from {d.sources.join(' and ')}
        </p>
      </div>
      {panel && <ExtraPanel d={d} extra={panel} />}
    </div>
  )
}

/**
 * The whole story over the page; Back returns. Focus rests on the panel itself,
 * which has nothing to press; it never moves to the page underneath.
 */
function ExtraPanel({ d, extra }: { d: TitleDetail; extra: Extra }) {
  useEffect(() => {
    const t = window.setTimeout(() => setFocus('extra-hold'), 30)
    return () => clearTimeout(t)
  }, [])
  const facts = [d.ref.year, d.runtime, d.rating].filter(Boolean)
  return (
    <Group className="extra-panel" focusKey="extra-panel" boundary>
      <Focusable focusKey="extra-hold" className="extra-head" scroll="none">
        <h1>{d.ref.name}</h1>
        <h2 className="muted">{EXTRA_HEADINGS[extra]}</h2>
      </Focusable>
      <div className="extra-about">
        {facts.length > 0 && <p className="muted">{facts.join('  ·  ')}</p>}
        {d.genres.length > 0 && <p className="muted">{d.genres.join(', ')}</p>}
        {d.description && <p className="extra-story">{d.description}</p>}
      </div>
    </Group>
  )
}

/**
 * Titles like this one, as wide cards: TMDB's, else more of its first genre from the
 * catalog, so a film's page has something under its buttons with Cinemeta alone too.
 */
function SimilarRow({ d, open }: { d: TitleDetail; open: (t: TitleRef) => void }) {
  const lib = useStore(library)
  const genre = useMemo(() => d.genres.map(genreFromName).find((g) => g != null) ?? null, [d.genres])
  const fromTmdb = catalog.extrasActive
  const heading = fromTmdb ? 'More like this' : genre ? `More ${genre.label.toLowerCase()}` : null
  const [items, setItems] = useState<TitleRef[] | null>(null)
  useEffect(() => {
    if (!heading) return
    const ac = new AbortController()
    const live = () => !ac.signal.aborted
    ;(fromTmdb ? catalog.similar(d.ref, ac.signal) : catalog.row(d.ref.kind, genre, ac.signal)).then(
      (l) => live() && setItems(l.filter((t) => t.id !== d.ref.id).slice(0, 20)),
      () => live() && setItems([]),
    )
    return () => ac.abort()
  }, [d.ref.id, fromTmdb, genre?.name]) // eslint-disable-line react-hooks/exhaustive-deps
  if (!heading || (items != null && items.length === 0)) return null
  if (!items) {
    return (
      <section className="shelf wide" data-shelf="detail:similar">
        <h2>{heading}</h2>
        <SkeletonRow className="wide" />
      </section>
    )
  }
  return <TitleShelf title={heading} shelf="detail:similar" items={items} lib={lib} open={open} wide />
}

/** The cast (TMDB), faces in a row with who each one plays; left out without TMDB or a cast. */
function CastRow({ d }: { d: TitleDetail }) {
  const shelf = 'detail:cast'
  const [cast, setCast] = useState<CastMember[] | null>(null)
  useEffect(() => {
    if (!catalog.extrasActive) return
    const ac = new AbortController()
    catalog.cast(d.ref, ac.signal).then(
      (l) => !ac.signal.aborted && setCast(l),
      () => !ac.signal.aborted && setCast([]),
    )
    return () => ac.abort()
  }, [d.ref.id])
  if (!cast?.length) return null
  return (
    <section className="shelf cast-shelf" data-shelf={shelf}>
      <h2>Cast</h2>
      <div className="shelf-row cast-row">
        {cast.map((c, i) => {
          const key = `cast-${i}`
          return (
            // Only to read; focus moves along it so the whole cast can be seen.
            <Focusable key={key} focusKey={key} className="cast-member" scroll={scrollPoster} onFocus={() => lastInRow.set(shelf, key)} onArrow={rowArrow(shelf)}>
              <div className="cast-face">
                <span>
                  {c.name
                    .split(' ')
                    .slice(0, 2)
                    .map((w) => w.charAt(0).toUpperCase())
                    .join('')}
                </span>
                {c.photo && <img src={c.photo} alt="" loading="lazy" decoding="async" />}
              </div>
              <span className="cast-name">{c.name}</span>
              {c.role && <span className="cast-role">{c.role}</span>}
            </Focusable>
          )
        })}
      </div>
    </section>
  )
}

/** The episode left last in the row, else the one you'd continue. */
let episodeRowFocus: string | null = null
function focusEpisodeRow() {
  if (episodeRowFocus) setFocus(episodeRowFocus)
}

function ComingLine({ title }: { title: TitleRef }) {
  const day = fullDay(title.released)
  const headline = !day ? (title.year ? `Coming ${title.year.slice(0, 4)}` : 'Coming soon') : title.kind === 'Movie' ? `In cinemas ${day}` : `Starts ${day}`
  return (
    <div className="row coming" style={{ gap: 24 }}>
      <span className="coming-icon">
        <Icon name="calendar" size={40} />
      </span>
      <div className="col">
        <span style={{ fontSize: 32 }}>{headline}</span>
        <span className="muted small">Not out to stream yet. Play appears here once it is.</span>
      </div>
    </div>
  )
}

/** A round button: an icon, with its name under it while it has focus. */
function RoundAction({ focusKey, icon, label, onClick, page }: { focusKey: string; icon: string; label: string; onClick: () => void; page: React.RefObject<HTMLDivElement | null> }) {
  return (
    <Focusable focusKey={focusKey} className="round" onClick={onClick} scroll={() => page.current?.scrollTo(0, 0)}>
      {(focused) => (
        <>
          <Icon name={icon} size={36} />
          {focused && <span className="round-label">{label}</span>}
        </>
      )}
    </Focusable>
  )
}

function EpisodeRow({
  title,
  episodes,
  lib,
  start,
  onFocus,
  onPlay,
  onUp,
  page,
}: {
  title: TitleRef
  episodes: EpisodeInfo[]
  lib: LibraryData
  start: number
  onFocus: (e: EpisodeInfo) => void
  onPlay: (t: PlayTarget) => void
  onUp: () => void
  page: React.RefObject<HTMLDivElement | null>
}) {
  const row = useRef<HTMLDivElement>(null)
  const key = (e: EpisodeInfo) => `ep-${e.season}-${e.episode}`
  // The row opens at the episode you'd continue, so moving down lands on it rather than on episode 1.
  useEffect(() => {
    const e = episodes[Math.min(start, episodes.length - 1)]
    episodeRowFocus = e ? key(e) : null
    const node = e && row.current?.querySelector<HTMLElement>(`[data-ep="${key(e)}"]`)
    if (node && row.current) row.current.scrollLeft = Math.max(0, node.offsetLeft - 96)
  }, [episodes, start])
  return (
    <div className="episode-row" ref={row}>
      {episodes.map((e) => {
        const p = entry(lib, title.id, e.season, e.episode)
        const fraction = p && !p.watched && p.positionMs > 0 && p.durationMs ? Math.min(1, p.positionMs / p.durationMs) : null
        return (
          <Focusable
            key={key(e)}
            focusKey={key(e)}
            className="episode"
            onClick={() => onPlay({ title, season: e.season, episode: e.episode })}
            onHold={() => library.setWatched(title.id, e.season, e.episode, p?.watched !== true)}
            onFocus={() => {
              episodeRowFocus = key(e)
              onFocus(e)
            }}
            onArrow={(dir) => (dir === 'up' ? (onUp(), false) : true)}
            scroll={(node) => {
              page.current?.querySelector('.detail-episodes')?.scrollIntoView({ block: 'start' })
              node.scrollIntoView({ block: 'nearest', inline: 'nearest' })
            }}
          >
            <div className="episode-art" data-ep={key(e)}>
              {e.thumbnail && <img src={e.thumbnail} alt="" loading="lazy" decoding="async" />}
              <span className="poster-badge">E{e.episode}</span>
              {p?.watched && (
                <span className="episode-watched">
                  <Icon name="check" size={28} />
                </span>
              )}
              {fraction != null && (
                <span className="poster-progress">
                  <span style={{ width: `${fraction * 100}%` }} />
                </span>
              )}
            </div>
            <div className="poster-name" style={{ fontSize: 26 }}>
              {e.title}
            </div>
          </Focusable>
        )
      })}
    </div>
  )
}

/** Under the row: the focused episode's name, date, progress and story. */
function EpisodeDetails({ title, e, lib }: { title: TitleRef; e: EpisodeInfo; lib: LibraryData }) {
  const p = entry(lib, title.id, e.season, e.episode)
  const state = p?.watched ? 'Watched' : p && p.positionMs > 0 && p.durationMs != null ? timeLeft(Math.max(0, p.durationMs - p.positionMs)) : null
  const meta = [e.released ? `Aired ${e.released.slice(0, 10)}` : null, state].filter(Boolean)
  return (
    <div className="episode-details">
      <h3>
        E{e.episode}  ·  {e.title}
      </h3>
      {meta.length > 0 && <p className="muted small">{meta.join('  ·  ')}</p>}
      {e.overview && <p className="detail-story">{e.overview}</p>}
      <p className="muted tiny">Hold OK on an episode to mark it watched or unwatched.</p>
    </div>
  )
}
