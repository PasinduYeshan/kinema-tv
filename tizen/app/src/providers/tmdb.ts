// Port of android/.../providers/Tmdb.kt: TMDB with the user's own API Read Access
// Token. Without a token it is inactive.
// "This product uses the TMDB API but is not endorsed or certified by TMDB."
import { arr, bool, get, getJson, long, MB, ProviderError, str, text, type Json } from '../data/http'
import {
  imdbId,
  SORTS,
  tmdbGenre,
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
import { today } from '../model/release'
import { BaseMetadataSource } from './metadataSource'

const IMDB = /^tt\d{7,}$/
const YOUTUBE_ID = /^[A-Za-z0-9_-]{11}$/
const MIN_PERSON_POPULARITY = 2.0
/** Pages of a category, at 20 titles each. */
const MAX_PAGES = 20
/** TMDB's TV genres News and Talk. */
const TALK_GENRES = new Set([10763, 10767])
const SELF = /^(self|himself|herself|themselves)\b/i
const PATH = /^\/[A-Za-z0-9_.-]{1,255}$/
const LANGUAGE = /^[a-z]{2}$/
/** Seasons asked for at once: a long show's seasons arrive in two rounds instead of four. */
const SEASONS_AT_ONCE = 6

/** A JSON number as a double; anything else (a string included) reads as absent. */
const num = (j: Json): number | null => (typeof j === 'number' && Number.isFinite(j) ? j : null)

/** Kotlin's toLongOrNull: an optional sign and digits. */
const toLong = (s: string): number | null => (/^[+-]?\d{1,18}$/.test(s) ? Number(s) : null)

/**
 * Only plain `.jpg`/`.png` paths. w500 suits posters and episode stills;
 * a backdrop shown full screen takes w1280, sharp on a 1080p TV.
 */
export function tmdbImage(path: string | null | undefined, size = 'w500'): string | null {
  if (path == null || !PATH.test(path) || path.includes('..')) return null
  if (!path.endsWith('.jpg') && !path.endsWith('.png')) return null
  return `https://image.tmdb.org/t/p/${size}${path}`
}

/**
 * The trailer to open: a YouTube video, a trailer before a teaser, an
 * official one first. Null when there is none.
 */
export function tmdbTrailer(videos: Json[]): string | null {
  const rank = (v: Json) => [text(get(v, 'type')) === 'Trailer' ? 0 : 1, bool(get(v, 'official')) === true ? 0 : 1] as const
  const best = videos
    .filter((v) => text(get(v, 'site')) === 'YouTube' && YOUTUBE_ID.test(text(get(v, 'key')) ?? ''))
    .filter((v) => text(get(v, 'type')) === 'Trailer' || text(get(v, 'type')) === 'Teaser')
    .sort((a, b) => {
      const [a1, a2] = rank(a)
      const [b1, b2] = rank(b)
      return a1 - b1 || a2 - b2
    })[0]
  return best === undefined ? null : text(get(best, 'key'))
}

/** Runs [work] on every item, at most [limit] at a time, keeping the order. */
async function limited<T, R>(items: T[], limit: number, work: (item: T) => Promise<R>): Promise<R[]> {
  const out: R[] = new Array(items.length)
  let next = 0
  const lane = async () => {
    while (next < items.length) {
      const at = next++
      out[at] = await work(items[at] as T)
    }
  }
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, lane))
  return out
}

export class Tmdb extends BaseMetadataSource {
  readonly name = 'TMDB'

  /** IMDb ID to TMDB ID, and a series' season numbers, so loading episodes later needs no repeat. */
  private readonly ids = new Map<string, number>()
  private readonly seasonNumbers = new Map<number, number[]>()
  /** Seasons already loaded, so the title page reuses the one the Resume screen loaded. */
  private readonly seasonCache = new Map<string, EpisodeInfo[]>()

  constructor(
    private readonly token: () => string | null,
    private readonly base = 'https://api.themoviedb.org/3/',
  ) {
    super()
  }

  get active(): boolean {
    return !!this.token()?.trim()
  }

  override get seasonsSeparately(): boolean {
    return true
  }

  private kindPath = (kind: Kind) => (kind === 'Movie' ? 'movie' : 'tv')

