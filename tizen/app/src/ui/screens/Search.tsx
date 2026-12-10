// Port of SearchScreen.kt: a keyboard of its own on the left, so the results beside
// it stay in view, with suggestions under it. Before typing, the categories to browse.
// Voice search and the TV's own keyboard are not ported.
import { useContext, useEffect, useMemo, useState } from 'react'
import { CategoryArt } from '../components/CategoryArt'
import { doesFocusableExist, getCurrentFocusKey } from '@noriginmedia/norigin-spatial-navigation'
import { CATEGORY_TILES, categoryKey, categoryLabel, type Category, type Kind, type TitleRef } from '../../model/models'
import type { Person } from '../../data/catalog'
import { mergeResults, suggestions, type Suggestion } from '../../data/suggest'
import { Message, PosterCard, SkeletonGrid } from '../components'
import { FIRST_KEY, Keyboard } from '../components/Keyboard'
import { Focusable, Group, setFocus } from '../focus'
import { Icon } from '../icons'
import { recalledFocus } from '../memory'
import { EntryContext, useNav } from '../nav'
import { catalog, recentSearches, settings } from '../services'
import { useStore } from '../store'
import '../search.css'

const MAX_QUERY = 200

/** How long typing must pause before a search goes out. */
const TYPING_PAUSE_MS = 350

/**
 * What the search showed, so coming back from a title or category finds it as it
 * was (the screen is rebuilt on return). Only for the same screen: a new Search starts empty.
 */
let kept: { entry: number; query: string; filter: Kind | null; people: Person[] } | null = null

