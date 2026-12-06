package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueShareTest {
    private val show = TitleRef("tt0903747", Kind.Series, "A show", poster = "https://img/p.jpg", year = "2008")
    private val movie = TitleRef("tt0017136", Kind.Movie, "A movie")

    private val data = LibraryData(
        progress = mapOf(
            "tt0903747:2:3" to Progress(600_000, 2_400_000, watched = false, updatedAt = 50),
            "tt0903747:2:2" to Progress(2_300_000, 2_400_000, watched = true, updatedAt = 40),
            "tt0017136" to Progress(60_000, 6_000_000, watched = false, updatedAt = 70),
        ),
        recent = listOf(movie, show),
    )

    @Test fun rowsAreNewestFirstWithTheEpisodeToResume() {
        val rows = data.continueRows()
        assertEquals(listOf("tt0017136", "tt0903747"), rows.map { it.title.id })
        val episode = rows[1]
        assertEquals(2, episode.season)
        assertEquals(3, episode.episode)
        assertEquals(600_000L, episode.positionMs)
        assertEquals(2_400_000L, episode.durationMs)
        assertEquals(50L, episode.updatedAt)
        assertEquals("kinema://play/tt0903747?kind=series&s=2&e=3", episode.link)
    }

    @Test fun onlyImdbTitlesGetABackdrop() {
        val rows = data.continueRows()
        assertEquals("https://images.metahub.space/background/medium/tt0903747/img", rows[1].backdrop)
        val other = LibraryData(progress = mapOf("kitsu42" to Progress(1, 10, updatedAt = 1)), recent = listOf(TitleRef("kitsu42", Kind.Series, "Other")))
        assertNull(other.continueRows().single().backdrop)
    }

    @Test fun hiddenTitlesAreLeftOut() {
        assertEquals(listOf("tt0017136"), data.copy(hiddenFromContinue = setOf("tt0903747")).continueRows().map { it.title.id })
    }

    @Test fun aLinkReadsBackAsItWasWritten() {
        val series = ResumeLink("tt0903747", Kind.Series, 2, 3)
        assertEquals(series, ResumeLink.parse(series.toString()))
        val film = ResumeLink("tmdb:movie:123", Kind.Movie)
        assertEquals("kinema://play/tmdb%3Amovie%3A123?kind=movie", film.toString())
        assertEquals(film, ResumeLink.parse(film.toString()))
    }

    @Test fun otherLinksAreRefused() {
        assertNull(ResumeLink.parse(null))
        assertNull(ResumeLink.parse("https://play/tt1?kind=movie"))
        assertNull(ResumeLink.parse("kinema://other/tt1?kind=movie"))
        assertNull(ResumeLink.parse("kinema://play/tt1"))
        assertNull(ResumeLink.parse("kinema://play/tt1?kind=game"))
        assertNull(ResumeLink.parse("kinema://play/?kind=movie"))
        assertNull(ResumeLink.parse("kinema://play/a/b?kind=movie"))
    }

    @Test fun aSeriesLinkWithoutAnEpisodeOpensTheTitle() {
        assertEquals(ResumeLink("tt1", Kind.Series), ResumeLink.parse("kinema://play/tt1?kind=series&s=x"))
    }

    @Test fun titlesAreFoundAnywhereTheLibraryKnowsThem() {
        assertEquals(show, data.knownTitle("tt0903747"))
        assertNull(data.knownTitle("tt9"))
    }
}
