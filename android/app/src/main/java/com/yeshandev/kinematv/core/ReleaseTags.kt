// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.ReleaseText.beforeAnnotations
import com.yeshandev.kinematv.core.ReleaseText.lines
import com.yeshandev.kinematv.core.ReleaseText.lowercase
import com.yeshandev.kinematv.core.ReleaseText.trim
import com.yeshandev.kinematv.core.ReleaseText.words

/**
 * Conservative display tags parsed from an indexer release description. These
 * are hints, never evidence of playback capability or debrid availability.
 */
internal data class ReleaseTags(
    val releaseName: String,
    val codec: String?,
    val audio: String?,
    val languages: List<String>,
    val tracker: String?,
)

private val LANGUAGE_WORDS = listOf(
    "EN" to listOf("english", "eng"),
    "IT" to listOf("italian", "ita"),
    "ES" to listOf("spanish", "spa"),
    "FR" to listOf("french", "fra", "fre"),
    "DE" to listOf("german", "deu", "ger"),
    "PT" to listOf("portuguese", "por"),
    "JA" to listOf("japanese", "jpn"),
    "ZH" to listOf("chinese", "zho"),
    "KO" to listOf("korean", "kor"),
    "RU" to listOf("russian", "rus"),
    "HI" to listOf("hindi", "hin"),
)

private const val GLOBE = "🌐"

internal fun parseReleaseTags(name: String): ReleaseTags {
    val lower = lowercase(name)
    val tokens = words(lower)
    fun has(word: String) = word in tokens
    val codec = when {
        listOf("hevc", "x265", "h265").any(::has) || "h.265" in lower -> "HEVC"
        listOf("avc", "x264", "h264").any(::has) || "h.264" in lower -> "AVC"
        has("av1") -> "AV1"
        else -> null
    }
    val format = when {
        has("atmos") -> "Atmos"
        "dts-hd" in lower -> "DTS-HD"
        has("dts") -> "DTS"
        has("ddp") || "ddp5" in lower || has("eac3") -> "DDP"
        has("aac") -> "AAC"
        else -> null
    }
    val audio = format?.let { a ->
        val channels = listOf("7.1", "5.1", "2.0").firstOrNull { it in lower }
        if (channels == null) a else "$a $channels"
    }
    val languages = mutableListOf<String>()
    // Regional indicators are converted to ISO country codes, then mapped to
    // language codes where the country/language spellings differ.
    var regional: Char? = null
    var i = 0
    while (i < name.length) {
        val cp = name.codePointAt(i)
        i += Character.charCount(cp)
        if (cp in 0x1F1E6..0x1F1FF) {
            val letter = 'A' + (cp - 0x1F1E6)
            val first = regional
            if (first != null) {
                regional = null
                val code = when (val pair = "$first$letter") {
                    "GB", "US" -> "EN"
                    "JP" -> "JA"
                    "CN" -> "ZH"
                    "KR" -> "KO"
                    "BR" -> "PT"
                    else -> pair
                }
                if (code !in languages) languages += code
            } else {
                regional = letter
            }
        } else {
            regional = null
        }
    }
    for ((code, names) in LANGUAGE_WORDS) {
        if (names.any(::has) && code !in languages) languages += code
    }
    val tracker = lines(name)
        .firstNotNullOfOrNull { line ->
            val at = line.indexOf(GLOBE)
            if (at < 0) null else trim(line.substring(at + GLOBE.length))
        }
        ?.takeIf { it.isNotEmpty() }
    val releaseName = trim(beforeAnnotations(lines(name).firstOrNull() ?: name))
    return ReleaseTags(releaseName, codec, audio, languages, tracker)
}