  private call(path: string, query: [string, string][] = [], signal?: AbortSignal): Promise<Json> {
    // Printable ASCII only, as a header value must be.
    const t = this.token()
    if (!t || !t.trim() || !/^[!-~]+$/.test(t)) return Promise.reject(ProviderError.credentialRejected(this.name))
    // TMDB gives two credentials: the API Read Access Token (sent as a bearer token)
    // and the short v3 API key (32 hex digits, sent as api_key). Either works.
    const short = isTmdbApiKey(t)
    const params = new URLSearchParams([['language', 'en-US'], ...query, ...(short ? [['api_key', t] as [string, string]] : [])])
    return getJson(`${this.base}${path}?${params}`, {
      service: this.name,
      headers: short ? {} : { Authorization: `Bearer ${t}` },
      maxBytes: 2 * MB,
      signal,
    })
  }

  /** Checks the token authenticates. */
  async check(signal?: AbortSignal): Promise<void> {
    if (bool(get(await this.call('authentication', [], signal), 'success')) !== true) {
      throw ProviderError.credentialRejected(this.name)
    }
  }

  async popular(kind: Kind, page = 1, signal?: AbortSignal): Promise<TitleRef[]> {
    return this.results(await this.call(`${this.kindPath(kind)}/popular`, [['page', String(page)]], signal), kind)
  }

  async genre(kind: Kind, genre: Genre, signal?: AbortSignal): Promise<TitleRef[]> {
    const id = tmdbGenre(genre, kind)
    if (id == null) return []
    const query: [string, string][] = [
      ['with_genres', String(id)],
      ['sort_by', 'popularity.desc'],
      ['include_adult', 'false'],
      ['page', '1'],
    ]
    return this.results(await this.call(`discover/${this.kindPath(kind)}`, query, signal), kind)
  }

  override offers(_listing: Listing): boolean {
    return this.active
  }

  override async listing(kind: Kind, listing: Listing, signal?: AbortSignal): Promise<TitleRef[]> {
    if (listing === 'Trending') return this.results(await this.call(`trending/${this.kindPath(kind)}/week`, [], signal), kind)
    // Highest rated with enough votes to mean it: TMDB's own top list lets a new
    // title with a few hundred votes lead.
    const query: [string, string][] = [
      ['sort_by', 'vote_average.desc'],
      ['vote_count.gte', kind === 'Movie' ? '5000' : '2000'],
      ['include_adult', 'false'],
      ['page', '1'],
    ]
    return this.results(await this.call(`discover/${this.kindPath(kind)}`, query, signal), kind)
  }

  async search(kind: Kind, query: string, signal?: AbortSignal): Promise<TitleRef[]> {
    const q: [string, string][] = [
      ['query', query.trim().slice(0, 200)],
      ['page', '1'],
      ['include_adult', 'false'],
    ]
    return this.results(await this.call(`search/${this.kindPath(kind)}`, q, signal), kind)
  }

  private results(body: Json, kind: Kind): TitleRef[] {
    const rows = arr(get(body, 'results'))
    if (!rows) throw ProviderError.malformed(this.name)
    // Lists are keyed by ID, so a repeated row is dropped.
    const seen = new Set<string>()
    const out: TitleRef[] = []
    for (const r of rows.slice(0, 20)) {
      const ref = this.ref(r, kind)
      if (!ref || seen.has(ref.id)) continue
      seen.add(ref.id)
      out.push(ref)
    }
    return out
  }

  private ref(r: Json, kind: Kind): TitleRef | null {
    const id = long(get(r, 'id'))
    if (id == null || id <= 0) return null
    const title = text(get(r, kind === 'Movie' ? 'title' : 'name'))
    if (title == null) return null
    const date = text(get(r, kind === 'Movie' ? 'release_date' : 'first_air_date'))
    return {
      id: `tmdb:${this.kindPath(kind)}:${id}`,
      kind,
      name: title,
      poster: tmdbImage(str(get(r, 'poster_path'))),
      background: tmdbImage(str(get(r, 'backdrop_path')), 'w780'),
      year: date?.slice(0, 4) ?? null,
      released: date,
    }
  }

  override sorts(category: Category, kind: Kind): Sort[] {
    if (!this.active) return []
    // A person's titles come in one list, most popular first.
    if (category.type === 'Person') return ['Popular']
    if (category.type === 'OfGenre' && tmdbGenre(category.genre, kind) == null) return []
    return [...SORTS]
  }

