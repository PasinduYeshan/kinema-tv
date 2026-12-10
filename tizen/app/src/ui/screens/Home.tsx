// Port of HomeScreens.kt (HomeScreen): Continue watching, Watchlist, Browse by
// category, Trending, Because you watched, Popular, rows from the genres watched
// most, Top rated, and where the catalog comes from.
import { memo, useCallback, useEffect, useMemo, useState } from 'react'
import type { Category, Genre, Kind, TitleRef } from '../../model/models'
import { categoryKey } from '../../model/models'
import { continueWatching } from '../../data/watchState'
import { genreRowTitle, genreRows, historyTitles } from '../../data/taste'
import { ConfirmDialog } from '../components'
import { setFocus } from '../focus'
import { useNav, useTabFocus } from '../nav'
import { catalog, library, settings } from '../services'
import { useStore } from '../store'
import { CatalogCredit, CatalogShelf, Card, Shelf, TitleShelf, cardKey, lastInRow, rowArrow, scrollPoster } from './Browse'
import { CategoryTile } from './Category'
import { HERO_START, HomeHero, featured } from './HomeHero'
import '../browse.css'
import '../home.css'

export { resumeInfo } from './Browse'

/** What Home asks of the library beyond what every build has; missing ones are skipped. */
interface LibraryExtras {
  noteGenres?: (id: string, genres: Genre[]) => void
}
const extras = library as unknown as LibraryExtras

const ids = (list: TitleRef[] | null | undefined): Set<string> => new Set((list ?? []).map((t) => t.id))

