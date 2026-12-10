// Port of the bridge's subtitle_target, rank_subtitles, movie_hash,
// movie_hash_chunk and subtitle_rejection (core/src/media.rs) over kinema-core
// subtitle_search.rs and subtitles.rs.
import { type PlaybackTarget, type Target, playbackTarget } from './sources'
import { asciiLower, eqIgnoreAsciiCase, parseU32 } from './text'
import { APP_NAME } from '../app'

/** Bytes hashed at each end of the file by the OpenSubtitles movie hash. */
export const MOVIE_HASH_CHUNK = 64 * 1024

/** Largest subtitle file the player accepts. */
export const MAX_SUBTITLE_BYTES = 64 * 1024 * 1024

/** What OpenSubtitles is asked for. `season` and `episode` are set for an episode, and `imdb` is then the series. */
export interface SubtitleSearchTarget {
  imdb: number
  season: number | null
  episode: number | null
}

/**
 * One downloadable subtitle file. `fileId` and `downloadCount` are u64 in Rust;
 * OpenSubtitles values fit a JS number exactly.
 */
export interface Subtitle {
  fileId: number
  language: string
  release: string
  fileName: string | null
  downloadCount: number
  hearingImpaired: boolean
  foreignPartsOnly: boolean
  aiTranslated: boolean
  machineTranslated: boolean
  fromTrusted: boolean
  moviehashMatch: boolean
  format: string | null
}

/** `SubtitleTarget`: IMDb ids are numeric, without `tt` or leading zeros. */
export type SubtitleTarget =
  | { kind: 'Movie'; imdb: number }
  | { kind: 'Episode'; seriesImdb: number; season: number; episode: number }

/** Throws `InvalidImdbId`; null when the IMDb id does not fit the numeric form (or is zero). */
export function subtitleTarget(target: Target): SubtitleSearchTarget | null {
  const t = subtitleTargetFromPlayback(playbackTarget(target))
  if (t === null) return null
  return t.kind === 'Movie'
    ? { imdb: t.imdb, season: null, episode: null }
    : { imdb: t.seriesImdb, season: t.season, episode: t.episode }
}

/** `SubtitleTarget::from_playback`. */
export function subtitleTargetFromPlayback(target: PlaybackTarget): SubtitleTarget | null {
  const imdb = parseImdb(target.imdbId)
  if (imdb === null) return null
  return target.kind === 'Movie'
    ? { kind: 'Movie', imdb }
    : { kind: 'Episode', seriesImdb: imdb, season: target.season, episode: target.episode }
}

/** Parses `tt0133093` or `0133093` into `133093`; zero and overflow are rejected. */
function parseImdb(value: string): number | null {
  const digits = value.startsWith('tt') ? value.slice(2) : value
  const id = parseU32(digits)
  return id === null || id === 0 ? null : id
}

/**
 * Orders search results for display and drops machine translations.
 *
 * Languages follow the user's preference order (unlisted languages last, in
 * first-seen order); within a language: hash match, human before AI-translated,
 * trusted uploader, then download count descending. The sort is stable.
 */
export function rankSubtitles(results: Subtitle[], languages: string[]): Subtitle[] {
  const unlisted: string[] = []
  const keyed = results
    .filter((result) => !result.machineTranslated)
    .map((result): [number, Subtitle] => {
      let rank = languages.findIndex((code) => eqIgnoreAsciiCase(code, result.language))
      if (rank < 0) {
        let position = unlisted.findIndex((code) => eqIgnoreAsciiCase(code, result.language))
        if (position < 0) {
          unlisted.push(result.language)
          position = unlisted.length - 1
        }
        rank = languages.length + position
      }
      return [rank, result]
    })
  const flag = (b: boolean): number => (b ? 1 : 0)
  keyed.sort(
    ([ra, a], [rb, b]) =>
      ra - rb ||
      flag(b.moviehashMatch) - flag(a.moviehashMatch) ||
      flag(a.aiTranslated) - flag(b.aiTranslated) ||
      flag(b.fromTrusted) - flag(a.fromTrusted) ||
      b.downloadCount - a.downloadCount,
  )
  return keyed.map(([, result]) => result)
}

