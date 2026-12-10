// Port of android/.../data/Library.kt: membership, watched state and resume points,
// kept as one JSON value in localStorage.
import type { TitleRef } from '../model/models'
import { historyAfterPlaying, seededHistory } from './watchState'

export interface SavedTitle {
  title: TitleRef
  addedAt: number
}

/** A confirmed player position. Only real observations are stored. */
export interface Progress {
  positionMs: number
  durationMs?: number | null
  watched: boolean
  updatedAt: number
}

/** The release last played of a title, to pick a like one for the next episode or when resuming. */
export interface SavedRelease {
  name: string
  fileName?: string | null
  size?: number | null
}

/** One movie or episode in the watch history, with when it was last played. */
export interface HistoryEntry {
  title: TitleRef
  season?: number | null
  episode?: number | null
  at: number
}

export interface LibraryData {
  titles: SavedTitle[]
  /** Key: progressKey. */
  progress: Record<string, Progress>
  /** Last titles touched, for Continue watching when not in the library. */
  recent: TitleRef[]
  lastRelease: Record<string, SavedRelease>
  /** Titles taken off Continue watching by ID. Playing one again puts it back. */
  hiddenFromContinue: string[]
  /** What was played and when, newest first: one entry per movie or episode. */
  history: HistoryEntry[]
  historyStarted: boolean
  /** Genre names of titles in the history, by title ID, for Home's rows. */
  genres: Record<string, string[]>
}

export const emptyLibrary = (): LibraryData => ({
  titles: [],
  progress: {},
  recent: [],
  lastRelease: {},
  hiddenFromContinue: [],
  history: [],
  historyStarted: false,
  genres: {},
})

export const progressKey = (id: string, season?: number | null, episode?: number | null): string =>
  season != null && episode != null ? `${id}:${season}:${episode}` : id

export interface ProgressKeyParts {
  id: string
  season: number | null
  episode: number | null
}

const EPISODE_SUFFIX = /:(\d+):(\d+)$/

/** Only a trailing `:<season>:<episode>` is taken off, so IDs with colons stay whole. */
export function parseProgressKey(key: string): ProgressKeyParts {
  const m = EPISODE_SUFFIX.exec(key)
  if (!m || m.index === 0) return { id: key, season: null, episode: null }
  return { id: key.slice(0, m.index), season: Number(m[1]), episode: Number(m[2]) }
}

export const entry = (d: LibraryData, id: string, season?: number | null, episode?: number | null): Progress | undefined =>
  d.progress[progressKey(id, season, episode)]

const indexes = new WeakMap<LibraryData, Map<string, [string, Progress][]>>()

/** progress grouped by title ID; built once per state, when read, and never saved. */
export function byTitle(d: LibraryData): Map<string, [string, Progress][]> {
  let m = indexes.get(d)
  if (!m) {
    m = new Map()
    for (const [key, p] of Object.entries(d.progress)) {
      const id = parseProgressKey(key).id
      const list = m.get(id) ?? []
      list.push([key, p])
      m.set(id, list)
    }
    indexes.set(d, m)
  }
  return m
}

/** Where the library is kept; localStorage on the TV, a map in tests. */
export interface KeyValue {
  getItem(key: string): string | null
  setItem(key: string, value: string): void
}

const KEY = 'library'

function load(store: KeyValue): LibraryData {
  const raw = store.getItem(KEY)
  if (raw == null) return emptyLibrary()
  try {
    const parsed = JSON.parse(raw) as Partial<LibraryData>
    if (parsed == null || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('not an object')
    return { ...emptyLibrary(), ...parsed }
  } catch {
    // Unreadable: keep a copy before the next save replaces it, so nothing is lost for good.
    try {
      store.setItem(KEY + '.unreadable', raw)
    } catch {
      /* storage full; nothing more to do */
    }
    return emptyLibrary()
  }
}

type Listener = () => void

export class Library {
  private data: LibraryData
  private readonly listeners = new Set<Listener>()

  constructor(
    private readonly store: KeyValue,
    private readonly now: () => number = Date.now,
  ) {
    const loaded = load(store)
    this.data = loaded.historyStarted ? loaded : { ...loaded, history: seededHistory(loaded), historyStarted: true }
  }

  get state(): LibraryData {
    return this.data
  }

  subscribe = (l: Listener): (() => void) => {
    this.listeners.add(l)
    return () => this.listeners.delete(l)
  }

  private change(transform: (d: LibraryData) => LibraryData): void {
    this.data = transform(this.data)
    try {
      this.store.setItem(KEY, JSON.stringify(this.data))
    } catch {
      /* storage full: the change still holds for this run */
    }
    for (const l of [...this.listeners]) l()
  }

  contains = (id: string): boolean => this.data.titles.some((t) => t.title.id === id)

  toggle(title: TitleRef): void {
    this.change((d) =>
      d.titles.some((t) => t.title.id === title.id)
        ? { ...d, titles: d.titles.filter((t) => t.title.id !== title.id) }
        : { ...d, titles: [{ title, addedAt: this.now() }, ...d.titles] },
    )
  }

  touch(title: TitleRef): void {
    this.change((d) => ({ ...d, recent: [title, ...d.recent.filter((t) => t.id !== title.id)].slice(0, 30) }))
  }

  record(title: TitleRef, season: number | null, episode: number | null, positionMs: number, durationMs: number | null, watched: boolean): void {
    this.change((d) => {
      const key = progressKey(title.id, season, episode)
      const now = this.now()
      return {
        ...d,
        progress: { ...d.progress, [key]: { positionMs, durationMs, watched: watched || d.progress[key]?.watched === true, updatedAt: now } },
        hiddenFromContinue: d.hiddenFromContinue.filter((id) => id !== title.id),
        history: historyAfterPlaying(d, title, season, episode, positionMs, watched, now),
      }
    })
  }

  /** Takes a title off Continue watching. Its progress and watched episodes stay. */
  hideFromContinue(id: string): void {
    this.change((d) => ({ ...d, hiddenFromContinue: [...new Set([...d.hiddenFromContinue, id])] }))
  }

  clearHistory(): void {
    this.change((d) => ({ ...d, history: [], genres: {} }))
  }

  /** Keeps a history title's genres, so Home can pick rows from what was watched. */
  noteGenres(id: string, genres: readonly { name: string }[]): void {
    this.change((d) => {
      // Only titles still in the history, so the map doesn't grow without end.
      const kept = new Set(d.history.map((h) => h.title.id))
      const all: Record<string, string[]> = { ...d.genres, [id]: genres.map((g) => g.name) }
      return { ...d, genres: Object.fromEntries(Object.entries(all).filter(([k]) => kept.has(k))) }
    })
  }

  setWatched(id: string, season: number | null, episode: number | null, watched: boolean): void {
    this.change((d) => ({
      ...d,
      progress: { ...d.progress, [progressKey(id, season, episode)]: { positionMs: 0, durationMs: null, watched, updatedAt: this.now() } },
    }))
  }

  rememberRelease(titleId: string, release: SavedRelease): void {
    this.change((d) => ({ ...d, lastRelease: { ...d.lastRelease, [titleId]: release } }))
  }

  progress = (id: string, season?: number | null, episode?: number | null): Progress | undefined => entry(this.data, id, season, episode)
}
