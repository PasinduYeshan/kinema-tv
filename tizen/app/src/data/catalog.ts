// Port of android/.../data/Catalog.kt: metadata from the ordered provider list.
// Kotlin's Flow (detailUpdates) is a callback subscription here (onDetail), its
// coroutine scope plain promises, and its Mutex a promise chain per title.
import {
  CATEGORY_TILES,
  Genres,
  episodeAfter,
  genreFromName,
  imdbId,
  type CastMember,
  type Category,
  type EpisodeInfo,
  type Genre,
  type Kind,
  type Listing,
  type Page,
  type Sort,
  type TitleDetail,
  type TitleRef,
} from '../model/models'
import { notOutYet, today } from '../model/release'
import { Cinemeta } from '../providers/cinemeta'
import type { MetadataSource } from '../providers/metadataSource'
import { Tmdb } from '../providers/tmdb'
import { BoundedCache } from './boundedCache'
import { ProviderError } from './http'
import { DEFAULT_PREFS, type MetadataProvider, type Prefs, type Settings } from './settings'

export const ROW_TTL_MS = 30 * 60 * 1000
export const SEARCH_TTL_MS = 10 * 60 * 1000
/** Titles whose details stay in memory. */
export const TITLES_KEPT = 60
/** Browse rows and category pages that stay in memory: every row of Home, Shows and Movies, and more. */
export const ROWS_KEPT = 120
const PEOPLE_KEPT = 20
const SEARCHES_KEPT = 12

export type Person = Extract<Category, { type: 'Person' }>

/** What Catalog needs of TMDB besides metadata: people, cast and More like this. */
export interface TmdbExtras extends MetadataSource {
  check(signal?: AbortSignal): Promise<void>
  people(query: string, signal?: AbortSignal): Promise<Person[]>
  cast(ref: TitleRef, signal?: AbortSignal): Promise<CastMember[]>
  similar(ref: TitleRef, signal?: AbortSignal): Promise<TitleRef[]>
}

/** Kotlin's `Genre.rows(kind)`: the genre rows on the Movies and Shows tabs, in order. */
export function genreRowsFor(kind: Kind): Genre[] {
  return kind === 'Movie'
    ? [Genres.Action, Genres.Comedy, Genres.Thriller, Genres.Drama, Genres.SciFi, Genres.Horror, Genres.Animation, Genres.Romance, Genres.Family, Genres.Documentary]
    : [Genres.Drama, Genres.Comedy, Genres.Crime, Genres.SciFi, Genres.Action, Genres.Mystery, Genres.Animation, Genres.Reality, Genres.Documentary]
}

/** Settings, or anything that gives the current prefs. */
export type PrefsSource = Pick<Settings, 'state'> | (() => Prefs)

/** Replaceable parts, for tests. */
export interface CatalogDeps {
  cinemeta?: MetadataSource
  tmdb?: TmdbExtras
  now?: () => number
}

interface Load {
  /** The first provider's answer, until the merged one is ready. */
  state: TitleDetail | null
  readonly listeners: Set<(d: TitleDetail) => void>
  readonly promise: Promise<TitleDetail>
}

interface SeasonsLoaded {
  detail: TitleDetail
  seasons: ReadonlySet<number>
}

/** Rejects when [signal] aborts, without stopping [work], which others may share. */
function waitFor<T>(work: Promise<T>, signal?: AbortSignal): Promise<T> {
  if (!signal) return work
  if (signal.aborted) return Promise.reject(signal.reason)
  return new Promise<T>((resolve, reject) => {
    const abort = () => reject(signal.reason)
    signal.addEventListener('abort', abort, { once: true })
    work.then(
      (v) => {
        signal.removeEventListener('abort', abort)
        resolve(v)
      },
      (e: unknown) => {
        signal.removeEventListener('abort', abort)
        reject(e)
      },
    )
  })
}

/** Null on failure, but an abort still throws. */
async function quietly<T>(block: () => Promise<T>, signal?: AbortSignal): Promise<T | null> {
  try {
    return await block()
  } catch (e) {
    if (signal?.aborted) throw e
    return null
  }
}

