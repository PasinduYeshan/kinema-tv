// Ports of kinema-core watch_progress.rs tests (latest_resume, next_up and
// default_season through continueEpisode / defaultSeason; PlaybackObservation
// through qualifiesWatched), the next_up half of episode_continuity/mod.rs
// counts_shape_matches_next_up, and the bridge test in core/src/lib.rs.
import { continueEpisode, defaultSeason, qualifiesWatched, type Checkpoint, type Episode, type Mark, type SeasonCount } from '../../src/rules'

const m = (season: number, episode: number, watched: boolean): Mark => ({ season, episode, watched })
const seasonsOf = (pairs: Array<[number, number]>): SeasonCount[] => pairs.map(([season, episodes]) => ({ season, episodes }))
const ep = (season: number, episode: number): Episode => ({ season, episode })

/** latest_resume alone: no marks, so next_up gives nothing. */
const latestResume = (checkpoints: Array<[[number, number], number]>): Episode | null =>
  continueEpisode(
    [],
    checkpoints.map(([[season, episode], updatedAt]): Checkpoint => ({ season, episode, updatedAt })),
    [],
  )

/** next_up alone: no checkpoints. */
const nextUp = (marks: Mark[], seasons: Array<[number, number]>): Episode | null => continueEpisode(marks, [], seasonsOf(seasons))

describe('watch_progress.rs', () => {
  it('latest resume orders by recency then coordinates and ignores specials', () => {
    expect(latestResume([])).toBeNull()
    expect(latestResume([[[0, 1], 999]])).toBeNull()
    expect(
      latestResume([
        [[1, 2], 20],
        [[2, 1], 10],
        [[0, 9], 999],
      ]),
    ).toEqual(ep(1, 2))
    const tied: Array<[[number, number], number]> = [
      [[2, 1], 20],
      [[1, 9], 20],
      [[2, 2], 20],
    ]
    expect(latestResume(tied)).toEqual(ep(2, 2))
    expect(latestResume([...tied].reverse())).toEqual(ep(2, 2))
  })

  it('next up follows latest watched', () => {
    const seasons: Array<[number, number]> = [[1, 4]]
    expect(nextUp([m(1, 1, true), m(1, 2, true), m(1, 3, false), m(1, 4, false)], seasons)).toEqual(ep(1, 3))
    // A gap before the latest watched episode is not next-up.
    expect(nextUp([m(1, 1, false), m(1, 2, true), m(1, 3, false)], seasons)).toEqual(ep(1, 3))
  })

  it('next up orders across seasons regardless of input order', () => {
    const marks = [m(2, 1, false), m(1, 2, true), m(1, 1, true), m(2, 2, false)]
    expect(
      nextUp(marks, [
        [1, 2],
        [2, 2],
      ]),
    ).toEqual(ep(2, 1))
  })

  it('next up ignores specials and handles empty cases', () => {
    const seasons: Array<[number, number]> = [
      [0, 2],
      [1, 2],
    ]
    expect(nextUp([], seasons)).toBeNull()
    // Nothing tracked as watched.
    expect(nextUp([m(1, 1, false), m(1, 2, false)], seasons)).toBeNull()
    // Watched special alone, or an unwatched special after, never counts.
    expect(nextUp([m(0, 1, true), m(1, 1, false)], seasons)).toBeNull()
    expect(nextUp([m(1, 1, true), m(0, 1, false)], seasons)).toBeNull()
  })

  it('finishing a season continues with the next regular season', () => {
    const seasons: Array<[number, number]> = [
      [0, 3],
      [1, 2],
      [2, 0],
      [3, 5],
    ]
    // Last episode of S1 watched; S2 is empty so S3 E1 follows, even with the
    // later seasons' states unknown.
    expect(nextUp([m(1, 1, true), m(1, 2, true)], seasons)).toEqual(ep(3, 1))
    // Known unwatched episodes win over the season-boundary rule.
    expect(nextUp([m(1, 1, true), m(1, 2, true), m(3, 1, false)], seasons)).toEqual(ep(3, 1))
    // Mid-season with unknown followers: nothing is guessed.
    expect(nextUp([m(1, 1, true)], seasons)).toBeNull()
    // Unknown season counts never invent a next season.
    expect(nextUp([m(1, 2, true)], [])).toBeNull()
  })

  it('everything watched has no next up', () => {
    const seasons: Array<[number, number]> = [
      [0, 1],
      [1, 2],
      [2, 1],
    ]
    expect(nextUp([m(1, 1, true), m(1, 2, true), m(2, 1, true)], seasons)).toBeNull()
    // Specials after the final season don't revive it.
    expect(nextUp([m(2, 1, true), m(0, 1, false)], seasons)).toBeNull()
  })

  it('default season prefers choice, then next up, then first regular', () => {
    const seasons = seasonsOf([
      [0, 3],
      [1, 10],
      [2, 10],
      [3, 8],
    ])
    expect(defaultSeason(1, ep(3, 2), seasons)).toBe(1)
    expect(defaultSeason(null, ep(3, 2), seasons)).toBe(3)
    expect(defaultSeason(null, null, seasons)).toBe(1)
    // Unavailable choices and next-up fall through.
    expect(defaultSeason(9, ep(7, 1), seasons)).toBe(1)
    expect(defaultSeason(null, null, seasonsOf([[0, 2]]))).toBe(0)
    expect(defaultSeason(null, null, seasonsOf([[1, 0]]))).toBeNull()
  })

  // tri_state_derivation: tests Tally, which is not ported.
  // season_tally_requires_every_episode_known: tests season_tally, which is not ported.
  // season_window_folds_watched_before_next_up_and_caps_rows: tests visible_seasons, which is not ported.
  // season_window_keeps_selection_and_expands: tests visible_seasons, which is not ported.

  it('confirmed threshold and invalid values', () => {
    expect(qualifiesWatched(899, 1000)).toBe(false)
    expect(qualifiesWatched(900, 1000)).toBe(true)
    // `qualifies_watched(true)` (suppressed) is not reachable: the bridge always passes false.
    // i64::MAX is not a JS number; the largest safe integer stands in for it.
    expect(qualifiesWatched(Number.MAX_SAFE_INTEGER, null)).toBe(false)
    expect(qualifiesWatched(-1, null)).toBe(false)
    expect(qualifiesWatched(1, 0)).toBe(false)
    // from_seconds is not ported (the bridge takes milliseconds), so its NaN,
    // infinity, negative and f64::MAX cases do not apply.
    expect(qualifiesWatched(Number.MAX_SAFE_INTEGER, Number.MAX_SAFE_INTEGER)).toBe(true)
  })
})

