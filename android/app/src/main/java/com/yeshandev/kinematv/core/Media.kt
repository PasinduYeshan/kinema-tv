// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

/** Menu labels for tracks of one role, in order. `title` is what is playing, used only to shorten added files' names. */
fun trackLabels(role: Role, tracks: List<Track>, title: String?, episodeName: String?): List<TrackLabel> = TODO()

/** Carries the audio and subtitle choice of `previous` to the tracks of `next`, by language and the forced and SDH flags. */
fun carryTracks(previous: List<Track>, next: List<Track>): TrackPlan = TODO()

/** Readable English name for a language code; `null` for "und" and the like. */
fun languageName(code: String): String? = TODO()

/** Languages offered for selection, in display order. */
fun commonLanguages(): List<Language> = TODO()

/** Validated, deduplicated, ordered languages; English when none are usable. */
fun normalizeLanguages(codes: List<String>): List<String> = TODO()

/** What OpenSubtitles is asked for. */
fun subtitleTarget(target: Target): SubtitleSearchTarget? = TODO()

/**
 * Orders search results for display (preferred languages first, then hash match,
 * human translation, trusted uploader, downloads) and drops machine translations.
 */
fun rankSubtitles(results: List<Subtitle>, languages: List<String>): List<Subtitle> = TODO()

/** The OpenSubtitles movie hash, or `null` for a file under 64 KiB or wrong slices. */
fun movieHash(size: ULong, head: ByteArray, tail: ByteArray): ULong? = TODO()

/** Bytes read from each end of a file for [movieHash]. */
fun movieHashChunk(): UInt = TODO()

/** Whether a downloaded subtitle may be loaded: `null` when it may, otherwise the reason to show. */
fun subtitleRejection(extension: String?, size: ULong): String? = TODO()
