package com.yeshandev.kinematv.data

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PhoneSetupServerTest {
    private val saved = mutableListOf<PhoneSubmission>()
    private var tv = listOf(
        KeyStatus(KeyGroup.Debrid, KeyState.Connected, "Debrid account · AllDebrid"),
        KeyStatus(KeyGroup.Tmdb, KeyState.NotSet),
        KeyStatus(KeyGroup.OpenSubtitles, KeyState.NotSet),
        KeyStatus(KeyGroup.Trakt, KeyState.NotSet),
    )
    private lateinit var server: PhoneSetupServer
    private val http = OkHttpClient()

    @Before fun start() {
        server = PhoneSetupServer(
            statuses = { tv },
            service = { DebridService.AllDebrid },
            onSave = { submission ->
                saved += submission
                tv = tv.map { if (it.group == KeyGroup.Tmdb) it.copy(state = KeyState.Failed, detail = "Invalid token") else it }
                tv
            },
        ).start()
    }

    @After fun stop() = server.stop()

    private fun url(path: String = server.code) = "http://127.0.0.1:${server.port}/$path"

    private fun post(vararg fields: Pair<String, String>): String {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return http.newCall(Request.Builder().url(url()).post(form).build()).execute().use {
            assertEquals(200, it.code)
            it.body.string()
        }
    }

    @Test fun pageShowsEachKeyAndWhatTheTvHas() {
        http.newCall(Request.Builder().url(url()).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("no-store", it.header("Cache-Control"))
            val html = it.body.string()
            assertTrue(html.contains("1 of 4 set on the TV"))
            assertTrue(html.contains("AllDebrid saved"))
            assertTrue(html.contains("value=\"AllDebrid\" checked"))
            assertTrue(html.contains("name=\"debrid_key\""))
            assertTrue(html.contains("name=\"opensubtitles_password\""))
            assertTrue(html.contains("name=\"trakt_client_id\""))
        }
    }

    @Test fun anyOtherPathIsNotFound() {
        http.newCall(Request.Builder().url(url("wrong")).build()).execute().use { assertEquals(404, it.code) }
        assertTrue(saved.isEmpty())
    }

    @Test fun theDebridFieldBelongsToTheChosenServiceAndEmptyFieldsAreLeftOut() {
        val html = post("service" to "RealDebrid", "debrid_key" to "  abc+123/= ", "tmdb" to "tok", "opensubtitles_key" to "")
        assertEquals(
            listOf(PhoneSubmission(DebridService.RealDebrid, mapOf(Secret.RealDebrid to "abc+123/=", Secret.Tmdb to "tok"))),
            saved,
        )
        assertTrue(html.contains("didn&#39;t work") || html.contains("didn't work"))
        assertTrue(html.contains("Invalid token"))
    }

    @Test fun nothingFilledInAsksForAKeyWithoutSaving() {
        val html = post("service" to "AllDebrid", "debrid_key" to "")
        assertTrue(saved.isEmpty())
        assertTrue(html.contains("Paste a key first"))
    }

    @Test fun pickingTheOtherServiceAloneIsSent() {
        post("service" to "RealDebrid")
        assertEquals(listOf(PhoneSubmission(DebridService.RealDebrid, emptyMap())), saved)
    }

    @Test fun pageIsServedWithAStrictContentPolicy() {
        http.newCall(Request.Builder().url(url()).build()).execute().use {
            assertEquals("nosniff", it.header("X-Content-Type-Options"))
            assertEquals("no-referrer", it.header("Referrer-Policy"))
            assertTrue(it.header("Content-Security-Policy").orEmpty().contains("default-src 'none'"))
        }
    }

    @Test fun aBrokenFormIsRefusedAndTheServerKeepsWorking() {
        val failures = mutableListOf<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(failures) { failures += e } }
        try {
            val form = "debrid_key=%zz".toRequestBody("application/x-www-form-urlencoded".toMediaType())
            http.newCall(Request.Builder().url(url()).post(form).build()).execute().use { assertEquals(400, it.code) }
            // A connection that closes mid-request must not end a worker either.
            java.net.Socket("127.0.0.1", server.port).use { it.getOutputStream().write("GET /".toByteArray()) }
            http.newCall(Request.Builder().url(url()).build()).execute().use { assertEquals(200, it.code) }
            assertTrue(saved.isEmpty())
            assertTrue(failures.isEmpty())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test fun textFromTheTvIsEscaped() {
        assertFalse(PhonePage.escape("<b>\"x\"&").contains('<'))
        assertEquals(mapOf("a" to "b c", "d" to "é&"), PhoneSetupServer.parseForm("a=b+c&d=%C3%A9%26"))
    }
}
