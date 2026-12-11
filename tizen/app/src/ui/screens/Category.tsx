// Port of Categories.kt: category tiles, and one category's page as a grid with
// Shows or Movies, an order when the provider has more than one, and more titles
// as you go down.
import { useContext, useEffect, useMemo, useRef, useState } from 'react'
import { doesFocusableExist } from '@noriginmedia/norigin-spatial-navigation'
import { CATEGORY_TILES, SORT_LABELS, categoryKey, categoryLabel, type Category, type Kind, type Sort, type TitleRef } from '../../model/models'
import { Message, PosterCard, SkeletonGrid } from '../components'
import { Focusable, Group, setFocus, useInitialFocus } from '../focus'
import { EntryContext, useNav, useScreenFocus } from '../nav'
import { catalog, library, settings } from '../services'
import { useStore } from '../store'
import { resumeInfo } from './Browse'
import { CategoryArt } from '../components/CategoryArt'
import { errorMessage } from '../../data/http'
import '../browse.css'

/** Quiet tints, so a row of tiles reads as separate things without shouting. */
const TILE_TINTS = ['#3B2A2A', '#2A3340', '#3A3526', '#263A33', '#33293D', '#2D3436', '#3D2B33', '#2A3A3D']

function tint(category: Category): string {
  const i = CATEGORY_TILES.findIndex((c) => categoryKey(c) === categoryKey(category))
  return TILE_TINTS[Math.max(0, i) % TILE_TINTS.length]!
}

/** A category to open: its name on a tinted tile. */
export function CategoryTile({
  category,
  onClick,
  focusKey,
  className = 'tile',
  onFocus,
  onArrow,
  scroll,
}: {
  category: Category
  onClick: () => void
  focusKey?: string
  className?: string
  onFocus?: () => void
  onArrow?: (direction: string) => boolean
  scroll?: (node: HTMLElement) => void
}) {
  return (
    <Focusable focusKey={focusKey} className={className} style={{ background: tint(category) }} onClick={onClick} onFocus={onFocus} onArrow={onArrow} scroll={scroll}>
      <CategoryArt category={category} />
      <span>{categoryLabel(category)}</span>
    </Focusable>
  )
}

/** "Crime shows", "Keanu Reeves movies": what a page or suggestion of a category lists. */
export const categoryTitle = (category: Category, kind: Kind): string => `${categoryLabel(category)} ${kind === 'Movie' ? 'movies' : 'shows'}`

const COLUMNS = 6

/** Per category page on the stack: the kind and order chosen, kept while a title is open over it. */
const chosen = new Map<number, { kind: Kind | null; sort: Sort }>()
/** Pages wanted so far, per page on the stack, kind and order; coming back loads them again from the cache. */
const wantedPages = new Map<string, number>()

export function CategoryScreen({ category, kind: firstKind }: { category: Category; kind: Kind | null }) {
  const entryId = useContext(EntryContext)
  const prefs = useStore(settings)
  const nav = useNav()
  const kinds = useMemo(() => catalog.kinds(category), [category, prefs.providers])
  const [choice, setChoice] = useState(() => chosen.get(entryId) ?? { kind: firstKind, sort: 'Popular' as Sort })
  useEffect(() => void chosen.set(entryId, choice), [entryId, choice])
  const k = choice.kind && kinds.includes(choice.kind) ? choice.kind : (kinds[0] ?? null)
  const sorts = useMemo(() => (k ? catalog.sorts(category, k) : []), [category, k, prefs.providers])
  const sort = sorts.includes(choice.sort) ? choice.sort : (sorts[0] ?? 'Popular')

  // Only the first grid takes focus (or gets back the poster opened last); a new
  // kind or order leaves focus on its chip.
  const gridKey = `${k}|${sort}`
  const grids = useRef({ key: gridKey, count: 0 })
  if (grids.current.key !== gridKey) grids.current = { key: gridKey, count: grids.current.count + 1 }
  const lastPoster = useRef<string | null>(null)

  if (!k) {
    return (
      <div className="screen">
        <Message title="Nothing to show" body={`${categoryLabel(category)} needs TMDB. Add a TMDB key in Settings.`} />
      </div>
    )
  }

  const chipsDown = (direction: string): boolean => {
    // Down from the chips lands on the poster left last, not the nearest one.
    const back = lastPoster.current
    if (direction === 'down' && back && doesFocusableExist(back)) {
      setFocus(back)
      return false
    }
    return true
  }

  return (
    <div className="screen">
      <div className="category-head">
        <h1>{categoryLabel(category)}</h1>
        {(kinds.length > 1 || sorts.length > 1) && (
          <Group className="chip-row" focusKey="category-chips" remember={false} onArrow={chipsDown}>
            {kinds.length > 1 &&
              kinds.map((option) => (
                <Focusable
                  key={option}
                  focusKey={`category-kind-${option}`}
                  className={`chip ${option === k ? 'selected' : ''}`}
                  onClick={() => {
                    lastPoster.current = null
                    setChoice((c) => ({ ...c, kind: option }))
                  }}
                  scroll="none"
                >
                  {option === 'Movie' ? 'Movies' : 'Shows'}
                </Focusable>
              ))}
            {kinds.length > 1 && sorts.length > 1 && <span className="chip-divider" />}
            {sorts.length > 1 &&
              sorts.map((option) => (
                <Focusable
                  key={option}
                  focusKey={`category-sort-${option}`}
                  className={`chip ${option === sort ? 'selected' : ''}`}
                  onClick={() => {
                    lastPoster.current = null
                    setChoice((c) => ({ ...c, sort: option }))
                  }}
                  scroll="none"
                >
                  {SORT_LABELS[option]}
                </Focusable>
              ))}
          </Group>
        )}
      </div>
      <div className="scroll">
        <CategoryGrid
          // Each kind and order keeps its own pages.
          key={gridKey}
          entryId={entryId}
          category={category}
          kind={k}
          sort={sort}
          takeFocus={grids.current.count === 0}
          onPoster={(key) => (lastPoster.current = key)}
          open={(t) => nav.push({ name: 'detail', title: t })}
        />
      </div>
    </div>
  )
}

