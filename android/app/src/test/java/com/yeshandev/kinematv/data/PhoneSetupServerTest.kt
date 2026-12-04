package com.yeshandev.kinematv.data

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PhoneSetupServerTest {
    private val saved = mutableListOf<Map<Secret, String>>()
    private lateinit var server: PhoneSetupServer
    private val http = OkHttpClient()

    @Before fun start() {
        server = PhoneSetupServer(isSet = { it == Secret.Tmdb }, onSave = { saved += it }).start()
    }

    @After fun stop() = server.stop()

    private fun url(path: String = server.code) = "http://127.0.0.1:${server.port}/$path"

    @Test fun pageListsTheFieldsAndWhatIsAlreadySaved() {
        http.newCall(Request.Builder().url(url()).build()).execute().use {
            assertEquals(200, it.code)
            val html = it.body.string()
            assertTrue(html.contains("name=\"real_debrid\""))
            assertTrue(html.contains("Saved on TV"))
            assertEquals("no-store", it.header("Cache-Control"))
        }
    }

    @Test fun anyOtherPathIsNotFound() {
        http.newCall(Request.Builder().url(url("wrong")).build()).execute().use { assertEquals(404, it.code) }
        assertTrue(saved.isEmpty())
    }

    @Test fun postingSavesOnlyFilledFieldsTrimmed() {
        val form = FormBody.Builder()
            .add("real_debrid", "  abc+123/= ")
            .add("tmdb", "")
            .add("unknown", "x")
            .build()
        http.newCall(Request.Builder().url(url()).post(form).build()).execute().use {
            assertEquals(200, it.code)
            assertTrue(it.body.string().contains("Saved 1 key"))
        }
        assertEquals(listOf(mapOf(Secret.RealDebrid to "abc+123/=")), saved)
    }

    @Test fun formParsingDecodesPlusAndPercent() {
        assertEquals(mapOf("a" to "b c", "d" to "é&"), PhoneSetupServer.parseForm("a=b+c&d=%C3%A9%26"))
    }
}
