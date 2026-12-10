// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.MediaText.asciiLower
import com.yeshandev.kinematv.core.MediaText.asciiUpper
import com.yeshandev.kinematv.core.MediaText.containsWhitespace
import com.yeshandev.kinematv.core.MediaText.eqIgnoreAsciiCase
import com.yeshandev.kinematv.core.MediaText.isAlphanumeric
import com.yeshandev.kinematv.core.MediaText.isAsciiAlphanumeric
import com.yeshandev.kinematv.core.MediaText.isAsciiDigit
import com.yeshandev.kinematv.core.MediaText.isWhitespace
import com.yeshandev.kinematv.core.MediaText.trim
import com.yeshandev.kinematv.core.MediaText.trimEnd
import com.yeshandev.kinematv.core.MediaText.utf8Length

// Readable labels for audio and subtitle tracks.
//
// Track metadata comes straight from containers and file names, so titles are
// often release-group watermarks ("www.example.site") or file names, and
// languages are raw codes. These rules lead with a language name, keep only
// meaningful titles, and put the source in a separate detail.
//
// Indices below are UTF-16 offsets where upstream uses UTF-8 byte offsets. They
// only ever land on character boundaries and are compared with ASCII, so the
// two agree.

/** Longest title or file name shown before it is shortened with "…". */
private const val MAX_TITLE_CHARS = 40

/**
 * Names of what is playing, used only to shorten added files' names for
 * display ("Immortal.2026.720p.WEBRip" → "720p WEBRip"). Never identity.
 */
internal data class MediaNames(val title: String, val episodeName: String?)

/** Labels for one menu, in order. Rows that would read the same are numbered. */
internal fun labelTracks(role: Role, tracks: List<Track>, names: MediaNames?): List<TrackLabel> {
    val labels = tracks.map { trackLabel(role, it, names) }
    val primaries = labels.map { it.primary }
    val seen = mutableMapOf<String, Int>()
    return labels.map { label ->
        if (primaries.count { it == label.primary } < 2) return@map label
        val index = (seen[label.primary] ?: 0) + 1
        seen[label.primary] = index
        label.copy(primary = numbered(label.primary, index))
    }
}

/** "English · SDH" numbers its name part: "English 2 · SDH". */
private fun numbered(primary: String, index: Int): String {
    val at = primary.indexOf(" · ")
    return if (at < 0) "$primary $index" else "${primary.substring(0, at)} $index${primary.substring(at)}"
}

/** One track's label; the track's own `role` is not used, the menu's [role] is. */
internal fun trackLabel(role: Role, track: Track, names: MediaNames?): TrackLabel {
    val language = track.lang?.let(::languageNameOf)
    val layout = if (role == Role.AUDIO) track.channels?.let(::channelLayout) else null
    val raw = track.title?.let(::trim)?.takeIf { it.isNotEmpty() }
    // An added file's name minus the playing title: its release details.
    val release = raw?.takeIf { track.external }
        ?.let { t -> names?.let { releaseDetails(fileStem(t), it, track.lang) } }
    val stem = raw?.takeIf { track.external }?.let { spaced(fileStem(it)) }
    val title = (stem ?: raw)
        ?.takeIf { meaningfulTitle(it, track.lang, language) }
        ?.takeIf { layout == null || !eqIgnoreAsciiCase(it, layout) }
    val parts = mutableListOf<String>()
    when {
        language != null && track.external -> {
            parts += language
            release?.let { parts += shorten(it) }
        }
        language != null && title != null -> {
            parts += language
            parts += shorten(title)
        }
        language != null -> parts += language
        // A file's name is the only name it has, less what is playing.
        title != null -> parts += shorten(release ?: title)
        else -> parts += "Track ${track.id}"
    }
    layout?.let { parts += it }
    if (track.forced) parts += "Forced"
    if (track.hearingImpaired) parts += "SDH"
    val format = track.codec?.let { codecName(role, it) }
    val origin = track.source?.let(::trim)?.takeIf { it.isNotEmpty() } ?: "File"
    val detail = when {
        track.external -> if (format != null) "$origin · $format" else origin
        role == Role.SUBTITLE -> "Built-in"
        else -> format
    }
    return TrackLabel(parts.joinToString(" · "), detail)
}

