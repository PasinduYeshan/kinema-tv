// Port of android/.../providers/Cinemeta.kt: public Stremio metadata, keyed by IMDb ID.
import { arr, get, getJson, imageUrl, long, MB, ProviderError, str, strings, text, type Json } from '../data/http'
import { isImdbId } from '../rules/sources'
import { imdbId, type Category, type EpisodeInfo, type Genre, type Kind, type Page, type Sort, type TitleDetail, type TitleRef } from '../model/models'
import { countryLanguage } from '../model/sourceRules'
import { BaseMetadataSource } from './metadataSource'

const CAP = 2 * MB
const HOSTS = ['v3-cinemeta.strem.io', 'cinemeta-catalogs.strem.io']
/** Titles in one page of a catalog. */
const PAGE = 50
const MAX_PAGES = 20

/** Escapes every byte but ASCII letters and digits, so `&` and `=` can't act as extras. */
export function strictEncode(value: string): string {
  let out = ''
  for (const b of new TextEncoder().encode(value.trim().slice(0, 200))) {
    const alnum = (b >= 0x61 && b <= 0x7a) || (b >= 0x41 && b <= 0x5a) || (b >= 0x30 && b <= 0x39)
    out += alnum ? String.fromCharCode(b) : '%' + b.toString(16).toUpperCase().padStart(2, '0')
  }
  return out
}

export class Cinemeta extends BaseMetadataSource {
  readonly name = 'Cinemeta'
  readonly active = true

  constructor(private readonly base = 'https://v3-cinemeta.strem.io/') {
    super()
  }

  private type = (kind: Kind) => (kind === 'Movie' ? 'movie' : 'series')

  private fetch(path: string, signal?: AbortSignal): Promise<Json> {
    return getJson(this.base + path, { service: this.name, maxBytes: CAP, timeoutMs: 15_000, followTo: HOSTS, signal })
  }

  async popular(kind: Kind, page = 1, signal?: AbortSignal): Promise<TitleRef[]> {
    return this.parseMetas(await this.fetch(`catalog/${this.type(kind)}/top/skip=${(page - 1) * 100}.json`, signal), kind)
  }

  async genre(kind: Kind, genre: Genre, signal?: AbortSignal): Promise<TitleRef[]> {
    const path = `catalog/${this.type(kind)}/top/genre=${strictEncode(genre.cinemeta)}.json`
    return this.parseMetas(await this.fetch(path, signal), kind)
  }

  /** Genres only, by popularity: IMDb has no movie genre called Reality-TV. */
  override sorts(category: Category, kind: Kind): Sort[] {
    if (category.type !== 'OfGenre') return []
    if (category.genre.name === 'Reality' && kind === 'Movie') return []
    return ['Popular']
  }

  override async browse(category: Category, kind: Kind, _sort: Sort, page: number, signal?: AbortSignal): Promise<Page> {
    if (category.type !== 'OfGenre') return { items: [], more: false }
    const skip = (page - 1) * PAGE
    const extra = `genre=${strictEncode(category.genre.cinemeta)}` + (skip > 0 ? `&skip=${skip}` : '')
    const items = this.parseMetas(await this.fetch(`catalog/${this.type(kind)}/top/${extra}.json`, signal), kind)
    // A page a little short of 50 still has more after it; an empty one is the end.
    return { items, more: items.length >= PAGE / 2 && page < MAX_PAGES }
  }

  async search(kind: Kind, query: string, signal?: AbortSignal): Promise<TitleRef[]> {
    return this.parseMetas(await this.fetch(`catalog/${this.type(kind)}/top/search=${strictEncode(query)}.json`, signal), kind)
  }

  /** Null when Cinemeta doesn't know the title. Episodes always come with it, so [episodes] changes nothing. */
  async detail(ref: TitleRef, _episodes = true, signal?: AbortSignal): Promise<TitleDetail | null> {
    const imdb = imdbId(ref)
    if (!imdb) return null
    let body: Json
    try {
      body = await this.fetch(`meta/${this.type(ref.kind)}/${imdb}.json`, signal)
    } catch (e) {
      if (e instanceof ProviderError && e.kind === 'Service') return null
      throw e
    }
    const meta = get(body, 'meta')
    if (meta === undefined) return null
    if (str(get(meta, 'id')) !== imdb) throw ProviderError.malformed(this.name)
    const seen = new Set<string>()
    const episodes: EpisodeInfo[] = []
    for (const v of arr(get(meta, 'videos')) ?? []) {
      const season = long(get(v, 'season'))
      const episode = long(get(v, 'episode'))
      if (season == null || episode == null || episode <= 0) continue
      const key = `${season}:${episode}`
      if (seen.has(key)) continue
      seen.add(key)
      episodes.push({
        season,
        episode,
        title: text(get(v, 'name')) ?? text(get(v, 'title')) ?? `Episode ${episode}`,
        overview: text(get(v, 'overview')),
        thumbnail: imageUrl(str(get(v, 'thumbnail'))),
        released: text(get(v, 'released'))?.slice(0, 10) ?? null,
      })
    }
    const rating = text(get(meta, 'imdbRating'))
    return {
      ref: {
        ...ref,
        name: text(get(meta, 'name')) ?? ref.name,
        poster: imageUrl(str(get(meta, 'poster'))) ?? ref.poster,
        year: text(get(meta, 'releaseInfo')) ?? ref.year,
        released: text(get(meta, 'released')) ?? ref.released,
      },
      description: text(get(meta, 'description')),
      background: imageUrl(str(get(meta, 'background'))),
      genres: strings(get(meta, 'genres')).slice(0, 8),
      runtime: text(get(meta, 'runtime')),
      rating: rating != null && rating !== '' && !Number.isNaN(Number(rating)) ? `IMDb ${rating}` : null,
      episodes,
      sources: [this.name],
      countryLanguage: countryLanguage(text(get(meta, 'country'))),
    }
  }

  private parseMetas(body: Json, kind: Kind): TitleRef[] {
    const metas = arr(get(body, 'metas'))
    if (!metas) throw ProviderError.malformed(this.name)
    const seen = new Set<string>()
    const out: TitleRef[] = []
    // A bad row is only left out: these are display-only cards.
    for (const m of metas.slice(0, 500)) {
      const id = str(get(m, 'id'))
      if (!id || !isImdbId(id) || str(get(m, 'type')) !== this.type(kind) || seen.has(id)) continue
      const name = text(get(m, 'name'))?.slice(0, 500)
      if (!name) continue
      seen.add(id)
      out.push({ id, kind, name, poster: imageUrl(str(get(m, 'poster'))), background: imageUrl(str(get(m, 'background'))), year: text(get(m, 'releaseInfo')), released: text(get(m, 'released')) })
    }
    return out
  }
}