  override async browse(category: Category, kind: Kind, sort: Sort, page: number, signal?: AbortSignal): Promise<Page> {
    if (category.type === 'Person') {
      return { items: page === 1 ? await this.credits(category.id, kind, signal) : [], more: false }
    }
    const filters: [string, string][] = []
    if (category.type === 'OfGenre') {
      const id = tmdbGenre(category.genre, kind)
      if (id == null) return { items: [], more: false }
      filters.push(['with_genres', String(id)])
    } else {
      const { genre, language, country } = category.region
      const id = genre ? tmdbGenre(genre, kind) : null
      if (id != null) filters.push(['with_genres', String(id)])
      if (language != null) filters.push(['with_original_language', language])
      if (country != null) filters.push(['with_origin_country', country])
    }
    const date = kind === 'Movie' ? 'primary_release_date' : 'first_air_date'
    const order: [string, string][] =
      sort === 'Popular'
        ? [['sort_by', 'popularity.desc']]
        : sort === 'TopRated'
          ? // Enough votes to mean something, fewer than the Top rated row asks: a genre is a smaller pool.
            [['sort_by', 'vote_average.desc'], ['vote_count.gte', kind === 'Movie' ? '500' : '200']]
          : // Out already, and with a few votes, so the list isn't filled with titles nobody has seen.
            [['sort_by', `${date}.desc`], [`${date}.lte`, today()], ['vote_count.gte', '10']]
    const body = await this.call(
      `discover/${this.kindPath(kind)}`,
      [...filters, ...order, ['include_adult', 'false'], ['page', String(page)]],
      signal,
    )
    const pages = long(get(body, 'total_pages')) ?? 1
    return { items: this.results(body, kind), more: page < pages && page < MAX_PAGES }
  }

  /** People whose names match [query], best known first: actors and directors only. */
  async people(query: string, signal?: AbortSignal): Promise<Extract<Category, { type: 'Person' }>[]> {
    if (!this.active) return []
    const q: [string, string][] = [
      ['query', query.trim().slice(0, 200)],
      ['page', '1'],
      ['include_adult', 'false'],
    ]
    const rows = arr(get(await this.call('search/person', q, signal), 'results'))
    if (!rows) throw ProviderError.malformed(this.name)
    const seen = new Set<number>()
    const out: Extract<Category, { type: 'Person' }>[] = []
    for (const r of rows) {
      const id = long(get(r, 'id'))
      if (id == null || id <= 0) continue
      const person = text(get(r, 'name'))
      if (person == null) continue
      const department = text(get(r, 'known_for_department'))
      if (department !== 'Acting' && department !== 'Directing') continue
      // Someone people would search for, not every extra who shares a word of the name.
      if ((num(get(r, 'popularity')) ?? 0) < MIN_PERSON_POPULARITY) continue
      if (seen.has(id)) continue
      seen.add(id)
      out.push({ type: 'Person', id, name: person })
    }
    return out.slice(0, 5)
  }

  /** What one person acted in or directed, most popular first. */
  private async credits(person: number, kind: Kind, signal?: AbortSignal): Promise<TitleRef[]> {
    const body = await this.call(`person/${person}/combined_credits`, [], signal)
    const media = this.kindPath(kind)
    const rows = [...(arr(get(body, 'cast')) ?? []), ...(arr(get(body, 'crew')) ?? []).filter((c) => text(get(c, 'job')) === 'Director')]
    const major = (c: Json) =>
      text(get(c, 'job')) === 'Director' ||
      (kind === 'Series' ? (long(get(c, 'episode_count')) ?? 0) >= 3 : (long(get(c, 'order')) ?? Number.MAX_SAFE_INTEGER) <= 10)
    const sorted = rows
      .filter((c) => text(get(c, 'media_type')) === media)
      // Talk shows and award nights list everyone who sat on a couch once.
      .filter((c) => !(kind === 'Series' && (arr(get(c, 'genre_ids')) ?? []).some((g) => TALK_GENRES.has(long(g) ?? -1))))
      // Playing themselves: interviews, documentaries, award shows.
      .filter((c) => !SELF.test(text(get(c, 'character')) ?? ''))
      // Real roles first (a few episodes, or high in the billing, or directing), then the most popular.
      .map((c) => ({ c, major: major(c) ? 0 : 1, popularity: num(get(c, 'popularity')) ?? 0 }))
      .sort((a, b) => a.major - b.major || b.popularity - a.popularity)
    const seen = new Set<string>()
    const out: TitleRef[] = []
    for (const { c } of sorted) {
      const ref = this.ref(c, kind)
      if (!ref || seen.has(ref.id)) continue
      seen.add(ref.id)
      out.push(ref)
    }
    return out.slice(0, 60)
  }

