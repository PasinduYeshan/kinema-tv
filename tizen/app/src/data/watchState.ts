// Port of android/.../data/WatchState.kt: what the library says about one title.
import type { TitleRef } from '../model/models'
import { byTitle, entry, parseProgressKey, type HistoryEntry, type LibraryData, type Progress } from './library'

/** One saved playback of a title: which episode (none for a movie) and how far it got. */
export interface TitleProgress {
  season: number | null
  episode: number | null
  positionMs: number
  durationMs: number | null
  watched: boolean
}

export const unfinished = (p: TitleProgress): boolean => !p.watched && p.positionMs > 0

/** How far in, 0..1, for an unfinished playback with a known length. */
export const fraction = (p: TitleProgress): number | null =>
  unfinished(p) && p.durationMs != null && p.durationMs > 0 ? Math.min(1, Math.max(0, p.positionMs / p.durationMs)) : null

export const leftMs = (p: TitleProgress): number | null =>
  unfinished(p) && p.durationMs != null && p.durationMs > 0 ? Math.max(0, p.durationMs - p.positionMs) : null

/** "S1 E3", or null for a movie. */
export const episodeLabel = (season: number | null | undefined, episode: number | null | undefined): string | null =>
  season != null && episode != null ? `S${season} E${episode}` : null

function playbacks(d: LibraryData, id: string): [TitleProgress, number][] {
  return (byTitle(d).get(id) ?? []).map(([key, p]) => {
    const k = parseProgressKey(key)
    return [{ season: k.season, episode: k.episode, positionMs: p.positionMs, durationMs: p.durationMs ?? null, watched: p.watched }, p.updatedAt]
  })
}

/** When a movie or episode of the title was last finished; null if never. */
export function lastFinishedAt(d: LibraryData, id: string): number | null {
  const times = (byTitle(d).get(id) ?? []).filter(([, p]) => p.watched).map(([, p]) => p.updatedAt)
  return times.length ? Math.max(...times) : null
}

/** A playback that stopped partway and still resumes (not left before a later finished episode). */
export const resumable = (d: LibraryData, id: string, p: Progress): boolean =>
  !p.watched && p.positionMs > 0 && p.updatedAt > (lastFinishedAt(d, id) ?? -Infinity)

function latest(list: [TitleProgress, number][]): TitleProgress | null {
  let best: [TitleProgress, number] | null = null
  for (const item of list) if (!best || item[1] > best[1]) best = item
  return best?.[0] ?? null
}

/** The resumable playback of a title touched last: where Continue watching resumes. */
export function resumePoint(d: LibraryData, id: string): TitleProgress | null {
  const finishedAt = lastFinishedAt(d, id) ?? -Infinity
  return latest(playbacks(d, id).filter(([p, at]) => unfinished(p) && at > finishedAt))
}

/** The playback touched last, finished or not; null when never played. */
export const lastPlayed = (d: LibraryData, id: string): TitleProgress | null =>
  latest(playbacks(d, id).filter(([p]) => unfinished(p) || p.watched))

/** Titles with a resumable position, newest first, without the hidden ones. */
export function continueWatching(d: LibraryData): TitleRef[] {
  const hidden = new Set(d.hiddenFromContinue)
  const latestAt: [string, number][] = []
  for (const [id, entries] of byTitle(d)) {
    if (hidden.has(id)) continue
    const finished = entries.filter(([, p]) => p.watched).map(([, p]) => p.updatedAt)
    const finishedAt = finished.length ? Math.max(...finished) : -Infinity
    const open = entries.filter(([, p]) => !p.watched && p.positionMs > 0 && p.updatedAt > finishedAt).map(([, p]) => p.updatedAt)
    if (open.length) latestAt.push([id, Math.max(...open)])
  }
  // Later lists win, as Kotlin's reversed().associateBy.
  const known = new Map<string, TitleRef>()
  for (const t of [...d.history.map((h) => h.title), ...d.recent, ...d.titles.map((s) => s.title)].reverse()) known.set(t.id, t)
  return latestAt
    .sort((a, b) => b[1] - a[1])
    .map(([id]) => known.get(id))
    .filter((t): t is TitleRef => t != null)
}

