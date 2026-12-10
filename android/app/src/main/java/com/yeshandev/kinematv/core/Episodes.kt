// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

/** Regular episodes either side of `current` (specials have none). */
fun neighbours(seasons: List<SeasonCount>, current: Episode): Neighbours = TODO()

/**
 * The episode to offer on a series page: the latest unfinished one if any,
 * otherwise the first unwatched after the latest watched one.
 */
fun continueEpisode(marks: List<Mark>, checkpoints: List<Checkpoint>, seasons: List<SeasonCount>): Episode? = TODO()

/** Season to open: an explicit choice, else the continue season, else the first. */
fun defaultSeason(chosen: UInt?, continueAt: Episode?, seasons: List<SeasonCount>): UInt? = TODO()

/** True at 90% of a known duration. */
fun qualifiesWatched(positionMs: Long, durationMs: Long?): Boolean = TODO()

/** True at 80% of a known duration: time to resolve the next episode. */
fun prefetchDue(positionMs: Long, durationMs: Long?): Boolean = TODO()