const distinctEpisodes = (list: EpisodeInfo[]): EpisodeInfo[] => {
  const seen = new Set<string>()
  return list.filter((e) => {
    const key = `${e.season}:${e.episode}`
    if (seen.has(key)) return false
    seen.add(key)
    return true
  })
}

/**
 * Metadata from the ordered provider list: the first active provider is
 * primary (search and browse); the others only fill in what is missing.
 */
export class Catalog {
  private readonly prefs: () => Prefs
  private readonly cinemeta: MetadataSource
  private readonly tmdb: TmdbExtras
  private readonly now: () => number

  // Each title's page, kept for the last titles opened or rested on: a poster that keeps
  // focus loads its whole title, episodes included, so an unbounded map grows all session.
  private readonly details = new BoundedCache<string, TitleDetail>(TITLES_KEPT)
  /** Browse rows, kept for ROW_TTL_MS so switching tabs or coming back shows them at once. */
  private readonly rows = new BoundedCache<string, [number, TitleRef[]]>(ROWS_KEPT)
  private readonly pages = new BoundedCache<string, [number, Page]>(ROWS_KEPT)
  private readonly peopleFound = new BoundedCache<string, Person[]>(PEOPLE_KEPT)
  /** The last few searches, so going back to the results doesn't search again. */
  private readonly searches = new BoundedCache<string, [number, [TitleRef[], TitleRef[]]]>(SEARCHES_KEPT)
  /** One load per title at a time, shared by the page, the player and prefetching. */
  private readonly loads = new Map<string, Load>()
  private readonly partial = new BoundedCache<string, SeasonsLoaded>(TITLES_KEPT)
  private readonly partialGates = new BoundedCache<string, Promise<unknown>>(TITLES_KEPT)
  private readonly casts = new BoundedCache<string, CastMember[]>(TITLES_KEPT)
  private readonly similars = new BoundedCache<string, TitleRef[]>(TITLES_KEPT)

  /**
   * [prefs]: the Settings, or a function giving the prefs; [tmdbToken] reads the
   * TMDB token each time it is needed (null or blank: TMDB is off).
   */
  constructor(prefs: PrefsSource = () => DEFAULT_PREFS, tmdbToken: () => string | null = () => null, deps: CatalogDeps = {}) {
    this.prefs = typeof prefs === 'function' ? prefs : () => prefs.state
    this.cinemeta = deps.cinemeta ?? new Cinemeta()
    this.tmdb = deps.tmdb ?? new Tmdb(tmdbToken)
    this.now = deps.now ?? (() => performance.now())
  }

  private source(p: MetadataProvider): MetadataSource {
    return p === 'Tmdb' ? this.tmdb : this.cinemeta
  }

  private ordered(): MetadataSource[] {
    return this.prefs().providers.map((p) => this.source(p)).filter((s) => s.active)
  }

  /** The active providers, or Cinemeta when none is. */
  private orderedOrCinemeta(): MetadataSource[] {
    const list = this.ordered()
    return list.length ? list : [this.cinemeta]
  }

  get primaryName(): string {
    return this.ordered()[0]?.name ?? this.cinemeta.name
  }

  private fresh<T>(hit: [number, T] | undefined, ttl: number): T | null {
    return hit && this.now() - hit[0] < ttl ? hit[1] : null
  }

  /** Browse rows hold only titles that are out: one that isn't has no sources yet. Search keeps them. */
  private out(list: TitleRef[]): TitleRef[] {
    const day = today()
    return list.filter((t) => !notOutYet(t, day))
  }

  private rowKey(kind: Kind, genre?: Genre | null): string {
    return `${this.primaryName}|${kind}|${genre?.name ?? 'popular'}`
  }

  /** The cached row, if it is still fresh. Lets a screen draw it on the first frame. */
  cachedRow(kind: Kind, genre?: Genre | null): TitleRef[] | null {
    return this.fresh(this.rows.get(this.rowKey(kind, genre)), ROW_TTL_MS)
  }

