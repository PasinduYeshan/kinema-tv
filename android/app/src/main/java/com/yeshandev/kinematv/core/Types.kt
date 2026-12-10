// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

/** Thrown for input that names nothing playable. */
sealed class CoreException(message: String) : Exception(message) {
    class InvalidImdbId : CoreException("Not a valid IMDb ID.")
    class InvalidInfoHash : CoreException("Not a valid torrent hash.")
}

enum class Debrid { REAL_DEBRID, ALL_DEBRID }

enum class Role { AUDIO, SUBTITLE }

/** A movie (`season` and `episode` absent) or one series episode. */
data class Target(val imdbId: String, val season: UInt?, val episode: UInt?)

data class DebridFile(val id: String, val path: String, val size: ULong)

data class IndexerHint(val fileIndex: UInt?, val filename: String?)

/**
 * `chosen` is set only for a unique match. Otherwise `error` holds the message
 * to show; the app must not guess a file.
 */
data class FileChoice(val chosen: UInt?, val method: String, val error: String?)

data class ReleaseInfo(
    val resolution: String?,
    val codec: String?,
    val audio: String?,
    /** Where the release came from: "WEB-DL", "BluRay", "Remux" and so on. */
    val source: String?,
    /** HDR formats the name mentions, best first: "Dolby Vision", "HDR10+", "HDR10", "HLG". */
    val hdr: List<String>,
    val languages: List<String>,
    val tracker: String?,
)

data class Candidate(
    val infoHash: String,
    val name: String,
    val fileIndex: UInt?,
    val filename: String?,
    val size: ULong?,
    val seeders: UInt?,
)

data class Reference(val name: String, val fileName: String?, val size: ULong?)

/** `index` is the position in the input list; `strong` means same group and resolution. */
data class Ranked(val index: UInt, val strong: Boolean)

data class Ranking(val order: List<Ranked>, val preselected: UInt)

data class Episode(val season: UInt, val episode: UInt)

data class SeasonCount(val season: UInt, val episodes: UInt)

data class Mark(val season: UInt, val episode: UInt, val watched: Boolean)

data class Checkpoint(val season: UInt, val episode: UInt, val updatedAt: Long)

data class Neighbours(val previous: Episode?, val next: Episode?)

/**
 * One audio or subtitle track as the player reports it. `codec` uses mpv's
 * names ("subrip", "eac3"); `source` names where an added file came from.
 */
data class Track(
    val id: Long,
    val role: Role,
    val title: String?,
    val lang: String?,
    val codec: String?,
    val channels: UInt?,
    val selected: Boolean,
    val external: Boolean,
    val forced: Boolean,
    val hearingImpaired: Boolean,
    val source: String?,
)

data class TrackLabel(val primary: String, val detail: String?)

/** Track IDs to select; `null` leaves the player's own choice. */
data class TrackPlan(val audio: Long?, val subtitle: Long?)

data class Language(val code: String, val name: String)

/** What OpenSubtitles is asked for; `season` and `episode` are set for an episode. */
data class SubtitleSearchTarget(val imdb: UInt, val season: UInt?, val episode: UInt?)

data class Subtitle(
    val fileId: ULong,
    val language: String,
    val release: String,
    val fileName: String?,
    val downloadCount: ULong,
    val hearingImpaired: Boolean,
    val foreignPartsOnly: Boolean,
    val aiTranslated: Boolean,
    val machineTranslated: Boolean,
    val fromTrusted: Boolean,
    val moviehashMatch: Boolean,
    val format: String?,
)

/** A validated playback target: `season` and `episode` are both set for an episode. */
internal sealed interface PlaybackTarget {
    val imdbId: String

    data class Movie(override val imdbId: String) : PlaybackTarget

    data class EpisodeOf(override val imdbId: String, val season: UInt, val episode: UInt) : PlaybackTarget
}

/** `tt` followed by at least seven ASCII digits. */
internal fun validImdbId(value: String): Boolean {
    if (!value.startsWith("tt")) return false
    val digits = value.substring(2)
    return digits.length >= 7 && digits.all { it in '0'..'9' }
}

internal fun Target.toPlayback(): PlaybackTarget {
    if (!validImdbId(imdbId)) throw CoreException.InvalidImdbId()
    val s = season
    val e = episode
    return if (s != null && e != null) PlaybackTarget.EpisodeOf(imdbId, s, e) else PlaybackTarget.Movie(imdbId)
}
