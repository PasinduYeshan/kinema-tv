// SubRip (.srt) cues for subtitles downloaded from OpenSubtitles (Tizen only):
// AVPlay can't take a file we fetched, so the app draws them itself.

export interface Cue {
  startMs: number
  endMs: number
  /** Lines joined by "\n", as in the file; markup is left for the renderer. */
  text: string
}

// [hh:]mm:ss[,mmm] --> [hh:]mm:ss[,mmm], with ',' or '.' before the millis and
// anything after the end time (position hints) ignored.
const TIME = String.raw`(?:(\d+):)?(\d{1,2}):(\d{1,2})(?:[,.](\d{1,3}))?`
const TIMING = new RegExp(String.raw`^\s*${TIME}\s*-->\s*${TIME}`)

function ms(h: string | undefined, m: string | undefined, s: string | undefined, frac: string | undefined): number {
  // A short fraction is a fraction: ",5" is 500 ms.
  const millis = frac === undefined ? 0 : Number(frac.padEnd(3, '0'))
  return ((Number(h ?? 0) * 60 + Number(m)) * 60 + Number(s)) * 1000 + millis
}

/**
 * Cues in start order. Tolerates a BOM, CRLF or CR line ends, ',' or '.' before
 * the millis, missing index lines, runs of blank lines and a missing blank line
 * before the next index. Cues with no text or that end before they start are
 * dropped.
 */
export function parseSrt(text: string): Cue[] {
  const lines = text.replace(/^﻿/, '').split(/\r\n|\r|\n/)
  const cues: Cue[] = []
  let current: { startMs: number; endMs: number; lines: string[] } | null = null
  const finish = (): void => {
    if (current === null) return
    const body = current.lines.join('\n').trim()
    if (body !== '' && current.endMs >= current.startMs) cues.push({ startMs: current.startMs, endMs: current.endMs, text: body })
    current = null
  }
  for (const line of lines) {
    const m = TIMING.exec(line)
    if (m) {
      // No blank line before this cue: a lone number just above it was its index.
      if (current !== null && current.lines.length > 0 && /^\s*\d+\s*$/.test(current.lines[current.lines.length - 1] ?? '')) {
        current.lines.pop()
      }
      finish()
      current = { startMs: ms(m[1], m[2], m[3], m[4]), endMs: ms(m[5], m[6], m[7], m[8]), lines: [] }
    } else if (line.trim() === '') {
      finish()
    } else if (current !== null) {
      current.lines.push(line.trimEnd())
    }
    // Text outside a cue (an index line, stray junk) is skipped.
  }
  finish()
  // Stable: cues starting together keep file order.
  return cues.sort((a, b) => a.startMs - b.startMs)
}

/** How many cues before the latest-starting one are checked for an overlap still showing. */
const OVERLAP_LOOKBACK = 8

/**
 * The cue showing at `ms` (start inclusive, end exclusive), or null. `cues` must
 * be in start order, as parseSrt returns them. When cues overlap, the one that
 * started last wins; an earlier one is found only within OVERLAP_LOOKBACK cues.
 */
export function cueAt(cues: readonly Cue[], ms: number): Cue | null {
  // The last cue starting at or before ms.
  let lo = 0
  let hi = cues.length
  while (lo < hi) {
    const mid = (lo + hi) >>> 1
    if ((cues[mid]?.startMs ?? Infinity) <= ms) lo = mid + 1
    else hi = mid
  }
  for (let i = lo - 1; i >= 0 && i >= lo - 1 - OVERLAP_LOOKBACK; i--) {
    const cue = cues[i]
    if (cue !== undefined && ms < cue.endMs) return cue
  }
  return null
}

/** Windows-1252 code points for bytes 0x80–0x9F; the rest map to themselves (as Latin-1). */
const CP1252_HIGH = [
  0x20ac, 0x81, 0x201a, 0x0192, 0x201e, 0x2026, 0x2020, 0x2021, 0x02c6, 0x2030, 0x0160, 0x2039, 0x0152, 0x8d, 0x017d, 0x8f,
  0x90, 0x2018, 0x2019, 0x201c, 0x201d, 0x2022, 0x2013, 0x2014, 0x02dc, 0x2122, 0x0161, 0x203a, 0x0153, 0x9d, 0x017e, 0x0178,
]

/**
 * Subtitle file bytes as text: UTF-8 if the bytes are valid UTF-8 (a BOM is
 * dropped), otherwise windows-1252, which most older non-UTF-8 .srt files are.
 * The windows-1252 table is built in, so it doesn't depend on the TV's
 * TextDecoder supporting that label.
 */
export function decodeSubtitleBytes(bytes: Uint8Array): string {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    let out = ''
    for (let i = 0; i < bytes.length; i += 8192) {
      const codes = Array.from(bytes.subarray(i, i + 8192), (b) => (b >= 0x80 && b <= 0x9f ? (CP1252_HIGH[b - 0x80] ?? b) : b))
      out += String.fromCharCode(...codes)
    }
    return out
  }
}
