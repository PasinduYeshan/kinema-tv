package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.MinRating
import com.yeshandev.kinematv.model.Origin
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.Years
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FindTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer()
        server.start()
    }

    @After fun stop() = server.close()

    private fun reply(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    @Test
    fun tmdbAsksDiscoverForEveryFilterAndGivesTheCountAndScores() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        reply(
            """{"total_pages":3,"total_results":1240,"results":[
              {"id":1,"title":"One","release_date":"2014-05-01","vote_average":7.6,"vote_count":900},
              {"id":2,"title":"Two","release_date":"2015-01-01","vote_average":0,"vote_count":0}
            ]}""",
        )
        val filters = Filters(Genre.Crime, Years.Y2010s, MinRating.Seven, Origin.Korean)
        val page = tmdb.find(Kind.Movie, filters, Sort.TopRated, 1)
        assertEquals(1240, page.total)
        assertTrue(page.more)
        assertEquals(listOf("TMDB 7.6", null), page.items.map { it.score?.label })
        val url = server.takeRequest().url
        assertEquals("/discover/movie", url.encodedPath)
        assertEquals("80", url.queryParameter("with_genres"))
        assertEquals("ko", url.queryParameter("with_original_language"))
        assertNull(url.queryParameter("with_origin_country"))
        assertEquals("2010-01-01", url.queryParameter("primary_release_date.gte"))
        assertEquals("2019-12-31", url.queryParameter("primary_release_date.lte"))
        assertEquals("7", url.queryParameter("vote_average.gte"))
        assertEquals("vote_average.desc", url.queryParameter("sort_by"))
        // Top rated asks for more votes than the rating filter does; the larger wins.
        assertEquals("500", url.queryParameter("vote_count.gte"))
    }

    @Test
    fun tmdbNewestNeverListsTitlesNotOutYetAndShowsUseFirstAirDates() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        reply("""{"total_pages":1,"results":[]}""")
        tmdb.find(Kind.Series, Filters(years = Years.Before1980, origin = Origin.India), Sort.Newest, 1)
        val url = server.takeRequest().url
        assertEquals("/discover/tv", url.encodedPath)
        assertEquals("IN", url.queryParameter("with_origin_country"))
        assertNull(url.queryParameter("first_air_date.gte"))
        assertEquals("1979-12-31", url.queryParameter("first_air_date.lte"))
        assertEquals("10", url.queryParameter("vote_count.gte"))
    }

    @Test
    fun aNarrowTopRatedListAsksForFewerVotesAndKeepsThatFloorForLaterPages() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        val tamil = Filters(years = Years.Y2020s, origin = Origin.Tamil)
        reply("""{"total_pages":0,"total_results":0,"results":[]}""")
        reply("""{"total_pages":1,"total_results":4,"results":[]}""")
        reply("""{"total_pages":2,"total_results":31,"results":[{"id":1,"title":"One","vote_average":8.1,"vote_count":40}]}""")
        val first = tmdb.find(Kind.Movie, tamil, Sort.TopRated, 1)
        assertEquals(31, first.total)
        assertEquals(listOf("500", "100", "20"), (1..3).map { server.takeRequest().url.queryParameter("vote_count.gte") })

        reply("""{"total_pages":2,"total_results":31,"results":[]}""")
        tmdb.find(Kind.Movie, tamil, Sort.TopRated, 2)
        assertEquals("20", server.takeRequest().url.queryParameter("vote_count.gte"))
    }

    @Test
    fun tmdbCanFindOnlyWithAKeyAndAGenreItHas() {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        assertTrue(tmdb.canFind(Kind.Movie, Filters(genre = Genre.Thriller, rating = MinRating.Eight), Sort.Newest))
        assertFalse(tmdb.canFind(Kind.Series, Filters(genre = Genre.Thriller), Sort.Popular))
        assertFalse(Tmdb({ null }, server.url("/")).canFind(Kind.Movie, Filters(), Sort.Popular))
    }

    @Test
    fun cinemetaListsAGenreOrEverythingByPopularityOnly() {
        // Its client only talks to Cinemeta's own HTTPS hosts, so only what it can list is checked here.
        val cinemeta = Cinemeta()
        assertTrue(cinemeta.canFind(Kind.Movie, Filters(genre = Genre.Crime), Sort.Popular))
        assertTrue(cinemeta.canFind(Kind.Series, Filters(), Sort.Popular))
        assertFalse(cinemeta.canFind(Kind.Movie, Filters(years = Years.Y2020s), Sort.Popular))
        assertFalse(cinemeta.canFind(Kind.Movie, Filters(), Sort.TopRated))
        assertFalse(cinemeta.canFind(Kind.Movie, Filters(genre = Genre.Reality), Sort.Popular))
    }
}
