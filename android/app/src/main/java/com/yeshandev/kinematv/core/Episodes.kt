// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import java.math.BigInteger
import java.util.TreeSet

/**
 * Regular episodes either side of `current` (specials have none).
 *
 * A season holds episodes `1..=count`, so the episode after a season's last is
 * the first of the next regular season with episodes, matching [nextUp]. Order
 * is by (season, episode) and does not depend on the order of [seasons] or on
 * duplicates; [current] need not be one of the episodes.
 *
 * Upstream lists every episode and hands them to [neighboursAmong]. This takes
 * the closest episode each season offers instead, which gives the same answer
 * without building a list as long as a season's (possibly huge) count.
 */
fun neighbours(seasons: List<SeasonCount>, current: Episode): Neighbours {
    if (current.season == 0u) return Neighbours(previous = null, next = null)
    var previous: Episode? = null
    var next: Episode? = null
    for ((season, count) in seasons) {
        if (season == 0u || count == 0u) continue
        val before = when {
            season < current.season -> Episode(season, count)
            season == current.season && current.episode > 1u -> Episode(season, minOf(count, current.episode - 1u))
            else -> null
        }
        val after = when {
            season > current.season -> Episode(season, 1u)
            season == current.season && current.episode < count -> Episode(season, current.episode + 1u)
            else -> null
        }
        if (before != null && (previous == null || episodeOrder.compare(before, previous) > 0)) previous = before
        if (after != null && (next == null || episodeOrder.compare(after, next) < 0)) next = after
    }
    return Neighbours(previous, next)
}

/**
 * Neighbours of [current] among known episodes (upstream `neighbours`).
 * Specials (season 0) neither are neighbours nor have them. Order is by
 * (season, episode) across season boundaries and does not depend on input order
 * or duplicates; [current] need not be in [episodes].
 */
internal fun neighboursAmong(episodes: List<Episode>, current: Episode): Neighbours {
    if (current.season == 0u) return Neighbours(previous = null, next = null)
    val regular = episodes.filterTo(TreeSet(episodeOrder)) { it.season > 0u }
    return Neighbours(previous = regular.lower(current), next = regular.higher(current))
}

/**
 * The episode to offer on a series page: the latest unfinished one if any,
 * otherwise the first unwatched after the latest watched one.
 */
fun continueEpisode(marks: List<Mark>, checkpoints: List<Checkpoint>, seasons: List<SeasonCount>): Episode? =
    latestResume(checkpoints) ?: nextUp(marks, seasons)

/**
 * Season to open: an explicit choice, else the continue season, else the first.
 * A season is available only when it has episodes. Without a usable choice or
 * continue season it is the first regular season, else the first season at all
 * (specials only).
 */
fun defaultSeason(chosen: UInt?, continueAt: Episode?, seasons: List<SeasonCount>): UInt? {
    fun available(n: UInt) = seasons.any { it.season == n && it.episodes > 0u }
    return chosen?.takeIf(::available)
        ?: continueAt?.season?.takeIf(::available)
        ?: seasons.filter { it.season > 0u && it.episodes > 0u }.minOfOrNull { it.season }
        ?: seasons.filter { it.episodes > 0u }.minOfOrNull { it.season }
}

/** True at 90% of a known duration. */
fun qualifiesWatched(positionMs: Long, durationMs: Long?): Boolean =
    PlaybackObservation.of(positionMs, durationMs)?.qualifiesWatched(suppressed = false) ?: false

/** True at 80% of a known duration: time to resolve the next episode. */
fun prefetchDue(positionMs: Long, durationMs: Long?): Boolean =
    PlaybackObservation.of(positionMs, durationMs)?.let { prefetchDue(it) } ?: false

/** Percent of a known duration after which the next episode may be resolved ahead of time. */
internal const val PREFETCH_PERCENT = 80L

/** At or past [PREFETCH_PERCENT] of a known duration; an unknown one never triggers it. */
internal fun prefetchDue(observation: PlaybackObservation): Boolean {
    val duration = observation.durationMs ?: return false
    return wide(observation.positionMs) * BigInteger.valueOf(100) >= wide(duration) * BigInteger.valueOf(PREFETCH_PERCENT)
}
