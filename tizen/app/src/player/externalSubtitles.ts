// Subtitles found on OpenSubtitles while a video plays (port of the search and
// download parts of PlayerScreen.kt, TrackPanel.kt and Tracks.kt streamHash).
// AVPlay can't load a file the app fetched, so a downloaded .srt is parsed here
// and drawn by the player's own subtitle element.
import { net } from '../data/http'
import type { SubtitleQuery } from '../providers/openSubtitles'
import { languageName } from '../rules/languages'
import { movieHashChunk, movieHashValue, subtitleRejection, subtitleTarget, type Subtitle } from '../rules/subtitles'
import type { Track } from '../rules/tracks'
import { parseSrt, decodeSubtitleBytes, type Cue } from './srt'

/** The whole hash (both reads) gives up after this long. */
const HASH_TIMEOUT_MS = 10_000
/** Each ranged read gives up after this long. */
const RANGE_TIMEOUT_MS = 5_000
/** Results shown, best first. */
export const MAX_RESULTS = 60

/** What the subtitle search panel shows. */
export type SubtitleSearch =
  | { kind: 'searching' }
  /** [settings]: no API key is saved; the panel says where to add one and offers only Back. */
  | { kind: 'failed'; message: string; settings: boolean }
  /** [downloading]: the file being fetched; [error]: why the last pick couldn't be shown. */
  | { kind: 'found'; results: Subtitle[]; downloading: number | null; error: string | null }

export const NO_KEY_MESSAGE = 'Add your OpenSubtitles API key in Settings › Subtitles and audio to search for subtitles.'

/** An added subtitle: its row in the track panel and its cues. */
export interface ExternalSubtitle {
  fileId: number
  track: Track
  cues: Cue[]
}

/** Track ids for added files, clear of AVPlay's indexes. */
export const EXTERNAL_ID_BASE = 100_000

/** A signal that aborts after [ms] or when [parent] does, without AbortSignal.any (missing on older TVs). */
function limited(ms: number, ...parents: (AbortSignal | undefined)[]): { signal: AbortSignal; done: () => void } {
  const ac = new AbortController()
  const timer = setTimeout(() => ac.abort(), ms)
  const stop = () => ac.abort()
  for (const p of parents) {
    if (!p) continue
    if (p.aborted) ac.abort()
    else p.addEventListener('abort', stop, { once: true })
  }
  return {
    signal: ac.signal,
    done: () => {
      clearTimeout(timer)
      for (const p of parents) p?.removeEventListener('abort', stop)
    },
  }
}

/** Reads at most [limit] bytes of a body, then lets the rest go. */
async function readUpTo(res: Response, limit: number): Promise<Uint8Array> {
  const reader = res.body?.getReader()
  if (!reader) return new Uint8Array(await res.arrayBuffer()).subarray(0, limit)
  const parts: Uint8Array[] = []
  let total = 0
  while (total < limit) {
    const { done, value } = await reader.read()
    if (done) break
    parts.push(value)
    total += value.length
  }
  void reader.cancel().catch(() => undefined)
  const out = new Uint8Array(Math.min(total, limit))
  let at = 0
  for (const p of parts) {
    const take = Math.min(p.length, out.length - at)
    out.set(p.subarray(0, take), at)
    at += take
    if (at >= out.length) break
  }
  return out
}

/**
 * The OpenSubtitles hash of the playing file, from its first and last 64 KiB:
 * two Range requests to the link AVPlay plays. Null when the host doesn't serve
 * ranges or anything fails; the search works without it. Never throws; the link
 * is neither logged nor kept.
 */
export async function streamHash(url: string, signal?: AbortSignal): Promise<bigint | null> {
  const chunk = movieHashChunk()
  const overall = limited(HASH_TIMEOUT_MS, signal)
  const range = async (from: number): Promise<{ bytes: Uint8Array; total: number | null } | null> => {
    const one = limited(RANGE_TIMEOUT_MS, overall.signal)
    try {
      const res = await net.fetch(url, { headers: { Range: `bytes=${from}-${from + chunk - 1}` }, signal: one.signal, credentials: 'omit' })
      if (res.status !== 206) {
        void res.body?.cancel().catch(() => undefined)
        return null
      }
      const m = /\/(\d+)\s*$/.exec(res.headers.get('content-range') ?? '')
      const total = m ? Number(m[1]) : null
      return { bytes: await readUpTo(res, chunk), total: total != null && Number.isSafeInteger(total) ? total : null }
    } finally {
      one.done()
    }
  }
  try {
    const head = await range(0)
    if (!head || head.total == null || head.total < chunk || head.bytes.length !== chunk) return null
    const tail = await range(head.total - chunk)
    if (!tail || tail.bytes.length !== chunk) return null
    return movieHashValue(BigInt(head.total), head.bytes, tail.bytes)
  } catch {
    return null
  } finally {
    overall.done()
  }
}