  /** Popular titles, or popular titles of one genre. */
  async row(kind: Kind, genre?: Genre | null, signal?: AbortSignal): Promise<TitleRef[]> {
    const cached = this.cachedRow(kind, genre)
    if (cached) return cached
    const primary = this.ordered()[0] ?? this.cinemeta
    const key = this.rowKey(kind, genre)
    const list = this.out(genre ? await primary.genre(kind, genre, signal) : await primary.popular(kind, 1, signal))
    this.rows.set(key, [this.now(), list])
    return list
  }

  /** The provider that gives [listing]: the primary if it can, else the first other active one. Null hides the row. */
  listingSource(listing: Listing): string | null {
    return this.ordered().find((s) => s.offers(listing))?.name ?? null
  }

  private listingKey(kind: Kind, listing: Listing): string | null {
    const source = this.listingSource(listing)
    return source == null ? null : `${source}|${kind}|${listing}`
  }

  cachedListing(kind: Kind, listing: Listing): TitleRef[] | null {
    const key = this.listingKey(kind, listing)
    return key == null ? null : this.fresh(this.rows.get(key), ROW_TTL_MS)
  }

  /** Trending or Top rated; empty when no active provider offers it. */
  async listing(kind: Kind, listing: Listing, signal?: AbortSignal): Promise<TitleRef[]> {
    const cached = this.cachedListing(kind, listing)
    if (cached) return cached
    const source = this.ordered().find((s) => s.offers(listing))
    if (!source) return []
    const list = this.out(await source.listing(kind, listing, signal))
    this.rows.set(`${source.name}|${kind}|${listing}`, [this.now(), list])
    return list
  }

  /** The provider that lists [category]'s [kind] in [sort]: the primary when it can. */
  private browser(category: Category, kind: Kind, sort?: Sort | null): MetadataSource | null {
    return (
      this.orderedOrCinemeta().find((s) => {
        const sorts = s.sorts(category, kind)
        return sort == null ? sorts.length > 0 : sorts.includes(sort)
      }) ?? null
    )
  }

  /** The orders [category]'s [kind] can be listed in, the default first; empty when no provider has it. */
  sorts(category: Category, kind: Kind): Sort[] {
    return this.browser(category, kind)?.sorts(category, kind) ?? []
  }

  /** Shows, then movies: the kinds [category] has. Empty hides it. */
  kinds(category: Category): Kind[] {
    return (['Series', 'Movie'] as const).filter((k) => this.browser(category, k) != null)
  }

  /** The category tiles to show: those some active provider can list. */
  categories(): Category[] {
    return CATEGORY_TILES.filter((c) => this.kinds(c).length > 0)
  }

  private pageKey(source: MetadataSource, category: Category, kind: Kind, sort: Sort, page: number): string {
    return `${source.name}|${categoryKeyOf(category)}|${kind}|${sort}|${page}`
  }

  cachedPage(category: Category, kind: Kind, sort: Sort, page: number): Page | null {
    const source = this.browser(category, kind, sort)
    return source ? this.fresh(this.pages.get(this.pageKey(source, category, kind, sort, page)), ROW_TTL_MS) : null
  }

  /** One page of a category page; an empty last page when no provider lists it. */
  async browse(category: Category, kind: Kind, sort: Sort, page: number, signal?: AbortSignal): Promise<Page> {
    const cached = this.cachedPage(category, kind, sort, page)
    if (cached) return cached
    const source = this.browser(category, kind, sort)
    if (!source) return { items: [], more: false }
    const got = await source.browse(category, kind, sort, page, signal)
    const result: Page = { ...got, items: this.out(got.items) }
    this.pages.set(this.pageKey(source, category, kind, sort, page), [this.now(), result])
    return result
  }

  /** People whose names match [query], for search suggestions; empty without TMDB. */
  async people(query: string, signal?: AbortSignal): Promise<Person[]> {
    if (!this.tmdb.active) return []
    const key = query.trim().toLowerCase()
    const cached = this.peopleFound.get(key)
    if (cached) return cached
    const found = await this.tmdb.people(query, signal)
    this.peopleFound.set(key, found)
    return found
  }

