// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.ReleaseText.asciiLowercase
import com.yeshandev.kinematv.core.ReleaseText.basename
import com.yeshandev.kinematv.core.ReleaseText.beforeAnnotations
import com.yeshandev.kinematv.core.ReleaseText.endsWithWhitespace
import com.yeshandev.kinematv.core.ReleaseText.isAlphanumeric
import com.yeshandev.kinematv.core.ReleaseText.isNumber
import com.yeshandev.kinematv.core.ReleaseText.lines
import com.yeshandev.kinematv.core.ReleaseText.lowercase
import com.yeshandev.kinematv.core.ReleaseText.parseU32
import com.yeshandev.kinematv.core.ReleaseText.splitOnce
import com.yeshandev.kinematv.core.ReleaseText.trim
import com.yeshandev.kinematv.core.ReleaseText.trimEnd
import com.yeshandev.kinematv.core.ReleaseText.words

/**
 * Traits of a release (episode_continuity/traits.rs). `null` / empty means
 * "not found", which never counts as a match against anything (including
 * another missing trait). Parsing is a pure function of the raw strings.
 */
internal data class ReleaseTraits(
    /** Lowercased release group. */
    val group: String? = null,
    val resolution: Resolution? = null,
    val source: Source? = null,
    val codec: Codec? = null,
    val hdr: HdrFlags = HdrFlags(),
    val audio: AudioFormat? = null,
) {
    /** Video height class. */
    enum class Resolution(val label: String) {
        P480("480p"), P576("576p"), P720("720p"), P1080("1080p"), P1440("1440p"), P2160("2160p"),
    }

    /** Where the video came from. */
    enum class Source(val label: String) {
        REMUX("Remux"), BLU_RAY("BluRay"), WEB_DL("WEB-DL"), WEB_RIP("WEBRip"), HDTV("HDTV"), DVD("DVD"),
    }

    /** Video codec family. */
    enum class Codec { H264, H265, AV1, VP9, XVID }

    /** Audio format family; channel layout is not compared. DD is AC-3, DDP is E-AC-3. */
    enum class AudioFormat { AAC, DD, DDP, DTS, DTS_HD, TRUE_HD, FLAC, OPUS }

    /** High-dynamic-range flags. Equal only when every flag is equal. */
    data class HdrFlags(
        val hdr10: Boolean = false,
        val hdr10Plus: Boolean = false,
        val dolbyVision: Boolean = false,
        val hlg: Boolean = false,
    ) {
        /** No flag was found. This means "unknown", not "SDR". */
        val isEmpty: Boolean get() = this == HdrFlags()
    }

    companion object {
        /**
         * Parses the release (torrent) name; any trait it lacks is then read from
         * the optional file name. Only the first line of a name is used and
         * indexer annotations after `👤 💾 🌐 ⚙` are dropped. File names may
         * carry a path.
         */
        fun parse(releaseName: String, fileName: String?): ReleaseTraits {
            val release = parseOne(clean(releaseName))
            if (fileName == null) return release
            val file = parseOne(basename(clean(fileName)))
            return ReleaseTraits(
                group = release.group ?: file.group,
                resolution = release.resolution ?: file.resolution,
                source = release.source ?: file.source,
                codec = release.codec ?: file.codec,
                hdr = if (release.hdr.isEmpty) file.hdr else release.hdr,
                audio = release.audio ?: file.audio,
            )
        }
    }
}

private fun clean(name: String): String = trim(beforeAnnotations(lines(name).firstOrNull() ?: ""))

private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "avi", "m4v", "mov", "webm", "ts", "wmv")

private fun stripExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot >= 0 && asciiLowercase(name.substring(dot + 1)) in VIDEO_EXTENSIONS) name.substring(0, dot) else name
}

