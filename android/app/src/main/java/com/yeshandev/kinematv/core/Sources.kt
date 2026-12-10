// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.ReleaseText.basename
import com.yeshandev.kinematv.core.ReleaseText.isNumber
import com.yeshandev.kinematv.core.ReleaseText.lowercase
import com.yeshandev.kinematv.core.ReleaseText.parseU32
import com.yeshandev.kinematv.core.ReleaseText.parseU64
import com.yeshandev.kinematv.core.ReleaseText.splitOnce
import com.yeshandev.kinematv.core.ReleaseText.splitWords
import com.yeshandev.kinematv.core.ReleaseText.trim
import com.yeshandev.kinematv.core.ReleaseText.words

/** Picks the one file to play from a debrid torrent, or refuses. */
fun chooseFile(target: Target, files: List<DebridFile>, debrid: Debrid, hint: IndexerHint?): FileChoice {
    val (selection, method) = selectFileWithHint(target.toPlayback(), files, debrid, hint)
    val chosen = (selection as? FileSelection.Unique)?.index?.toUInt()
    return FileChoice(chosen, method.label, selection.errorMessage)
}

/** Display tags for a release. They are hints only, never proof of anything. */
fun releaseInfo(name: String, fileName: String?): ReleaseInfo {
    val tags = parseReleaseTags(name)
    val traits = ReleaseTraits.parse(name, fileName)
    return ReleaseInfo(
        resolution = traits.resolution?.label,
        // The display tags read plain words; the release traits also read split
        // spellings such as "H 265" or "AAC2 0", so they fill any gap.
        codec = tags.codec ?: traits.codec?.let {
            when (it) {
                ReleaseTraits.Codec.H265 -> "HEVC"
                ReleaseTraits.Codec.H264 -> "AVC"
                ReleaseTraits.Codec.AV1 -> "AV1"
                ReleaseTraits.Codec.VP9 -> "VP9"
                ReleaseTraits.Codec.XVID -> "XviD"
            }
        },
        audio = tags.audio ?: traits.audio?.let {
            when (it) {
                ReleaseTraits.AudioFormat.AAC -> "AAC"
                ReleaseTraits.AudioFormat.DD -> "DD"
                ReleaseTraits.AudioFormat.DDP -> "DDP"
                ReleaseTraits.AudioFormat.DTS -> "DTS"
                ReleaseTraits.AudioFormat.DTS_HD -> "DTS-HD"
                ReleaseTraits.AudioFormat.TRUE_HD -> "TrueHD"
                ReleaseTraits.AudioFormat.FLAC -> "FLAC"
                ReleaseTraits.AudioFormat.OPUS -> "Opus"
            }
        },
        source = traits.source?.label,
        hdr = listOfNotNull(
            "Dolby Vision".takeIf { traits.hdr.dolbyVision },
            "HDR10+".takeIf { traits.hdr.hdr10Plus },
            "HDR10".takeIf { traits.hdr.hdr10 },
            "HLG".takeIf { traits.hdr.hlg },
        ),
        languages = tags.languages,
        tracker = tags.tracker,
    )
}

/** Orders candidates for the next episode by likeness to the current release. */
fun rankLike(reference: Reference, candidates: List<Candidate>): Ranking {
    val valid = candidates.map { it.copy(infoHash = canonicalInfoHash(it.infoHash)) }
    val order = rankOrder(reference, valid)
    return Ranking(
        order = order.map { (index, similarity) -> Ranked(index.toUInt(), similarity.strong) },
        preselected = preselectedCount(order).toUInt(),
    )
}

internal sealed interface FileSelection {
    data class Unique(val index: Int) : FileSelection

    data class Ambiguous(val indices: List<Int>) : FileSelection

    data object NotFound : FileSelection

    /** Non-unique preparations must show this error, never a file picker. */
    val errorMessage: String?
        get() = if (this is Unique) null else "Couldn't identify the file in this torrent — try another stream."
}

internal enum class FileSelectionMethod(val label: String) {
    FILENAME("filename"),
    FILE_INDEX("file_index"),
    HEURISTIC("heuristic"),
    NONE("none"),
}

/**
 * Select by exact basename, then reliable torrent index, then strict policy.
 * Torrentio/Peerflix indices are zero-based torrent indices. Real-Debrid keeps
 * one-based torrent indices in file IDs (not array positions). AllDebrid IDs in
 * our adapter are synthetic depth-first tree positions: never use them here.
 * Duplicate basenames need an agreeing reliable index, otherwise are ambiguous.
 * Size is deliberately not a tiebreaker: candidate sizes can describe a pack.
 */
internal fun selectFileWithHint(
    target: PlaybackTarget,
    files: List<DebridFile>,
    provider: Debrid,
    hint: IndexerHint?,
): Pair<FileSelection, FileSelectionMethod> {
    val indexed: Int? = run {
        val id = (hint?.fileIndex ?: return@run null).toULong() + 1u
        if (provider != Debrid.REAL_DEBRID) return@run null
        // An index alone carries no file name to cross-check, and indexers have
        // repeated one index for different episodes. Trust it only when the
        // file's own full marker names the target episode.
        val indexOnly = hint.filename.let { it == null || trim(it).isEmpty() }
        files.indices.filter { i ->
            val file = files[i]
            parseU64(file.id) == id &&
                if (indexOnly) eligiblePath(file.path, target) else eligibleHintPath(file.path, target)
        }.singleOrNull()
    }
    val filename = hint?.filename
    if (filename != null) {
        val wanted = lowercase(basename(filename))
        val matches = files.indices.filter { i ->
            wanted == lowercase(basename(files[i].path)) && eligibleHintPath(files[i].path, target)
        }
        when (matches.size) {
            0 -> {}
            1 -> return FileSelection.Unique(matches[0]) to FileSelectionMethod.FILENAME
            else -> {
                val selection = if (indexed != null && indexed in matches) {
                    FileSelection.Unique(indexed)
                } else {
                    FileSelection.Ambiguous(matches)
                }
                return selection to FileSelectionMethod.FILENAME
            }
        }
    }
    if (indexed != null) return FileSelection.Unique(indexed) to FileSelectionMethod.FILE_INDEX
    val selection = selectFile(target, files)
    val method = if (selection is FileSelection.Unique) FileSelectionMethod.HEURISTIC else FileSelectionMethod.NONE
    return selection to method
}

