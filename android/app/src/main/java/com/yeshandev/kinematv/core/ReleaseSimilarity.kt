// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

import com.yeshandev.kinematv.core.ReleaseText.asciiLowercase
import com.yeshandev.kinematv.core.ReleaseText.compareCodePoints
import com.yeshandev.kinematv.core.ReleaseText.permille

/**
 * How alike a candidate is to the reference (episode_continuity/resolve.rs).
 * Fields are in priority order and compare in that order, so a greater value
 * is a closer match. A trait missing on either side never matches.
 */
internal data class Similarity(
    val group: Boolean,
    val resolution: Boolean,
    val source: Boolean,
    val codec: Boolean,
    /** Both sides list HDR/DV flags and they are equal. */
    val hdr: Boolean,
    val audio: Boolean,
    /** `min / max` of the sizes in permille (0 when either is unknown). */
    val sizePermille: Int,
    /** Unverified hint; the last tiebreak. `null` ranks below any count. */
    val seeders: UInt?,
) : Comparable<Similarity> {
    /** A strong match: release group AND resolution both present and equal. */
    val strong: Boolean get() = group && resolution

    override fun compareTo(other: Similarity): Int = compareValuesBy(
        this, other,
        { it.group }, { it.resolution }, { it.source }, { it.codec }, { it.hdr }, { it.audio },
        { it.sizePermille }, { it.seeders },
    )
}

/** Upper bound of [preselectedCount]. */
internal const val MAX_PRESELECTED = 3

/** A canonical lowercase BitTorrent v1 info hash: exactly 40 ASCII hex digits. */
internal fun canonicalInfoHash(value: String): String {
    val hex = value.length == 40 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    if (!hex) throw CoreException.InvalidInfoHash()
    return asciiLowercase(value)
}

/** Similarity of `candidate` to `reference`. */
internal fun similarity(reference: Reference, candidate: Candidate): Similarity =
    similarityOf(ReleaseTraits.parse(reference.name, reference.fileName), reference.size, candidate)

private fun similarityOf(reference: ReleaseTraits, referenceSize: ULong?, candidate: Candidate): Similarity {
    val c = ReleaseTraits.parse(candidate.name, candidate.filename)
    fun <T> same(a: T?, b: T?) = a != null && b != null && a == b
    val candidateSize = candidate.size
    val sizePermille = if (referenceSize != null && candidateSize != null && referenceSize > 0u && candidateSize > 0u) {
        permille(minOf(referenceSize, candidateSize), maxOf(referenceSize, candidateSize))
    } else {
        0
    }
    return Similarity(
        group = same(reference.group, c.group),
        resolution = same(reference.resolution, c.resolution),
        source = same(reference.source, c.source),
        codec = same(reference.codec, c.codec),
        hdr = !reference.hdr.isEmpty && reference.hdr == c.hdr,
        audio = same(reference.audio, c.audio),
        sizePermille = sizePermille,
        seeders = candidate.seeders,
    )
}

/**
 * Positions into `candidates`, best first, with each candidate's score. The
 * order is total and independent of input order: similarity (descending),
 * then name, then info hash, then input position. Hashes are compared as
 * given, so callers pass canonical ones.
 */
internal fun rankOrder(reference: Reference, candidates: List<Candidate>): List<Pair<Int, Similarity>> {
    val traits = ReleaseTraits.parse(reference.name, reference.fileName)
    return candidates
        .mapIndexed { i, candidate -> i to similarityOf(traits, reference.size, candidate) }
        .sortedWith { (ia, a), (ib, b) ->
            b.compareTo(a).takeIf { it != 0 }
                ?: compareCodePoints(candidates[ia].name, candidates[ib].name).takeIf { it != 0 }
                ?: compareCodePoints(candidates[ia].infoHash, candidates[ib].infoHash).takeIf { it != 0 }
                ?: ia.compareTo(ib)
        }
}

/**
 * How many leading entries of a ranked picker list are marked as preselected:
 * every leading strong match (at most [MAX_PRESELECTED]), and always the first
 * entry of a non-empty list.
 */
internal fun preselectedCount(ranked: List<Pair<Int, Similarity>>): Int {
    val strong = ranked.take(MAX_PRESELECTED).takeWhile { it.second.strong }.size
    return maxOf(strong, if (ranked.isEmpty()) 0 else 1)
}