  /**
   * Our genres of a title, from the page already loaded or else one light request
   * to the first provider that knows it. Empty when none of its genres are ours.
   */
  async genresOf(ref: TitleRef, signal?: AbortSignal): Promise<Genre[]> {
    let names = this.knownDetail(ref)?.genres ?? null
    if (names == null) {
      for (const s of this.orderedOrCinemeta()) {
        const genres = (await quietly(() => s.detail(ref, false, signal), signal))?.genres
        if (genres?.length) {
          names = genres
          break
        }
      }
    }
    const out: Genre[] = []
    for (const n of names ?? []) {
      const g = genreFromName(n)
      if (g && !out.some((x) => x.name === g.name)) out.push(g)
    }
    return out
  }

  private searchKey(query: string): string {
    return `${this.primaryName}|${query.trim().toLowerCase()}`
  }

  /** Movies, then series. */
  cachedSearch(query: string): [TitleRef[], TitleRef[]] | null {
    return this.fresh(this.searches.get(this.searchKey(query)), SEARCH_TTL_MS)
  }

  /** Searches movies and series in parallel on the primary provider: [movies, series]. */
  async search(query: string, signal?: AbortSignal): Promise<[TitleRef[], TitleRef[]]> {
    const cached = this.cachedSearch(query)
    if (cached) return cached
    const primary = this.ordered()[0] ?? this.cinemeta
    const key = this.searchKey(query)
    const result = await Promise.all([primary.search('Movie', query, signal), primary.search('Series', query, signal)])
    this.searches.set(key, [this.now(), result])
    return result
  }

  /** A title's page as far as it has loaded: the full detail, else the first provider's answer. */
  knownDetail = (ref: TitleRef): TitleDetail | null => this.details.get(ref.id) ?? this.loads.get(ref.id)?.state ?? null

  /** True once [detail] would return at once. */
  hasDetail(ref: TitleRef): boolean {
    return this.details.has(ref.id)
  }

  /**
   * The full detail: every provider merged. [signal] only stops this caller's
   * wait; the load goes on for the others that share it.
   */
  detail(ref: TitleRef, signal?: AbortSignal): Promise<TitleDetail> {
    const done = this.details.get(ref.id)
    if (done) return Promise.resolve(done)
    return waitFor(this.load(ref).promise, signal)
  }

  /**
   * The detail as it arrives: [onUpdate] gets the primary provider's answer first,
   * so the page can draw, then the merged one, and no more. A detail already
   * loaded is given at once, before this returns. [onError] is called only when
   * no provider knows the title. Returns a function that stops the updates.
   */
  onDetail(ref: TitleRef, onUpdate: (d: TitleDetail) => void, onError?: (e: unknown) => void): () => void {
    const done = this.details.get(ref.id)
    if (done) {
      onUpdate(done)
      return () => undefined
    }
    let live = true
    const load = this.load(ref)
    const partial = (d: TitleDetail) => {
      if (live) onUpdate(d)
    }
    if (load.state) onUpdate(load.state)
    load.listeners.add(partial)
    load.promise.then(
      (full) => {
        load.listeners.delete(partial)
        if (live) onUpdate(full)
        live = false
      },
      (e: unknown) => {
        load.listeners.delete(partial)
        if (live) onError?.(e)
        live = false
      },
    )
    return () => {
      live = false
      load.listeners.delete(partial)
    }
  }

  /**
   * Starts loading a title in the background, such as when its card has focus
   * for a moment, and hands the result to [loaded] (to fetch its backdrop, say).
   */
  prefetch(ref: TitleRef, loaded?: (d: TitleDetail) => void): void {
    if (this.details.has(ref.id)) return
    this.load(ref).promise.then(
      (d) => loaded?.(d),
      () => undefined,
    )
  }

