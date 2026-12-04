package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Segment
import com.yeshandev.kinematv.model.SegmentKind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class IntroDbTest {
    private lateinit var server: MockWebServer
    private val show = TitleRef("tt0903747", Kind.Series, "Show")

    @Before fun start() {
        server = MockWebServer()
        server.start()
    }

    @After fun stop() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun readsIntroRecapAndCreditsOfAnEpisode() = runBlocking {
        reply(
            200,
            """{"imdb_id":"tt0903747","season":1,"episode":2,
               "intro":{"start_sec":2.5,"end_sec":58,"start_ms":2500,"end_ms":58000,"confidence":0.9},
               "recap":null,
               "outro":{"start_ms":2580000,"end_ms":2700000},
               "no_recap":true}""",
        )
        val db = IntroDb(server.url("/"))
        val found = db.segments(show, 1, 2)
        assertEquals(
            listOf(Segment(SegmentKind.Intro, 2500, 58000), Segment(SegmentKind.Credits, 2580000, 2700000)),
            found,
        )
        val asked = server.takeRequest().url
        assertEquals("/segments", asked.encodedPath)
        assertEquals("tt0903747", asked.queryParameter("imdb_id"))
        assertEquals("1", asked.queryParameter("season"))
        assertEquals("2", asked.queryParameter("episode"))

        // Asked once: the second call is answered from memory.
        assertEquals(found, db.segments(show, 1, 2))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun asksForAFilmWithoutAnEpisode() = runBlocking {
        reply(200, """{"intro":null,"outro":null}""")
        val found = IntroDb(server.url("/")).segments(TitleRef("tt0133093", Kind.Movie, "Film"), null, null)
        assertEquals(emptyList<Segment>(), found)
        val asked = server.takeRequest().url
        assertEquals("true", asked.queryParameter("is_movie"))
        assertEquals(null, asked.queryParameter("season"))
    }

    @Test
    fun unknownTitleHasNoTimes() = runBlocking {
        reply(404, """{"error":"not found"}""")
        assertEquals(emptyList<Segment>(), IntroDb(server.url("/")).segments(show, 3, 1))
    }

    @Test
    fun titleWithoutAnImdbIdIsNotAsked() = runBlocking {
        val found = IntroDb(server.url("/")).segments(TitleRef("tmdb:tv:1396", Kind.Series, "Show"), 1, 1)
        assertEquals(emptyList<Segment>(), found)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun badTimesAreLeftOut() {
        val body = com.yeshandev.kinematv.data.json.parseToJsonElement(
            """{"intro":{"start_ms":5000,"end_ms":1000},"recap":{"start_ms":"0","end_ms":"9"},"outro":{"start_ms":-1,"end_ms":10}}""",
        )
        assertEquals(emptyList<Segment>(), IntroDb.parse(body))
    }

    @Test
    fun serverErrorIsAFailureTheCallerCanIgnore() = runBlocking {
        reply(500)
        // A 500 is a "Service" failure, read as "no times" like a 404.
        assertEquals(emptyList<Segment>(), IntroDb(server.url("/")).segments(show, 1, 1))
        reply(429)
        try {
            IntroDb(server.url("/")).segments(show, 1, 3)
            fail("expected RateLimited")
        } catch (e: ProviderException.RateLimited) {
        }
    }
}
