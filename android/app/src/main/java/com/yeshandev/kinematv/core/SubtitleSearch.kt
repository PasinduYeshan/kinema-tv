// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.MediaText.asciiLower
import com.yeshandev.kinematv.core.MediaText.eqIgnoreAsciiCase
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Subtitle search policies and external subtitle admission. No network or
// filesystem access lives here.

/** Bytes hashed at each end of the file by the OpenSubtitles movie hash. */
internal const val MOVIE_HASH_CHUNK = 64 * 1024

/** What to search for; null when the IMDb id does not fit the numeric form (or is zero). */
internal fun subtitleSearchTarget(target: PlaybackTarget): SubtitleSearchTarget? {
    val imdb = parseImdb(target.imdbId) ?: return null
    return when (target) {
        is PlaybackTarget.Movie -> SubtitleSearchTarget(imdb, null, null)
        is PlaybackTarget.EpisodeOf -> SubtitleSearchTarget(imdb, target.season, target.episode)
    }
}

/** Parses `tt0133093` or `0133093` into `133093`; zero and overflow are rejected. */
private fun parseImdb(value: String): UInt? {
    val digits = value.removePrefix("tt")
    if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return null
    return digits.toUIntOrNull()?.takeIf { it != 0u }
}

/**
 * Orders results for display and drops machine translations.
 *
 * Languages follow the user's preference order (unlisted languages last, in
 * first-seen order); within a language: hash match, human before AI-translated,
 * trusted uploader, then download count descending. The sort is stable.
 */
internal fun rankSubtitleResults(results: List<Subtitle>, languages: List<String>): List<Subtitle> {
    val unlisted = mutableListOf<String>()
    val keyed = results.filter { !it.machineTranslated }.map { result ->
        var rank = languages.indexOfFirst { eqIgnoreAsciiCase(it, result.language) }
        if (rank < 0) {
            var position = unlisted.indexOfFirst { eqIgnoreAsciiCase(it, result.language) }
            if (position < 0) {
                unlisted += result.language
                position = unlisted.size - 1
            }
            rank = languages.size + position
        }
        rank to result
    }
    return keyed
        .sortedWith(
            compareBy<Pair<Int, Subtitle>> { it.first }
                .thenByDescending { it.second.moviehashMatch }
                .thenBy { it.second.aiTranslated }
                .thenByDescending { it.second.fromTrusted }
                .thenByDescending { it.second.downloadCount },
        )
        .map { it.second }
}

/**
 * The OpenSubtitles movie hash: file size plus the wrapping sum of the
 * little-endian 64-bit words of the first and last 64 KiB. Null when the file
 * is smaller than 64 KiB or either slice is not exactly 64 KiB.
 */
internal fun openSubtitlesHash(size: ULong, head: ByteArray, tail: ByteArray): ULong? {
    if (size < MOVIE_HASH_CHUNK.toULong() || head.size != MOVIE_HASH_CHUNK || tail.size != MOVIE_HASH_CHUNK) {
        return null
    }
    fun sum(bytes: ByteArray): ULong {
        val words = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
        var acc = 0UL
        while (words.hasRemaining()) acc += words.get().toULong()
        return acc
    }
    return size + sum(head) + sum(tail)
}

/**
 * Largest subtitle file the player accepts. Text subtitles are far smaller;
 * image-based PGS (`.sup`) tracks for a feature can reach tens of MiB.
 */
internal val MAX_SUBTITLE_BYTES: ULong = 64UL * 1024UL * 1024UL

/** Subtitle formats the player is asked to load. */
internal enum class SubtitleFormat(val extension: String) {
    SRT("srt"),
    ASS("ass"),
    SSA("ssa"),
    WEB_VTT("vtt"),
    MICRO_DVD("sub"),
    PGS("sup"),
    ;

    companion object {
        /** Matches the file extension ignoring ASCII case; anything else is rejected. */
        fun fromExtension(extension: String): SubtitleFormat? {
            val lower = asciiLower(extension)
            return entries.firstOrNull { it.extension == lower }
        }
    }
}

/** Why a candidate cannot be loaded. Ordered from most to least specific. */
internal enum class SubtitleRejection {
    /** Not a supported subtitle extension (including folders named like one). */
    NOT_SUBTITLE,

    /** A directory or other non-regular file. */
    NOT_FILE,
    EMPTY,
    TOO_LARGE,
}

/** Whether a file the caller observed may be loaded: null when it may, otherwise why not. */
internal fun admitSubtitle(extension: String?, isFile: Boolean, size: ULong): SubtitleRejection? = when {
    extension?.let(SubtitleFormat::fromExtension) == null -> SubtitleRejection.NOT_SUBTITLE
    !isFile -> SubtitleRejection.NOT_FILE
    size == 0UL -> SubtitleRejection.EMPTY
    size > MAX_SUBTITLE_BYTES -> SubtitleRejection.TOO_LARGE
    else -> null
}
