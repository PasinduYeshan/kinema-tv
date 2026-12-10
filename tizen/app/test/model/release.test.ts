// Port of ReleaseTest.kt.
import { fullDay, notOutYet, releaseDate, shortDay } from '../../src/model/release'
import type { TitleRef } from '../../src/model/models'

const movie = (released?: string, year?: string): TitleRef => ({ id: 'tt1', kind: 'Movie', name: 'A film', year, released })

describe('Release', () => {
  it('reads both provider date shapes', () => {
    expect(releaseDate('2026-12-18T00:00:00.000Z')).toBe('2026-12-18')
    expect(releaseDate('2026-12-18')).toBe('2026-12-18')
    expect(releaseDate('2026')).toBeNull()
    expect(releaseDate('')).toBeNull()
    expect(releaseDate(null)).toBeNull()
  })

  it('treats a later date as not out yet', () => {
    expect(notOutYet(movie('2026-12-18T00:00:00.000Z'), '2026-12-07')).toBe(true)
    expect(notOutYet(movie('2026-12-07'), '2026-12-07')).toBe(false)
    expect(notOutYet(movie('2026-03-01'), '2026-12-07')).toBe(false)
  })

  it('counts only a later year without a date', () => {
    expect(notOutYet(movie(undefined, '2027'), '2026-12-07')).toBe(true)
    expect(notOutYet(movie(undefined, '2026'), '2026-12-07')).toBe(false)
    expect(notOutYet(movie(undefined, '2019–2024'), '2026-12-07')).toBe(false)
    expect(notOutYet(movie(), '2026-12-07')).toBe(false)
  })

  it('lets the date win over the year', () => {
    expect(notOutYet(movie('2026-11-01', '2027'), '2026-12-07')).toBe(false)
  })

  it('formats days', () => {
    expect(shortDay('2026-12-18T00:00:00.000Z')).toBe('18 Dec')
    expect(fullDay('2026-12-18')).toBe('18 Dec 2026')
    expect(fullDay('2026-13-40')).toBeNull()
    expect(shortDay(null)).toBeNull()
  })
})
