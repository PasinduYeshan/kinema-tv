// Port of android/.../model/Models.kt (the parts the Tizen app uses so far).

export type Kind = 'Movie' | 'Series'

/**
 * A browse row by genre. Each provider names genres differently: Cinemeta uses
 * IMDb genre names, TMDB numeric IDs that differ for movies and TV (null: TMDB
 * has no such genre for that kind).
 */
export interface Genre {
  name: string
  label: string
  cinemeta: string
  tmdbMovie?: number | null
  tmdbTv?: number | null
}

const genre = (name: string, label: string, cinemeta: string, tmdbMovie: number | null, tmdbTv: number | null): Genre => ({
  name,
  label,
  cinemeta,
  tmdbMovie,
  tmdbTv,
})

export const Genres = {
  Action: genre('Action', 'Action', 'Action', 28, 10759),
  Comedy: genre('Comedy', 'Comedy', 'Comedy', 35, 35),
  Drama: genre('Drama', 'Drama', 'Drama', 18, 18),
  Crime: genre('Crime', 'Crime', 'Crime', 80, 80),
  Thriller: genre('Thriller', 'Thriller', 'Thriller', 53, null),
  SciFi: genre('SciFi', 'Sci-fi', 'Sci-Fi', 878, 10765),
  Horror: genre('Horror', 'Horror', 'Horror', 27, null),
  Mystery: genre('Mystery', 'Mystery', 'Mystery', 9648, 9648),
  Animation: genre('Animation', 'Animation', 'Animation', 16, 16),
  Romance: genre('Romance', 'Romance', 'Romance', 10749, null),
  Family: genre('Family', 'Family', 'Family', 10751, 10751),
  Documentary: genre('Documentary', 'Documentary', 'Documentary', 99, 99),
  Reality: genre('Reality', 'Reality', 'Reality-TV', null, 10764),
} as const

/** The genre's TMDB ID for [kind], or null when TMDB has none. */
export const tmdbGenre = (g: Genre, kind: Kind): number | null => (kind === 'Movie' ? g.tmdbMovie : g.tmdbTv) ?? null

/** The genre a provider's genre name stands for, if it is one of ours. */
export function genreFromName(name: string): Genre | null {
  const n = name.trim().toLowerCase()
  const found = Object.values(Genres).find((g) => g.label.toLowerCase() === n || g.cinemeta.toLowerCase() === n)
  if (found) return found
  if (n === 'action & adventure') return Genres.Action
  if (n === 'science fiction' || n === 'sci-fi & fantasy') return Genres.SciFi
  return null
}

/** Titles from one part of the world, on TMDB only. */
export interface Region {
  name: string
  label: string
  language: string | null
  country: string | null
  genre: Genre | null
}

export const Regions = {
  Anime: { name: 'Anime', label: 'Anime', language: 'ja', country: null, genre: Genres.Animation },
  Korean: { name: 'Korean', label: 'Korean', language: 'ko', country: null, genre: null },
  Indian: { name: 'Indian', label: 'Indian', language: null, country: 'IN', genre: null },
} as const satisfies Record<string, Region>

/** What a category page lists: a genre, a region's titles, or one person's. */
export type Category =
  | { type: 'OfGenre'; genre: Genre }
  | { type: 'OfRegion'; region: Region }
  | { type: 'Person'; id: number; name: string }

export const categoryLabel = (c: Category): string =>
  c.type === 'OfGenre' ? c.genre.label : c.type === 'OfRegion' ? c.region.label : c.name

/** Stands for this category in a route; a person also needs its name, kept by the caller. */
export const categoryKey = (c: Category): string =>
  c.type === 'OfGenre' ? `g:${c.genre.name}` : c.type === 'OfRegion' ? `r:${c.region.name}` : `p:${c.id}`

/** Every genre and region, in the order the tiles show them. */
export const CATEGORY_TILES: Category[] = [
  ...[
    Genres.Action, Genres.Comedy, Genres.Drama, Genres.Crime, Genres.Thriller, Genres.SciFi, Genres.Horror, Genres.Mystery,
    Genres.Animation, Genres.Romance, Genres.Family, Genres.Documentary, Genres.Reality,
  ].map((genre): Category => ({ type: 'OfGenre', genre })),
  ...Object.values(Regions).map((region): Category => ({ type: 'OfRegion', region })),
]

