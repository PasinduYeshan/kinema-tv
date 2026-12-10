// Port of LibraryViewsTest.kt, plus the Tizen storage fallback.
import { byTitle, entry, Library, type KeyValue } from '../../src/data/library'

const memory = (init: Record<string, string> = {}): KeyValue & { items: Record<string, string> } => {
  const items = { ...init }
  return { items, getItem: (k) => items[k] ?? null, setItem: (k, v) => void (items[k] = v) }
}

describe('Library', () => {
  it('does not save the title index', () => {
    const store = memory({ library: JSON.stringify({ progress: { 'tt2:1:1': { positionMs: 5, updatedAt: 1, watched: false } }, historyStarted: true }) })
    const lib = new Library(store)
    expect(entry(lib.state, 'tt2', 1, 1)?.positionMs).toBe(5)
    expect(byTitle(lib.state).get('tt2')).toHaveLength(1)
    lib.touch({ id: 'tt2', kind: 'Series', name: 'x' })
    expect(store.items.library).not.toContain('byTitle')
  })

  it('keeps an unreadable library aside and starts empty', () => {
    const store = memory({ library: '{not json' })
    const lib = new Library(store)
    expect(lib.state.titles).toEqual([])
    expect(store.items['library.unreadable']).toBe('{not json')
  })

  it('records progress, keeps watched, and shows the title again on Continue watching', () => {
    let now = 100
    const lib = new Library(memory(), () => now)
    const t = { id: 'tt1', kind: 'Movie' as const, name: 'A' }
    lib.hideFromContinue('tt1')
    lib.record(t, null, null, 61_000, 100_000, true)
    now = 200
    lib.record(t, null, null, 1_000, 100_000, false)
    expect(lib.progress('tt1')).toEqual({ positionMs: 1_000, durationMs: 100_000, watched: true, updatedAt: 200 })
    expect(lib.state.hiddenFromContinue).toEqual([])
    expect(lib.state.history.map((h) => h.at)).toEqual([200])
  })

  it('tells listeners about changes', () => {
    const lib = new Library(memory())
    let calls = 0
    const stop = lib.subscribe(() => calls++)
    lib.toggle({ id: 'tt1', kind: 'Movie', name: 'A' })
    expect(lib.contains('tt1')).toBe(true)
    stop()
    lib.toggle({ id: 'tt1', kind: 'Movie', name: 'A' })
    expect(calls).toBe(1)
    expect(lib.contains('tt1')).toBe(false)
  })

  it('keeps genres only for history titles, and clears history with them', () => {
    const items: Record<string, string> = {}
    const lib = new Library({ getItem: (k) => items[k] ?? null, setItem: (k, v) => void (items[k] = v) })
    const t = { id: 'tt1', kind: 'Movie' as const, name: 'One' }
    lib.record(t, null, null, 60_000, 6_000_000, false)
    lib.noteGenres('tt1', [{ name: 'Drama' }])
    lib.noteGenres('tt9', [{ name: 'Crime' }])
    expect(lib.state.genres).toEqual({ tt1: ['Drama'] })
    lib.clearHistory()
    expect(lib.state.history).toEqual([])
    expect(lib.state.genres).toEqual({})
  })
})