export function SearchScreen() {
  const nav = useNav()
  const entry = useContext(EntryContext)
  const [restored] = useState(() => (kept?.entry === entry ? kept : null))
  const [query, setQuery] = useState(restored?.query ?? '')
  const text = query.trim()
  const searching = text.length >= 2
  const [results, setResults] = useState<[TitleRef[], TitleRef[]] | null>(() => (searching ? catalog.cachedSearch(text) : null))
  const [people, setPeople] = useState<Person[]>(restored?.people ?? [])
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [filter, setFilter] = useState<Kind | null>(restored?.filter ?? null)
  const recent = useStore(recentSearches)
  const prefs = useStore(settings)
  const categories = useMemo(() => catalog.categories(), [prefs.providers])
  const kinds = useMemo(() => categories.map((c) => [c, catalog.kinds(c)] as const), [categories])

  useEffect(() => {
    kept = { entry, query, filter, people }
  }, [entry, query, filter, people])

  // A search goes out once typing pauses; a newer one aborts it. The last results stay until new ones come.
  useEffect(() => {
    if (!searching) {
      setResults(null)
      setPeople([])
      setError(null)
      return
    }
    const abort = new AbortController()
    const live = () => !abort.signal.aborted
    const cached = catalog.cachedSearch(text)
    if (cached) {
      setResults(cached)
      setError(null)
    }
    const run = () => {
      // People only add suggestions; a failure there is quiet.
      catalog.people(text, abort.signal).then(
        (p) => live() && setPeople(p),
        () => live() && setPeople([]),
      )
      if (catalog.cachedSearch(text)) return
      setBusy(true)
      catalog
        .search(text, abort.signal)
        .then((r) => {
          if (!live()) return
          setResults(r)
          setError(null)
        })
        .catch((e: unknown) => live() && setError(e instanceof Error && e.message ? e.message : 'Search failed.'))
        .finally(() => live() && setBusy(false))
    }
    const timer = cached ? null : window.setTimeout(run, TYPING_PAUSE_MS)
    if (cached) run()
    return () => {
      abort.abort()
      if (timer != null) clearTimeout(timer)
      setBusy(false)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [text, prefs.providers])

  const merged = useMemo(() => (results ? mergeResults(results[0], results[1], text) : null), [results, text])
  const shown = useMemo(() => merged?.filter((t) => filter == null || t.kind === filter) ?? null, [merged, filter])
  const list = useMemo(() => suggestions(text, recent, kinds, merged ?? [], people), [text, recent, kinds, merged, people])

  const type = (k: string) => setQuery((q) => (q + k).slice(0, MAX_QUERY))
  const space = () => setQuery((q) => (q !== '' && !q.endsWith(' ') ? (q + ' ').slice(0, MAX_QUERY) : q))
  const remove = (all: boolean) => setQuery((q) => (all ? '' : q.slice(0, -1)))

  // A search that led somewhere is kept, so it is one press next time.
  const keep = () => {
    if (searching) recentSearches.add(text)
  }
  const open = (t: TitleRef) => {
    keep()
    nav.push({ name: 'detail', title: t })
  }
  const openCategory = (category: Category, kind: Kind | null) => nav.push({ name: 'category', category, kind })
  const pick = (s: Suggestion) => {
    switch (s.type) {
      case 'Recent':
        setQuery(s.text)
        break
      case 'OfCategory':
        keep()
        openCategory(s.category, s.kind)
        break
      case 'Person':
        keep()
        openCategory(s.person, null)
        break
      case 'Title':
        open(s.ref)
        break
    }
  }

  // A keyboard (the browser preview) or the remote's number keys type here too.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.ctrlKey || e.metaKey || e.altKey || e.defaultPrevented) return
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return
      if (e.key.length !== 1 || !/[\p{L}\p{N} ]/u.test(e.key)) return
      e.preventDefault()
      type(e.key.toLowerCase())
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  // Focus on opening: back where it was, else the first key. The place may still be
  // loading (people), so keep looking for it a moment unless focus has moved on.
  useEffect(() => {
    const back = recalledFocus(entry)
    let tries = 0
    let timer = 0
    const attempt = () => {
      if (back && doesFocusableExist(back)) return setFocus(back)
      if (tries === 0) setFocus(FIRST_KEY)
      if (back && ++tries < 30 && getCurrentFocusKey() === FIRST_KEY) timer = window.setTimeout(attempt, 50)
    }
    timer = window.setTimeout(attempt, 30)
    return () => clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // The focused suggestion or poster can go as the lists change; focus then goes back to the keyboard.
  // (After the library's own restore, which waits 300 ms.)
  useEffect(() => {
    const t = window.setTimeout(() => {
      const k = getCurrentFocusKey()
      if (!k || !doesFocusableExist(k) || !document.querySelector('.search .focused')) setFocus(FIRST_KEY)
    }, 400)
    return () => clearTimeout(t)
  }, [list, shown, searching])

  const clearRecent = () => {
    recentSearches.clear()
    setFocus(FIRST_KEY)
  }

  return (
    <div className="screen search">
      <Group focusKey="search-left" className="search-left">
        <div className="search-query">
          <Icon name="search" size={36} />
          <div className="search-query-text">{query === '' ? <span className="search-placeholder">Title, category or person</span> : <span>{query}</span>}</div>
        </div>
        <Keyboard onType={type} onSpace={space} onDelete={remove} onClear={() => setQuery('')} />
        {list.length > 0 ? (
          <Group focusKey="search-suggestions" className="search-suggestions">
            {!searching && <div className="suggestion-header">Recent searches</div>}
            {list.map((s) => {
              const id = `s:${suggestionId(s)}`
              return <SuggestionRow key={id} focusKey={id} s={s} onClick={() => pick(s)} />
            })}
            {!searching && <SuggestionRow focusKey="s:clear" s={null} onClick={clearRecent} />}
          </Group>
        ) : (
          <div className="search-suggestions" />
        )}
      </Group>

      <div className="search-right">
        {!searching ? (
          <>
            <h2 className="search-heading">Browse by category</h2>
            {categories.length > 0 && (
              <Group focusKey="search-categories" className="category-grid">
                {categories.map((c) => (
                  <CategoryTile key={categoryKey(c)} category={c} onClick={() => openCategory(c, null)} />
                ))}
              </Group>
            )}
          </>
        ) : (
          <>
            <Group focusKey="search-filters" className="search-filters" remember={false}>
              {FILTERS.map(([k, label]) => (
                <Focusable key={label} focusKey={`filter-${label}`} className={`chip ${filter === k ? 'selected' : ''}`} onClick={() => setFilter(k)} scroll="none">
                  {label}
                </Focusable>
              ))}
            </Group>
            <Results
              text={text}
              filter={filter}
              shown={shown}
              merged={merged}
              error={error}
              busy={busy}
              open={open}
            />
          </>
        )}
      </div>
    </div>
  )
}

const FILTERS: [Kind | null, string][] = [
  [null, 'All'],
  ['Series', 'Shows'],
  ['Movie', 'Movies'],
]

function Results({
  text,
  filter,
  shown,
  merged,
  error,
  busy,
  open,
}: {
  text: string
  filter: Kind | null
  shown: TitleRef[] | null
  merged: TitleRef[] | null
  error: string | null
  busy: boolean
  open: (t: TitleRef) => void
}) {
  if (shown == null && error != null) return <Message title="Search failed" body={error} />
  if (shown == null) return busy ? <SkeletonGrid count={8} className="search-results" /> : null
  if (shown.length === 0 && !merged?.length) return <Message title={`No titles match "${text}"`} body="Check the spelling, or try a category or a person." />
  if (shown.length === 0) return <Message title={`No ${filter === 'Movie' ? 'movies' : 'shows'} match "${text}"`} body="Try All." />
  // Each search and filter has its own grid, so new results start at the top.
  return (
    <Group key={`${text}|${filter}`} focusKey="search-results" className="search-results">
      {shown.map((t) => (
        <PosterCard key={t.id} focusKey={`t:${t.id}`} title={t} onClick={() => open(t)} info={{ caption: caption(t) }} />
      ))}
    </Group>
  )
}

/** "2021 · Movie": the year tells apart titles of the same name (three Dunes). */
function caption(t: TitleRef): string {
  return [t.year?.slice(0, 4), t.kind === 'Movie' ? 'Movie' : 'Show'].filter(Boolean).join(' · ')
}

function suggestionId(s: Suggestion): string {
  switch (s.type) {
    case 'Recent':
      return `r:${s.text}`
    case 'OfCategory':
      return `c:${categoryKey(s.category)}:${s.kind}`
    case 'Person':
      return `p:${s.person.id}`
    case 'Title':
      return `t:${s.ref.id}`
  }
}

/** "Crime shows", "Keanu Reeves movies": what a page or suggestion of a category lists. */
function categoryTitle(category: Category, kind: Kind): string {
  return `${categoryLabel(category)} ${kind === 'Movie' ? 'movies' : 'shows'}`
}

/** A suggestion: its kind's icon, the words, and what it is. Null is "Clear recent searches". */
function SuggestionRow({ s, focusKey, onClick }: { s: Suggestion | null; focusKey: string; onClick: () => void }) {
  const [icon, label, kind]: [string, string, string | null] =
    s == null
      ? ['close', 'Clear recent searches', null]
      : s.type === 'Recent'
        ? ['history', s.text, null]
        : s.type === 'OfCategory'
          ? ['tag', categoryTitle(s.category, s.kind), 'Category']
          : s.type === 'Person'
            ? ['person', s.person.name, 'Person']
            : [s.ref.kind === 'Movie' ? 'movie' : 'tv', s.ref.name, caption(s.ref)]
  return (
    <Focusable focusKey={focusKey} className={`suggestion ${s == null ? 'quiet' : ''}`} onClick={onClick}>
      <Icon name={icon} size={32} />
      <span className="suggestion-label">{label}</span>
      {kind != null && <span className="suggestion-kind">{kind}</span>}
    </Focusable>
  )
}

/** Quiet tints, so a row of tiles reads as separate things without shouting. */
const TILE_TINTS = ['#3b2a2a', '#2a3340', '#3a3526', '#263a33', '#33293d', '#2d3436', '#3d2b33', '#2a3a3d']

function tint(category: Category): string {
  const i = CATEGORY_TILES.findIndex((c) => categoryKey(c) === categoryKey(category))
  return TILE_TINTS[Math.max(0, i) % TILE_TINTS.length]!
}

/** A category to open: its name over a picture from it, on a tinted tile. */
function CategoryTile({ category, onClick }: { category: Category; onClick: () => void }) {
  return (
    <Focusable focusKey={`c:${categoryKey(category)}`} className="category-tile" style={{ background: tint(category) }} onClick={onClick}>
      <CategoryArt category={category} />
      <span>{categoryLabel(category)}</span>
    </Focusable>
  )
}
