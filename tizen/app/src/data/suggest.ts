// Port of android/.../data/Suggest.kt: the list under the search keyboard.
import { type Category, type Kind, type TitleRef, categoryKey, categoryLabel } from '../model/models'

/** A person's category, as Kotlin's `Category.Person`. */
export type PersonCategory = Extract<Category, { type: 'Person' }>

/** One line in the list under the search keyboard. */
export type Suggestion =
  /** A search that led somewhere before; picking it searches it again. */
  | { type: 'Recent'; text: string }
  /** A category's shows or movies; opens its page. */
  | { type: 'OfCategory'; category: Category; kind: Kind }
  | { type: 'Title'; ref: TitleRef }
  /** A person's titles; opens their page. */
  | { type: 'Person'; person: PersonCategory }

/** What each category can list, in order: a Map or a list of pairs. */
export type CategoryKinds = Iterable<readonly [Category, readonly Kind[]]>

// Kotlin's trim() (Char.isWhitespace) and Java's `\s` (ASCII only), so names
// compare as on Android.
const KOTLIN_SPACE = /^[\t\n\v\f\r\x1c-\x1f\p{Zs}\u2028\u2029]+|[\t\n\v\f\r\x1c-\x1f\p{Zs}\u2028\u2029]+$/gu
const norm = (s: string): string => s.replace(KOTLIN_SPACE, '').toLowerCase().replace(/[ \t\n\v\f\r]+/g, ' ')

const words = (s: string): string[] => norm(s).split(/[ \-:&]/).filter((w) => w !== '')

const removePrefix = (s: string, prefix: string): string => (s.startsWith(prefix) ? s.slice(prefix.length) : s)

/** Other words people type for a category, by categoryKey. */
const ALIASES: Record<string, string[]> = {
  'g:SciFi': ['scifi', 'science fiction', 'sci fi'],
  'g:Family': ['kids', 'children'],
  'g:Animation': ['cartoon', 'animated'],
  'g:Documentary': ['documentaries', 'docs'],
  'g:Comedy': ['comedies', 'funny'],
  'g:Romance': ['romantic', 'love'],
  'g:Horror': ['scary'],
  'r:Korean': ['k-drama', 'kdrama', 'korea'],
  'r:Indian': ['bollywood', 'india', 'hindi', 'tamil', 'telugu', 'malayalam'],
  'r:Anime': ['japanese'],
}

const MOVIE_WORDS = ['movie', 'movies', 'film', 'films']
const SHOW_WORDS = ['show', 'shows', 'series', 'tv']

/** How well name matches query: 0 the same, 1 starts with it, 2 a word starts with it, 3 anything else. */
export function matchTier(name: string, query: string): number {
  const n = norm(name)
  const q = norm(query)
  if (q === '') return 3
  if (n === q || removePrefix(n, 'the ') === q) return 0
  if (n.startsWith(q) || removePrefix(n, 'the ').startsWith(q)) return 1
  if (words(n).some((w) => w.startsWith(q))) return 2
  return 3
}

/**
 * Movies and shows as one list, best match first: names that are the query, then
 * names that start with it, then the rest; within each, each provider's own order
 * (which counts popularity), shows and movies taking turns. A title with no poster
 * is left out unless it is the very name searched for: those are mostly obscure.
 */
export function mergeResults(movies: TitleRef[], shows: TitleRef[], query: string): TitleRef[] {
  const ranked = [
    ...movies.map((t, i) => ({ t, i, side: 1 })),
    ...shows.map((t, i) => ({ t, i, side: 0 })),
  ]
    .map((r) => ({ ...r, tier: Math.min(matchTier(r.t.name, query), 2) }))
    .filter((r) => r.t.poster != null || r.tier === 0)
    .sort((a, b) => a.tier - b.tier || a.i - b.i || a.side - b.side)
  const seen = new Set<string>()
  const merged: TitleRef[] = []
  for (const { t } of ranked) {
    if (seen.has(t.id)) continue
    seen.add(t.id)
    merged.push(t)
  }
  return merged
}

/**
 * The categories query names, with the kinds it asks for: "crime" gives Crime
 * shows and movies, "crime mov" Crime movies only. kinds gives what each can list.
 */
export function categoriesFor(query: string, kinds: CategoryKinds): Extract<Suggestion, { type: 'OfCategory' }>[] {
  const all = words(query)
  const last = all[all.length - 1]
  if (last === undefined) return []
  // A last word that is the start of "movies" or "shows" (three letters at least) picks the kind.
  const pick: Kind | null =
    all.length > 1 && last.length >= 3 && MOVIE_WORDS.some((w) => w.startsWith(last))
      ? 'Movie'
      : all.length > 1 && last.length >= 2 && SHOW_WORDS.some((w) => w.startsWith(last))
        ? 'Series'
        : null
  const rest = (pick !== null ? all.slice(0, -1) : all).join(' ')
  if (rest.length < 2) return []
  return Array.from(kinds)
    .filter(([c]) => {
      const label = categoryLabel(c)
      // Any word of the name itself, but only the start of an alias ("drama" isn't Korean for "k-drama").
      return (
        [label, ...(ALIASES[categoryKey(c)] ?? [])].some((name) => norm(name).startsWith(rest)) ||
        (rest.length >= 3 && words(label).some((w) => w.startsWith(rest)))
      )
    })
    .flatMap(([category, listed]) =>
      listed.filter((k) => pick === null || k === pick).map((kind) => ({ type: 'OfCategory' as const, category, kind })),
    )
}

/**
 * The list under the keyboard. Before typing: the recent searches. While typing: matching
 * recent searches, then categories and people (which the results beside it can't show),
 * then the best titles.
 */
export function suggestions(
  query: string,
  recent: string[],
  kinds: CategoryKinds,
  titles: TitleRef[],
  people: PersonCategory[],
  max = 8,
): Suggestion[] {
  const q = norm(query)
  const asRecent = (text: string): Suggestion => ({ type: 'Recent', text })
  if (q.length < 2) return recent.slice(0, max).map(asRecent)
  const past = recent.filter((r) => norm(r) !== q && norm(r).startsWith(q)).slice(0, 2).map(asRecent)
  const categories = categoriesFor(query, kinds).slice(0, 2)
  const named = people.filter((p) => matchTier(p.name, query) <= 2).slice(0, 2).map((person): Suggestion => ({ type: 'Person', person }))
  const best = titles.filter((t) => matchTier(t.name, query) <= 2).slice(0, 3).map((ref): Suggestion => ({ type: 'Title', ref }))
  return [...past, ...categories, ...named, ...best].slice(0, max)
}
