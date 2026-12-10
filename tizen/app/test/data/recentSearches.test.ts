// Port of android/.../data/RecentSearchesTest.kt, plus the storage the Kotlin
// class keeps in SharedPreferences.
import { RecentSearches, readRecentSearches } from '../../src/data/recentSearches'

const memory = (items: Record<string, string> = {}) => ({
  items,
  getItem: (k: string) => items[k] ?? null,
  setItem: (k: string, v: string) => void (items[k] = v),
})

describe('RecentSearches', () => {
  it('newest first without repeats and at most eight', () => {
    let list: string[] = []
    for (const q of ['dune', 'from', 'Dune']) list = RecentSearches.remember(list, q)
    expect(list).toEqual(['Dune', 'from'])
    for (let i = 1; i <= 10; i++) list = RecentSearches.remember(list, `q${i}`)
    expect(list.length).toBe(RecentSearches.MAX)
    expect(list[0]).toBe('q10')
  })

  it('keeps searches in storage, trimmed and on one line, and clears them', () => {
    const store = memory()
    const recent = new RecentSearches(store)
    let calls = 0
    recent.subscribe(() => calls++)
    recent.add('  the\nbear  ')
    recent.add('x')
    expect(recent.state).toEqual(['the bear'])
    expect(calls).toBe(1)
    expect(new RecentSearches(store).state).toEqual(['the bear'])
    recent.clear()
    expect(new RecentSearches(store).state).toEqual([])
  })

  it('reads unreadable storage as empty and drops blank entries', () => {
    expect(readRecentSearches(null)).toEqual([])
    expect(readRecentSearches('{oops')).toEqual([])
    expect(readRecentSearches('{"a":1}')).toEqual([])
    expect(readRecentSearches(JSON.stringify(['dune', ' ', 3, 'from']))).toEqual(['dune', 'from'])
  })
})