/** A title worth showing: not a web address/watermark and not just the language. */
internal fun meaningfulTitle(title: String, code: String?, language: String?): Boolean {
    val t = trim(title).trim { it == '[' || it == ']' || it == '(' || it == ')' }
    if (t.isEmpty()) return false
    val lower = asciiLower(t)
    if ("www." in lower || "http://" in lower || "https://" in lower) return false
    // A single dotted token ending in a letters-only suffix: "YTS.MX", "site.org".
    if (!containsWhitespace(t)) {
        val dot = t.lastIndexOf('.')
        if (dot > 0) {
            val tail = t.substring(dot + 1)
            if (utf8Length(tail) in 2..10 && tail.all { it in 'a'..'z' || it in 'A'..'Z' }) return false
        }
    }
    val same = { other: String -> lower == asciiLower(other) }
    return !((code != null && same(code)) || (language != null && same(language)))
}

/**
 * The part of a file stem after the playing title (and a following year,
 * episode tag or episode name), with dot/underscore separators made spaces.
 * Null when the stem does not start with the title or nothing is left.
 */
internal fun releaseDetails(stem: String, names: MediaNames, lang: String?): String? {
    var at = matchWords(stem, 0, names.title) ?: return null
    while (true) {
        val start = skipSeparators(stem, at)
        val next = yearEnd(stem, start)
            ?: episodeTagEnd(stem, start)
            ?: names.episodeName?.let { matchWords(stem, start, it) }
        if (next != null && next > start) at = next else break
    }
    var rest = trimEnd(stem.substring(skipSeparators(stem, at)), ::isSeparator)
    // A trailing language tag ("….en") is already the language column.
    val code = lang?.let(::trim)?.takeIf { it.isNotEmpty() }
    if (code != null) {
        val split = lastSeparator(rest)
        if (split != null && eqIgnoreAsciiCase(rest.substring(split.second), code)) {
            rest = trimEnd(rest.substring(0, split.first), ::isSeparator)
        }
    }
    if (rest.isEmpty() || eqIgnoreAsciiCase(rest, lang ?: "")) return null
    return spaced(rest)
}

private fun isSeparator(cp: Int): Boolean =
    isWhitespace(cp) || cp == '.'.code || cp == '_'.code || cp == '-'.code || cp == '['.code ||
        cp == ']'.code || cp == '('.code || cp == ')'.code || cp == '·'.code

/** `rsplit_once(is_separator)`: the last separator's start and the index after it. */
private fun lastSeparator(text: String): Pair<Int, Int>? {
    var end = text.length
    while (end > 0) {
        val cp = text.codePointBefore(end)
        val start = end - Character.charCount(cp)
        if (isSeparator(cp)) return start to end
        end = start
    }
    return null
}

private fun skipSeparators(text: String, from: Int): Int {
    var i = from
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (!isSeparator(cp)) return i
        i += Character.charCount(cp)
    }
    return text.length
}

/**
 * Matches [words]' letters and digits at [from], ignoring case, punctuation and
 * separators; ends on a word boundary. Returns the index after the match.
 */
private fun matchWords(text: String, from: Int, words: String): Int? {
    val wanted = words.codePoints().filter(::isAlphanumeric)
        .flatMap { java.util.Arrays.stream(MediaText.lowercase(it)) }.toArray()
    if (wanted.isEmpty()) return null
    var next = 0
    var end = from
    var i = from
    while (i < text.length) {
        if (next == wanted.size) break
        val c = text.codePointAt(i)
        val width = Character.charCount(c)
        if (isAlphanumeric(c)) {
            for (lower in MediaText.lowercase(c)) {
                if (next >= wanted.size || wanted[next] != lower) return null
                next++
            }
            end = i + width
        }
        i += width
    }
    if (next < wanted.size || (end < text.length && isAlphanumeric(text.codePointAt(end)))) return null
    return end
}

private fun boundary(text: String, end: Int): Int? =
    end.takeIf { it >= text.length || !isAlphanumeric(text.codePointAt(it)) }

private fun digits(text: String, from: Int, min: Int, max: Int): Int? {
    var count = 0
    while (from + count < text.length && text[from + count] in '0'..'9') count++
    return if (count in min..max) from + count else null
}

/** "2026" from 1900 to 2099. */
private fun yearEnd(text: String, from: Int): Int? {
    val end = digits(text, from, 4, 4) ?: return null
    val century = text.substring(from, from + 2)
    if (century != "19" && century != "20") return null
    return boundary(text, end)
}

/** "S01E04", "s1.e4", "S01E04E05" or "1x04". */
private fun episodeTagEnd(text: String, from: Int): Int? {
    if (text.getOrNull(from).let { it == 's' || it == 'S' }) {
        var at = digits(text, from + 1, 1, 2) ?: return null
        if (text.getOrNull(at).let { it == '.' || it == ' ' || it == '_' || it == '-' }) at++
        var episodes = 0
        while (text.getOrNull(at).let { it == 'e' || it == 'E' }) {
            at = digits(text, at + 1, 1, 3) ?: return null
            episodes++
        }
        return if (episodes > 0) boundary(text, at) else null
    }
    val at = digits(text, from, 1, 2) ?: return null
    if (!text.getOrNull(at).let { it == 'x' || it == 'X' }) return null
    return boundary(text, digits(text, at + 1, 2, 3) ?: return null)
}

