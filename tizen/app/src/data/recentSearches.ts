// Port of android/.../data/RecentSearches.kt: the last few searches that led
// somewhere, newest first. Kept on the TV only, in localStorage like settings.ts.
import type { KeyValue } from './library'

const KEY = 'recentSearches'

/** Kotlin's Char.isWhitespace, for trim() and isNotBlank(). */
const SPACE = '[\\t\\n\\v\\f\\r\\x1c-\\x1f\\p{Zs}\\u2028\\u2029]'
const TRIM = new RegExp(`^${SPACE}+|${SPACE}+$`, 'gu')
const BLANK = new RegExp(`^${SPACE}*$`, 'u')

/** Kotlin's `equals(other, ignoreCase = true)`: the same length, each char equal up to case. */
function equalsIgnoreCase(a: string, b: string): boolean {
  if (a.length !== b.length) return false
  for (let i = 0; i < a.length; i++) {
    const x = a.charAt(i)
    const y = b.charAt(i)
    if (x !== y && x.toUpperCase() !== y.toUpperCase() && x.toLowerCase() !== y.toLowerCase()) return false
  }
  return true
}

/** The stored list: a JSON array of strings; anything unreadable is an empty list. */
export function readRecentSearches(raw: string | null): string[] {
  try {
    const parsed: unknown = raw ? JSON.parse(raw) : []
    if (!Array.isArray(parsed)) return []
    return parsed.filter((x): x is string => typeof x === 'string' && !BLANK.test(x)).slice(0, RecentSearches.MAX)
  } catch {
    return []
  }
}

export class RecentSearches {
  static readonly MAX = 8

  /** query moved to the front, a different-case copy dropped, at most MAX. */
  static remember(list: string[], query: string): string[] {
    return [query, ...list.filter((q) => !equalsIgnoreCase(q, query))].slice(0, RecentSearches.MAX)
  }

  private value: string[]
  private readonly listeners = new Set<() => void>()

  /** store: localStorage on the TV, a map in tests. */
  constructor(private readonly store: KeyValue) {
    this.value = readRecentSearches(store.getItem(KEY))
  }

  get state(): string[] {
    return this.value
  }

  subscribe = (l: () => void): (() => void) => {
    this.listeners.add(l)
    return () => this.listeners.delete(l)
  }

  add(query: string): void {
    const q = query.replace(TRIM, '').replace(/\n/g, ' ').slice(0, 200)
    if (q.length < 2) return
    this.save(RecentSearches.remember(this.value, q))
  }

  clear(): void {
    this.save([])
  }

  private save(list: string[]): void {
    this.value = list
    try {
      this.store.setItem(KEY, JSON.stringify(list))
    } catch {
      /* storage full: holds for this run */
    }
    for (const l of [...this.listeners]) l()
  }
}