const U64 = (1n << 64n) - 1n

/**
 * The OpenSubtitles movie hash: file size plus the wrapping sum of the
 * little-endian u64 words of the first and last 64 KiB. Null when the file is
 * smaller than 64 KiB or either slice is not exactly 64 KiB.
 *
 * Rust returns a u64. It is returned here as 16 lowercase hex digits, zero
 * padded: the form OpenSubtitles takes as `moviehash`. `size` is a byte count
 * (a non-negative integer).
 */
export function movieHash(size: number, head: Uint8Array, tail: Uint8Array): string | null {
  const hash = movieHashValue(BigInt(size), head, tail)
  return hash === null ? null : hash.toString(16).padStart(16, '0')
}

/** `subtitle_search::movie_hash` as a u64 in a bigint. */
export function movieHashValue(size: bigint, head: Uint8Array, tail: Uint8Array): bigint | null {
  if (size < BigInt(MOVIE_HASH_CHUNK) || head.length !== MOVIE_HASH_CHUNK || tail.length !== MOVIE_HASH_CHUNK) return null
  const sum = (bytes: Uint8Array): bigint => {
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
    let acc = 0n
    for (let i = 0; i + 8 <= bytes.length; i += 8) acc = (acc + view.getBigUint64(i, true)) & U64
    return acc
  }
  return ((((size & U64) + sum(head)) & U64) + sum(tail)) & U64
}

/** Bytes read from each end of a file for movieHash. */
export const movieHashChunk = (): number => MOVIE_HASH_CHUNK

/** Subtitle formats the embedded player is asked to load. */
export type SubtitleFormat = 'Srt' | 'Ass' | 'Ssa' | 'WebVtt' | 'MicroDvd' | 'Pgs'

export const SUBTITLE_FORMATS: readonly SubtitleFormat[] = ['Srt', 'Ass', 'Ssa', 'WebVtt', 'MicroDvd', 'Pgs']

const EXTENSIONS: Record<SubtitleFormat, string> = {
  Srt: 'srt',
  Ass: 'ass',
  Ssa: 'ssa',
  WebVtt: 'vtt',
  MicroDvd: 'sub',
  Pgs: 'sup',
}

/** `SubtitleFormat::from_extension`: case-insensitive; anything else is rejected. */
export function subtitleFormatFromExtension(extension: string): SubtitleFormat | null {
  const lower = asciiLower(extension)
  return SUBTITLE_FORMATS.find((f) => EXTENSIONS[f] === lower) ?? null
}

export const subtitleFormatExtension = (format: SubtitleFormat): string => EXTENSIONS[format]

/** What the caller observed about a candidate path. */
export interface SubtitleCandidate {
  extension: string | null
  isFile: boolean
  size: number
}

/** Why a candidate cannot be loaded. Ordered from most to least specific. */
export type SubtitleRejection = 'NotSubtitle' | 'NotFile' | 'Empty' | 'TooLarge'

/** `admit_subtitle`: the format, or why the file is refused. */
export function admitSubtitle(candidate: SubtitleCandidate): { ok: SubtitleFormat } | { err: SubtitleRejection } {
  const format = candidate.extension === null ? null : subtitleFormatFromExtension(candidate.extension)
  if (format === null) return { err: 'NotSubtitle' }
  if (!candidate.isFile) return { err: 'NotFile' }
  if (candidate.size === 0) return { err: 'Empty' }
  if (candidate.size > MAX_SUBTITLE_BYTES) return { err: 'TooLarge' }
  return { ok: format }
}

const REJECTIONS: Record<SubtitleRejection, string> = {
  NotSubtitle: `That file isn't a subtitle format ${APP_NAME} can load.`,
  NotFile: `That file isn't a subtitle format ${APP_NAME} can load.`,
  Empty: 'The subtitle file is empty.',
  TooLarge: 'The subtitle file is too large.',
}

/** Whether a downloaded subtitle may be loaded: null when it may, otherwise the reason to show. */
export function subtitleRejection(extension: string | null, size: number): string | null {
  const admitted = admitSubtitle({ extension, isFile: true, size })
  return 'err' in admitted ? REJECTIONS[admitted.err] : null
}