  /** IMDb ID to TMDB ID. More than one match is an error, never "take the first". */
  private async find(imdb: string, kind: Kind, signal?: AbortSignal): Promise<number | null> {
    const key = kind === 'Movie' ? 'movie_results' : 'tv_results'
    const rows = arr(get(await this.call(`find/${imdb}`, [['external_source', 'imdb_id']], signal), key))
    if (!rows) throw ProviderError.malformed(this.name)
    if (rows.length === 0) return null
    if (rows.length > 1) throw ProviderError.malformed(this.name)
    const id = long(get(rows[0], 'id'))
    if (id == null || id <= 0) throw ProviderError.malformed(this.name)
    return id
  }

  private async tmdbId(ref: TitleRef, signal?: AbortSignal): Promise<number | null> {
    const prefix = `tmdb:${this.kindPath(ref.kind)}:`
    const own = toLong(ref.id.startsWith(prefix) ? ref.id.slice(prefix.length) : ref.id)
    if (own != null) return own
    const imdb = imdbId(ref)
    if (!imdb) return null
    const key = `${ref.kind}|${imdb}`
    const known = this.ids.get(key)
    if (known != null) return known
    const found = await this.find(imdb, ref.kind, signal)
    if (found != null) this.ids.set(key, found)
    return found
  }

  override async episodes(ref: TitleRef, seasons?: ReadonlySet<number> | null, signal?: AbortSignal): Promise<EpisodeInfo[]> {
    if (!this.active || ref.kind !== 'Series') return []
    const id = await this.tmdbId(ref, signal)
    if (id == null) return []
    let numbers = this.seasonNumbers.get(id)
    if (!seasons) {
      if (!numbers) return (await this.detail(ref, true, signal))?.episodes ?? []
      return this.seasons(id, numbers, signal)
    }
    if (!numbers) {
      await this.detail(ref, false, signal)
      numbers = this.seasonNumbers.get(id)
      if (!numbers) return []
    }
    return this.seasons(
      id,
      numbers.filter((n) => seasons.has(n)),
      signal,
    )
  }

  async detail(ref: TitleRef, episodes = true, signal?: AbortSignal): Promise<TitleDetail | null> {
    if (!this.active) return null
    const id = await this.tmdbId(ref, signal)
    if (id == null) return null
    const kind = this.kindPath(ref.kind)
    // The video list is small, and says whether there is a trailer before the page draws its buttons.
    const body = await this.call(`${kind}/${id}`, [['append_to_response', 'external_ids,videos']], signal)
    const top = text(get(body, 'imdb_id'))
    const external = text(get(get(body, 'external_ids'), 'imdb_id'))
    if (top != null && external != null && top !== external) throw ProviderError.malformed(this.name)
    const found = top ?? external
    const imdb = found != null && IMDB.test(found) ? found : null
    // A title found by IMDb ID must map back to the same ID.
    const asked = imdbId(ref)
    if (asked != null && imdb != null && imdb !== asked) throw ProviderError.malformed(this.name)
    const title = text(get(body, ref.kind === 'Movie' ? 'title' : 'name')) ?? ref.name
    const date = text(get(body, ref.kind === 'Movie' ? 'release_date' : 'first_air_date'))
    const minutes =
      long(get(body, 'runtime')) ??
      (arr(get(body, 'episode_run_time')) ?? []).map(long).find((m): m is number => m != null && m > 0) ??
      null
    let list: EpisodeInfo[] = []
    if (ref.kind === 'Series') {
      const numbers = this.seasonList(body)
      this.seasonNumbers.set(id, numbers)
      if (episodes) list = await this.seasons(id, numbers, signal)
    }
    const vote = num(get(body, 'vote_average'))
    const language = text(get(body, 'original_language'))?.toLowerCase()
    return {
      ref: {
        ...ref,
        id: imdb ?? asked ?? ref.id,
        name: title,
        poster: tmdbImage(str(get(body, 'poster_path'))) ?? ref.poster,
        year: date?.slice(0, 4) ?? ref.year,
        released: date ?? ref.released,
      },
      description: text(get(body, 'overview')),
      background: tmdbImage(str(get(body, 'backdrop_path')), 'w1280'),
      genres: (arr(get(body, 'genres')) ?? [])
        .map((g) => text(get(g, 'name')))
        .filter((n): n is string => n != null)
        .slice(0, 8),
      runtime: minutes != null && minutes > 0 ? `${minutes} min` : null,
      rating: vote != null && vote > 0 ? `TMDB ${vote.toFixed(1)}` : null,
      episodes: list,
      sources: [this.name],
      originalLanguage: language != null && LANGUAGE.test(language) ? language : null,
      trailer: tmdbTrailer(arr(get(get(body, 'videos'), 'results')) ?? []),
    }
  }

