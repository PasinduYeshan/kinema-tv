// Port of android/.../data/Taste.kt: Home's genre rows from the watch history.
import { type Genre, type Kind, type TitleRef, Genres } from '../model/models'
import type { LibraryData } from './library'

/** A genre row on Home: the genre and whether it lists shows or movies. */
export interface GenreRow {
  genre: Genre
  kind: Kind
}

export const genreRowTitle = (row: GenreRow): string => `${row.genre.label} ${row.kind === 'Movie' ? 'movies' : 'shows'}`

/** Kotlin's `Genre.rows(kind)`: rows on the Movies and Shows tabs, in order. */
const ROWS: Record<Kind, Genre[]> = {
  Movie: [Genres.Action, Genres.Comedy, Genres.Thriller, Genres.Drama, Genres.SciFi, Genres.Horror, Genres.Animation, Genres.Romance, Genres.Family, Genres.Documentary],
  Series: [Genres.Drama, Genres.Comedy, Genres.Crime, Genres.SciFi, Genres.Action, Genres.Mystery, Genres.Animation, Genres.Reality, Genres.Documentary],
}

const DEFAULT_ROWS: GenreRow[] = [
  { genre: Genres.Crime, kind: 'Series' },
  { genre: Genres.Comedy, kind: 'Movie' },
  { genre: Genres.Action, kind: 'Movie' },
]

/** The titles in the history, newest first, each once. */
export function historyTitles(d: LibraryData, limit = 12): TitleRef[] {
  const seen = new Set<string>()
  const titles: TitleRef[] = []
  for (const { title } of d.history) {
    if (titles.length >= limit) break
    if (seen.has(title.id)) continue
    seen.add(title.id)
    titles.push(title)
  }
  return titles
}

/**
 * Home's two genre rows: the genres most watched lately, a newer title counting
 * for more. Drama counts for less, since most titles are dramas. Without enough
 * history the rows are Crime shows and Comedy movies.
 */
export function genreRows(d: LibraryData, count = 2): GenreRow[] {
  // Keyed by genre name and kind; Map keeps first-seen order for equal scores.
  const scores = new Map<string, { row: GenreRow; score: number }>()
  historyTitles(d).forEach((title, i) => {
    const weight = 1.0 / (1 + i * 0.25)
    for (const name of d.genres[title.id] ?? []) {
      const g = Object.values(Genres).find((x) => x.name === name)
      // Only genres the provider has rows for.
      if (!g || !ROWS[title.kind].some((r) => r.name === g.name)) continue
      const key = `${g.name}:${title.kind}`
      const add = weight * (g.name === Genres.Drama.name ? 0.3 : 1.0)
      const s = scores.get(key)
      if (s) s.score += add
      else scores.set(key, { row: { genre: g, kind: title.kind }, score: add })
    }
  })
  const picked: GenreRow[] = []
  for (const { row } of [...scores.values()].sort((a, b) => b.score - a.score)) {
    if (!picked.some((r) => r.genre.name === row.genre.name)) picked.push(row)
  }
  const rows: GenreRow[] = []
  for (const row of [...picked, ...DEFAULT_ROWS]) {
    if (!rows.some((r) => r.genre.name === row.genre.name)) rows.push(row)
  }
  return rows.slice(0, count)
}
