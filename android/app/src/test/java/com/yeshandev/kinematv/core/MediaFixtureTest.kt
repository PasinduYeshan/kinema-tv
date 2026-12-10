package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.Fixtures.check
import com.yeshandev.kinematv.core.Fixtures.get
import com.yeshandev.kinematv.core.Fixtures.isNull
import com.yeshandev.kinematv.core.Fixtures.j
import com.yeshandev.kinematv.core.Fixtures.list
import com.yeshandev.kinematv.core.Fixtures.obj
import com.yeshandev.kinematv.core.Fixtures.role
import com.yeshandev.kinematv.core.Fixtures.str
import com.yeshandev.kinematv.core.Fixtures.strOrNull
import com.yeshandev.kinematv.core.Fixtures.subtitle
import com.yeshandev.kinematv.core.Fixtures.target
import com.yeshandev.kinematv.core.Fixtures.track
import com.yeshandev.kinematv.core.Fixtures.uint
import com.yeshandev.kinematv.core.Fixtures.ulong
import org.junit.Test

/** Track labels, track carry-over, languages and subtitle rules give the Rust core's answers. */
class MediaFixtureTest {
    @Test
    fun trackLabels() = check("track_labels") {
        val labels = trackLabels(it["role"].role(), it["tracks"].list().map { t -> t.track() }, it["title"].strOrNull(), it["episodeName"].strOrNull())
        j(labels.map { l -> obj("primary" to j(l.primary), "detail" to j(l.detail)) })
    }

    @Test
    fun carryTracks() = check("carry_tracks") {
        val plan = carryTracks(it["previous"].list().map { t -> t.track() }, it["next"].list().map { t -> t.track() })
        obj("audio" to j(plan.audio), "subtitle" to j(plan.subtitle))
    }

    @Test
    fun languageName() = check("language_name") { j(languageName(it.str())) }

    @Test
    fun commonLanguagesInOrder() = check("common_languages") {
        j(commonLanguages().map { l -> obj("code" to j(l.code), "name" to j(l.name)) })
    }

    @Test
    fun normalizeLanguages() = check("normalize_languages") { j(normalizeLanguages(it.list().map { c -> c.str() })) }

    @Test
    fun subtitleTarget() = check("subtitle_target") {
        val t = subtitleTarget(it.target())
        if (t == null) j(null) else obj("imdb" to j(t.imdb), "season" to j(t.season), "episode" to j(t.episode))
    }

    @Test
    fun rankSubtitles() = check("rank_subtitles") {
        j(rankSubtitles(it["results"].list().map { s -> s.subtitle() }, it["languages"].list().map { c -> c.str() }))
    }

    @Test
    fun movieHash() = check("movie_hash") {
        val fill = it["fill"].let { f -> if (f.isNull()) null else f.uint().toByte() }
        val head = bytes(it["headSeed"].ulong(), it["headLen"].uint().toInt(), fill)
        val tail = bytes(it["tailSeed"].ulong(), it["tailLen"].uint().toInt(), fill)
        j(movieHash(it["size"].ulong(), head, tail))
    }

    @Test
    fun movieHashChunkSize() = check("movie_hash_chunk") { j(movieHashChunk()) }

    @Test
    fun subtitleRejection() = check("subtitle_rejection") {
        j(subtitleRejection(it["extension"].strOrNull(), it["size"].ulong()))
    }

    /** The recorder's xorshift64* bytes: the top byte of each step. */
    private fun bytes(seed: ULong, length: Int, fill: Byte?): ByteArray {
        var x = seed
        return ByteArray(length) {
            x = x xor (x shr 12)
            x = x xor (x shl 25)
            x = x xor (x shr 27)
            fill ?: ((x * 0x2545F4914F6CDD1DUL) shr 56).toByte()
        }
    }
}