describe('episode_continuity/mod.rs', () => {
  // neighbours_cross_seasons_and_skip_specials: tests neighbours, which is not ported.
  // no_neighbour_at_the_ends_and_for_specials: tests neighbours, which is not ported.
  // input_order_and_duplicates_do_not_matter: tests neighbours, which is not ported.
  // gaps_and_unlisted_current_use_known_coordinates: tests neighbours, which is not ported.
  // prefetch_is_due_at_eighty_percent_of_a_finite_duration: tests prefetch_due, which is not ported.

  it('counts shape matches next up (next_up half)', () => {
    // neighbours_from_counts is not ported; the next_up values it is compared
    // with are: (3, 1) after the season-1 finale, nothing after the last episode.
    const seasons: Array<[number, number]> = [
      [0, 3],
      [1, 2],
      [2, 0],
      [3, 2],
    ]
    expect(nextUp([m(1, 2, true)], seasons)).toEqual(ep(3, 1))
    expect(nextUp([m(3, 2, true)], seasons)).toBeNull()
  })
})

describe('bridge (core/src/lib.rs)', () => {
  it('watched threshold and next episode', () => {
    expect(qualifiesWatched(900, 1000)).toBe(true)
    expect(qualifiesWatched(899, 1000)).toBe(false)
    // The neighbours half is not ported (neighbours is not part of this API).
  })
})
