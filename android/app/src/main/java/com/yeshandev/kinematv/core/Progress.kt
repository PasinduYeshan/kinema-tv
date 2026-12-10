// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import java.math.BigInteger
import java.util.TreeMap

// Watched-progress rules for series (upstream `watch_progress`). Inputs are only
// what the caller actually knows: an episode whose state is unknown must be
// left out of the marks, never reported as unwatched.

/** `(season, episode)` order, as Rust compares `(u32, u32)` tuples. */
internal val episodeOrder: Comparator<Episode> = compareBy<Episode>({ it.season }, { it.episode })

/**
 * The first unwatched regular episode after the latest watched one, ordered by
 * (season, episode). Specials (season 0) are ignored. When the latest watched
 * episode is the last of its season, next-up is the next regular season's first
 * episode. Null when nothing is tracked as watched, or when everything is
 * watched (the latest watched episode ends the final season).
 */
internal fun nextUp(marks: List<Mark>, seasons: List<SeasonCount>): Episode? {
    // A later mark for the same episode replaces an earlier one, as in a BTreeMap.
    val ordered = TreeMap<Episode, Boolean>(episodeOrder)
    for (m in marks) if (m.season > 0u) ordered[Episode(m.season, m.episode)] = m.watched
    val latest = ordered.descendingMap().entries.firstOrNull { it.value }?.key ?: return null
    val knownAfter = ordered.tailMap(latest, false).entries.firstOrNull { !it.value }?.key
    if (knownAfter != null) return knownAfter
    // The first entry for a season counts; a missing season has no episodes.
    val count = seasons.firstOrNull { it.season == latest.season }?.episodes ?: 0u
    if (latest.episode < count || count == 0u) {
        // More episodes follow in this season but their state is not known.
        return null
    }
    return seasons
        .filter { it.season > latest.season && it.episodes > 0u }
        .minOfOrNull { it.season }
        ?.let { Episode(it, 1u) }
}

/**
 * The most recently resumed incomplete regular episode, preferred over
 * [nextUp]. Callers supply only known-unwatched, positive-position checkpoints.
 * Specials never displace next-up. Timestamp ties prefer later coordinates,
 * independent of input order. Null means fall back to [nextUp].
 */
internal fun latestResume(checkpoints: List<Checkpoint>): Episode? =
    checkpoints
        .filter { it.season > 0u }
        // Rust's max_by_key keeps the last of equal keys and this the first, but
        // equal keys here are the same episode, so the answer is the same.
        .maxWithOrNull(compareBy<Checkpoint>({ it.updatedAt }, { it.season }, { it.episode }))
        ?.let { Episode(it.season, it.episode) }

/**
 * A confirmed observation in integer milliseconds: a position of at least zero
 * and a positive duration, or none when the duration is unknown.
 */
internal class PlaybackObservation private constructor(val positionMs: Long, val durationMs: Long?) {
    /** At or past 90% of a known duration, unless [suppressed]. */
    fun qualifiesWatched(suppressed: Boolean): Boolean {
        val duration = durationMs ?: return false
        return !suppressed && wide(positionMs) * BigInteger.TEN >= wide(duration) * BigInteger.valueOf(9)
    }

    companion object {
        /** Null for a negative position or a duration that is not positive. */
        fun of(positionMs: Long, durationMs: Long?): PlaybackObservation? =
            if (positionMs >= 0 && (durationMs == null || durationMs > 0)) {
                PlaybackObservation(positionMs, durationMs)
            } else {
                null
            }
    }
}

/** Upstream compares these products as i128, so they can't overflow. */
internal fun wide(value: Long): BigInteger = BigInteger.valueOf(value)