/** A genre or region from its key; a person's key needs its name, so it isn't parsed here. */
export function parseCategory(key: string): Category | null {
  if (key.startsWith('g:')) {
    const g = Object.values(Genres).find((x) => x.name === key.slice(2))
    return g ? { type: 'OfGenre', genre: g } : null
  }
  if (key.startsWith('r:')) {
    const r = Object.values(Regions).find((x) => x.name === key.slice(2))
    return r ? { type: 'OfRegion', region: r } : null
  }
  return null
}

/** How a category page is ordered. Popular always works; the others need TMDB. */
export type Sort = 'Popular' | 'TopRated' | 'Newest'
export const SORTS: Sort[] = ['Popular', 'TopRated', 'Newest']
export const SORT_LABELS: Record<Sort, string> = { Popular: 'Popular', TopRated: 'Top rated', Newest: 'Newest' }

/** One page of a category: its titles, and whether there is another page. */
export interface Page {
  items: TitleRef[]
  more: boolean
}

/** A ready-made list some providers offer besides Popular. Never stood in for by another list. */
export type Listing = 'Trending' | 'TopRated'
export const LISTING_LABELS: Record<Listing, string> = { Trending: 'Trending', TopRated: 'Top rated' }

/** Someone in a title's cast: their name, who they play, and a photo when there is one. */
export interface CastMember {
  name: string
  role?: string | null
  photo?: string | null
}

const IMDB = /^tt\d{7,}$/

/**
 * A title as shown on a card. `id` is the IMDb ID (`tt…`) whenever one is known;
 * sources can only be looked up by IMDb ID. A TMDB-only title uses
 * `tmdb:<movie|tv>:<id>` until its IMDb mapping is found.
 */
export interface TitleRef {
  id: string
  kind: Kind
  name: string
  poster?: string | null
  /** A wide still, when the list gives one: for category tiles. */
  background?: string | null
  year?: string | null
  /** First release, as the provider gives it (see release.ts). */
  released?: string | null
}

export const imdbId = (t: TitleRef): string | null => (IMDB.test(t.id) ? t.id : null)

export interface EpisodeInfo {
  season: number
  episode: number
  title: string
  overview?: string | null
  thumbnail?: string | null
  released?: string | null
}

export interface TitleDetail {
  ref: TitleRef
  description?: string | null
  background?: string | null
  genres: string[]
  runtime?: string | null
  rating?: string | null
  episodes: EpisodeInfo[]
  /** Providers that actually contributed data, for the footer. */
  sources: string[]
  /** The original language as a provider states it (TMDB), two lowercase letters. */
  originalLanguage?: string | null
  /** The main language of the production country, a guess for when nothing states it. */
  countryLanguage?: string | null
  /** The YouTube video ID of the title's trailer (TMDB). */
  trailer?: string | null
}

/** The film's own audio language: stated if known, else guessed from its country. */
export const ownLanguage = (d: TitleDetail): string | null => d.originalLanguage ?? d.countryLanguage ?? null

export const seasonsOf = (d: TitleDetail): number[] =>
  [...new Set(d.episodes.map((e) => e.season))].sort((a, b) => a - b)

export const episodesIn = (d: TitleDetail, season: number): EpisodeInfo[] =>
  d.episodes.filter((e) => e.season === season).sort((a, b) => a.episode - b.episode)

/**
 * The regular episode listed after this one, from the real list, so seasons
 * numbered other than 1..N still work. Specials (season 0) have none.
 */
export function episodeAfter(d: TitleDetail, season: number, episode: number): EpisodeInfo | null {
  if (season <= 0) return null
  return (
    d.episodes
      .filter((e) => e.season > 0)
      .sort((a, b) => a.season - b.season || a.episode - b.episode)
      .find((e) => e.season > season || (e.season === season && e.episode > episode)) ?? null
  )
}

/** One catalog row on Home. */
export interface Shelf {
  title: string
  items: TitleRef[]
}

/** What to play: a movie, or one episode of a series. */
export interface PlayTarget {
  title: TitleRef
  season?: number | null
  episode?: number | null
}

const pad2 = (n: number) => String(n).padStart(2, '0')

export const targetLabel = (t: PlayTarget): string =>
  t.season != null && t.episode != null ? `S${pad2(t.season)}E${pad2(t.episode)}` : t.title.name

/** One stream from an indexer. Size, seeders and quality are unverified hints. */
export interface StreamCandidate {
  infoHash: string
  fileIndex?: number | null
  filename?: string | null
  name: string
  quality?: string | null
  size?: number | null
  seeders?: number | null
  /** Recorded in a cinema (CAM, TeleSync, screener): never listed. */
  cinema: boolean
}
