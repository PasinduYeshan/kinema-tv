package com.yeshandev.kinematv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private fun e(season: Int, episode: Int) = Episode(season.toUInt(), episode.toUInt())
private fun m(season: Int, episode: Int, watched: Boolean) = Mark(season.toUInt(), episode.toUInt(), watched)
private fun cp(season: Int, episode: Int, updatedAt: Long) = Checkpoint(season.toUInt(), episode.toUInt(), updatedAt)
private fun seasons(vararg counts: Pair<Int, Int>) = counts.map { (s, c) -> SeasonCount(s.toUInt(), c.toUInt()) }
private fun eps(vararg coordinates: Pair<Int, Int>) = coordinates.map { (s, n) -> e(s, n) }
private fun at(positionMs: Long, durationMs: Long?) = PlaybackObservation.of(positionMs, durationMs)!!
private val none = Neighbours(previous = null, next = null)

/** Upstream kinema-core's own tests for the episode and progress rules, run against the port. */
class EpisodesRulesTest {
    // ---- watch_progress ----

    @Test
    fun latestResumeOrdersByRecencyThenCoordinatesAndIgnoresSpecials() {
        assertNull(latestResume(emptyList()))
        assertNull(latestResume(listOf(cp(0, 1, 999))))
        assertEquals(e(1, 2), latestResume(listOf(cp(1, 2, 20), cp(2, 1, 10), cp(0, 9, 999))))
        val tied = listOf(cp(2, 1, 20), cp(1, 9, 20), cp(2, 2, 20))
        assertEquals(e(2, 2), latestResume(tied))
        assertEquals(e(2, 2), latestResume(tied.reversed()))
    }

    @Test
    fun nextUpFollowsLatestWatched() {
        val seasons = seasons(1 to 4)
        assertEquals(e(1, 3), nextUp(listOf(m(1, 1, true), m(1, 2, true), m(1, 3, false), m(1, 4, false)), seasons))
        // A gap before the latest watched episode is not next-up.
        assertEquals(e(1, 3), nextUp(listOf(m(1, 1, false), m(1, 2, true), m(1, 3, false)), seasons))
    }

    @Test
    fun nextUpOrdersAcrossSeasonsRegardlessOfInputOrder() {
        val marks = listOf(m(2, 1, false), m(1, 2, true), m(1, 1, true), m(2, 2, false))
        assertEquals(e(2, 1), nextUp(marks, seasons(1 to 2, 2 to 2)))
    }

    @Test
    fun nextUpIgnoresSpecialsAndHandlesEmptyCases() {
        val seasons = seasons(0 to 2, 1 to 2)
        assertNull(nextUp(emptyList(), seasons))
        // Nothing tracked as watched.
        assertNull(nextUp(listOf(m(1, 1, false), m(1, 2, false)), seasons))
        // Watched special alone, or an unwatched special after, never counts.
        assertNull(nextUp(listOf(m(0, 1, true), m(1, 1, false)), seasons))
        assertNull(nextUp(listOf(m(1, 1, true), m(0, 1, false)), seasons))
    }

    @Test
    fun finishingASeasonContinuesWithTheNextRegularSeason() {
        val seasons = seasons(0 to 3, 1 to 2, 2 to 0, 3 to 5)
        // Last episode of S1 watched; S2 is empty so S3 E1 follows, even with the
        // later seasons' states unknown.
        assertEquals(e(3, 1), nextUp(listOf(m(1, 1, true), m(1, 2, true)), seasons))
        // Known unwatched episodes win over the season-boundary rule.
        assertEquals(e(3, 1), nextUp(listOf(m(1, 1, true), m(1, 2, true), m(3, 1, false)), seasons))
        // Mid-season with unknown followers: nothing is guessed.
        assertNull(nextUp(listOf(m(1, 1, true)), seasons))
        // Unknown season counts never invent a next season.
        assertNull(nextUp(listOf(m(1, 2, true)), emptyList()))
    }

    @Test
    fun everythingWatchedHasNoNextUp() {
        val seasons = seasons(0 to 1, 1 to 2, 2 to 1)
        assertNull(nextUp(listOf(m(1, 1, true), m(1, 2, true), m(2, 1, true)), seasons))
        // Specials after the final season don't revive it.
        assertNull(nextUp(listOf(m(2, 1, true), m(0, 1, false)), seasons))
    }

    @Test
    fun defaultSeasonPrefersChoiceThenNextUpThenFirstRegular() {
        val seasons = seasons(0 to 3, 1 to 10, 2 to 10, 3 to 8)
        assertEquals(1u, defaultSeason(1u, e(3, 2), seasons))
        assertEquals(3u, defaultSeason(null, e(3, 2), seasons))
        assertEquals(1u, defaultSeason(null, null, seasons))
        // Unavailable choices and next-up fall through.
        assertEquals(1u, defaultSeason(9u, e(7, 1), seasons))
        assertEquals(0u, defaultSeason(null, null, seasons(0 to 2)))
        assertNull(defaultSeason(null, null, seasons(1 to 0)))
    }

