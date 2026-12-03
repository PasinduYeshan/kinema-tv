package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.json
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OpenSubtitlesQueryTest {
    @Test
    fun episodeQueryIsCanonical() {
        val q = SubtitleQuery(imdb = 903747u, season = 1u, episode = 2u, languages = listOf("PT-BR", "en", "en", "x!"), movieHash = 0xabcu)
        assertEquals(
            "episode_number=2&languages=en,pt-br&moviehash=0000000000000abc&parent_imdb_id=903747&season_number=1",
            OpenSubtitles.canonicalQuery(q),
        )
    }

    @Test
    fun textQueryIsLowercasedAndEncoded() {
        val q = SubtitleQuery(imdb = null, text = "  The   Matrix: Reloaded ", languages = listOf("en"))
        assertEquals("languages=en&query=the+matrix%3A+reloaded", OpenSubtitles.canonicalQuery(q))
    }

    @Test
    fun emptyQueryIsRefused() {
        try {
            OpenSubtitles.canonicalQuery(SubtitleQuery(imdb = null))
            fail()
        } catch (e: ProviderException.Service) {
        }
    }

    @Test
    fun parsesEveryFileAndSkipsBadItems() {
        val body = json.parseToJsonElement(
            """
            {"data":[
              {"attributes":{"language":"EN","release":"Show.S01E02.1080p","download_count":12,
                "hearing_impaired":true,"moviehash_match":true,
                "files":[{"file_id":7,"file_name":"Show.S01E02.srt"},{"file_id":8},{"file_name":"no-id.srt"}]}},
              {"attributes":{"files":[{"file_id":9}]}},
              {"nothing":true}]}
            """,
        )
        val r = OpenSubtitles.parseResults(body)
        assertEquals(listOf(7uL, 8uL), r.map { it.fileId })
        assertEquals("en", r[0].language)
        assertEquals("srt", r[0].format)
        assertTrue(r[0].hearingImpaired && r[0].moviehashMatch)
        assertNull(r[1].fileName)
    }

    @Test
    fun onlyTheTwoApiHostsAreAllowed() {
        assertEquals("vip-api.opensubtitles.com", OpenSubtitles.allowedApiHost("https://vip-api.opensubtitles.com/"))
        assertNull(OpenSubtitles.allowedApiHost("https://example.invalid"))
    }
}

class OpenSubtitlesFlowTest {
    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun client(login: Pair<String, String>? = null) = OpenSubtitles(
        apiKey = { "key" },
        login = { login },
        apiBase = server.url("/api/v1/"),
        vipBase = server.url("/vip/api/v1/"),
        linkHost = server.hostName,
        linkHttps = false,
        spacingMs = 0,
    )

    @Test
    fun signsInSearchesAndDownloads() = runBlocking {
        val os = client("user" to "secret")
        reply(200, """{"token":"tok","base_url":"vip-api.opensubtitles.com","user":{"allowed_downloads":20,"remaining_downloads":19}}""")
        reply(200, """{"data":[{"attributes":{"language":"en","files":[{"file_id":5,"file_name":"a.srt"}]}}]}""")
        reply(200, """{"link":"${server.url("/file/a.srt")}","file_name":"a.srt","remaining":18}""")
        reply(200, "1\n00:00:01,000 --> 00:00:02,000\nHi\n")
        val results = os.search(SubtitleQuery(imdb = 1u, languages = listOf("en")))
        assertEquals(1, results.size)
        val file = os.download(5u)
        assertEquals(18, file.remaining)
        assertTrue(String(file.bytes).contains("Hi"))

        val login = server.takeRequest()
        assertEquals("/api/v1/login", login.url.encodedPath)
        assertEquals("key", login.headers["Api-Key"])
        assertTrue(login.headers["User-Agent"]!!.startsWith("KinemaTV v"))
        val search = server.takeRequest()
        // The login moved later requests to the VIP host.
        assertEquals("/vip/api/v1/subtitles", search.url.encodedPath)
        assertEquals("imdb_id=1&languages=en", search.url.encodedQuery)
        assertEquals("Bearer tok", search.headers["Authorization"])
        assertEquals("/vip/api/v1/download", server.takeRequest().url.encodedPath)
        // The file host gets neither the key nor the token.
        val link = server.takeRequest()
        assertNull(link.headers["Api-Key"])
        assertNull(link.headers["Authorization"])
    }

    @Test
    fun rejectedLoginIsNotSentAgain() = runBlocking {
        val os = client("user" to "wrong")
        reply(401)
        repeat(2) {
            try {
                os.checkLogin()
                fail()
            } catch (e: ProviderException.Service) {
                assertTrue(e.message!!.contains("username or password"))
            }
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anonymousDownloadAsksToSignInAndQuotaSaysWhenItResets() = runBlocking {
        val os = client()
        reply(401)
        try {
            os.download(1u)
            fail()
        } catch (e: ProviderException.Service) {
            assertTrue(e.message!!.contains("sign in"))
        }
        reply(406, """{"reset_time_utc":"2026-12-04T00:00:00Z"}""")
        try {
            os.download(1u)
            fail()
        } catch (e: ProviderException.Service) {
            assertTrue(e.message!!.contains("2026-12-04"))
        }
    }

    @Test
    fun aDownloadLinkToAnotherHostIsRefused() = runBlocking {
        val os = client()
        reply(200, """{"link":"https://example.invalid/a.srt"}""")
        try {
            os.download(1u)
            fail()
        } catch (e: ProviderException.Malformed) {
        }
        assertFalse(server.requestCount > 1)
    }
}