/** Dots and underscores become spaces, except decimal points ("AAC5.1", "H.264"). */
private fun spaced(text: String): String {
    if (' ' in text) return text
    val chars = text.codePoints().toArray()
    val out = StringBuilder(text.length)
    for ((i, c) in chars.withIndex()) {
        val prev = chars.getOrNull(i - 1)
        val next = chars.getOrNull(i + 1)
        // "5.1"/"2.0" channel layouts and "H.264"/"H.265" codecs keep their dot.
        val layout = prev != null && isAsciiDigit(prev) &&
            next != null && isAsciiDigit(next) &&
            !(chars.getOrNull(i + 2)?.let(::isAsciiAlphanumeric) ?: false)
        val codec = (prev == 'H'.code || prev == 'h'.code) &&
            (i < 2 || !isAlphanumeric(chars[i - 2])) &&
            next != null && isAsciiDigit(next)
        val decimal = c == '.'.code && (layout || codec)
        if ((c == '.'.code || c == '_'.code) && !decimal) out.append(' ') else out.appendCodePoint(c)
    }
    return out.toString()
}

private val TRACK_FILE_EXTENSIONS =
    setOf("srt", "ass", "ssa", "vtt", "sub", "sup", "idx", "mka", "ac3", "aac", "flac", "mp3", "opus", "dts")

/** mpv titles external tracks with the file name; drop a known extension. */
private fun fileStem(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0 && asciiLower(name.substring(dot + 1)) in TRACK_FILE_EXTENSIONS) name.substring(0, dot) else name
}

private fun shorten(text: String): String {
    if (text.codePointCount(0, text.length) <= MAX_TITLE_CHARS) return text
    var kept = text.substring(0, text.offsetByCodePoints(0, MAX_TITLE_CHARS - 1))
    // Prefer ending on a whole word when one ends past the halfway point.
    val space = kept.lastIndexOf(' ')
    if (space >= 0 && kept.codePointCount(0, space) > MAX_TITLE_CHARS / 2) kept = kept.substring(0, space)
    return "${trimEnd(kept)}…"
}

private fun channelLayout(channels: UInt): String? = when (channels) {
    1u -> "Mono"
    2u -> "Stereo"
    6u -> "5.1"
    8u -> "7.1"
    else -> null
}

private fun codecName(role: Role, codec: String): String? {
    val c = asciiLower(codec)
    return when (role) {
        Role.SUBTITLE -> when (c) {
            "subrip", "srt" -> "SRT"
            "ass", "ssa" -> "ASS"
            "webvtt" -> "VTT"
            "hdmv_pgs_subtitle" -> "PGS"
            "dvd_subtitle" -> "VobSub"
            "microdvd" -> "SUB"
            "mov_text" -> "Text"
            else -> null
        }
        Role.AUDIO -> when {
            c == "aac" -> "AAC"
            c == "ac3" -> "AC-3"
            c == "eac3" -> "E-AC-3"
            c == "dts" -> "DTS"
            c == "truehd" -> "TrueHD"
            c == "flac" -> "FLAC"
            c == "opus" -> "Opus"
            c == "vorbis" -> "Vorbis"
            c == "mp3" -> "MP3"
            c.startsWith("pcm") -> "PCM"
            else -> null
        }
    }
}

/**
 * "en", "eng", "en-IN", "zh-Hant" → a readable English name. Unknown codes
 * fall back to the code in capitals; "und"/"mul"/"zxx" mean no language.
 */
internal fun languageNameOf(code: String): String? {
    val trimmed = trim(code)
    val parts = trimmed.split('-', '_')
    val base = asciiLower(parts[0])
    if (base.isEmpty() || base in setOf("und", "mul", "zxx", "mis")) return null
    val name = baseLanguage(base) ?: return asciiUpper(trimmed)
    // Lengths are UTF-8 bytes, as upstream's `str::len`.
    val qualifier = parts.drop(1).firstNotNullOfOrNull { part ->
        when (utf8Length(part)) {
            4 -> scriptName(part)
            2, 3 -> regionName(part) ?: asciiUpper(part)
            else -> null
        }
    }
    return if (qualifier != null) "$name ($qualifier)" else name
}

private fun scriptName(script: String): String? = when (asciiLower(script)) {
    "hans" -> "Simplified"
    "hant" -> "Traditional"
    "latn" -> "Latin"
    "cyrl" -> "Cyrillic"
    else -> null
}

