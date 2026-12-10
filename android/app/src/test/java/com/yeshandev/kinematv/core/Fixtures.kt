package com.yeshandev.kinematv.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.fail
import java.util.zip.GZIPInputStream

/**
 * Golden cases recorded from the Rust core (kinema-core at 1206764) before it
 * was removed: each case is an input and the answer Rust gave. The Kotlin port
 * must give the same answer for every one.
 */
internal object Fixtures {
    fun load(name: String): List<JsonObject> {
        val stream = javaClass.classLoader!!.getResourceAsStream("core/$name.json.gz")
            ?: error("missing fixture core/$name.json.gz")
        val text = GZIPInputStream(stream).bufferedReader().use { it.readText() }
        return Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
    }

    /** Runs [answer] on every case and fails with the first few mismatches. */
    fun check(name: String, answer: (JsonElement) -> JsonElement) {
        val cases = load(name)
        if (cases.isEmpty()) fail("$name: no cases")
        val wrong = mutableListOf<String>()
        var count = 0
        for (case in cases) {
            val input = case.getValue("in")
            val expected = case.getValue("out")
            val actual = try {
                answer(input)
            } catch (e: CoreException) {
                obj("error" to JsonPrimitive(e::class.simpleName))
            } catch (e: Throwable) {
                obj("crash" to JsonPrimitive(e.toString()))
            }
            if (actual != expected) {
                count++
                if (wrong.size < 8) wrong += "in:  $input\nwant: $expected\ngot:  $actual"
            }
        }
        if (count > 0) fail("$name: $count of ${cases.size} cases differ from Rust\n\n" + wrong.joinToString("\n\n"))
    }

    // ---- reading inputs ----

    fun JsonElement.isNull() = this is JsonNull
    fun JsonElement.str(): String = jsonPrimitive.content
    fun JsonElement.strOrNull(): String? = if (isNull()) null else str()
    fun JsonElement.bool(): Boolean = jsonPrimitive.boolean
    fun JsonElement.long(): Long = jsonPrimitive.long
    fun JsonElement.uint(): UInt = jsonPrimitive.content.toUInt()
    fun JsonElement.uintOrNull(): UInt? = if (isNull()) null else uint()
    fun JsonElement.ulong(): ULong = jsonPrimitive.content.toULong()
    fun JsonElement.ulongOrNull(): ULong? = if (isNull()) null else ulong()
    fun JsonElement.longOrNull(): Long? = if (isNull()) null else long()
    operator fun JsonElement.get(key: String): JsonElement = jsonObject[key] ?: JsonNull
    fun JsonElement.list(): List<JsonElement> = jsonArray

    fun JsonElement.target() = Target(this["imdbId"].str(), this["season"].uintOrNull(), this["episode"].uintOrNull())
    fun JsonElement.episode() = Episode(this["season"].uint(), this["episode"].uint())
    fun JsonElement.episodeOrNull() = if (isNull()) null else episode()
    fun JsonElement.seasons() = list().map { SeasonCount(it["season"].uint(), it["episodes"].uint()) }
    fun JsonElement.role() = when (str()) {
        "Audio" -> Role.AUDIO
        "Subtitle" -> Role.SUBTITLE
        else -> error("role ${str()}")
    }
    fun JsonElement.track() = Track(
        id = this["id"].long(),
        role = this["role"].role(),
        title = this["title"].strOrNull(),
        lang = this["lang"].strOrNull(),
        codec = this["codec"].strOrNull(),
        channels = this["channels"].uintOrNull(),
        selected = this["selected"].bool(),
        external = this["external"].bool(),
        forced = this["forced"].bool(),
        hearingImpaired = this["hearingImpaired"].bool(),
        source = this["source"].strOrNull(),
    )
    fun JsonElement.subtitle() = Subtitle(
        fileId = this["fileId"].ulong(),
        language = this["language"].str(),
        release = this["release"].str(),
        fileName = this["fileName"].strOrNull(),
        downloadCount = this["downloadCount"].ulong(),
        hearingImpaired = this["hearingImpaired"].bool(),
        foreignPartsOnly = this["foreignPartsOnly"].bool(),
        aiTranslated = this["aiTranslated"].bool(),
        machineTranslated = this["machineTranslated"].bool(),
        fromTrusted = this["fromTrusted"].bool(),
        moviehashMatch = this["moviehashMatch"].bool(),
        format = this["format"].strOrNull(),
    )

    // ---- writing answers in the fixtures' shape ----

    @OptIn(ExperimentalSerializationApi::class)
    fun j(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Int -> JsonPrimitive(value)
        is Long -> JsonPrimitive(value)
        is UInt -> JsonPrimitive(value.toLong())
        is ULong -> JsonUnquotedLiteral(value.toString())
        is List<*> -> JsonArray(value.map(::j))
        is Episode -> obj("season" to j(value.season), "episode" to j(value.episode))
        is Subtitle -> obj(
            "fileId" to j(value.fileId), "language" to j(value.language), "release" to j(value.release),
            "fileName" to j(value.fileName), "downloadCount" to j(value.downloadCount),
            "hearingImpaired" to j(value.hearingImpaired), "foreignPartsOnly" to j(value.foreignPartsOnly),
            "aiTranslated" to j(value.aiTranslated), "machineTranslated" to j(value.machineTranslated),
            "fromTrusted" to j(value.fromTrusted), "moviehashMatch" to j(value.moviehashMatch),
            "format" to j(value.format),
        )
        else -> error("no JSON form for ${value::class}")
    }

    fun obj(vararg pairs: Pair<String, JsonElement>) = JsonObject(linkedMapOf(*pairs))
}