/** What to ask OpenSubtitles for: the IMDb title (the series for an episode), else its name. */
export function subtitleQueryFor(
  target: { imdbId: string | null; name: string; season?: number | null; episode?: number | null },
  languages: string[],
  movieHash: bigint | null,
): SubtitleQuery {
  let at: ReturnType<typeof subtitleTarget> = null
  if (target.imdbId) {
    try {
      at = subtitleTarget({ imdbId: target.imdbId, season: target.season ?? null, episode: target.episode ?? null })
    } catch {
      at = null
    }
  }
  return {
    imdb: at?.imdb ?? null,
    season: at?.season ?? null,
    episode: at?.episode ?? null,
    text: at == null ? target.name : null,
    languages,
    movieHash,
  }
}

/** One row per file, best first. */
export function distinctFiles(results: Subtitle[]): Subtitle[] {
  const seen = new Set<number>()
  return results.filter((s) => (seen.has(s.fileId) ? false : (seen.add(s.fileId), true)))
}

/** A result's first line: language, then SDH, foreign parts and a hash match. */
export function resultTitle(s: Subtitle): string {
  const parts = [languageName(s.language) ?? s.language.toUpperCase()]
  if (s.hearingImpaired) parts.push('SDH')
  if (s.foreignPartsOnly) parts.push('Foreign parts only')
  if (s.moviehashMatch) parts.push('Matches this file')
  return parts.join(' · ')
}

/** A result's second line: release name, AI translated, downloads. */
export function resultDetail(s: Subtitle): string {
  const parts: string[] = []
  const name = s.release.trim() || s.fileName
  if (name) parts.push(name)
  if (s.aiTranslated) parts.push('AI translated')
  const n = s.downloadCount
  parts.push(n >= 1_000_000 ? `${Math.floor(n / 1_000_000)}M downloads` : n >= 1_000 ? `${Math.floor(n / 1_000)}k downloads` : `${n} downloads`)
  return parts.join(' · ')
}

/** Formats the app can draw: SubRip, and WebVTT, whose timing lines parseSrt reads. */
const DRAWABLE: Record<string, string> = { srt: 'subrip', vtt: 'webvtt' }

/**
 * A downloaded file made ready to draw, as track [id]. Throws an Error whose
 * message is shown in the panel when it can't be: not a subtitle, empty, too
 * large, a format the app can't draw, or no lines in it.
 */
export function loadDownloaded(sub: Subtitle, file: { bytes: Uint8Array; fileName: string | null }, id: number): ExternalSubtitle {
  const fromName = file.fileName?.includes('.') ? file.fileName.slice(file.fileName.lastIndexOf('.') + 1).toLowerCase() : ''
  const ext = fromName && /^[\p{L}\p{Nd}]+$/u.test(fromName) ? fromName : sub.format
  const rejected = subtitleRejection(ext, file.bytes.length)
  if (rejected) throw new Error(rejected)
  const codec = ext ? DRAWABLE[ext.toLowerCase()] : undefined
  if (!codec) throw new Error(`The player can't show ${ext ? ext.toUpperCase() : 'these'} subtitles. Pick another.`)
  const cues = parseSrt(decodeSubtitleBytes(file.bytes))
  if (cues.length === 0) throw new Error('That subtitle file has no lines to show. Pick another.')
  return {
    fileId: sub.fileId,
    cues,
    track: {
      id,
      role: 'Subtitle',
      title: file.fileName ?? (sub.release.trim() || null),
      lang: sub.language,
      codec,
      channels: null,
      selected: true,
      external: true,
      forced: false,
      hearingImpaired: false,
      source: 'OpenSubtitles',
    },
  }
}
