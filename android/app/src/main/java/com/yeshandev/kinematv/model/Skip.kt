package com.yeshandev.kinematv.model

/** A part of a video that can be skipped. */
enum class SegmentKind(val skipLabel: String, val doneLabel: String, val watchLabel: String) {
    Intro("Skip intro", "Intro skipped", "Watch intro"),
    Recap("Skip recap", "Recap skipped", "Watch recap"),
    Credits("Skip credits", "Credits skipped", "Watch credits"),
}

/** Where a segment starts and ends in the video, in milliseconds. */
data class Segment(val kind: SegmentKind, val startMs: Long, val endMs: Long)

/**
 * Which skip times fit the file being played. The times come from a shared
 * list and may have been taken from a different cut of the episode, so only
 * plausible ones are kept: inside the video, intros and recaps in its first
 * half, credits in its last [CREDITS_WITHIN_MS] and second half.
 */
object SkipRule {
    const val CREDITS_WITHIN_MS = 15 * 60_000L

    /** Shorter than this, a segment isn't worth a button. */
    private const val MIN_LENGTH_MS = 5_000L

    /** The button goes away this long before the segment ends: too late to be worth pressing. */
    const val END_MARGIN_MS = 1_500L

    fun usable(segments: List<Segment>, durationMs: Long): List<Segment> {
        if (durationMs <= 0) return emptyList()
        return segments.mapNotNull { s ->
            if (s.startMs < 0 || s.startMs >= durationMs) return@mapNotNull null
            val end = s.endMs.coerceAtMost(durationMs)
            if (end - s.startMs < MIN_LENGTH_MS) return@mapNotNull null
            val fits = when (s.kind) {
                SegmentKind.Intro, SegmentKind.Recap -> end <= durationMs / 2
                SegmentKind.Credits -> s.startMs >= durationMs / 2 && durationMs - s.startMs <= CREDITS_WITHIN_MS
            }
            if (fits) s.copy(endMs = end) else null
        }.sortedBy { it.startMs }
    }

    /** The segment playing at [positionMs], if a skip button belongs on screen. */
    fun activeAt(usable: List<Segment>, positionMs: Long): Segment? =
        usable.firstOrNull { s ->
            positionMs >= s.startMs && when (s.kind) {
                // Credits run to the end of the file, so they stay active through it.
                SegmentKind.Credits -> true
                else -> positionMs < s.endMs - END_MARGIN_MS
            }
        }

    /** The next position after [positionMs] where [activeAt] may change, or null if none. */
    fun nextChange(usable: List<Segment>, positionMs: Long): Long? =
        usable.flatMap { s ->
            if (s.kind == SegmentKind.Credits) listOf(s.startMs) else listOf(s.startMs, s.endMs - END_MARGIN_MS)
        }.filter { it > positionMs }.minOrNull()
}
