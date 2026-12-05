package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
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

    private fun ref(id: String) = com.yeshandev.kinematv.model.TitleRef(id, com.yeshandev.kinematv.model.Kind.Series, "Show $id")

    @Test fun continueWatchingLeavesOutHiddenTitles() {
        val withTitles = data.copy(recent = listOf(ref("tt1"), ref("tt10"), ref("tt2")))
        assertEquals(listOf("tt10", "tt1", "tt2"), withTitles.continueWatching().map { it.id })
        val hidden = withTitles.copy(hiddenFromContinue = setOf("tt1"))
        assertEquals(listOf("tt10", "tt2"), hidden.continueWatching().map { it.id })
        // The progress stays, so the title still resumes where it was.
        assertEquals("S1 E3", hidden.resumePoint("tt1")!!.episodeLabel)
    }

    @Test fun continueWatchingFindsTitlesFromTheHistory() {
        val d = data.copy(history = listOf(HistoryEntry(ref("tt2"), at = 5)))
        assertEquals(listOf("tt2"), d.continueWatching().map { it.id })
    }

    @Test fun historyJoinsAfterAMinuteOrWhenFinished() {
        val empty = LibraryData()
        assertTrue(empty.historyAfterPlaying(ref("a"), 1, 1, 59_000, watched = false, now = 1).isEmpty())
        assertEquals(1, empty.historyAfterPlaying(ref("a"), 1, 1, 60_000, watched = false, now = 1).size)
        assertEquals(1, empty.historyAfterPlaying(ref("a"), null, null, 0, watched = true, now = 1).size)
    }

    @Test fun replayingMovesTheEntryToTheTop() {
        var d = LibraryData()
        d = d.copy(history = d.historyAfterPlaying(ref("a"), 1, 1, 70_000, false, now = 1))
        d = d.copy(history = d.historyAfterPlaying(ref("b"), null, null, 70_000, false, now = 2))
        d = d.copy(history = d.historyAfterPlaying(ref("a"), 1, 2, 70_000, false, now = 3))
        // An entry already listed is updated even at the start of a replay.
        d = d.copy(history = d.historyAfterPlaying(ref("a"), 1, 1, 1_000, false, now = 4))
        assertEquals(listOf("a:1:1@4", "a:1:2@3", "b:null:null@2"), d.history.map { "${it.title.id}:${it.season}:${it.episode}@${it.at}" })
    }

    @Test fun historyIsCapped() {
        var d = LibraryData()
        repeat(HISTORY_MAX + 5) { d = d.copy(history = d.historyAfterPlaying(ref("t$it"), null, null, 0, true, now = it.toLong())) }
        assertEquals(HISTORY_MAX, d.history.size)
        assertEquals("t${HISTORY_MAX + 4}", d.history.first().title.id)
    }

    @Test fun historyStatusSaysWatchedOrTimeLeft() {
        assertEquals("Watched", data.historyStatus(HistoryEntry(ref("tt1"), 1, 2, at = 0)))
        assertEquals("20 min left", data.historyStatus(HistoryEntry(ref("tt1"), 1, 3, at = 0)))
        assertNull(data.historyStatus(HistoryEntry(ref("tt9"), at = 0)))
    }

    @Test fun historyDaysReadNaturally() {
        val utc = TimeZone.getTimeZone("UTC")
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = utc }
        val now = format.parse("2026-12-05 10:00")!!.time
        assertEquals("Today", historyDay(format.parse("2026-12-05 00:10")!!.time, now, utc))
        assertEquals("Yesterday", historyDay(format.parse("2026-12-04 23:50")!!.time, now, utc))
        assertEquals("Wednesday 2 December", historyDay(format.parse("2026-12-02 12:00")!!.time, now, utc))
        assertEquals("31 December 2025", historyDay(format.parse("2025-12-31 12:00")!!.time, now, utc))
        assertEquals("21:40", historyTime(format.parse("2026-12-05 21:40")!!.time, utc, Locale.UK))
    }

    @Test fun aFirstHistoryComesFromSavedProgress() {
        val d = data.copy(recent = listOf(ref("tt1"), ref("tt2")))
        // tt1:1:4 was only marked watched, tt10 has no saved name, tt1:1:2 ran under a minute but finished.
        assertEquals(listOf("tt1:1:3", "tt1:1:2", "tt2:null:null"), d.seededHistory().map { "${it.title.id}:${it.season}:${it.episode}" })
    }
}

class TraktMarksTest {
    private val show = TitleRef("tt2", Kind.Series, "Show")

    @Test
    fun traktMarksShowWithoutBeingSaved() {
        val data = LibraryData(traktWatched = mapOf("tt2:1:1" to 100L))
        assertEquals(true, data.entry("tt2", 1, 1)?.watched)
        assertEquals(true, data.lastPlayed("tt2")?.watched)
        // Only what was played here is written; the marks and the views over them stay in memory.
        val saved = json.encodeToString(LibraryData.serializer(), data)
        listOf("traktWatched", "effective", "byTitle").forEach { assertFalse(saved.contains(it)) }
        assertEquals(LibraryData(), json.decodeFromString(LibraryData.serializer(), saved))
    }

    @Test
    fun aNewerPlaybackHereWins() {
        val rewatching = Progress(positionMs = 600_000, durationMs = 2_400_000, updatedAt = 200L)
        val data = LibraryData(
            titles = listOf(SavedTitle(show, 0)),
            progress = mapOf("tt2:1:1" to rewatching),
            traktWatched = mapOf("tt2:1:1" to 100L),
        )
        assertEquals(false, data.entry("tt2", 1, 1)?.watched)
        assertEquals(listOf(show), data.continueWatching())
    }

    @Test
    fun aNewerTraktMarkFinishesAnOlderPlayback() {
        val old = Progress(positionMs = 600_000, durationMs = 2_400_000, updatedAt = 100L)
        val data = LibraryData(
            titles = listOf(SavedTitle(show, 0)),
            progress = mapOf("tt2:1:1" to old),
            traktWatched = mapOf("tt2:1:1" to 200L),
        )
        assertEquals(true, data.entry("tt2", 1, 1)?.watched)
        assertEquals(emptyList<TitleRef>(), data.continueWatching())
    }

    @Test
    fun unmarkedHereStaysUnmarked() {
        val unmarked = Progress(positionMs = 0, watched = false, updatedAt = 300L)
        val data = LibraryData(progress = mapOf("tt2:1:1" to unmarked), traktWatched = mapOf("tt2:1:1" to 200L))
        assertEquals(false, data.entry("tt2", 1, 1)?.watched)
    }

    @Test
    fun withoutTraktTheProgressIsUsedAsIs() {
        val local = mapOf("tt1" to Progress(positionMs = 5, updatedAt = 1))
        assertTrue(mergeWatched(local, emptyMap()) === local)
    }
}