/**
 * Returns original input indices, never ranks by size, ID, or input order.
 * Paths are provider paths, not host filesystem paths. Both slash styles work.
 * Movies admit any non-extra video; episodes require an exact, standalone
 * SxxExx or season x episode marker in the basename. Multiple markers/ranges
 * are conservatively rejected rather than guessing a position within a pack.
 */
internal fun selectFile(target: PlaybackTarget, files: List<DebridFile>): FileSelection {
    val matches = files.indices.filter { eligiblePath(files[it].path, target) }
    return when (matches.size) {
        0 -> FileSelection.NotFound
        1 -> FileSelection.Unique(matches[0])
        else -> FileSelection.Ambiguous(matches)
    }
}

// Explicit identity permits unnumbered episode names, but not contradictory,
// malformed, or multi-episode markers. Strict fallback still requires a marker.
private fun eligibleHintPath(path: String, target: PlaybackTarget): Boolean {
    val stem = eligibleVideoStem(lowercase(path)) ?: return false
    if (target !is PlaybackTarget.EpisodeOf) return true
    val pair = episodeMarker(stem)
    if (pair != null) return pair == (target.season to target.episode)
    // Detect even malformed SxxExx and NxNN tokens, rather than mistaking a
    // rejected range or marker for an unnumbered filename.
    return splitWords(stem).none(::looksLikeMarker)
}

// A token that starts with `s<digit>`, embeds a glued full `s<n>e<n>` (as in
// `shows01e03`), or is `<1-2 digits>x...`. Resolutions (`1920x1080`) and a bare
// `s<digit>` inside a word (`fs88`) do not count.
private fun looksLikeMarker(token: String): Boolean {
    if (token.startsWith('s') && token.getOrNull(1)?.let { it in '0'..'9' } == true) return true
    val glued = token.indices.any { i ->
        token[i] == 's' && run {
            var digits = 0
            while (token.getOrNull(i + 1 + digits)?.let { it in '0'..'9' } == true) digits++
            digits > 0 &&
                token.getOrNull(i + 1 + digits) == 'e' &&
                token.getOrNull(i + 2 + digits)?.let { it in '0'..'9' } == true
        }
    }
    if (glued) return true
    val (season, _) = splitOnce(token, 'x') ?: return false
    return isNumber(season) && season.length <= 2
}

private fun eligiblePath(path: String, target: PlaybackTarget): Boolean {
    val stem = eligibleVideoStem(lowercase(path)) ?: return false
    return when (target) {
        is PlaybackTarget.Movie -> true
        is PlaybackTarget.EpisodeOf -> episodeMarker(stem) == (target.season to target.episode)
    }
}

private val EXTRA_WORDS = setOf("sample", "samples", "trailer", "trailers")

private val PLAYABLE_EXTENSIONS = setOf(
    "mkv", "mp4", "avi", "m4v", "mov", "webm", "ts", "m2ts", "mpg", "mpeg", "wmv", "flv", "ogv",
)

// Receives a lowercase provider path and returns an eligible video basename stem.
private fun eligibleVideoStem(lower: String): String? {
    if (splitWords(lower).any { it in EXTRA_WORDS }) return null
    val name = basename(lower)
    val dot = name.lastIndexOf('.')
    if (dot < 0 || name.substring(dot + 1) !in PLAYABLE_EXTENSIONS) return null
    return name.substring(0, dot)
}

// Tokenization is intentionally strict: concatenated/multi-episode markers such
// as S01E01E02, S01E01-02, or 1x01-02 must not silently select a combined file.
private fun episodeMarker(stem: String): Pair<UInt, UInt>? {
    val tokens = words(stem)
    var found: Pair<UInt, UInt>? = null
    for ((index, token) in tokens.withIndex()) {
        val pair = if (token.startsWith('s')) splitOnce(token.substring(1), 'e') else splitOnce(token, 'x')
        val (season, rawEpisode) = pair ?: continue
        // `WxH` resolutions are not markers: season sides of 3+ digits and
        // episode sides of 4+ digits.
        if (isNumber(season) && (season.length >= 3 || (isNumber(rawEpisode) && rawEpisode.length >= 4))) continue
        // A revision suffix (`S01E05v2`) does not change the episode.
        val revision = splitOnce(rawEpisode, 'v')
        val episode = if (revision != null && isNumber(revision.first) && isNumber(revision.second)) revision.first else rawEpisode
        if (!isNumber(season) || !isNumber(episode)) {
            // A malformed episode-looking token cannot be ignored in favor of
            // another valid marker later in the name.
            if (isNumber(season)) return null
            continue
        }
        val parsed = (parseU32(season) ?: return null) to (parseU32(episode) ?: return null)
        if (found != null) return null
        // A following bare number or E-number is potentially a multi-episode
        // range; reject the file rather than guessing from release metadata.
        val next = tokens.getOrNull(index + 1)
        if (next != null) {
            val number = next.removePrefix("e")
            if (isNumber(number)) return null
        }
        found = parsed
    }
    return found
}
