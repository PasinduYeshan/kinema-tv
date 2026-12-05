package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.ScrobbleEvent
import com.yeshandev.kinematv.data.json
import com.yeshandev.kinematv.data.scrobbleProgress
import com.yeshandev.kinematv.data.settle
import com.yeshandev.kinematv.data.traktItem
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant

class TraktTest {
    private lateinit var server: MockWebServer
    private lateinit var trakt: Trakt

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        trakt = Trakt(api = "$base/api", auth = "$base/auth")
    }

    @After
    fun stop() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun deviceCodeSendsOnlyTheClientId() = runBlocking {
        reply(200, """{"device_code":"d1","user_code":"AB12CD34","verification_url":"https://trakt.tv/activate","expires_in":600,"interval":5}""")
        val code = trakt.deviceCode("cid")
        assertEquals("AB12CD34", code.userCode)
        assertEquals(5, code.interval)
        val r = server.takeRequest()
        assertEquals("/auth/oauth/device/code", r.url.encodedPath)
        assertEquals("cid", r.headers["trakt-api-key"])
        assertEquals("2", r.headers["trakt-api-version"])
        assertEquals("""{"client_id":"cid"}""", r.body?.utf8())
    }

    @Test
    fun pollReadsEveryAnswer() = runBlocking {
        reply(400)
        assertEquals(TraktPoll.Pending, trakt.poll("cid", "d1"))
        reply(429)
        assertEquals(TraktPoll.SlowDown, trakt.poll("cid", "d1"))
        reply(410)
        assertTrue(trakt.poll("cid", "d1") is TraktPoll.Ended)
        reply(418)
        assertEquals("The sign-in was declined on Trakt.", (trakt.poll("cid", "d1") as TraktPoll.Ended).message)
        reply(200, """{"access_token":"a","token_type":"bearer","expires_in":604800,"refresh_token":"r","scope":"public","created_at":1700000000}""")
        val approved = trakt.poll("cid", "d1") as TraktPoll.Approved
        assertEquals(TraktTokens("a", "r", (1_700_000_000L + 604_800L) * 1000), approved.tokens)
    }

    @Test
    fun refreshReturnsNullWhenTraktNoLongerTakesIt() = runBlocking {
        reply(400, """{"error":"invalid_grant"}""")
        assertNull(trakt.refresh("cid", "old"))
        val body = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("\"refresh_token\"", body["grant_type"].toString())
        assertEquals("\"old\"", body["refresh_token"].toString())
    }

    @Test
    fun scrobbleCarriesTheTokenAndToleratesRepeats() = runBlocking {
        reply(409)
        trakt.scrobble("cid", "tok", ScrobbleAction.Stop, Trakt.scrobbleBody(TraktItem.Movie("tt1", "Film", 2020), null, 95f))
        val r = server.takeRequest()
        assertEquals("/api/scrobble/stop", r.url.encodedPath)
        assertEquals("Bearer tok", r.headers["Authorization"])
        assertEquals("""{"progress":95.0,"movie":{"title":"Film","year":2020,"ids":{"imdb":"tt1"}}}""", r.body?.utf8())
        reply(401)
        try {
            trakt.scrobble("cid", "tok", ScrobbleAction.Start, Trakt.scrobbleBody(TraktItem.Episode("tt2", 1, 2), 77, 10f))
            fail()
        } catch (e: ProviderException.CredentialRejected) {
        }
        assertEquals("""{"progress":10.0,"episode":{"ids":{"trakt":77}}}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun episodeIdIsLookedUpByShowSeasonAndNumber() = runBlocking {
        reply(200, """{"season":1,"number":2,"title":"x","ids":{"trakt":73640,"tvdb":1,"imdb":"tt9","tmdb":2}}""")
        assertEquals(73640L, trakt.episodeId("cid", TraktItem.Episode("tt2", 1, 2)))
        assertEquals("/api/shows/tt2/seasons/1/episodes/2", server.takeRequest().url.encodedPath)
        reply(404)
        assertNull(trakt.episodeId("cid", TraktItem.Episode("tt2", 9, 9)))
    }

    @Test
    fun historyBodiesNameEpisodesByShow() {
        val now = Instant.parse("2026-12-05T10:00:00Z").toEpochMilli()
        assertEquals(
            """{"shows":[{"ids":{"imdb":"tt2"},"seasons":[{"number":1,"episodes":[{"number":2,"watched_at":"2026-12-05T10:00:00.000Z"}]}]}]}""",
            Trakt.historyBody(TraktItem.Episode("tt2", 1, 2), watched = true, now = now).toString(),
        )
        assertEquals("""{"movies":[{"ids":{"imdb":"tt1"}}]}""", Trakt.historyBody(TraktItem.Movie("tt1", "Film", null), watched = false).toString())
    }

    @Test
    fun watchedListsBecomeProgressKeys() {
        val movies = """[{"plays":1,"last_watched_at":"2026-01-02T03:04:05.000Z","movie":{"title":"A","ids":{"trakt":1,"imdb":"tt1"}}},
            {"plays":1,"movie":{"title":"No IMDb","ids":{"trakt":2}}}]"""
        val shows = """[{"plays":3,"last_watched_at":"2026-02-01T00:00:00.000Z","show":{"title":"S","ids":{"imdb":"tt2"}},
            "seasons":[{"number":1,"episodes":[{"number":1,"plays":1,"last_watched_at":"2026-01-31T00:00:00.000Z"},{"number":2,"plays":2}]}]}]"""
        val keys = Trakt.watchedKeys(movies, shows).keys
        assertEquals(setOf("tt1", "tt2:1:1", "tt2:1:2"), keys.keys)
        assertEquals(Instant.parse("2026-01-02T03:04:05Z").toEpochMilli(), keys["tt1"])
        // An episode without its own time takes the show's.
        assertEquals(Instant.parse("2026-02-01T00:00:00Z").toEpochMilli(), keys["tt2:1:2"])
    }
}

class TraktRulesTest {
    private val movie = TraktItem.Movie("tt0000001", "Film", 2020)
    private val episode = TraktItem.Episode("tt0000002", 1, 2)

    @Test
    fun onlyTitlesWithAnImdbIdAreSent() {
        assertEquals(movie, traktItem(TitleRef("tt0000001", Kind.Movie, "Film", year = "2020"), null, null))
        assertEquals(episode, traktItem(TitleRef("tt0000002", Kind.Series, "Show"), 1, 2))
        assertNull(traktItem(TitleRef("tmdb:movie:5", Kind.Movie, "Film"), null, null))
        assertNull(traktItem(TitleRef("tt0000002", Kind.Series, "Show"), null, null))
    }

    @Test
    fun aStopSaysWatchedExactlyWhenKinemaDoes() {
        assertNull(scrobbleProgress(ScrobbleAction.Start, 1000, null, false))
        assertEquals(50f, scrobbleProgress(ScrobbleAction.Pause, 500, 1000, false))
        // 85% but not watched here: Trakt mustn't count it either.
        assertEquals(79f, scrobbleProgress(ScrobbleAction.Stop, 850, 1000, false))
        // Watched here (the credits): Trakt counts it too.
        assertEquals(90f, scrobbleProgress(ScrobbleAction.Stop, 700, 1000, true))
        assertEquals(100f, scrobbleProgress(ScrobbleAction.Stop, 1200, 1000, true))
    }

    @Test
    fun aQuickPauseAndPlaySendsNothingNew() {
        val batch = listOf(
            ScrobbleEvent(movie, ScrobbleAction.Pause, 10f),
            ScrobbleEvent(movie, ScrobbleAction.Start, 10f),
        )
        assertEquals(emptyList<ScrobbleEvent>(), settle(batch, mapOf(movie to ScrobbleAction.Start)))
    }

    @Test
    fun theLastEventPerItemGoesInOrder() {
        val batch = listOf(
            ScrobbleEvent(movie, ScrobbleAction.Start, 10f),
            ScrobbleEvent(movie, ScrobbleAction.Stop, 20f),
            ScrobbleEvent(episode, ScrobbleAction.Start, 0f),
            ScrobbleEvent(episode, ScrobbleAction.Start, 1f),
        )
        assertEquals(
            listOf(ScrobbleEvent(movie, ScrobbleAction.Stop, 20f), ScrobbleEvent(episode, ScrobbleAction.Start, 1f)),
            settle(batch, emptyMap()),
        )
    }

    @Test
    fun aStopAlwaysGoes() {
        val stop = ScrobbleEvent(movie, ScrobbleAction.Stop, 40f)
        assertEquals(listOf(stop), settle(listOf(stop), mapOf(movie to ScrobbleAction.Stop)))
    }
}
