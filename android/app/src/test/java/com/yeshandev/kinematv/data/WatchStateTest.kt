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
            "tt1:1:3" to p(600_000, 1_800_000, at = 35),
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
        val d = data.copy(progress = data.progress + ("tt1:1:5" to p(1_000, 2_000, watched = true, at = 50)))
        assertEquals(5, d.lastPlayed("tt1")!!.episode)
        assertTrue(d.lastPlayed("tt1")!!.watched)
    }

    @Test fun anEpisodePausedBeforeALaterOneWasFinishedNoLongerResumes() {
        // S1 E1 paused, then the rest of season 1 watched to the end.
        val d = LibraryData(
            recent = listOf(ref("tt5")),
            progress = mapOf(
                "tt5:1:1" to p(300_000, 3_600_000, at = 10),
                "tt5:1:3" to p(3_600_000, 3_600_000, watched = true, at = 20),
                "tt5:1:10" to p(3_500_000, 3_600_000, watched = true, at = 90),
            ),
        )
        assertNull(d.resumePoint("tt5"))
        assertTrue(d.continueWatching().isEmpty())
        assertFalse(d.resumable("tt5", d.entry("tt5", 1, 1)!!))
        // Played again after that, it resumes.
        val again = d.copy(progress = d.progress + ("tt5:1:1" to p(400_000, 3_600_000, at = 100)))
        assertEquals("S1 E1", again.resumePoint("tt5")!!.episodeLabel)
        assertEquals(listOf("tt5"), again.continueWatching().map { it.id })
        assertTrue(again.resumable("tt5", again.entry("tt5", 1, 1)!!))
    }

    @Test fun markingALaterEpisodeWatchedLeavesAnEarlierPauseBehind() {
        val d = data.copy(progress = data.progress + ("tt1:1:6" to p(0, null, watched = true, at = 40)))
        assertNull(d.resumePoint("tt1"))
        assertEquals("S1 E3", data.resumePoint("tt1")!!.episodeLabel)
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

    // Titles found through TMDB have IDs with colons of their own; progress keys add ":season:episode" after them.
    private val tmdbMovie = TitleRef("tmdb:movie:550", Kind.Movie, "A film")
    private val tmdbShow = TitleRef("tmdb:series:1399", Kind.Series, "A show")
    private val tmdbData = LibraryData(
        titles = listOf(SavedTitle(tmdbMovie, 1), SavedTitle(tmdbShow, 1), SavedTitle(TitleRef("tt2", Kind.Movie, "Old"), 1)),
        progress = mapOf(
            progressKey(tmdbMovie.id) to p(1_200_000, 6_000_000, at = 40),
            progressKey(tmdbShow.id, 2, 4) to p(1_000, 2_000, watched = true, at = 50),
            progressKey(tmdbShow.id, 2, 5) to p(900_000, 3_600_000, at = 75),
            progressKey(tmdbShow.id, 2, 6) to p(0, null, watched = true, at = 70),
            "tt2" to p(3_000_000, 9_000_000, at = 5),
        ),
    )

    @Test fun continueWatchingKeepsTmdbTitlesWhole() {
        assertEquals(listOf("tmdb:series:1399", "tmdb:movie:550", "tt2"), tmdbData.continueWatching().map { it.id })
        val hidden = tmdbData.copy(hiddenFromContinue = setOf("tmdb:movie:550"))
        assertEquals(listOf("tmdb:series:1399", "tt2"), hidden.continueWatching().map { it.id })
    }

    @Test fun resumePointOfATmdbMovieAndEpisode() {
        val movie = tmdbData.resumePoint("tmdb:movie:550")!!
        assertNull(movie.episodeLabel)
        assertEquals(1_200_000L, movie.positionMs)
        val episode = tmdbData.resumePoint("tmdb:series:1399")!!
        assertEquals("S2 E5", episode.episodeLabel)
        assertEquals(0.25f, episode.fraction!!, 0.001f)
        assertNull(tmdbData.resumePoint("tmdb:movie:551"))
        assertNull(tmdbData.resumePoint("tmdb"))
    }

    @Test fun lastPlayedOfATmdbMovieAndEpisode() {
        assertNull(tmdbData.lastPlayed("tmdb:movie:550")!!.episode)
        val d = tmdbData.copy(progress = tmdbData.progress + (progressKey(tmdbShow.id, 2, 6) to p(0, null, watched = true, at = 80)))
        val episode = d.lastPlayed("tmdb:series:1399")!!
        assertEquals(2, episode.season)
        assertEquals(6, episode.episode)
        assertTrue(episode.watched)
    }

    @Test fun seededHistoryKeepsTmdbTitlesWhole() {
        assertEquals(
            listOf("tmdb:series:1399:2:5", "tmdb:series:1399:2:4", "tmdb:movie:550:null:null", "tt2:null:null"),
            tmdbData.seededHistory().map { "${it.title.id}:${it.season}:${it.episode}" },
        )
    }

    @Test fun progressKeysSplitBackIntoTheirParts() {
        assertEquals(ProgressKeyParts("tt1", 1, 3), parseProgressKey(progressKey("tt1", 1, 3)))
        assertEquals(ProgressKeyParts("tt2"), parseProgressKey(progressKey("tt2")))
        assertEquals(ProgressKeyParts("tmdb:movie:550"), parseProgressKey(progressKey("tmdb:movie:550")))
        assertEquals(ProgressKeyParts("tmdb:series:1399", 10, 12), parseProgressKey(progressKey("tmdb:series:1399", 10, 12)))
        assertEquals(ProgressKeyParts("tmdb:series:1399"), parseProgressKey(progressKey("tmdb:series:1399")))
    }
}

class LibraryViewsTest {
    @Test
    fun theTitleIndexIsNotSaved() {
        val data = LibraryData(progress = mapOf("tt2:1:1" to Progress(positionMs = 5, updatedAt = 1)))
        assertEquals(5L, data.entry("tt2", 1, 1)?.positionMs)
        assertEquals(1, data.byTitle["tt2"]?.size)
        val saved = json.encodeToString(LibraryData.serializer(), data)
        assertFalse(saved.contains("byTitle"))
        assertEquals(data, json.decodeFromString(LibraryData.serializer(), saved))
    }
}