export const HISTORY_AFTER_MS = 60_000
export const HISTORY_MAX = 300

/** The history after a save: the entry moves to the top; it joins after a minute or when finished. */
export function historyAfterPlaying(
  d: LibraryData,
  title: TitleRef,
  season: number | null | undefined,
  episode: number | null | undefined,
  positionMs: number,
  watched: boolean,
  now: number,
): HistoryEntry[] {
  const same = (e: HistoryEntry) => e.title.id === title.id && (e.season ?? null) === (season ?? null) && (e.episode ?? null) === (episode ?? null)
  if (!d.history.some(same) && !watched && positionMs < HISTORY_AFTER_MS) return d.history
  return [{ title, season: season ?? null, episode: episode ?? null, at: now }, ...d.history.filter((e) => !same(e))].slice(0, HISTORY_MAX)
}

/** A first history from progress saved before there was one. */
export function seededHistory(d: LibraryData): HistoryEntry[] {
  const known = new Map<string, TitleRef>()
  for (const t of [...d.recent, ...d.titles.map((s) => s.title)].reverse()) known.set(t.id, t)
  const out: HistoryEntry[] = []
  for (const [key, p] of Object.entries(d.progress)) {
    const played = p.positionMs >= HISTORY_AFTER_MS || (p.watched && p.durationMs != null)
    if (!played) continue
    const k = parseProgressKey(key)
    const title = known.get(k.id)
    if (!title) continue
    out.push({ title, season: k.season, episode: k.episode, at: p.updatedAt })
  }
  return out.sort((a, b) => b.at - a.at).slice(0, HISTORY_MAX)
}

/** "Watched", or the time left. */
export function historyStatus(d: LibraryData, e: HistoryEntry): string | null {
  const p = entry(d, e.title.id, e.season, e.episode)
  if (!p) return null
  if (p.watched) return 'Watched'
  if (p.durationMs == null || p.durationMs <= 0) return null
  return timeLeft(Math.max(0, p.durationMs - p.positionMs))
}

/** "19 min left", "1 h 48 min left", "Under a minute left". */
export function timeLeft(ms: number): string {
  if (ms < 60_000) return 'Under a minute left'
  const minutes = Math.floor((ms + 59_999) / 60_000)
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  if (h === 0) return `${m} min left`
  if (m === 0) return `${h} h left`
  return `${h} h ${m} min left`
}

const DATE = /^\d{4}-\d{2}-\d{2}$/
const utcDay = (ms: number) => new Date(ms).toISOString().slice(0, 10)

/** Whether a release date falls within the [days] days up to [nowMs]. */
export function releasedRecently(released: string | null | undefined, nowMs: number, days = 14): boolean {
  const date = released?.slice(0, 10)
  if (!date || !DATE.test(date)) return false
  return date >= utcDay(nowMs - days * 86_400_000) && date <= utcDay(nowMs)
}

function dayParts(ms: number, timeZone?: string): { y: number; m: number; d: number } {
  const p = new Intl.DateTimeFormat('en-GB', { timeZone, year: 'numeric', month: 'numeric', day: 'numeric' }).formatToParts(ms)
  const v = (t: string) => Number(p.find((x) => x.type === t)?.value)
  return { y: v('year'), m: v('month'), d: v('day') }
}

/** "Today", "Yesterday", "Wednesday 3 December", or with the year when it isn't this one. */
export function historyDay(at: number, now: number, timeZone?: string): string {
  const a = dayParts(at, timeZone)
  const n = dayParts(now, timeZone)
  const same = (x: typeof a, y: typeof a) => x.y === y.y && x.m === y.m && x.d === y.d
  if (same(a, n)) return 'Today'
  const yesterday = new Date(Date.UTC(n.y, n.m - 1, n.d - 1))
  if (same(a, { y: yesterday.getUTCFullYear(), m: yesterday.getUTCMonth() + 1, d: yesterday.getUTCDate() })) return 'Yesterday'
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone,
    weekday: a.y === n.y ? 'long' : undefined,
    day: 'numeric',
    month: 'long',
    year: a.y === n.y ? undefined : 'numeric',
  }).formatToParts(at)
  return parts
    .filter((x) => x.type !== 'literal')
    .map((x) => x.value)
    .join(' ')
}
