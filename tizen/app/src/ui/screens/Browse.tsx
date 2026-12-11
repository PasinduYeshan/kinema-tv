// Port of HomeScreens.kt's BrowseScreen (the Shows and Movies tabs) and the rows
// Home shares with it: Shelf, CatalogShelf, CatalogCredit and resumeInfo.
import { memo, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { doesFocusableExist } from '@noriginmedia/norigin-spatial-navigation'
import { genreRowsFor } from '../../data/catalog'
import type { LibraryData } from '../../data/library'
import { episodeLabel, fraction, leftMs, resumePoint, timeLeft } from '../../data/watchState'
import type { Genre, Kind, Listing, TitleRef } from '../../model/models'
import { Button, PosterCard, SkeletonRow, WideCard, type PosterInfo } from '../components'
import { Group, setFocus } from '../focus'
import { useNav, useTabFocus } from '../nav'
import { catalog, library, settings } from '../services'
import { useStore } from '../store'
import { Billboard, billboardStart, featured } from './Billboard'
import { errorMessage } from '../../data/http'
import '../browse.css'
import '../home.css'

/** A bar for how far, the episode, and the time left, for a title with an unfinished playback. */
export function resumeInfo(d: LibraryData, title: TitleRef): PosterInfo {
  const r = resumePoint(d, title.id)
  if (!r) return {}
  const left = leftMs(r)
  return { progress: fraction(r), badge: episodeLabel(r.season, r.episode), caption: left != null ? timeLeft(left) : null }
}

export const cardKey = (shelf: string, id: string) => `${shelf}:${id}`

/**
 * The item each row had focused last. Coming back to a row (Up or Down from the
 * next one) lands there, not on whichever item sits under the one you came from;
 * a row not visited yet takes the nearest item.
 */
export const lastInRow = new Map<string, string>()

/** Up and Down between rows, in the order they are on screen, skipping rows with nothing to focus. */
export function rowArrow(shelf: string) {
  return (direction: string): boolean => {
    if (direction !== 'up' && direction !== 'down') return true
    const here = document.querySelector(`[data-shelf="${shelf}"]`)
    // Only the rows of this tab's screen; other tabs' screens may be drawn (hidden) in the same scroll area.
    const scope = here?.closest('.tab-screen, .scroll') ?? document
    const present = Array.from(scope.querySelectorAll('[data-shelf]'))
      .filter((el) => el.querySelector('.focusable'))
      .map((el) => el.getAttribute('data-shelf'))
    const i = present.indexOf(shelf) + (direction === 'down' ? 1 : -1)
    const row = i >= 0 ? present[i] : null
    const target = row ? lastInRow.get(row) : null
    if (target && doesFocusableExist(target)) {
      setFocus(target)
      return false
    }
    return true
  }
}

/** Scrolls the item's row into view, then the item within its row. */
export function scrollPoster(node: HTMLElement) {
  node.closest('.shelf')?.scrollIntoView({ block: 'nearest' })
  node.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}

export function Shelf({ title, shelf, wide = false, children }: { title: string; shelf: string; wide?: boolean; children: ReactNode }) {
  return (
    <section className={wide ? 'shelf wide' : 'shelf'} data-shelf={shelf}>
      <h2>{title}</h2>
      <div className="shelf-row">{children}</div>
    </section>
  )
}

/** A poster in a row, or a wide card with [wide] (Home). */
export function Card(props: { shelf: string; title: TitleRef; lib: LibraryData; onClick: () => void; onHold?: () => void; info?: PosterInfo; wide?: boolean }) {
  const key = cardKey(props.shelf, props.title.id)
  const Kind = props.wide ? WideCard : PosterCard
  return (
    <Kind
      focusKey={key}
      title={props.title}
      onClick={props.onClick}
      onHold={props.onHold}
      info={props.info ?? resumeInfo(props.lib, props.title)}
      scroll={scrollPoster}
      onFocus={() => lastInRow.set(props.shelf, key)}
      onArrow={rowArrow(props.shelf)}
    />
  )
}

/**
 * A row of posters from a list, with Home's row-to-row focus. Memoised: a screen that
 * draws again (a store or another row changing) skips rows whose list hasn't changed.
 */
export const TitleShelf = memo(function TitleShelf({ title, shelf, items, lib, open, wide = false }: { title: string; shelf: string; items: TitleRef[]; lib: LibraryData; open: (t: TitleRef) => void; wide?: boolean }) {
  return (
    <Shelf title={title} shelf={shelf} wide={wide}>
      {items.map((t) => (
        <Card key={t.id} shelf={shelf} title={t} lib={lib} onClick={() => open(t)} wide={wide} />
      ))}
    </Shelf>
  )
})

/** True once [ref] is within a screen of the visible part of its scroll area, so far rows load as they come near. */
function useNearView(ref: React.RefObject<HTMLElement>, lazy: boolean): boolean {
  const [near, setNear] = useState(() => !lazy || typeof IntersectionObserver === 'undefined')
  useEffect(() => {
    const node = ref.current
    if (near || !node) return
    const io = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) {
          setNear(true)
          io.disconnect()
        }
      },
      { root: node.closest('.scroll'), rootMargin: '1080px 0px' },
    )
    io.observe(node)
    return () => io.disconnect()
  }, [near, ref])
  return near
}

