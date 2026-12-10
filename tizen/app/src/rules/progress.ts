// Port of the bridge's continue_episode, default_season and qualifies_watched
// (core/src/lib.rs) over kinema-core watch_progress.rs.

export interface Episode {
  season: number
  episode: number
}

export interface SeasonCount {
  season: number
  episodes: number
}

/** One episode with a known watched state. Unknown episodes are left out. */
export interface Mark {
  season: number
  episode: number
  watched: boolean
}

/** A known-unwatched episode with a positive resume position. */
export interface Checkpoint {
  season: number
  episode: number
  updatedAt: number
}

/**
 * The episode to offer on a series page: the latest unfinished one if any,
 * otherwise the first unwatched after the latest watched one.
 */
export function continueEpisode(marks: Mark[], checkpoints: Checkpoint[], seasons: SeasonCount[]): Episode | null {
  return latestResume(checkpoints) ?? nextUp(marks, seasons)
}

/** Season to open: an explicit choice, else the continue season, else the first. */
export function defaultSeason(chosen: number | null, continueAt: Episode | null, seasons: SeasonCount[]): number | null {
  const available = (n: number): boolean => seasons.some((s) => s.season === n && s.episodes > 0)
  if (chosen !== null && available(chosen)) return chosen
  if (continueAt !== null && available(continueAt.season)) return continueAt.season
  return min(seasons.filter((s) => s.season > 0 && s.episodes > 0)) ?? min(seasons.filter((s) => s.episodes > 0))
}

const min = (seasons: SeasonCount[]): number | null =>
  seasons.reduce<number | null>((low, s) => (low === null || s.season < low ? s.season : low), null)

/** True at 90% of a known duration. */
export function qualifiesWatched(positionMs: number, durationMs: number | null): boolean {
  // PlaybackObservation::new rejects a negative position or a non-positive duration.
  if (positionMs < 0 || (durationMs !== null && durationMs <= 0)) return false
  // Rust compares in i128; doubles are exact here for any position below
  // 2^53 / 10 ms (about 28,000 years).
  return durationMs !== null && positionMs * 10 >= durationMs * 9
}

const compareEpisodes = (a: Episode, b: Episode): number => a.season - b.season || a.episode - b.episode

/**
 * The most recently resumed regular episode. Specials never displace next-up.
 * Timestamp ties prefer later coordinates, independent of input order.
 */
function latestResume(checkpoints: Checkpoint[]): Episode | null {
  let best: Checkpoint | null = null
  for (const c of checkpoints) {
    if (!(c.season > 0)) continue
    if (best === null || c.updatedAt > best.updatedAt || (c.updatedAt === best.updatedAt && compareEpisodes(c, best) >= 0)) best = c
  }
  return best === null ? null : { season: best.season, episode: best.episode }
}

/**
 * The first unwatched regular episode after the latest watched one, ordered by
 * (season, episode). Specials (season 0) are ignored. When the latest watched
 * episode is the last of its season, next-up is the next regular season's first
 * episode. `null` when nothing is tracked as watched, or when everything is
 * watched (the latest watched episode ends the final season).
 */
function nextUp(marks: Mark[], seasons: SeasonCount[]): Episode | null {
  // A BTreeMap in Rust: a later mark for the same episode replaces an earlier one.
  const byEpisode = new Map<string, Mark>()
  for (const m of marks) {
    if (m.season > 0) byEpisode.set(`${m.season}:${m.episode}`, m)
  }
  const ordered = [...byEpisode.values()].sort(compareEpisodes)
  let latestAt = -1
  for (let i = ordered.length - 1; i >= 0; i--) {
    if (ordered[i]?.watched) {
      latestAt = i
      break
    }
  }
  const latest = ordered[latestAt]
  if (latest === undefined) return null
  const knownAfter = ordered.slice(latestAt + 1).find((m) => !m.watched)
  if (knownAfter !== undefined) return { season: knownAfter.season, episode: knownAfter.episode }
  const countOf = (season: number): number => seasons.find((s) => s.season === season)?.episodes ?? 0
  if (latest.episode < countOf(latest.season) || countOf(latest.season) === 0) {
    // More episodes follow in this season but their state is not known.
    return null
  }
  const next = min(seasons.filter((s) => s.season > latest.season && s.episodes > 0))
  return next === null ? null : { season: next, episode: 1 }
}
