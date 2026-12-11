package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.providers.MetadataSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A provider that answers from memory; [splitEpisodes] mimics TMDB, which loads them separately. */
private class Fake(
    override val name: String,
    private val detail: TitleDetail?,
    private val splitEpisodes: Boolean = false,
    private val fails: Boolean = false,
) : MetadataSource {
    override val active = true
    val calls = mutableListOf<String>()
    override suspend fun popular(kind: Kind, page: Int) = emptyList<TitleRef>()
    override suspend fun genre(kind: Kind, genre: Genre) = emptyList<TitleRef>()
    override suspend fun search(kind: Kind, query: String) = emptyList<TitleRef>()
    override suspend fun detail(ref: TitleRef, episodes: Boolean): TitleDetail? {
        calls += "detail(episodes=$episodes)"
        if (fails) throw ProviderException.Network()
        val d = detail ?: return null
        return if (splitEpisodes && !episodes) d.copy(episodes = emptyList()) else d
    }
    override suspend fun episodes(ref: TitleRef): List<EpisodeInfo> {
        calls += "episodes"
        return detail?.episodes.orEmpty()
    }
    override suspend fun episodes(ref: TitleRef, seasons: Set<Int>): List<EpisodeInfo> {
        calls += "episodes($seasons)"
        return detail?.episodes.orEmpty().filter { it.season in seasons }
    }
}

class MergeDetailTest {
    private val ref = TitleRef("tt1234567", Kind.Series, "Show")
    private fun ep(s: Int, e: Int) = EpisodeInfo(s, e, "E$e")

    @Test
    fun cinemetaAloneGivesItsPageFirstAndNeedsNoMoreRequests() = runBlocking {
        val cinemeta = Fake("Cinemeta", TitleDetail(ref, description = "story", episodes = listOf(ep(1, 1)), sources = listOf("Cinemeta")))
        val firsts = mutableListOf<TitleDetail>()
        val d = mergeDetail(listOf(cinemeta), ref, "Cinemeta") { firsts += it }
        assertEquals(1, firsts.size)
        assertEquals(listOf(ep(1, 1)), d.episodes)
        assertEquals(listOf("Cinemeta"), d.sources)
        assertEquals(listOf("detail(episodes=false)"), cinemeta.calls)
    }

    @Test
    fun tmdbFillsMissingFieldsWithoutLoadingItsSeasonsWhenCinemetaHasEpisodes() = runBlocking {
        val cinemeta = Fake("Cinemeta", TitleDetail(ref, episodes = listOf(ep(1, 1)), sources = listOf("Cinemeta")))
        val tmdb = Fake("TMDB", TitleDetail(ref, background = "b.jpg", rating = "TMDB 8.0", episodes = listOf(ep(1, 1), ep(1, 2)), sources = listOf("TMDB")), splitEpisodes = true)
        val d = mergeDetail(listOf(cinemeta, tmdb), ref, "Cinemeta")
        assertEquals("b.jpg", d.background)
        assertEquals("TMDB 8.0", d.rating)
        assertEquals(listOf(ep(1, 1)), d.episodes)
        assertEquals(listOf("Cinemeta", "TMDB"), d.sources)
        assertEquals(listOf("detail(episodes=false)"), tmdb.calls)
    }

    @Test
    fun tmdbFirstShowsItsPageBeforeEpisodesAndKeepsItsOwnEpisodes() = runBlocking {
        val tmdb = Fake("TMDB", TitleDetail(ref, episodes = listOf(ep(1, 1), ep(1, 2)), sources = listOf("TMDB")), splitEpisodes = true)
        val cinemeta = Fake("Cinemeta", TitleDetail(ref, episodes = listOf(ep(1, 1)), sources = listOf("Cinemeta")))
        var first: TitleDetail? = null
        val d = mergeDetail(listOf(tmdb, cinemeta), ref, "TMDB") { first = it }
        assertTrue(first!!.episodes.isEmpty())
        assertEquals(listOf(ep(1, 1), ep(1, 2)), d.episodes)
        assertEquals(listOf("detail(episodes=false)", "episodes"), tmdb.calls)
    }

    @Test
    fun askingForOneSeasonLoadsOnlyThatSeason() = runBlocking {
        val tmdb = Fake("TMDB", TitleDetail(ref, episodes = listOf(ep(1, 1), ep(2, 1), ep(2, 2), ep(3, 1)), sources = listOf("TMDB")), splitEpisodes = true)
        val d = mergeDetail(listOf(tmdb), ref, "TMDB", seasons = setOf(2))
        assertEquals(listOf(ep(2, 1), ep(2, 2)), d.episodes)
        assertEquals(listOf("detail(episodes=false)", "episodes([2])"), tmdb.calls)
    }

    @Test
    fun aFailingPrimaryFallsBackToTheNextProvider() = runBlocking {
        val tmdb = Fake("TMDB", null, fails = true)
        val cinemeta = Fake("Cinemeta", TitleDetail(ref, episodes = listOf(ep(1, 1)), sources = listOf("Cinemeta")))
        val d = mergeDetail(listOf(tmdb, cinemeta), ref, "TMDB")
        assertEquals(listOf("Cinemeta"), d.sources)
        assertEquals(listOf(ep(1, 1)), d.episodes)
        assertNull(d.background)
    }

    @Test
    fun noProviderKnowingTheTitleIsAnError() = runBlocking {
        try {
            mergeDetail(listOf(Fake("Cinemeta", null)), ref, "Cinemeta")
            fail("expected an error")
        } catch (e: ProviderException.Service) {
        }
    }

    @Test
    fun bothRatingsShowWithImdbFirstWhicheverProviderLeads() = runBlocking {
        val tmdb = Fake("TMDB", TitleDetail(ref, rating = "TMDB 7.5", sources = listOf("TMDB")))
        val cinemeta = Fake("Cinemeta", TitleDetail(ref, rating = "IMDb 7.8", sources = listOf("Cinemeta")))
        assertEquals("IMDb 7.8 · TMDB 7.5", mergeDetail(listOf(tmdb, cinemeta), ref, "TMDB").rating)
        assertEquals("IMDb 7.8 · TMDB 7.5", mergeDetail(listOf(cinemeta, tmdb), ref, "Cinemeta").rating)
        assertEquals("IMDb 7.8", joinRatings(null, "IMDb 7.8", "IMDb 7.8"))
        assertEquals(null, joinRatings(null, null))
    }
}