interface CatalogShelfProps {
  title: string
  shelf: string
  kind: Kind
  genre?: Genre | null
  /** Trending or Top rated, from the provider that has it; left out when none does. */
  listing?: Listing | null
  open: (t: TitleRef) => void
  /** Titles another row already shows. */
  exclude?: ReadonlySet<string>
  onLoaded?: (list: TitleRef[]) => void
  /** Wait until the row comes near before loading it. */
  lazy?: boolean
  /** Wide cards instead of posters (Home). */
  wide?: boolean
}

/**
 * A browse row from the catalog. It draws from the in-memory cache on the first
 * frame when it can, so returning to a tab doesn't flash "Loading".
 */
export const CatalogShelf = memo(function CatalogShelf(props: CatalogShelfProps) {
  const prefs = useStore(settings)
  // A list no active provider offers is left out, not filled with something else.
  const source = props.listing ? catalog.listingSource(props.listing) : catalog.primaryName
  if (props.listing && source == null) return null
  return <LoadedShelf key={`${prefs.providers.join(',')}|${source}`} {...props} />
})

function LoadedShelf({ title, shelf, kind, genre = null, listing = null, open, exclude, onLoaded, lazy = true, wide = false }: CatalogShelfProps) {
  const lib = useStore(library)
  const cached = () => (listing ? catalog.cachedListing(kind, listing) : catalog.cachedRow(kind, genre))
  const [items, setItems] = useState<TitleRef[] | null>(cached)
  const [error, setError] = useState<string | null>(null)
  const [attempt, setAttempt] = useState(0)
  const placeholder = useRef<HTMLElement>(null)
  const near = useNearView(placeholder, lazy && items == null)
  useEffect(() => {
    if (items || !near) return
    const abort = new AbortController()
    setError(null)
    ;(listing ? catalog.listing(kind, listing, abort.signal) : catalog.row(kind, genre, abort.signal))
      .then((list) => {
        setItems(list)
        onLoaded?.(list)
      })
      .catch((e: unknown) => {
        if (!abort.signal.aborted) setError(errorMessage(e, "Couldn't load this row."))
      })
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [near, attempt])
  const list = useMemo(() => (items && exclude?.size ? items.filter((t) => !exclude.has(t.id)) : items), [items, exclude])

  if (list) return list.length ? <TitleShelf title={title} shelf={shelf} items={list} lib={lib} open={open} wide={wide} /> : null
  return (
    <section className={wide ? 'shelf wide' : 'shelf'} data-shelf={shelf} ref={placeholder}>
      <h2>{title}</h2>
      {error ? (
        <Group className="shelf-error">
          <span className="muted small">Couldn't load: {error}</span>
          <Button label="Try again" focusKey={`retry-${shelf}`} onClick={() => setAttempt((a) => a + 1)} />
        </Group>
      ) : (
        // Grey posters the size of the row on its way, so rows don't jump when they arrive.
        <SkeletonRow className={wide ? 'wide' : ''} />
      )}
    </section>
  )
}

/** Where the catalog comes from, and Trending and Top rated when another provider gives them. */
export function CatalogCredit() {
  useStore(settings)
  const primary = catalog.primaryName
  const lists = catalog.listingSource('Trending')
  return <p className="credit">{`Catalog from ${primary}` + (lists && lists !== primary ? `  ·  Trending and Top rated from ${lists}` : '')}</p>
}

/** Genre rows loaded at once (with Popular, Trending and Top rated: about two screens). */
const EAGER_GENRE_ROWS = 3

const ids = (list: TitleRef[] | null | undefined): Set<string> => new Set((list ?? []).map((t) => t.id))

/**
 * Shows or Movies: a billboard of trending (else popular) titles, then popular, trending
 * and top rated titles, then one row per genre, all as wide cards. The rows of the first
 * two screens load at once, even while the tab is drawn hidden in the background, so
 * opening it only has to show it; the rest load as they come near.
 */
export function BrowseScreen({ kind }: { kind: Kind }) {
  const nav = useNav()
  const prefs = useStore(settings)
  const tab = kind === 'Movie' ? 'movies' : 'shows'
  const noun = kind === 'Movie' ? 'movies' : 'shows'
  const genres = useMemo(() => genreRowsFor(kind), [kind])
  const trending = useMemo(() => catalog.listingSource('Trending') != null, [prefs.providers])
  const topRated = useMemo(() => catalog.listingSource('TopRated') != null, [prefs.providers])
  // Genre rows leave out what the Popular row already shows, so rows don't repeat.
  const [popular, setPopular] = useState<Set<string>>(() => ids(catalog.cachedRow(kind)))
  const open = useCallback((t: TitleRef) => nav.push({ name: 'detail', title: t }), [nav])
  const onPopular = useCallback((l: TitleRef[]) => setPopular(ids(l)), [])

  const lib = useStore(library)
  const heroSource = () => (trending ? catalog.cachedListing(kind, 'Trending') : catalog.cachedRow(kind))
  const [hero, setHero] = useState(() => featured(heroSource()))
  useEffect(() => {
    if (hero.length) return
    const abort = new AbortController()
    ;(trending ? catalog.listing(kind, 'Trending', abort.signal) : catalog.row(kind, null, abort.signal)).then((l) => setHero(featured(l))).catch(() => undefined)
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trending])

  // Focus starts on the billboard's main button, else on the first popular title.
  const first = catalog.cachedRow(kind)?.[0]
  const start = hero.length ? billboardStart(tab) : first ? cardKey(`${tab}:popular`, first.id) : null
  useTabFocus(start, [start])

  return (
    <div className={hero.length ? 'scroll-inner home-content with-hero' : 'scroll-inner home-content'}>
      {hero.length > 0 && <Billboard tab={tab} titles={hero} lib={lib} />}
      <CatalogShelf title={`Popular ${noun}`} shelf={`${tab}:popular`} kind={kind} open={open} onLoaded={onPopular} lazy={false} wide />
      {trending && <CatalogShelf title={`Trending ${noun}`} shelf={`${tab}:trending`} kind={kind} listing="Trending" open={open} lazy={false} wide />}
      {topRated && <CatalogShelf title={`Top rated ${noun}`} shelf={`${tab}:top`} kind={kind} listing="TopRated" open={open} lazy={false} wide />}
      {genres.map((g, i) => (
        <CatalogShelf key={g.name} title={g.label} shelf={`${tab}:${g.name}`} kind={kind} genre={g} open={open} exclude={popular} lazy={i >= EAGER_GENRE_ROWS} wide />
      ))}
      <CatalogCredit />
    </div>
  )
}