private fun parseOne(raw: String): ReleaseTraits {
    val name = stripExtension(raw)
    val lower = lowercase(name).replace("hdr10+", "hdr10plus").replace("dd+", "ddp")
    val tokens = words(lower)
    var hdr10 = false
    var hdr10Plus = false
    var dolbyVision = false
    var hlg = false
    tokens.forEachIndexed { i, token ->
        when (token) {
            "hdr", "hdr10" -> hdr10 = true
            "hdr10plus" -> hdr10Plus = true
            "dv", "dovi" -> dolbyVision = true
            "dolby" -> if (tokens.getOrNull(i + 1) == "vision") dolbyVision = true
            "hlg" -> hlg = true
        }
    }
    val traits = ReleaseTraits(
        resolution = firstSome(tokens, ::resolutionAt),
        source = firstSome(tokens, ::sourceAt),
        codec = firstSome(tokens, ::codecAt),
        audio = firstSome(tokens, ::audioAt),
        hdr = ReleaseTraits.HdrFlags(hdr10, hdr10Plus, dolbyVision, hlg),
    )
    val hasOtherTraits = traits.resolution != null || traits.source != null || traits.codec != null || traits.audio != null
    return traits.copy(group = groupOf(name, hasOtherTraits))
}

private fun <T : Any> firstSome(tokens: List<String>, f: (List<String>, Int) -> T?): T? =
    tokens.indices.firstNotNullOfOrNull { f(tokens, it) }

private fun resolutionAt(tokens: List<String>, i: Int): ReleaseTraits.Resolution? {
    val token = tokens[i]
    when (token) {
        "2160p", "2160i", "4k" -> return ReleaseTraits.Resolution.P2160
        "1440p" -> return ReleaseTraits.Resolution.P1440
        "1080p", "1080i" -> return ReleaseTraits.Resolution.P1080
        "720p", "720i" -> return ReleaseTraits.Resolution.P720
        "576p", "576i" -> return ReleaseTraits.Resolution.P576
        "480p", "480i" -> return ReleaseTraits.Resolution.P480
    }
    // `1920x1080`, `1448x1080`: classify by height.
    val (width, heightText) = splitOnce(token, 'x') ?: return null
    if (width.length !in 3..4 || !isNumber(width)) return null
    val height = parseU32(heightText)?.takeIf { heightText.length >= 3 } ?: return null
    return when {
        height >= 2000u -> ReleaseTraits.Resolution.P2160
        height >= 1300u -> ReleaseTraits.Resolution.P1440
        height >= 900u -> ReleaseTraits.Resolution.P1080
        height >= 650u -> ReleaseTraits.Resolution.P720
        height >= 520u -> ReleaseTraits.Resolution.P576
        height >= 400u -> ReleaseTraits.Resolution.P480
        else -> null
    }
}

private fun sourceAt(tokens: List<String>, i: Int): ReleaseTraits.Source? {
    val next = tokens.getOrNull(i + 1)
    return when (tokens[i]) {
        "remux", "bdremux" -> ReleaseTraits.Source.REMUX
        "bluray", "bdrip", "brrip", "bd", "bdmv" -> ReleaseTraits.Source.BLU_RAY
        "blu" -> if (next == "ray") ReleaseTraits.Source.BLU_RAY else null
        "webrip", "webr" -> ReleaseTraits.Source.WEB_RIP
        "web" -> if (next == "rip") ReleaseTraits.Source.WEB_RIP else ReleaseTraits.Source.WEB_DL
        "webdl" -> ReleaseTraits.Source.WEB_DL
        "hdtv", "pdtv", "dsr" -> ReleaseTraits.Source.HDTV
        "dvdrip", "dvd", "dvd5", "dvd9" -> ReleaseTraits.Source.DVD
        else -> null
    }
}

private fun codecAt(tokens: List<String>, i: Int): ReleaseTraits.Codec? {
    val next = tokens.getOrNull(i + 1)
    return when (tokens[i]) {
        "x265", "h265", "hevc" -> ReleaseTraits.Codec.H265
        "x264", "h264", "avc" -> ReleaseTraits.Codec.H264
        "h", "x" -> when (next) {
            "265" -> ReleaseTraits.Codec.H265
            "264" -> ReleaseTraits.Codec.H264
            else -> null
        }
        "av1" -> ReleaseTraits.Codec.AV1
        "vp9" -> ReleaseTraits.Codec.VP9
        "xvid", "divx" -> ReleaseTraits.Codec.XVID
        else -> null
    }
}

