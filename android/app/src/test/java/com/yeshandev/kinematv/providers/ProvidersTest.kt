package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.json
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

private val H1 = "a".repeat(40)
private val H2 = "B".repeat(40)

class IndexerParseTest {
    @Test
    fun parsesHintsDropsDuplicatesAndDirectLinks() {
        val body = json.parseToJsonElement(
            """
            {"streams":[
              {"infoHash":"$H1","fileIdx":4,"name":"Torrentio\n1080p",
               "description":"Release.Movie.2026.WEB-DL.x265\n👤 99 💾 2 GB",
               "sizebytes":2147483648,"behaviorHints":{"filename":"Release.Movie.2026.mkv"}},
              {"infoHash":"$H1","fileIdx":4,"name":"dup"},
              {"url":"magnet:?xt=urn:btih:$H2&dn=x","fileIdx":1,"title":"Other 👤331 💾18.45 GB"},
              {"infoHash":null,"externalUrl":"https://example.invalid/direct"}]}
            """,
        )
        val r = Indexers.parse(body, "Torrentio")
        assertEquals(2, r.omitted)
        assertEquals(2, r.streams.size)
        val first = r.streams[0]
        assertEquals("1080p", first.quality)
        assertEquals(2147483648L, first.size)
        assertEquals(99, first.seeders)
        assertEquals("Release.Movie.2026.mkv", first.filename)
        val second = r.streams[1]
        assertEquals(H2.lowercase(), second.infoHash)
        assertEquals(331, second.seeders)
        assertEquals(18_450_000_000L, second.size)
    }

    @Test
    fun badHashRejectsTheResponse() {
        val body = json.parseToJsonElement("""{"streams":[{"infoHash":"xyz"}]}""")
        try {
            Indexers.parse(body, "Torrentio")
            fail("expected Malformed")
        } catch (e: ProviderException.Malformed) {
        }
    }

    @Test
    fun linksInLabelsAreRedacted() {
        assertEquals("see [redacted] now", Indexers.redact("see https://x.example/a now"))
    }

    @Test
    fun fourKIsTwentyOneSixty() {
        assertEquals("2160p", Indexers.quality("peerflix 4k remux"))
        assertNull(Indexers.quality("cam"))
    }

    @Test
    fun repeatedMarkerIsIgnored() {
        assertNull(Indexers.markerSeeders("👤 1 👤 2"))
    }
}

class CinemetaEncodeTest {
    @Test
    fun escapesEveryNonAlphanumericByte() {
        assertEquals("a%26genre%3DAction", Cinemeta.strictEncode("a&genre=Action"))
        assertEquals("a%2Fb%3Fc%23%E9%9B%AA%20%25", Cinemeta.strictEncode("a/b?c#雪 %"))
    }
}

class TmdbImageTest {
    @Test
    fun acceptsOnlyPlainImagePaths() {
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", Tmdb.image("/abc.jpg"))
        assertNull(Tmdb.image("/../x.jpg"))
        assertNull(Tmdb.image("/abc.gif"))
        assertNull(Tmdb.image("abc.jpg"))
    }
}

class DebridCacheTest {
    private var now = 0L
    private val cache = DebridCache { now }
    private val prepared = Prepared("RD", H1, "job", listOf(DebridFile("1", "/a.mkv", 10)))

    @Test
    fun entriesExpireAndScopeResetClears() {
        val scope = cache.scope()
        cache.putJob(prepared, scope)
        assertEquals(prepared, cache.job("RD", H1, scope))
        now += 5 * 60_000L
        assertNull(cache.job("RD", H1, scope))
        cache.putUrl("RD", H1, prepared.files[0], "https://x", scope)
        cache.reset()
        assertNull(cache.url("RD", H1, prepared.files[0], cache.scope()))
        // Work from the old scope can't fill the new one.
        cache.putJob(prepared, scope)
        assertNull(cache.job("RD", H1, cache.scope()))
    }
}

class RealDebridFlowTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer()
        server.start()
    }

    @After fun stop() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun preparesThenResolvesTheSelectedFileByPosition() = runBlocking {
        // The test server is plain HTTP; the resolved link itself must still be HTTPS.
        val rd = RealDebrid({ "token" }, server.url("/rest/1.0/"))
        reply(201, """{"id":"J1"}""")
        reply(200, """{"status":"waiting_files_selection","files":[{"id":1,"path":"/x.txt","bytes":2},{"id":7,"path":"/s/e.mkv","bytes":123}]}""")
        val prepared = rd.prepare(H1)
        assertEquals(listOf("1", "7"), prepared.files.map { it.id })

        reply(200, """{"status":"waiting_files_selection","files":[{"id":1,"path":"/x.txt","bytes":2},{"id":7,"path":"/s/e.mkv","bytes":123}]}""")
        reply(204)
        reply(200, """{"status":"downloaded","files":[{"id":1,"path":"/x.txt","bytes":2,"selected":0},{"id":7,"path":"/s/e.mkv","bytes":123,"selected":1}],"links":["https://rd.example/l1"]}""")
        reply(200, """{"download":"https://cdn.example/media","filesize":123}""")
        val url = rd.resolve(prepared, prepared.files[1])
        assertEquals("https://cdn.example/media", url)

        assertEquals("POST", server.takeRequest().method) // addMagnet
        server.takeRequest() // info
        server.takeRequest() // info
        val select = server.takeRequest()
        assertTrue(select.url.encodedPath.endsWith("selectFiles/J1"))
        assertEquals("files=7", select.body?.utf8())
        assertEquals("Bearer token", select.headers["Authorization"])
    }

    @Test
    fun aTokenWithCharactersAHeaderCantCarryIsRejectedWithoutSending() = runBlocking {
        val rd = RealDebrid({ "secret42\u200bvalue" }, server.url("/rest/1.0/"))
        try {
            rd.check()
            fail("expected CredentialRejected")
        } catch (e: ProviderException.CredentialRejected) {
            assertTrue("secret42" !in e.message.orEmpty())
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aJobIdThatIsNotAPlainIdIsRefused() = runBlocking {
        val rd = RealDebrid({ "token" }, server.url("/rest/1.0/"))
        reply(201, """{"id":"../user"}""")
        try {
            rd.prepare(H1)
            fail("expected Malformed")
        } catch (e: ProviderException.Malformed) {
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun readyListsOnlyDownloadedTorrentsAndAddsNothing() = runBlocking {
        val rd = RealDebrid({ "token" }, server.url("/rest/1.0/"))
        reply(200, """[{"id":"A","hash":"$H2","status":"downloaded"},{"id":"B","hash":"${"c".repeat(40)}","status":"downloading"},{"id":"C","hash":"bad","status":"downloaded"}]""")
        assertEquals(setOf(H2.lowercase()), rd.ready())
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.url.encodedPath.endsWith("/torrents"))

        // An account with no torrents answers 204.
        reply(204)
        assertEquals(emptySet<String>(), rd.ready())
    }

    @Test
    fun rejectedTokenIsReported() = runBlocking {
        val rd = RealDebrid({ "bad" }, server.url("/rest/1.0/"))
        reply(401)
        try {
            rd.check()
            fail("expected CredentialRejected")
        } catch (e: ProviderException.CredentialRejected) {
        }
    }
}

class AllDebridFlowTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer()
        server.start()
    }

    @After fun stop() = server.close()

    private fun reply(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    @Test
    fun flattensTheTreeAndMatchesByPathAndSize() = runBlocking {
        val ad = AllDebrid({ "key" }, server.url("/"))
        reply("""{"status":"success","data":{"magnets":[{"id":42}]}}""")
        reply("""{"status":"success","data":{"magnets":{"id":42,"statusCode":4}}}""")
        val tree = """{"status":"success","data":{"magnets":[{"id":"42","files":[{"n":"season","e":[{"n":"one.mkv","s":123,"l":"https://ad.example/1"},{"n":"two.mkv","s":456,"l":"https://ad.example/2"}]}]}]}}"""
        reply(tree)
        val prepared = ad.prepare(H1)
        assertEquals(listOf("season/one.mkv", "season/two.mkv"), prepared.files.map { it.path })
        assertEquals(listOf("0", "1"), prepared.files.map { it.id })

        reply(tree)
        reply("""{"status":"success","data":{"link":"https://cdn.example/two","filesize":456}}""")
        assertEquals("https://cdn.example/two", ad.resolve(prepared, prepared.files[1]))
    }

    @Test
    fun readyListsOnlyReadyMagnets() = runBlocking {
        val ad = AllDebrid({ "key" }, server.url("/"))
        reply("""{"status":"success","data":{"magnets":[{"id":1,"hash":"$H1","statusCode":4},{"id":2,"hash":"$H2","statusCode":1}]}}""")
        assertEquals(setOf(H1), ad.ready())
        val request = server.takeRequest()
        assertTrue(request.url.encodedPath.endsWith("v4.1/magnet/status"))
        assertEquals("status=ready", request.body?.utf8())

        // The service also sends them as an object keyed by magnet ID.
        reply("""{"status":"success","data":{"magnets":{"1":{"id":1,"hash":"$H2","statusCode":4},"2":{"id":2,"hash":"bad","statusCode":4}}}}""")
        assertEquals(setOf(H2.lowercase()), ad.ready())

        reply("""{"status":"success","data":{}}""")
        assertEquals(emptySet<String>(), ad.ready())
    }

    @Test
    fun authErrorCodeIsCredentialRejected() = runBlocking {
        val ad = AllDebrid({ "key" }, server.url("/"))
        reply("""{"status":"error","error":{"code":"AUTH_BAD_APIKEY","message":"x"}}""")
        try {
            ad.check()
            fail("expected CredentialRejected")
        } catch (e: ProviderException.CredentialRejected) {
        }
    }
}

class ImageUrlTest {
    @Test
    fun plainHttpIsAskedForOverHttpsAndOtherSchemesAreDropped() {
        assertEquals("https://img.example/p.jpg", com.yeshandev.kinematv.data.imageUrl("http://img.example/p.jpg"))
        assertEquals("https://img.example/p.jpg", com.yeshandev.kinematv.data.imageUrl("HTTP://img.example/p.jpg"))
        assertEquals("https://img.example/p.jpg", com.yeshandev.kinematv.data.imageUrl("https://img.example/p.jpg"))
        assertNull(com.yeshandev.kinematv.data.imageUrl("file:///data/x.jpg"))
        assertNull(com.yeshandev.kinematv.data.imageUrl("https://user:pw@img.example/p.jpg"))
    }
}