  /** The main cast in billing order, up to twelve. Empty when TMDB has none. */
  async cast(ref: TitleRef, signal?: AbortSignal): Promise<CastMember[]> {
    if (!this.active) return []
    const id = await this.tmdbId(ref, signal)
    if (id == null) return []
    const rows = arr(get(await this.call(`${this.kindPath(ref.kind)}/${id}/credits`, [], signal), 'cast')) ?? []
    const order = (c: Json) => long(get(c, 'order')) ?? Number.MAX_SAFE_INTEGER
    const seen = new Set<string>()
    const out: CastMember[] = []
    for (const c of [...rows].sort((a, b) => order(a) - order(b))) {
      const name = text(get(c, 'name'))
      if (name == null || seen.has(name)) continue
      seen.add(name)
      out.push({ name, role: text(get(c, 'character')), photo: tmdbImage(str(get(c, 'profile_path')), 'w185') })
    }
    return out.slice(0, 12)
  }

  /** TMDB's recommendations for the title, else its similar titles. */
  async similar(ref: TitleRef, signal?: AbortSignal): Promise<TitleRef[]> {
    if (!this.active) return []
    const id = await this.tmdbId(ref, signal)
    if (id == null) return []
    const path = `${this.kindPath(ref.kind)}/${id}`
    const recommended = this.results(await this.call(`${path}/recommendations`, [['page', '1']], signal), ref.kind)
    if (recommended.length) return recommended
    return this.results(await this.call(`${path}/similar`, [['page', '1']], signal), ref.kind)
  }

  private seasonList(body: Json): number[] {
    const out: number[] = []
    for (const s of arr(get(body, 'seasons')) ?? []) {
      const n = long(get(s, 'season_number'))
      if (n == null || (long(get(s, 'episode_count')) ?? 0) <= 0) continue
      if (n < 0 || n > 1000 || out.includes(n)) continue
      out.push(n)
    }
    return out
  }

  private async seasons(tvId: number, numbers: number[], signal?: AbortSignal): Promise<EpisodeInfo[]> {
    const lists = await limited(numbers, SEASONS_AT_ONCE, async (n) => {
      const key = `${tvId}|${n}`
      const cached = this.seasonCache.get(key)
      if (cached) return cached
      const season = await this.call(`tv/${tvId}/season/${n}`, [], signal)
      const list: EpisodeInfo[] = []
      for (const e of arr(get(season, 'episodes')) ?? []) {
        const number = long(get(e, 'episode_number'))
        if (number == null || number < 1 || number > 1000) continue
        list.push({
          season: n,
          episode: number,
          title: text(get(e, 'name')) ?? `Episode ${number}`,
          overview: text(get(e, 'overview')),
          thumbnail: tmdbImage(str(get(e, 'still_path'))),
          released: text(get(e, 'air_date')),
        })
      }
      this.seasonCache.set(key, list)
      return list
    })
    const seen = new Set<string>()
    return lists.flat().filter((e) => {
      const k = `${e.season}:${e.episode}`
      if (seen.has(k)) return false
      seen.add(k)
      return true
    })
  }
}

/** TMDB's short v3 API key: 32 hex digits. Anything else is taken as the API Read Access Token. */
export const isTmdbApiKey = (t: string): boolean => /^[0-9a-f]{32}$/i.test(t)