  /**
   * A show as far as playing one episode needs: its details and the episode's season,
   * plus the next season when the episode ends its season (for Next episode). Opening
   * Continue watching or the player costs a request or two, not one per season. The
   * full detail is used when it is already loaded.
   */
  async around(ref: TitleRef, season?: number | null, episode?: number | null, signal?: AbortSignal): Promise<TitleDetail> {
    const done = this.details.get(ref.id)
    if (done) return done
    // A provider that sends every episode with the title (Cinemeta) makes the whole load cheap already.
    if (ref.kind !== 'Series' || season == null || episode == null || this.ordered()[0]?.seasonsSeparately !== true) {
      return this.detail(ref, signal)
    }
    return this.withGate(ref.id, async () => {
      const full = this.details.get(ref.id)
      if (full) return full
      let part: SeasonsLoaded = this.partial.get(ref.id) ?? {
        detail: await mergeDetail(this.orderedOrCinemeta(), ref, this.primaryName, { seasons: new Set([season]), signal }),
        seasons: new Set([season]),
      }
      const add = async (s: number) => {
        if (part.seasons.has(s)) return
        const more = (await quietly(() => this.firstWithEpisodes(part.detail.ref, new Set([s]), signal), signal)) ?? []
        part = {
          detail: { ...part.detail, episodes: distinctEpisodes([...part.detail.episodes, ...more]) },
          seasons: new Set([...part.seasons, s]),
        }
      }
      await add(season)
      if (season > 0 && episodeAfter(part.detail, season, episode) == null) await add(season + 1)
      this.partial.set(ref.id, part)
      return part.detail
    })
  }

  /** Starts [around] in the background, as [prefetch] does for the whole title. */
  prefetchAround(ref: TitleRef, season?: number | null, episode?: number | null, loaded?: (d: TitleDetail) => void): void {
    if (this.details.has(ref.id)) return
    this.around(ref, season, episode).then(
      (d) => loaded?.(d),
      () => undefined,
    )
  }

  /** Runs [work] after the one before it for the same title, as Kotlin's Mutex does. */
  private withGate<T>(id: string, work: () => Promise<T>): Promise<T> {
    const before = this.partialGates.get(id) ?? Promise.resolve()
    const run = before.then(work)
    this.partialGates.set(id, run.catch(() => undefined))
    return run
  }

  private async firstWithEpisodes(ref: TitleRef, seasons: ReadonlySet<number>, signal?: AbortSignal): Promise<EpisodeInfo[]> {
    for (const p of this.orderedOrCinemeta()) {
      const list = (await quietly(() => p.episodes(ref, seasons, signal), signal)) ?? []
      if (list.length) return list
    }
    return []
  }

  private load(ref: TitleRef): Load {
    const existing = this.loads.get(ref.id)
    if (existing) return existing
    const listeners = new Set<(d: TitleDetail) => void>()
    const load: Load = {
      state: null,
      listeners,
      promise: this.merged(ref, (d) => {
        load.state = d
        for (const l of [...listeners]) l(d)
      }),
    }
    this.loads.set(ref.id, load)
    const settle = () => {
      if (this.loads.get(ref.id) === load) this.loads.delete(ref.id)
    }
    load.promise.then(settle, settle)
    return load
  }

  private async merged(ref: TitleRef, first: (d: TitleDetail) => void): Promise<TitleDetail> {
    const merged = await mergeDetail(this.orderedOrCinemeta(), ref, this.primaryName, { first })
    this.details.set(ref.id, merged)
    this.details.set(merged.ref.id, merged)
    return merged
  }

  /** Checks the TMDB token authenticates. */
  checkTmdb(signal?: AbortSignal): Promise<void> {
    return this.tmdb.check(signal)
  }

  /** Whether cast and More like this can be shown: they come from TMDB. */
  get extrasActive(): boolean {
    return this.tmdb.active
  }

  /** The main cast, loaded the first time it is asked for and kept for recent titles. */
  async cast(ref: TitleRef, signal?: AbortSignal): Promise<CastMember[]> {
    const cached = this.casts.get(ref.id)
    if (cached) return cached
    const list = await this.tmdb.cast(ref, signal)
    this.casts.set(ref.id, list)
    return list
  }

