// Port of EpisodeAfterTest.kt.
import { episodeAfter, type TitleDetail } from '../../src/model/models'

const detail = (...eps: [number, number][]): TitleDetail => ({
  ref: { id: 'tt0000001', kind: 'Series', name: 'Show' },
  genres: [],
  sources: [],
  episodes: eps.map(([s, e]) => ({ season: s, episode: e, title: `S${s}E${e}` })),
})

it('follows the real list across gaps and absolute numbering', () => {
  const d = detail([1, 1], [1, 2], [1, 4], [2, 13], [2, 14], [0, 1])
  const at = (s: number, e: number) => {
    const n = episodeAfter(d, s, e)
    return n ? [n.season, n.episode] : null
  }
  expect(at(1, 2)).toEqual([1, 4])
  expect(at(1, 4)).toEqual([2, 13])
  expect(at(2, 13)).toEqual([2, 14])
  expect(at(2, 14)).toBeNull()
  expect(at(0, 1)).toBeNull()
})