interface Loaded {
  items: TitleRef[] | null
  loaded: number
  more: boolean
}

function fromCache(category: Category, kind: Kind, sort: Sort, wanted: number): Loaded {
  let got: Loaded = { items: null, loaded: 0, more: true }
  for (let p = 1; p <= wanted; p++) {
    const page = catalog.cachedPage(category, kind, sort, p)
    if (!page) break
    got = { items: distinct([...(got.items ?? []), ...page.items]), loaded: p, more: page.more && page.items.length > 0 }
    if (!got.more) break
  }
  return got
}

function distinct(list: TitleRef[]): TitleRef[] {
  const seen = new Set<string>()
  return list.filter((t) => !seen.has(t.id) && (seen.add(t.id), true))
}

const posterKey = (id: string) => `category:${id}`

function CategoryGrid({
  entryId,
  category,
  kind,
  sort,
  takeFocus,
  onPoster,
  open,
}: {
  entryId: number
  category: Category
  kind: Kind
  sort: Sort
  takeFocus: boolean
  onPoster: (key: string) => void
  open: (t: TitleRef) => void
}) {
  const lib = useStore(library)
  const key = `${entryId}|${categoryKey(category)}|${kind}|${sort}`
  const [wanted, setWanted] = useState(() => wantedPages.get(key) ?? 1)
  const [got, setGot] = useState<Loaded>(() => fromCache(category, kind, sort, wanted))
  const [error, setError] = useState<string | null>(null)
  const [attempt, setAttempt] = useState(0)
  const [first] = useState(takeFocus)

  useEffect(() => {
    wantedPages.set(key, wanted)
    if (got.loaded >= wanted || !got.more) return
    const abort = new AbortController()
    setError(null)
    catalog
      .browse(category, kind, sort, got.loaded + 1, abort.signal)
      .then((page) =>
        setGot((g) => ({
          items: distinct([...(g.items ?? []), ...page.items]),
          loaded: g.loaded + 1,
          more: page.more && page.items.length > 0,
        })),
      )
      .catch((e: unknown) => {
        if (!abort.signal.aborted) setError(errorMessage(e, "Couldn't load this page."))
      })
    return () => abort.abort()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [wanted, attempt, got.loaded, got.more])

  const list = got.items
  // Focus: the title just come back from, else the first one when the page opens.
  useScreenFocus(first && list?.length ? posterKey(list[0]!.id) : null, [list?.length])
  // Nothing loaded and it failed: Try again takes focus.
  const failedEmpty = list == null && error != null
  useInitialFocus(failedEmpty ? 'category-retry' : null)

  const nearEnd = (index: number) => {
    if (list && got.more && error == null && index >= list.length - COLUMNS * 2) setWanted((w) => Math.max(w, got.loaded + 1))
  }

  if (list == null && error != null) {
    return <Message title={`Couldn't load ${categoryTitle(category, kind).toLowerCase()}`} body={error} action="Try again" onAction={() => setAttempt((a) => a + 1)} focusKey="category-retry" />
  }
  // Two rows of grey posters until the first page comes.
  if (list == null) return <SkeletonGrid count={COLUMNS * 2} className="poster-grid" />
  if (!list.length) return <Message title="Nothing here yet" body={`Try ${kind === 'Movie' ? 'Shows' : 'Movies'} or another order.`} />
  return (
    <Group className="poster-grid" focusKey="category-grid">
      {list.map((t, i) => (
        <PosterCard
          key={t.id}
          focusKey={posterKey(t.id)}
          title={t}
          info={resumeInfo(lib, t)}
          onClick={() => open(t)}
          onFocus={() => {
            onPoster(posterKey(t.id))
            nearEnd(i)
          }}
        />
      ))}
      {error != null ? (
        <div className="wide">
          <Message title="Couldn't load more" body={error} action="Try again" onAction={() => setAttempt((a) => a + 1)} focusKey="category-retry" />
        </div>
      ) : got.more ? (
        <div className="wide">
          <SkeletonGrid count={COLUMNS} className="poster-grid-more" />
        </div>
      ) : null}
    </Group>
  )
}