private fun audioAt(tokens: List<String>, i: Int): ReleaseTraits.AudioFormat? {
    val token = tokens[i]
    val next = tokens.getOrNull(i + 1)
    // The prefix followed by nothing or only ASCII digits.
    fun numericSuffix(prefix: String) = token.startsWith(prefix) && token.substring(prefix.length).all { it in '0'..'9' }
    return when {
        token == "eac3" || token.startsWith("ddp") -> ReleaseTraits.AudioFormat.DDP
        token == "ac3" || numericSuffix("dd") -> ReleaseTraits.AudioFormat.DD
        numericSuffix("aac") -> ReleaseTraits.AudioFormat.AAC
        token == "dtshd" || (token == "dts" && next == "hd") -> ReleaseTraits.AudioFormat.DTS_HD
        token == "dts" -> ReleaseTraits.AudioFormat.DTS
        token == "truehd" -> ReleaseTraits.AudioFormat.TRUE_HD
        numericSuffix("flac") -> ReleaseTraits.AudioFormat.FLAC
        token == "opus" -> ReleaseTraits.AudioFormat.OPUS
        else -> null
    }
}

/** Words that appear where a group would, but name a trait or a release flag. */
private val NOT_GROUPS = setOf(
    "web", "dl", "webdl", "rip", "webrip", "bluray", "blu", "ray", "bdrip", "brrip", "remux", "hdtv", "dvd", "dvdrip",
    "repack", "proper", "internal", "multi", "dual", "dubbed", "subbed", "subs", "sub", "extended", "remastered",
    "complete", "season", "hdr", "hdr10", "dv", "sdr", "atmos", "10bit", "8bit", "eng", "english", "x264", "x265",
    "h264", "h265", "hevc", "avc", "aac", "ac3", "ddp", "dts", "flac", "mkv", "mp4", "avi", "video", "raw",
)

private fun isTraitWord(token: String): Boolean {
    val alone = listOf(token)
    return token in NOT_GROUPS ||
        resolutionAt(alone, 0) != null ||
        sourceAt(alone, 0) != null ||
        codecAt(alone, 0) != null ||
        audioAt(alone, 0) != null ||
        isEpisodeLike(token)
}

private fun isEpisodeLike(token: String): Boolean {
    val rest = if (token.startsWith("ep")) token.substring(2) else if (token.startsWith('e')) token.substring(1) else null
    if (rest != null && isNumber(rest)) return true
    val (a, b) = splitOnce(token, 'e') ?: splitOnce(token, 'x') ?: return false
    return isNumber(a.removePrefix("s")) && isNumber(b)
}

private fun validGroup(text: String, allowSeparators: Boolean): Boolean {
    if (text.codePointCount(0, text.length) !in 2..32) return false
    val allowed = text.codePoints().allMatch { cp ->
        isAlphanumeric(cp) || (allowSeparators && (cp == '-'.code || cp == '_'.code || cp == ' '.code || cp == '.'.code))
    }
    if (!allowed) return false
    val lower = lowercase(text)
    // Pure numbers (years, episode numbers) and 8-digit hex CRCs are not groups.
    if (isNumber(lower) || (lower.length == 8 && lower.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })) {
        return false
    }
    return words(lower).none(::isTraitWord)
}

private fun groupOf(rawName: String, hasOtherTraits: Boolean): String? {
    val name = trim(rawName)
    // `[Group] Title ...`
    if (name.startsWith('[')) {
        val inner = splitOnce(name.substring(1), ']')?.first?.let(::trim)
        if (inner != null && validGroup(inner, true)) return lowercase(inner)
    }
    // Trailing bracket groups: take the last valid one, then drop them all.
    var body = name
    var suffix: String? = null
    while (body.endsWith(']')) {
        val open = body.lastIndexOf('[')
        if (open < 0) break
        val inner = trim(body.substring(open + 1, body.length - 1))
        if (suffix == null && validGroup(inner, true)) suffix = lowercase(inner)
        body = trimEnd(body.substring(0, open))
    }
    if (suffix != null) return suffix
    // Scene style `...x265-GROUP`; needs another trait so a hyphenated title
    // alone is not read as a group.
    if (!hasOtherTraits) return null
    val dash = body.lastIndexOf('-')
    if (dash < 0) return null
    val head = body.substring(0, dash)
    val tail = body.substring(dash + 1)
    if (head.isEmpty() || endsWithWhitespace(head) || !validGroup(tail, false)) return null
    return lowercase(tail)
}