export function HomeScreen() {
  const nav = useNav()
  const lib = useStore(library)
  const prefs = useStore(settings)
  const continuing = useMemo(() => continueWatching(lib), [lib])
  const saved = useMemo(() => lib.titles.map((t) => t.title), [lib])
  // Trending and Top rated need a provider that has them (TMDB). Without one they are left
  // out, not drawn empty.
  const trending = useMemo(() => catalog.listingSource('Trending') != null, [prefs.providers])
  const topRated = useMemo(() => catalog.listingSource('TopRated') != null, [prefs.providers])
  const categories = useMemo(() => catalog.categories(), [prefs.providers])
  // Rows from what was watched: titles like the last one, and the genres watched most.
  const watched = useMemo(() => historyTitles(lib), [lib.history])
  const lastWatched = watched[0] ?? null
  const rows = useMemo(() => genreRows(lib), [lib.history, lib.genres])
  // Genre rows leave out what the Popular rows already show, as on the Shows and Movies tabs.
  const [popularShows, setPopularShows] = useState(() => ids(catalog.cachedRow('Series')))
  const [popularMovies, setPopularMovies] = useState(() => ids(catalog.cachedRow('Movie')))
  const popularOf = (kind: Kind) => (kind === 'Movie' ? popularMovies : popularShows)
  const [removing, setRemoving] = useState<TitleRef | null>(null)
  // The billboard takes turns between popular shows and movies, alternating.
  const heroSource = (kind: Kind) => (trending ? catalog.cachedListing(kind, 'Trending') : catalog.cachedRow(kind))
  const [heroShows, setHeroShows] = useState(() => featured(heroSource('Series')))
  const [heroMovies, setHeroMovies] = useState(() => featured(heroSource('Movie')))
  useEffect(() => {
    const abort = new AbortController()
    const load = (kind: Kind, set: (l: TitleRef[]) => void) =>
      (trending ? catalog.listing(kind, 'Trending', abort.signal) : catalog.row(kind, null, abort.signal)).then((l) => set(featured(l))).catch(() => undefined)
    if (!heroShows.length) void load('Series', setHeroShows)
    if (!heroMovies.length) void load('Movie', setHeroMovies)
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trending])
  const hero = useMemo(() => {
    const out: TitleRef[] = []
    for (let i = 0; out.length < 5 && (i < heroShows.length || i < heroMovies.length); i++) {
      if (heroShows[i]) out.push(heroShows[i]!)
      if (heroMovies[i] && out.length < 5) out.push(heroMovies[i]!)
    }
    return out
  }, [heroShows, heroMovies])

  // Genres of titles played before they were kept: one light request each, once.
  const watchedIds = watched.map((t) => t.id).join(',')
  useEffect(() => {
    const note = extras.noteGenres?.bind(library)
    if (!note) return
    const abort = new AbortController()
    void (async () => {
      for (const ref of watched) {
        if (abort.signal.aborted) return
        if (library.state.genres[ref.id]) continue
        try {
          note(ref.id, await catalog.genresOf(ref, abort.signal))
        } catch {
          /* skipped; asked again next time */
        }
      }
    })()
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [watchedIds])

  // Stable, so memoised rows don't draw again when Home does.
  const open = useCallback((t: TitleRef) => nav.push({ name: 'detail', title: t }), [nav])
  const openResume = (t: TitleRef) => nav.push({ name: 'resume', title: t })
  const openCategory = useCallback((c: Category, kind: Kind | null) => nav.push({ name: 'category', category: c, kind }), [nav])
  const onPopularShows = useCallback((l: TitleRef[]) => setPopularShows(ids(l)), [])
  const onPopularMovies = useCallback((l: TitleRef[]) => setPopularMovies(ids(l)), [])

  /** The first item of the first row after Continue watching, for when that row goes. */
  const afterContinue = (): string => {
    if (saved[0]) return cardKey('home:watchlist', saved[0].id)
    const first = (trending ? catalog.cachedListing('Series', 'Trending') : null)?.[0] ?? catalog.cachedRow('Series')?.[0]
    if (first) return cardKey(trending ? 'home:trending-series' : 'home:series', first.id)
    return 'tab-home'
  }

  // Focus starts on the billboard's main button, else on the first item of the first row.
  const start = hero.length ? HERO_START : continuing[0] ? cardKey('home:continue', continuing[0].id) : afterContinue()
  useTabFocus(start === 'tab-home' ? null : start, [start])

  const remove = (title: TitleRef) => {
    const index = Math.max(0, continuing.findIndex((t) => t.id === title.id))
    setRemoving(null)
    lastInRow.delete('home:continue')
    library.hideFromContinue(title.id)
    // Focus goes to the poster that took its place, or to the next row when the row is gone.
    window.setTimeout(() => {
      const left = continueWatching(library.state)
      const next = left[Math.min(index, left.length - 1)]
      setFocus(next ? cardKey('home:continue', next.id) : afterContinue())
    }, 30)
  }
  const keep = (title: TitleRef) => {
    setRemoving(null)
    window.setTimeout(() => setFocus(cardKey('home:continue', title.id)), 30)
  }

  const genreRow = (i: number) => {
    const row = rows[i]
    if (!row) return null
    return (
      <CatalogShelf
        key={`taste-${row.genre.name}-${row.kind}`}
        title={genreRowTitle(row)}
        shelf={`home:taste-${row.genre.name}-${row.kind}`}
        kind={row.kind}
        genre={row.genre}
        open={open}
        exclude={popularOf(row.kind)}
        wide
      />
    )
  }

  return (
    <div className={hero.length ? 'scroll-inner home-content with-hero' : 'scroll-inner home-content'}>
      {hero.length > 0 && <HomeHero titles={hero} lib={lib} />}
      {continuing.length > 0 && (
        <Shelf title="Continue watching" shelf="home:continue" wide>
          {continuing.map((t) => (
            // OK opens the Resume screen, not the title page; holding OK asks to remove it.
            <Card key={t.id} shelf="home:continue" title={t} lib={lib} onClick={() => openResume(t)} onHold={() => setRemoving(t)} wide />
          ))}
        </Shelf>
      )}
      {saved.length > 0 && <TitleShelf title="Watchlist" shelf="home:watchlist" items={saved} lib={lib} open={open} wide />}
      {trending && (
        <>
          <CatalogShelf title="Trending shows" shelf="home:trending-series" kind="Series" listing="Trending" open={open} lazy={false} wide />
          <CatalogShelf title="Trending movies" shelf="home:trending-movies" kind="Movie" listing="Trending" open={open} wide />
        </>
      )}
      {lastWatched && catalog.extrasActive && <SimilarShelf key={lastWatched.id} title={lastWatched} open={open} />}
      <CatalogShelf title="Popular shows" shelf="home:series" kind="Series" open={open} onLoaded={onPopularShows} lazy={trending} wide />
      {genreRow(0)}
      <CatalogShelf title="Popular movies" shelf="home:movies" kind="Movie" open={open} onLoaded={onPopularMovies} wide />
      {categories.length > 0 && <CategoryRow categories={categories} openCategory={openCategory} />}
      {genreRow(1)}
      {topRated && (
        <>
          <CatalogShelf title="Top rated shows" shelf="home:top-series" kind="Series" listing="TopRated" open={open} wide />
          <CatalogShelf title="Top rated movies" shelf="home:top-movies" kind="Movie" listing="TopRated" open={open} wide />
        </>
      )}
      <CatalogCredit />
      {removing && (
        <ConfirmDialog
          icon="close"
          title={`Remove ${removing.name}?`}
          body="It leaves Continue watching but keeps its place and watched episodes. Playing it brings it back."
          // Keeping it is first, so a stray OK keeps it.
          first="Keep it"
          onFirst={() => keep(removing)}
          second="Remove"
          onSecond={() => remove(removing)}
          onDismiss={() => keep(removing)}
        />
      )}
    </div>
  )
}

const tileKey = (c: Category) => cardKey('home:categories', categoryKey(c))

/** Every category as a row of tiles; each opens its page. Coming back to the row lands on the tile left last. */
const CategoryRow = memo(function CategoryRow({ categories, openCategory }: { categories: Category[]; openCategory: (c: Category, kind: Kind | null) => void }) {
  const shelf = 'home:categories'
  return (
    <section className="shelf" data-shelf={shelf}>
      <h2>Browse by category</h2>
      <div className="tile-row">
        {categories.map((c) => {
          const key = tileKey(c)
          return (
            <CategoryTile
              key={key}
              focusKey={key}
              category={c}
              onClick={() => openCategory(c, null)}
              onFocus={() => lastInRow.set(shelf, key)}
              onArrow={rowArrow(shelf)}
              scroll={scrollPoster}
            />
          )
        })}
      </div>
    </section>
  )
})

/** Titles like the last one watched, from TMDB. Left out until it has some. */
function SimilarShelf({ title, open }: { title: TitleRef; open: (t: TitleRef) => void }) {
  const lib = useStore(library)
  const [items, setItems] = useState<TitleRef[] | null>(null)
  useEffect(() => {
    const abort = new AbortController()
    catalog
      .similar(title, abort.signal)
      .then(setItems)
      .catch(() => !abort.signal.aborted && setItems([]))
    return () => abort.abort()
  }, [title])
  const list = useMemo(() => items?.filter((t) => t.id !== title.id && !lib.titles.some((s) => s.title.id === t.id)) ?? [], [items, lib, title.id])
  if (!list.length) return null
  return <TitleShelf title={`Because you watched ${title.name}`} shelf="home:because" items={list} lib={lib} open={open} wide />
}