  /** Titles like this one, loaded the first time they are asked for and kept for recent titles. */
  async similar(ref: TitleRef, signal?: AbortSignal): Promise<TitleRef[]> {
    const cached = this.similars.get(ref.id)
    if (cached) return cached
    const list = await this.tmdb.similar(ref, signal)
    this.similars.set(ref.id, list)
    return list
  }
}

const categoryKeyOf = (c: Category): string =>
  c.type === 'OfGenre' ? `g:${c.genre.name}` : c.type === 'OfRegion' ? `r:${c.region.name}` : `p:${c.id}`

export interface MergeOptions {
  /** Only these seasons' episodes, for a provider that loads them separately; null for all. */
  seasons?: ReadonlySet<number> | null
  /** Gets the primary answer as soon as it is in, before enrichment and episodes. */
  first?: (d: TitleDetail) => void
  signal?: AbortSignal
}

/**
 * Primary detail first, then each other provider fills only missing fields.
 * Enrichment and the episode list load in parallel, after [first] has the
 * primary answer; their failures are quiet.
 */
export async function mergeDetail(
  providers: readonly MetadataSource[],
  ref: TitleRef,
  primaryName: string,
  { seasons = null, first, signal }: MergeOptions = {},
): Promise<TitleDetail> {
  let base: TitleDetail | null = null
  let from: MetadataSource | null = null
  let firstError: unknown = null
  for (const p of providers) {
    try {
      const d = await p.detail(base?.ref ?? ref, false, signal)
      if (!d) continue
      base = d
      from = p
      break
    } catch (e) {
      if (signal?.aborted) throw e
      firstError ??= e
    }
  }
  if (!base || !from) throw firstError ?? ProviderError.service(primaryName, "this title wasn't found")
  const primary: TitleDetail = base
  const source: MetadataSource = from
  first?.(primary)

  const others = providers.filter((p) => p !== source && !primary.sources.includes(p.name))
  // The primary's own episodes first; another provider's only if it has none.
  const ownEpisodes: Promise<EpisodeInfo[]> =
    primary.ref.kind === 'Series' && primary.episodes.length === 0
      ? quietly(() => source.episodes(primary.ref, seasons, signal), signal).then((l) => l ?? [])
      : Promise.resolve(primary.episodes)
  const extras = others.map((p) => [p, quietly(() => p.detail(primary.ref, false, signal), signal)] as const)
  // Settled here so an early failure isn't reported as unhandled while the others are awaited.
  ownEpisodes.catch(() => undefined)
  for (const [, pending] of extras) pending.catch(() => undefined)

  let merged = primary
  for (const [p, pending] of extras) {
    const extra = await pending
    if (!extra) continue
    const a = imdbId(merged.ref)
    const b = imdbId(extra.ref)
    if (a != null && b != null && a !== b) continue
    merged = {
      ...merged,
      ref: {
        ...merged.ref,
        id: a ?? b ?? merged.ref.id,
        poster: merged.ref.poster ?? extra.ref.poster ?? null,
        year: merged.ref.year ?? extra.ref.year ?? null,
        released: merged.ref.released ?? extra.ref.released ?? null,
      },
      description: merged.description ?? extra.description ?? null,
      background: merged.background ?? extra.background ?? null,
      genres: merged.genres.length ? merged.genres : extra.genres,
      runtime: merged.runtime ?? extra.runtime ?? null,
      rating: merged.rating ?? extra.rating ?? null,
      episodes: merged.episodes.length ? merged.episodes : extra.episodes,
      sources: [...merged.sources, p.name],
      originalLanguage: merged.originalLanguage ?? extra.originalLanguage ?? null,
      countryLanguage: merged.countryLanguage ?? extra.countryLanguage ?? null,
      trailer: merged.trailer ?? extra.trailer ?? null,
    }
  }
  const own = await ownEpisodes
  let episodes = own.length ? own : merged.episodes
  if (merged.ref.kind === 'Series' && episodes.length === 0) {
    for (const [p] of extras) {
      episodes = (await quietly(() => p.episodes(merged.ref, seasons, signal), signal)) ?? []
      if (episodes.length) break
    }
  }
  return { ...merged, episodes }
}
