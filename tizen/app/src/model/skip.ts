// Port of android/.../model/Skip.kt.

/** A part of a video that can be skipped. */
export type SegmentKind = 'Intro' | 'Recap' | 'Credits'

/** The Kotlin enum's skipLabel, doneLabel and watchLabel. */
export const SEGMENT_LABELS: Record<SegmentKind, { skip: string; done: string; watch: string }> = {
  Intro: { skip: 'Skip intro', done: 'Intro skipped', watch: 'Watch intro' },
  Recap: { skip: 'Skip recap', done: 'Recap skipped', watch: 'Watch recap' },
  Credits: { skip: 'Skip credits', done: 'Credits skipped', watch: 'Watch credits' },
}

/** Where a segment starts and ends in the video, in milliseconds. */
export interface Segment {
  kind: SegmentKind
  startMs: number
  endMs: number
}

const CREDITS_WITHIN_MS = 15 * 60_000

/** Shorter than this, a segment isn't worth a button. */
const MIN_LENGTH_MS = 5_000

/** The button goes away this long before the segment ends: too late to be worth pressing. */
const END_MARGIN_MS = 1_500

/**
 * Which skip times fit the file being played. The times come from a shared
 * list and may have been taken from a different cut of the episode, so only
 * plausible ones are kept: inside the video, intros and recaps in its first
 * half, credits in its last CREDITS_WITHIN_MS and second half.
 */
function usable(segments: Segment[], durationMs: number): Segment[] {
  if (durationMs <= 0) return []
  // Kotlin's Long division; durationMs is positive here.
  const half = Math.floor(durationMs / 2)
  const kept: Segment[] = []
  for (const s of segments) {
    if (s.startMs < 0 || s.startMs >= durationMs) continue
    const end = Math.min(s.endMs, durationMs)
    if (end - s.startMs < MIN_LENGTH_MS) continue
    const fits = s.kind === 'Credits' ? s.startMs >= half && durationMs - s.startMs <= CREDITS_WITHIN_MS : end <= half
    if (fits) kept.push({ ...s, endMs: end })
  }
  return kept.sort((a, b) => a.startMs - b.startMs)
}

/** The segment playing at positionMs, if a skip button belongs on screen. */
function activeAt(usable: Segment[], positionMs: number): Segment | null {
  return (
    usable.find(
      (s) =>
        positionMs >= s.startMs &&
        // Credits run to the end of the file, so they stay active through it.
        (s.kind === 'Credits' || positionMs < s.endMs - END_MARGIN_MS),
    ) ?? null
  )
}

/** The next position after positionMs where activeAt may change, or null if none. */
function nextChange(usable: Segment[], positionMs: number): number | null {
  const changes = usable
    .flatMap((s) => (s.kind === 'Credits' ? [s.startMs] : [s.startMs, s.endMs - END_MARGIN_MS]))
    .filter((p) => p > positionMs)
  return changes.length === 0 ? null : Math.min(...changes)
}

export const SkipRule = { CREDITS_WITHIN_MS, END_MARGIN_MS, usable, activeAt, nextChange } as const