private fun regionName(region: String): String? = when (asciiUpper(region)) {
    "US" -> "US"
    "GB", "UK" -> "UK"
    "IN" -> "India"
    "LK" -> "Sri Lanka"
    "AU" -> "Australia"
    "CA" -> "Canada"
    "BR" -> "Brazil"
    "PT" -> "Portugal"
    "ES" -> "Spain"
    "MX" -> "Mexico"
    "419" -> "Latin America"
    "FR" -> "France"
    "BE" -> "Belgium"
    "CH" -> "Switzerland"
    "DE" -> "Germany"
    "AT" -> "Austria"
    "CN" -> "China"
    "TW" -> "Taiwan"
    "HK" -> "Hong Kong"
    "SG" -> "Singapore"
    "MY" -> "Malaysia"
    else -> null
}

private fun baseLanguage(code: String): String? = when (code) {
    "en", "eng" -> "English"
    "ta", "tam" -> "Tamil"
    "hi", "hin" -> "Hindi"
    "te", "tel" -> "Telugu"
    "ml", "mal" -> "Malayalam"
    "kn", "kan" -> "Kannada"
    "si", "sin" -> "Sinhala"
    "bn", "ben" -> "Bengali"
    "mr", "mar" -> "Marathi"
    "gu", "guj" -> "Gujarati"
    "pa", "pan" -> "Punjabi"
    "ur", "urd" -> "Urdu"
    "ne", "nep" -> "Nepali"
    "es", "spa" -> "Spanish"
    "fr", "fre", "fra" -> "French"
    "de", "ger", "deu" -> "German"
    "it", "ita" -> "Italian"
    "pt", "por" -> "Portuguese"
    "nl", "dut", "nld" -> "Dutch"
    "sv", "swe" -> "Swedish"
    "no", "nor" -> "Norwegian"
    "nb", "nob" -> "Norwegian Bokmål"
    "nn", "nno" -> "Norwegian Nynorsk"
    "da", "dan" -> "Danish"
    "fi", "fin" -> "Finnish"
    "is", "ice", "isl" -> "Icelandic"
    "pl", "pol" -> "Polish"
    "cs", "cze", "ces" -> "Czech"
    "sk", "slo", "slk" -> "Slovak"
    "sl", "slv" -> "Slovenian"
    "hr", "hrv" -> "Croatian"
    "sr", "srp" -> "Serbian"
    "bs", "bos" -> "Bosnian"
    "mk", "mac", "mkd" -> "Macedonian"
    "bg", "bul" -> "Bulgarian"
    "ro", "rum", "ron" -> "Romanian"
    "hu", "hun" -> "Hungarian"
    "el", "gre", "ell" -> "Greek"
    "tr", "tur" -> "Turkish"
    "ru", "rus" -> "Russian"
    "uk", "ukr" -> "Ukrainian"
    "be", "bel" -> "Belarusian"
    "lt", "lit" -> "Lithuanian"
    "lv", "lav" -> "Latvian"
    "et", "est" -> "Estonian"
    "sq", "alb", "sqi" -> "Albanian"
    "hy", "arm", "hye" -> "Armenian"
    "ka", "geo", "kat" -> "Georgian"
    "eu", "baq", "eus" -> "Basque"
    "ca", "cat" -> "Catalan"
    "gl", "glg" -> "Galician"
    "ga", "gle" -> "Irish"
    "cy", "wel", "cym" -> "Welsh"
    "ar", "ara" -> "Arabic"
    "he", "heb" -> "Hebrew"
    "fa", "per", "fas" -> "Persian"
    "ku", "kur" -> "Kurdish"
    "zh", "chi", "zho" -> "Chinese"
    "yue" -> "Cantonese"
    "cmn" -> "Mandarin"
    "ja", "jpn" -> "Japanese"
    "ko", "kor" -> "Korean"
    "th", "tha" -> "Thai"
    "vi", "vie" -> "Vietnamese"
    "id", "ind" -> "Indonesian"
    "ms", "may", "msa" -> "Malay"
    "fil", "tl", "tgl" -> "Filipino"
    "my", "bur", "mya" -> "Burmese"
    "km", "khm" -> "Khmer"
    "lo", "lao" -> "Lao"
    "mn", "mon" -> "Mongolian"
    "kk", "kaz" -> "Kazakh"
    "uz", "uzb" -> "Uzbek"
    "az", "aze" -> "Azerbaijani"
    "sw", "swa" -> "Swahili"
    "am", "amh" -> "Amharic"
    "af", "afr" -> "Afrikaans"
    "zu", "zul" -> "Zulu"
    "la", "lat" -> "Latin"
    else -> null
}
