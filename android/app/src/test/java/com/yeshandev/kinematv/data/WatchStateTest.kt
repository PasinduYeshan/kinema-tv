package com.yeshandev.kinematv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class WatchStateTest {
    private fun p(pos: Long, dur: Long?, watched: Boolean = false, at: Long) = Progress(pos, dur, watched, at)

    private val data = LibraryData(
        progress = mapOf(
            "tt1:1:2" to p(1_000, 2_000, watched = true, at = 10),
            "tt1:1:3" to p(600_000, 1_800_000, at = 20),
            "tt1:1:4" to p(0, null, watched = true, at = 30),
            "tt10" to p(5_000, 10_000, at = 99),
            "tt2" to p(3_000_000, 9_000_000, at = 5),
        ),
    )

    @Test fun resumeIsTheLatestUnfinishedEpisodeOfThatTitleOnly() {
        val r = data.resumePoint("tt1")!!
        assertEquals("S1 E3", r.episodeLabel)
        assertEquals(1f / 3, r.fraction!!, 0.001f)
        assertEquals(1_200_000L, r.leftMs)
        assertNull(data.resumePoint("tt3"))
    }

    @Test fun lastPlayedCountsFinishedEpisodes() {
        assertEquals(4, data.lastPlayed("tt1")!!.episode)
        assertTrue(data.lastPlayed("tt1")!!.watched)
    }

    @Test fun aMovieHasNoEpisodeLabel() {
        val r = data.resumePoint("tt2")!!
        assertNull(r.episodeLabel)
        assertEquals("1 h 40 min left", timeLeft(r.leftMs!!))
    }

    @Test fun timeLeftRoundsUpToTheMinute() {
        assertEquals("Under a minute left", timeLeft(59_000))
        assertEquals("2 min left", timeLeft(61_000))
        assertEquals("19 min left", timeLeft(19 * 60_000L))
        assertEquals("1 h left", timeLeft(60 * 60_000L))
        assertEquals("1 h 48 min left", timeLeft(108 * 60_000L))
    }

    @Test fun recentReleasesAreTheLastTwoWeeksUpToToday() {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = format.parse("2026-12-04")!!.time + 3_600_000
        assertTrue(releasedRecently("2026-12-04", now))
        assertTrue(releasedRecently("2026-11-20T00:00:00.000Z", now))
        assertFalse(releasedRecently("2026-11-19", now))
        assertFalse(releasedRecently("2026-12-05", now))
        assertFalse(releasedRecently(null, now))
        assertFalse(releasedRecently("soon", now))
    }
}
