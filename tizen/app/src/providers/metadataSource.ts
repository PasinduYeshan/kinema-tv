// Port of android/.../providers/MetadataSource.kt: what a metadata provider offers.
// Kotlin's default methods live in BaseMetadataSource.
import type { Category, EpisodeInfo, Genre, Kind, Listing, Page, Sort, TitleDetail, TitleRef } from '../model/models'

/** A metadata provider. Inactive providers (missing credential) are skipped, not errors. */
export interface MetadataSource {
  readonly name: string
  readonly active: boolean
  /** True when episodes cost a request per season, so loading fewer seasons is worth it. */
  readonly seasonsSeparately: boolean
  popular(kind: Kind, page?: number, signal?: AbortSignal): Promise<TitleRef[]>
  /** Popular titles of one genre; empty when this provider has no such genre for [kind]. */
  genre(kind: Kind, genre: Genre, signal?: AbortSignal): Promise<TitleRef[]>
  search(kind: Kind, query: string, signal?: AbortSignal): Promise<TitleRef[]>
  /** Whether this provider can give [listing] now. Most offer none. */
  offers(listing: Listing): boolean
  /** The titles of [listing]; only called when [offers] says so. */
  listing(kind: Kind, listing: Listing, signal?: AbortSignal): Promise<TitleRef[]>
  /** The orders this provider can list [category]'s [kind] in, the default first. Empty: it can't list it. */
  sorts(category: Category, kind: Kind): Sort[]
  /** One page of [category], counted from 1; only called with a sort [sorts] gives. */
  browse(category: Category, kind: Kind, sort: Sort, page: number, signal?: AbortSignal): Promise<Page>
  /**
   * Null when this provider doesn't know the title. With [episodes] false a
   * provider that needs extra requests for them may leave them out; get them
   * with [episodes] then.
   */
  detail(ref: TitleRef, episodes?: boolean, signal?: AbortSignal): Promise<TitleDetail | null>
  /**
   * A series' episodes, for a detail that was loaded without them; only those of
   * [seasons] when given. A provider that loads a season per request (TMDB) asks
   * for just those; others filter their whole list.
   */
  episodes(ref: TitleRef, seasons?: ReadonlySet<number> | null, signal?: AbortSignal): Promise<EpisodeInfo[]>
}

/** The defaults of MetadataSource.kt's interface methods. */
export abstract class BaseMetadataSource implements MetadataSource {
  abstract readonly name: string
  abstract readonly active: boolean
  get seasonsSeparately(): boolean {
    return false
  }
  abstract popular(kind: Kind, page?: number, signal?: AbortSignal): Promise<TitleRef[]>
  abstract genre(kind: Kind, genre: Genre, signal?: AbortSignal): Promise<TitleRef[]>
  abstract search(kind: Kind, query: string, signal?: AbortSignal): Promise<TitleRef[]>
  abstract detail(ref: TitleRef, episodes?: boolean, signal?: AbortSignal): Promise<TitleDetail | null>

  offers(_listing: Listing): boolean {
    return false
  }

  async listing(_kind: Kind, _listing: Listing, _signal?: AbortSignal): Promise<TitleRef[]> {
    return []
  }

  sorts(_category: Category, _kind: Kind): Sort[] {
    return []
  }

  async browse(_category: Category, _kind: Kind, _sort: Sort, _page: number, _signal?: AbortSignal): Promise<Page> {
    return { items: [], more: false }
  }

  async episodes(ref: TitleRef, seasons?: ReadonlySet<number> | null, signal?: AbortSignal): Promise<EpisodeInfo[]> {
    const all = (await this.detail(ref, true, signal))?.episodes ?? []
    return seasons ? all.filter((e) => seasons.has(e.season)) : all
  }
}
