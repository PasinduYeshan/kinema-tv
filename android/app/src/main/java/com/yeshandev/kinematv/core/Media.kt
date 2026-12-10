// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

// Track labels, track carry-over and subtitle search rules. The rules live in
// Tracks.kt, TracksCarry.kt, SubtitleLanguages.kt and SubtitleSearch.kt.

/** Menu labels for tracks of one role, in order. `title` is what is playing, used only to shorten added files' names. */
fun trackLabels(role: Role, tracks: List<Track>, title: String?, episodeName: String?): List<TrackLabel> =
    labelTracks(role, tracks, title?.let { MediaNames(it, episodeName) })

/** Carries the audio and subtitle choice of `previous` to the tracks of `next`, by language and the forced and SDH flags. */
fun carryTracks(previous: List<Track>, next: List<Track>): TrackPlan = TrackCarry.capture(previous).plan(next)

/** Readable English name for a language code; `null` for "und" and the like. */
fun languageName(code: String): String? = languageNameOf(code)

/** Languages offered for selection, in display order. */
fun commonLanguages(): List<Language> = SUBTITLE_LANGUAGES.map { (code, _) -> Language(code, languageDisplayName(code)) }

/** Validated, deduplicated, ordered languages; English when none are usable. */
fun normalizeLanguages(codes: List<String>): List<String> =
    ((SubtitleLanguages.of(codes) as? SubtitleLanguages.Valid) ?: SubtitleLanguages.DEFAULT).codes

/** What OpenSubtitles is asked for. */
fun subtitleTarget(target: Target): SubtitleSearchTarget? = subtitleSearchTarget(target.toPlayback())

/**
 * Orders search results for display (preferred languages first, then hash match,
 * human translation, trusted uploader, downloads) and drops machine translations.
 */
fun rankSubtitles(results: List<Subtitle>, languages: List<String>): List<Subtitle> = rankSubtitleResults(results, languages)

/** The OpenSubtitles movie hash, or `null` for a file under 64 KiB or wrong slices. */
fun movieHash(size: ULong, head: ByteArray, tail: ByteArray): ULong? = openSubtitlesHash(size, head, tail)

/** Bytes read from each end of a file for [movieHash]. */
fun movieHashChunk(): UInt = MOVIE_HASH_CHUNK.toUInt()

/** Whether a downloaded subtitle may be loaded: `null` when it may, otherwise the reason to show. */
fun subtitleRejection(extension: String?, size: ULong): String? =
    when (admitSubtitle(extension, isFile = true, size = size)) {
        null -> null
        SubtitleRejection.NOT_SUBTITLE, SubtitleRejection.NOT_FILE -> "That file isn't a subtitle format Kinema can load."
        SubtitleRejection.EMPTY -> "The subtitle file is empty."
        SubtitleRejection.TOO_LARGE -> "The subtitle file is too large."
    }
