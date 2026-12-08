package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TmdbDetailTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer()
        server.start()
    }

    @After fun stop() = server.close()

    private fun reply(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    private val show = """{"id":7,"name":"Show","imdb_id":null,"external_ids":{"imdb_id":"tt1234567"},
        "seasons":[{"season_number":1,"episode_count":2},{"season_number":2,"episode_count":1},{"season_number":3,"episode_count":0}]}"""

    @Test
    fun detailWithoutEpisodesIsOneRequestAndEpisodesLoadOnlyTheSeasons() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        val ref = TitleRef("tmdb:tv:7", Kind.Series, "Show")
        reply(show)
        val d = tmdb.detail(ref, episodes = false)!!
        assertEquals("tt1234567", d.ref.id)
        assertTrue(d.episodes.isEmpty())
        assertEquals(1, server.requestCount)

        // Seasons load in parallel, so each reply goes by path rather than by order.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse.Builder().code(200).body(
                when (request.url.encodedPath) {
                    "/tv/7/season/1" -> """{"episodes":[{"episode_number":1,"name":"One"},{"episode_number":2,"name":"Two"}]}"""
                    "/tv/7/season/2" -> """{"episodes":[{"episode_number":1,"name":"Three"}]}"""
                    else -> "{}"
                },
            ).build()
        }
        val episodes = tmdb.episodes(ref)
        assertEquals(setOf(1 to 1, 1 to 2, 2 to 1), episodes.map { it.season to it.episode }.toSet())
        // Two season requests; the title itself isn't asked for again, and the empty season is skipped.
        assertEquals(3, server.requestCount)
        val paths = listOf(server.takeRequest(), server.takeRequest(), server.takeRequest()).map { it.url.encodedPath }
        assertEquals("/tv/7", paths[0])
        assertEquals(setOf("/tv/7/season/1", "/tv/7/season/2"), paths.drop(1).toSet())
    }

    @Test
    fun oneSeasonIsOneRequestAndTheWholeShowLaterReusesIt() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        val ref = TitleRef("tmdb:tv:7", Kind.Series, "Show")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse.Builder().code(200).body(
                when (request.url.encodedPath) {
                    "/tv/7" -> show
                    "/tv/7/season/1" -> """{"episodes":[{"episode_number":1,"name":"One"},{"episode_number":2,"name":"Two"}]}"""
                    "/tv/7/season/2" -> """{"episodes":[{"episode_number":1,"name":"Three"}]}"""
                    else -> "{}"
                },
            ).build()
        }
        tmdb.detail(ref, episodes = false)
        val second = tmdb.episodes(ref, setOf(2))
        assertEquals(listOf(2 to 1), second.map { it.season to it.episode })
        assertEquals(listOf("/tv/7", "/tv/7/season/2"), listOf(server.takeRequest(), server.takeRequest()).map { it.url.encodedPath })

        // The whole show asks only for the season it doesn't have yet.
        val all = tmdb.episodes(ref)
        assertEquals(setOf(1 to 1, 1 to 2, 2 to 1), all.map { it.season to it.episode }.toSet())
        assertEquals(3, server.requestCount)
        assertEquals("/tv/7/season/1", server.takeRequest().url.encodedPath)
    }

    @Test
    fun theTrailerIsAnOfficialYouTubeTrailerBeforeATeaser() {
        val videos = kotlinx.serialization.json.Json.parseToJsonElement(
            """[{"site":"Vimeo","type":"Trailer","key":"abcdefghijk","official":true},
               {"site":"YouTube","type":"Teaser","key":"teaser00001","official":true},
               {"site":"YouTube","type":"Trailer","key":"fanmade0001","official":false},
               {"site":"YouTube","type":"Trailer","key":"official001","official":true},
               {"site":"YouTube","type":"Trailer","key":"bad key!","official":true}]""",
        ).let { it as kotlinx.serialization.json.JsonArray }
        assertEquals("official001", Tmdb.trailer(videos))
        assertEquals("teaser00001", Tmdb.trailer(videos.filter { it.toString().contains("Teaser") }))
        assertEquals(null, Tmdb.trailer(emptyList()))
    }

    @Test
    fun castComesInBillingOrderUpToTwelveAndOnlyWhenAsked() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        val ref = TitleRef("tmdb:movie:9", Kind.Movie, "Film")
        val people = (1..15).reversed().joinToString(",") { """{"name":"P$it","character":"R$it","order":$it,"profile_path":"/p$it.jpg"}""" }
        reply("""{"cast":[$people]}""")
        val cast = tmdb.cast(ref)
        assertEquals(12, cast.size)
        assertEquals("P1", cast.first().name)
        assertEquals("R1", cast.first().role)
        assertEquals("https://image.tmdb.org/t/p/w185/p1.jpg", cast.first().photo)
        assertEquals("/movie/9/credits", server.takeRequest().url.encodedPath)
    }

    @Test
    fun moreLikeThisFallsBackToSimilarWhenThereAreNoRecommendations() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        val ref = TitleRef("tmdb:tv:7", Kind.Series, "Show")
        reply("""{"results":[]}""")
        reply("""{"results":[{"id":8,"name":"Other","first_air_date":"2020-01-01"}]}""")
        val similar = tmdb.similar(ref)
        assertEquals(listOf("tmdb:tv:8"), similar.map { it.id })
        assertEquals(listOf("/tv/7/recommendations", "/tv/7/similar"), listOf(server.takeRequest(), server.takeRequest()).map { it.url.encodedPath })
    }

    @Test
    fun detailCarriesTheReleaseDayAndOriginalLanguage() = runBlocking {
        val tmdb = Tmdb({ "token" }, server.url("/"))
        reply("""{"id":8,"title":"Le Bossu","imdb_id":"tt7654321","release_date":"2027-02-03","original_language":"FR"}""")
        val d = tmdb.detail(TitleRef("tmdb:movie:8", Kind.Movie, "Le Bossu"), episodes = false)!!
        assertEquals("2027-02-03", d.ref.released)
        assertEquals("fr", d.originalLanguage)
        assertEquals("fr", d.ownLanguage)
    }
}
