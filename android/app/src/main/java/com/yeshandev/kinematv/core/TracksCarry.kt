// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.MediaText.asciiLower
import com.yeshandev.kinematv.core.MediaText.trim

// Audio and subtitle choices that survive an episode change.
//
// A new file has new track IDs, so the previous choice is carried by what the
// user can recognise: the language and the forced and SDH flags. Nothing here
// selects by ID, title or position. With no match the caller leaves the
// player's own default alone.

/** What identifies a selected track across files. */
private data class TrackPreference(
    /** Canonical language (ISO 639-1 where known), never empty. */
    val language: String,
    val forced: Boolean,
    val hearingImpaired: Boolean,
) {
    fun matches(track: Track) = preferenceOf(track) == this
}

/**
 * Null when the track names no usable language (`und`, `mul`, empty). Without a
 * language there is nothing to match on, so a choice is not carried.
 */
private fun preferenceOf(track: Track): TrackPreference? {
    val language = canonicalLanguage(track.lang ?: return null) ?: return null
    return TrackPreference(language, track.forced, track.hearingImpaired)
}

/** The previous selection of each kind, captured before the source changes. */
internal class TrackCarry private constructor(
    private val audio: TrackPreference?,
    private val subtitle: TrackPreference?,
) {
    val isEmpty get() = audio == null && subtitle == null

    /**
     * Plans the selection for the observed [tracks] of the new file. A kind whose
     * matching track is already selected needs no command, so it is omitted.
     */
    fun plan(tracks: List<Track>): TrackPlan {
        fun pick(role: Role, preference: TrackPreference?): Long? {
            if (preference == null) return null
            val found = tracks.firstOrNull { it.role == role && preference.matches(it) } ?: return null
            return if (found.selected) null else found.id
        }
        return TrackPlan(audio = pick(Role.AUDIO, audio), subtitle = pick(Role.SUBTITLE, subtitle))
    }

    companion object {
        /**
         * Captures the selected audio and subtitle track. A sidecar subtitle the
         * user added to the old file is not carried: it does not exist in the next.
         */
        fun capture(tracks: List<Track>): TrackCarry {
            fun selected(role: Role) =
                tracks.firstOrNull { it.role == role && it.selected && !it.external }?.let(::preferenceOf)
            return TrackCarry(selected(Role.AUDIO), selected(Role.SUBTITLE))
        }
    }
}

/**
 * `eng`, `en`, `en-IN` and `en_US` are one language. Unknown codes compare as
 * their lowercase primary subtag; `und`/`mul`/`zxx` name no language.
 */
private fun canonicalLanguage(code: String): String? {
    val primary = asciiLower(trim(code).split('-', '_')[0])
    if (primary.isEmpty() || primary in setOf("und", "mul", "zxx", "mis")) return null
    return normalizeLanguageCode(primary) ?: primary
}
