// Port of WatchStateTest.kt.
import { emptyLibrary, entry, parseProgressKey, progressKey, type LibraryData, type Progress } from '../../src/data/library'
import * as W from '../../src/data/watchState'
import type { TitleRef } from '../../src/model/models'

const p = (pos: number, dur: number | null, watched = false, at = 0): Progress => ({ positionMs: pos, durationMs: dur, watched, updatedAt: at })
const lib = (x: Partial<LibraryData>): LibraryData => ({ ...emptyLibrary(), ...x })
const ref = (id: string): TitleRef => ({ id, kind: 'Series', name: `Show ${id}` })

const data = lib({
  progress: {
    'tt1:1:2': p(1_000, 2_000, true, 10),
    'tt1:1:3': p(600_000, 1_800_000, false, 35),
    'tt1:1:4': p(0, null, true, 30),
    tt10: p(5_000, 10_000, false, 99),
    tt2: p(3_000_000, 9_000_000, false, 5),
  },
})

describe('WatchState', () => {
  it('resumes the latest unfinished episode of that title only', () => {
    const r = W.resumePoint(data, 'tt1')!
    expect(W.episodeLabel(r.season, r.episode)).toBe('S1 E3')
    expect(W.fraction(r)).toBeCloseTo(1 / 3, 3)
    expect(W.leftMs(r)).toBe(1_200_000)
    expect(W.resumePoint(data, 'tt3')).toBeNull()
  })

  it('counts finished episodes as last played', () => {
    const d = lib({ ...data, progress: { ...data.progress, 'tt1:1:5': p(1_000, 2_000, true, 50) } })
    expect(W.lastPlayed(d, 'tt1')!.episode).toBe(5)
    expect(W.lastPlayed(d, 'tt1')!.watched).toBe(true)
  })

  it('stops resuming an episode paused before a later one was finished', () => {
    const d = lib({
      recent: [ref('tt5')],
      progress: { 'tt5:1:1': p(300_000, 3_600_000, false, 10), 'tt5:1:3': p(3_600_000, 3_600_000, true, 20), 'tt5:1:10': p(3_500_000, 3_600_000, true, 90) },
    })
    expect(W.resumePoint(d, 'tt5')).toBeNull()
    expect(W.continueWatching(d)).toEqual([])
    expect(W.resumable(d, 'tt5', entry(d, 'tt5', 1, 1)!)).toBe(false)
    const again = lib({ ...d, progress: { ...d.progress, 'tt5:1:1': p(400_000, 3_600_000, false, 100) } })
    const r = W.resumePoint(again, 'tt5')!
    expect(W.episodeLabel(r.season, r.episode)).toBe('S1 E1')
    expect(W.continueWatching(again).map((t) => t.id)).toEqual(['tt5'])
    expect(W.resumable(again, 'tt5', entry(again, 'tt5', 1, 1)!)).toBe(true)
  })

  it('leaves an earlier pause behind when a later episode is marked watched', () => {
    const d = lib({ ...data, progress: { ...data.progress, 'tt1:1:6': p(0, null, true, 40) } })
    expect(W.resumePoint(d, 'tt1')).toBeNull()
    expect(W.resumePoint(data, 'tt1')!.episode).toBe(3)
  })

  it('gives a movie no episode label', () => {
    const r = W.resumePoint(data, 'tt2')!
    expect(W.episodeLabel(r.season, r.episode)).toBeNull()
    expect(W.timeLeft(W.leftMs(r)!)).toBe('1 h 40 min left')
  })

  it('rounds time left up to the minute', () => {
    expect(W.timeLeft(59_000)).toBe('Under a minute left')
    expect(W.timeLeft(61_000)).toBe('2 min left')
    expect(W.timeLeft(19 * 60_000)).toBe('19 min left')
    expect(W.timeLeft(60 * 60_000)).toBe('1 h left')
    expect(W.timeLeft(108 * 60_000)).toBe('1 h 48 min left')
  })

  it('takes recent releases as the last two weeks up to today', () => {
    const now = Date.parse('2026-12-04T00:00:00Z') + 3_600_000
    expect(W.releasedRecently('2026-12-04', now)).toBe(true)
    expect(W.releasedRecently('2026-11-20T00:00:00.000Z', now)).toBe(true)
    expect(W.releasedRecently('2026-11-19', now)).toBe(false)
    expect(W.releasedRecently('2026-12-05', now)).toBe(false)
    expect(W.releasedRecently(null, now)).toBe(false)
    expect(W.releasedRecently('soon', now)).toBe(false)
  })

  it('leaves hidden titles out of Continue watching', () => {
    const withTitles = lib({ ...data, recent: [ref('tt1'), ref('tt10'), ref('tt2')] })
    expect(W.continueWatching(withTitles).map((t) => t.id)).toEqual(['tt10', 'tt1', 'tt2'])
    const hidden = lib({ ...withTitles, hiddenFromContinue: ['tt1'] })
    expect(W.continueWatching(hidden).map((t) => t.id)).toEqual(['tt10', 'tt2'])
    expect(W.resumePoint(hidden, 'tt1')!.episode).toBe(3)
  })

  it('finds Continue watching titles in the history', () => {
    const d = lib({ ...data, history: [{ title: ref('tt2'), at: 5 }] })
    expect(W.continueWatching(d).map((t) => t.id)).toEqual(['tt2'])
  })

  it('adds to the history after a minute or when finished', () => {
    const empty = emptyLibrary()
    expect(W.historyAfterPlaying(empty, ref('a'), 1, 1, 59_000, false, 1)).toEqual([])
    expect(W.historyAfterPlaying(empty, ref('a'), 1, 1, 60_000, false, 1)).toHaveLength(1)
    expect(W.historyAfterPlaying(empty, ref('a'), null, null, 0, true, 1)).toHaveLength(1)
  })

  it('moves a replayed entry to the top', () => {
    let d = emptyLibrary()
    const play = (id: string, s: number | null, e: number | null, pos: number, now: number) => {
      d = { ...d, history: W.historyAfterPlaying(d, ref(id), s, e, pos, false, now) }
    }
    play('a', 1, 1, 70_000, 1)
    play('b', null, null, 70_000, 2)
    play('a', 1, 2, 70_000, 3)
    play('a', 1, 1, 1_000, 4)
    expect(d.history.map((h) => `${h.title.id}:${h.season}:${h.episode}@${h.at}`)).toEqual(['a:1:1@4', 'a:1:2@3', 'b:null:null@2'])
  })

  it('caps the history', () => {
    let d = emptyLibrary()
    for (let i = 0; i < W.HISTORY_MAX + 5; i++) d = { ...d, history: W.historyAfterPlaying(d, ref(`t${i}`), null, null, 0, true, i) }
    expect(d.history).toHaveLength(W.HISTORY_MAX)
    expect(d.history[0]!.title.id).toBe(`t${W.HISTORY_MAX + 4}`)
  })

  it('says Watched or the time left for a history entry', () => {
    expect(W.historyStatus(data, { title: ref('tt1'), season: 1, episode: 2, at: 0 })).toBe('Watched')
    expect(W.historyStatus(data, { title: ref('tt1'), season: 1, episode: 3, at: 0 })).toBe('20 min left')
    expect(W.historyStatus(data, { title: ref('tt9'), at: 0 })).toBeNull()
  })

  it('reads history days naturally', () => {
    const t = (s: string) => Date.parse(s.replace(' ', 'T') + ':00Z')
    const now = t('2026-12-05 10:00')
    expect(W.historyDay(t('2026-12-05 00:10'), now, 'UTC')).toBe('Today')
    expect(W.historyDay(t('2026-12-04 23:50'), now, 'UTC')).toBe('Yesterday')
    expect(W.historyDay(t('2026-12-02 12:00'), now, 'UTC')).toBe('Wednesday 2 December')
    expect(W.historyDay(t('2025-12-31 12:00'), now, 'UTC')).toBe('31 December 2025')
    // historyTime (the TV's own time format) is left to Phase 2's History tab.
  })

  it('makes a first history from saved progress', () => {
    const d = lib({ ...data, recent: [ref('tt1'), ref('tt2')] })
    expect(W.seededHistory(d).map((h) => `${h.title.id}:${h.season}:${h.episode}`)).toEqual(['tt1:1:3', 'tt1:1:2', 'tt2:null:null'])
  })

  const tmdbMovie: TitleRef = { id: 'tmdb:movie:550', kind: 'Movie', name: 'A film' }
  const tmdbShow: TitleRef = { id: 'tmdb:series:1399', kind: 'Series', name: 'A show' }
  const tmdbData = lib({
    titles: [{ title: tmdbMovie, addedAt: 1 }, { title: tmdbShow, addedAt: 1 }, { title: { id: 'tt2', kind: 'Movie', name: 'Old' }, addedAt: 1 }],
    progress: {
      [progressKey(tmdbMovie.id)]: p(1_200_000, 6_000_000, false, 40),
      [progressKey(tmdbShow.id, 2, 4)]: p(1_000, 2_000, true, 50),
      [progressKey(tmdbShow.id, 2, 5)]: p(900_000, 3_600_000, false, 75),
      [progressKey(tmdbShow.id, 2, 6)]: p(0, null, true, 70),
      tt2: p(3_000_000, 9_000_000, false, 5),
    },
  })

  it('keeps TMDB titles whole in Continue watching', () => {
    expect(W.continueWatching(tmdbData).map((t) => t.id)).toEqual(['tmdb:series:1399', 'tmdb:movie:550', 'tt2'])
    expect(W.continueWatching(lib({ ...tmdbData, hiddenFromContinue: ['tmdb:movie:550'] })).map((t) => t.id)).toEqual(['tmdb:series:1399', 'tt2'])
  })

  it('finds the resume point of a TMDB movie and episode', () => {
    const movie = W.resumePoint(tmdbData, 'tmdb:movie:550')!
    expect(movie.episode).toBeNull()
    expect(movie.positionMs).toBe(1_200_000)
    const ep = W.resumePoint(tmdbData, 'tmdb:series:1399')!
    expect(W.episodeLabel(ep.season, ep.episode)).toBe('S2 E5')
    expect(W.fraction(ep)).toBeCloseTo(0.25, 3)
    expect(W.resumePoint(tmdbData, 'tmdb:movie:551')).toBeNull()
    expect(W.resumePoint(tmdbData, 'tmdb')).toBeNull()
  })

  it('finds the last played TMDB movie and episode', () => {
    expect(W.lastPlayed(tmdbData, 'tmdb:movie:550')!.episode).toBeNull()
    const d = lib({ ...tmdbData, progress: { ...tmdbData.progress, [progressKey(tmdbShow.id, 2, 6)]: p(0, null, true, 80) } })
    const ep = W.lastPlayed(d, 'tmdb:series:1399')!
    expect([ep.season, ep.episode, ep.watched]).toEqual([2, 6, true])
  })

  it('keeps TMDB titles whole in a seeded history', () => {
    expect(W.seededHistory(tmdbData).map((h) => `${h.title.id}:${h.season}:${h.episode}`)).toEqual([
      'tmdb:series:1399:2:5', 'tmdb:series:1399:2:4', 'tmdb:movie:550:null:null', 'tt2:null:null',
    ])
  })

  it('splits progress keys back into their parts', () => {
    expect(parseProgressKey(progressKey('tt1', 1, 3))).toEqual({ id: 'tt1', season: 1, episode: 3 })
    expect(parseProgressKey(progressKey('tt2'))).toEqual({ id: 'tt2', season: null, episode: null })
    expect(parseProgressKey(progressKey('tmdb:movie:550'))).toEqual({ id: 'tmdb:movie:550', season: null, episode: null })
    expect(parseProgressKey(progressKey('tmdb:series:1399', 10, 12))).toEqual({ id: 'tmdb:series:1399', season: 10, episode: 12 })
  })
})
