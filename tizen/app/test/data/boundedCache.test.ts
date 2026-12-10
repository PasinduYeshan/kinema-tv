// Port of BoundedCacheTest.kt.
import { BoundedCache } from '../../src/data/boundedCache'

describe('BoundedCache', () => {
  it('keeps only the most recent entries', () => {
    const c = new BoundedCache<string, number>(3)
    c.set('a', 1); c.set('b', 2); c.set('c', 3); c.set('d', 4)
    expect(c.size).toBe(3)
    expect(c.get('a')).toBeUndefined()
    expect(c.get('d')).toBe(4)
  })

  it('keeps an entry longer once it is read', () => {
    const c = new BoundedCache<string, number>(2)
    c.set('a', 1); c.set('b', 2)
    expect(c.get('a')).toBe(1)
    c.set('c', 3)
    expect(c.has('a')).toBe(true)
    expect(c.has('b')).toBe(false)
  })

  it('makes a value once with getOrPut', () => {
    const c = new BoundedCache<string, number>(2)
    let made = 0
    expect(c.getOrPut('k', () => (made++, 7))).toBe(7)
    expect(c.getOrPut('k', () => (made++, 8))).toBe(7)
    expect(made).toBe(1)
  })

  it('does not grow when an entry is replaced', () => {
    const c = new BoundedCache<string, number>(2)
    c.set('a', 1); c.set('a', 2); c.set('b', 3)
    expect(c.size).toBe(2)
    expect(c.get('a')).toBe(2)
  })
})