    @Test
    fun confirmedThresholdAndInvalidValues() {
        assertFalse(at(899, 1000).qualifiesWatched(false))
        val atThreshold = at(900, 1000)
        assertTrue(atThreshold.qualifiesWatched(false))
        assertFalse(atThreshold.qualifiesWatched(true))
        assertFalse(at(Long.MAX_VALUE, null).qualifiesWatched(false))
        assertNull(PlaybackObservation.of(-1, null))
        assertNull(PlaybackObservation.of(1, 0))
        assertTrue(at(Long.MAX_VALUE, Long.MAX_VALUE).qualifiesWatched(false))
    }

    // ---- episode_continuity ----

    @Test
    fun neighboursCrossSeasonsAndSkipSpecials() {
        val eps = eps(2 to 1, 0 to 1, 1 to 2, 1 to 1, 2 to 2, 0 to 2)
        assertEquals(Neighbours(e(1, 1), e(2, 1)), neighboursAmong(eps, e(1, 2)))
        assertEquals(Neighbours(e(1, 2), e(2, 2)), neighboursAmong(eps, e(2, 1)))
    }

    @Test
    fun noNeighbourAtTheEndsAndForSpecials() {
        val eps = eps(1 to 1, 1 to 2, 0 to 1)
        assertNull(neighboursAmong(eps, e(1, 1)).previous)
        assertNull(neighboursAmong(eps, e(1, 2)).next)
        assertEquals(none, neighboursAmong(eps, e(0, 1)))
        assertEquals(none, neighboursAmong(emptyList(), e(1, 1)))
        assertEquals(none, neighboursAmong(eps(1 to 1), e(1, 1)))
    }

    @Test
    fun inputOrderAndDuplicatesDoNotMatter() {
        val a = eps(1 to 1, 1 to 2, 1 to 3, 2 to 1)
        val b = eps(2 to 1, 1 to 3, 1 to 3, 1 to 1, 1 to 2)
        for (current in eps(1 to 1, 1 to 2, 1 to 3, 2 to 1)) {
            assertEquals(neighboursAmong(a, current), neighboursAmong(b, current))
        }
    }

    @Test
    fun gapsAndUnlistedCurrentUseKnownCoordinates() {
        val eps = eps(1 to 1, 1 to 4, 3 to 1)
        assertEquals(Neighbours(e(1, 1), e(1, 4)), neighboursAmong(eps, e(1, 2)))
        assertEquals(e(3, 1), neighboursAmong(eps, e(1, 4)).next)
    }

    @Test
    fun countsShapeMatchesNextUp() {
        val seasons = seasons(0 to 3, 1 to 2, 2 to 0, 3 to 2)
        // Season 2 is empty, so the season-1 finale leads to season 3.
        assertEquals(e(3, 1), neighbours(seasons, e(1, 2)).next)
        assertEquals(e(1, 2), neighbours(seasons, e(3, 1)).previous)
        // nextUp only continues past a season's last episode when it is watched.
        for (watched in eps(1 to 2, 3 to 2)) {
            val marks = listOf(Mark(watched.season, watched.episode, true))
            assertEquals("$watched", nextUp(marks, seasons), neighbours(seasons, watched).next)
        }
    }

    @Test
    fun prefetchIsDueAtEightyPercentOfAFiniteDuration() {
        assertFalse(prefetchDue(at(799, 1000)))
        assertTrue(prefetchDue(at(800, 1000)))
        assertTrue(prefetchDue(at(1000, 1000)))
        assertFalse(prefetchDue(at(10_000_000, null)))
    }

    // ---- the Rust wrapper's own test ----

    @Test
    fun watchedThresholdAndNextEpisode() {
        assertTrue(qualifiesWatched(900, 1000))
        assertFalse(qualifiesWatched(899, 1000))
        assertEquals(e(2, 1), neighbours(seasons(1 to 2, 2 to 3), e(1, 2)).next)
    }

    // ---- the port's own shortcut ----

    /** [neighbours] skips listing every episode; it must agree with upstream's listing. */
    @Test
    fun countsShapeAgreesWithListingEveryEpisode() {
        val random = Random(7)
        repeat(20_000) {
            val seasons = List(random.nextInt(0, 6)) { SeasonCount(random.nextInt(0, 5).toUInt(), random.nextInt(0, 6).toUInt()) }
            val current = Episode(random.nextInt(0, 6).toUInt(), random.nextInt(0, 8).toUInt())
            val listed = seasons
                .filter { it.season > 0u }
                .flatMap { s -> (1u..s.episodes).map { Episode(s.season, it) } }
            assertEquals("$seasons $current", neighboursAmong(listed, current), neighbours(seasons, current))
        }
        // A count of u32::MAX is answered without listing four billion episodes.
        val huge = seasons(1 to -1, 2 to 3)
        assertEquals(Neighbours(e(1, -1), e(2, 2)), neighbours(huge, e(2, 1)))
        assertEquals(Neighbours(e(1, -2), e(2, 1)), neighbours(huge, e(1, -1)))
    }
}
