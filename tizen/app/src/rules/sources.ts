// Port of the bridge's choose_file and release_info (core/src/lib.rs) over
// kinema-core sources.rs and catalog.rs (ImdbId).
import { CoreError } from './errors'
import { RESOLUTION_LABELS, SOURCE_LABELS, type AudioFormat, type Codec, parseReleaseTraits } from './traits'
import { basename, isAsciiDigit, isNumber, lines, parseU32, splitOnce, tokens, trim } from './text'

export type Debrid = 'RealDebrid' | 'AllDebrid'

/** A movie (`season` and `episode` null) or one series episode. */
export interface Target {
  imdbId: string
  season: number | null
  episode: number | null
}

export interface DebridFile {
  id: string
  path: string
  size: number
}

export interface IndexerHint {
  fileIndex: number | null
  filename: string | null
}

export type FileSelectionMethod = 'filename' | 'file_index' | 'heuristic' | 'none'

/**
 * `chosen` is set only for a unique match. Otherwise `error` holds the message
 * to show; the app must not guess a file.
 */
export interface FileChoice {
  chosen: number | null
  method: FileSelectionMethod
  error: string | null
}

export interface ReleaseInfo {
  resolution: string | null
  codec: string | null
  audio: string | null
  /** Where the release came from: "WEB-DL", "BluRay", "Remux" and so on. */
  source: string | null
  /** HDR formats the name mentions, best first: "Dolby Vision", "HDR10+", "HDR10", "HLG". */
  hdr: string[]
  languages: string[]
  tracker: string | null
}

export type PlaybackTarget =
  | { kind: 'Movie'; imdbId: string }
  | { kind: 'Episode'; imdbId: string; season: number; episode: number }

export type FileSelection = { kind: 'Unique'; index: number } | { kind: 'Ambiguous'; indices: number[] } | { kind: 'NotFound' }

/** Picks the one file to play from a debrid torrent, or refuses. */
export function chooseFile(target: Target, files: DebridFile[], debrid: Debrid, hint: IndexerHint | null): FileChoice {
  const [selection, method] = selectFileWithHint(playbackTarget(target), files, debrid, hint)
  return {
    chosen: selection.kind === 'Unique' ? selection.index : null,
    method,
    error: fileSelectionError(selection),
  }
}

/** `ImdbId::new`: `tt` and at least seven ASCII digits, exactly as supplied. */
export const isImdbId = (value: string): boolean => /^tt[0-9]{7,}$/.test(value)

/** The bridge's `target()`: throws `InvalidImdbId`. */
export function playbackTarget(target: Target): PlaybackTarget {
  if (!isImdbId(target.imdbId)) throw new CoreError('InvalidImdbId')
  return target.season !== null && target.episode !== null
    ? { kind: 'Episode', imdbId: target.imdbId, season: target.season, episode: target.episode }
    : { kind: 'Movie', imdbId: target.imdbId }
}

/** `InfoHash::new`: the canonical lowercase hash, or null when not 40 hex digits. */
export const infoHash = (value: string): string | null => (/^[0-9a-fA-F]{40}$/.test(value) ? value.toLowerCase() : null)

/** Non-unique preparations must show this error, never a file picker. */
export function fileSelectionError(selection: FileSelection): string | null {
  return selection.kind === 'Unique' ? null : "Couldn't identify the file in this torrent — try another stream."
}

/** `str::parse::<u64>()`, which also takes a leading `+`. */
function parseU64(text: string): bigint | null {
  if (!/^\+?[0-9]+$/.test(text)) return null
  const value = BigInt(text.startsWith('+') ? text.slice(1) : text)
  return value <= 0xffff_ffff_ffff_ffffn ? value : null
}

/**
 * Select by exact basename, then reliable torrent index, then strict policy.
 * Torrentio/Peerflix indices are zero-based torrent indices. Real-Debrid keeps
 * one-based torrent indices in file IDs (not array positions). AllDebrid IDs in
 * our adapter are synthetic depth-first tree positions: never use them here.
 * Duplicate basenames need an agreeing reliable index, otherwise are ambiguous.
 * Size is deliberately not a tiebreaker: candidate sizes can describe a pack.
 */
export function selectFileWithHint(
  target: PlaybackTarget,
  files: DebridFile[],
  provider: Debrid,
  hint: IndexerHint | null,
): [FileSelection, FileSelectionMethod] {
  let indexed: number | null = null
  if (hint !== null && hint.fileIndex !== null && provider === 'RealDebrid') {
    const id = BigInt(hint.fileIndex) + 1n
    // An index alone carries no file name to cross-check, and indexers have
    // repeated one index for different episodes. Trust it only when the
    // file's own full marker names the target episode.
    const indexOnly = hint.filename === null || trim(hint.filename) === ''
    const matches = positions(files, (file) =>
      parseU64(file.id) === id && (indexOnly ? eligiblePath(file.path, target) : eligibleHintPath(file.path, target)),
    )
    if (matches.length === 1) indexed = matches[0] ?? null
  }
  if (hint !== null && hint.filename !== null) {
    const name = basename(hint.filename).toLowerCase()
    const matches = positions(files, (file) => name === basename(file.path).toLowerCase() && eligibleHintPath(file.path, target))
    if (matches.length === 1) return [{ kind: 'Unique', index: matches[0] ?? 0 }, 'filename']
    if (matches.length > 1) {
      const selection: FileSelection =
        indexed !== null && matches.includes(indexed) ? { kind: 'Unique', index: indexed } : { kind: 'Ambiguous', indices: matches }
      return [selection, 'filename']
    }
  }
  if (indexed !== null) return [{ kind: 'Unique', index: indexed }, 'file_index']
  const selection = selectFile(target, files)
  return [selection, selection.kind === 'Unique' ? 'heuristic' : 'none']
}

function positions(files: DebridFile[], keep: (file: DebridFile) => boolean): number[] {
  const found: number[] = []
  files.forEach((file, i) => {
    if (keep(file)) found.push(i)
  })
  return found
}

// Explicit identity permits unnumbered episode names, but not contradictory,
// malformed, or multi-episode markers. Strict fallback still requires a marker.
function eligibleHintPath(path: string, target: PlaybackTarget): boolean {
  const stem = eligibleVideoStem(path.toLowerCase())
  if (stem === null) return false
  if (target.kind === 'Movie') return true
  const pair = episodeMarker(stem)
  if (pair !== null) return pair[0] === target.season && pair[1] === target.episode
  // Detect even malformed SxxExx and NxNN tokens, rather than mistaking a
  // rejected range or marker for an unnumbered filename.
  return !tokens(stem).some(looksLikeMarker)
}

// A token that starts with `s<digit>`, embeds a glued full `s<n>e<n>` (as in
// `shows01e03`), or is `<1-2 digits>x...`. Resolutions (`1920x1080`) and a bare
// `s<digit>` inside a word (`fs88`) do not count.
function looksLikeMarker(token: string): boolean {
  if (token.startsWith('s') && isAsciiDigit(token[1])) return true
  for (let i = 0; i < token.length; i++) {
    if (token[i] !== 's') continue
    let digits = 0
    while (isAsciiDigit(token[i + 1 + digits])) digits++
    if (digits > 0 && token[i + 1 + digits] === 'e' && isAsciiDigit(token[i + 2 + digits])) return true
  }
  const pair = splitOnce(token, 'x')
  return pair !== null && isNumber(pair[0]) && pair[0].length <= 2
}

/**
 * Returns original input indices, never ranks by size, ID, or input order.
 * Paths are provider paths, not host filesystem paths. Both slash styles work.
 * Movies admit any non-extra video; episodes require an exact, standalone
 * SxxExx or season x episode marker in the basename. Multiple markers/ranges
 * are conservatively rejected rather than guessing a position within a pack.
 */
export function selectFile(target: PlaybackTarget, files: DebridFile[]): FileSelection {
  const matches = positions(files, (file) => eligiblePath(file.path, target))
  if (matches.length === 0) return { kind: 'NotFound' }
  if (matches.length === 1) return { kind: 'Unique', index: matches[0] ?? 0 }
  return { kind: 'Ambiguous', indices: matches }
}

function eligiblePath(path: string, target: PlaybackTarget): boolean {
  const stem = eligibleVideoStem(path.toLowerCase())
  if (stem === null) return false
  if (target.kind === 'Movie') return true
  const pair = episodeMarker(stem)
  return pair !== null && pair[0] === target.season && pair[1] === target.episode
}

const VIDEO_EXTENSIONS = ['mkv', 'mp4', 'avi', 'm4v', 'mov', 'webm', 'ts', 'm2ts', 'mpg', 'mpeg', 'wmv', 'flv', 'ogv']
const EXTRAS = ['sample', 'samples', 'trailer', 'trailers']

// Receives a lowercase provider path and returns an eligible video basename stem.
function eligibleVideoStem(lower: string): string | null {
  if (tokens(lower).some((token) => EXTRAS.includes(token))) return null
  const name = basename(lower)
  const dot = name.lastIndexOf('.')
  if (dot < 0) return null
  return VIDEO_EXTENSIONS.includes(name.slice(dot + 1)) ? name.slice(0, dot) : null
}

// Tokenization is intentionally strict: concatenated/multi-episode markers such
// as S01E01E02, S01E01-02, or 1x01-02 must not silently select a combined file.
function episodeMarker(stem: string): [number, number] | null {
  const words = tokens(stem)
  let found: [number, number] | null = null
  for (let index = 0; index < words.length; index++) {
    const token = words[index] ?? ''
    const pair = token.startsWith('s') ? splitOnce(token.slice(1), 'e') : splitOnce(token, 'x')
    if (pair === null) continue
    const season = pair[0]
    let episode = pair[1]
    // `WxH` resolutions are not markers: season sides of 3+ digits and
    // episode sides of 4+ digits.
    if (isNumber(season) && (season.length >= 3 || (isNumber(episode) && episode.length >= 4))) continue
    // A revision suffix (`S01E05v2`) does not change the episode.
    const revision = splitOnce(episode, 'v')
    if (revision !== null && isNumber(revision[0]) && isNumber(revision[1])) episode = revision[0]
    if (!isNumber(season) || !isNumber(episode)) {
      // A malformed episode-looking token cannot be ignored in favor of
      // another valid marker later in the name.
      if (isNumber(season)) return null
      continue
    }
    const s = parseU32(season)
    const e = parseU32(episode)
    if (s === null || e === null) return null
    if (found !== null) return null
    // A following bare number or E-number is potentially a multi-episode
    // range; reject the file rather than guessing from release metadata.
    const next = words[index + 1]
    if (next !== undefined && isNumber(next.startsWith('e') ? next.slice(1) : next)) return null
    found = [s, e]
  }
  return found
}

/**
 * Conservative display tags parsed from an indexer release description. These
 * are hints, never evidence of playback capability or debrid availability.
 */
export interface ReleaseTags {
  releaseName: string
  codec: string | null
  audio: string | null
  languages: string[]
  tracker: string | null
}

const LANGUAGE_WORDS: Array<[string, string[]]> = [
  ['EN', ['english', 'eng']],
  ['IT', ['italian', 'ita']],
  ['ES', ['spanish', 'spa']],
  ['FR', ['french', 'fra', 'fre']],
  ['DE', ['german', 'deu', 'ger']],
  ['PT', ['portuguese', 'por']],
  ['JA', ['japanese', 'jpn']],
  ['ZH', ['chinese', 'zho']],
  ['KO', ['korean', 'kor']],
  ['RU', ['russian', 'rus']],
  ['HI', ['hindi', 'hin']],
]

const FLAG_LANGUAGES: Record<string, string> = { GB: 'EN', US: 'EN', JP: 'JA', CN: 'ZH', KR: 'KO', BR: 'PT' }

export function parseReleaseTags(name: string): ReleaseTags {
  const lower = name.toLowerCase()
  const words = tokens(lower)
  const has = (s: string): boolean => words.includes(s)
  let codec: string | null = null
  if (['hevc', 'x265', 'h265'].some(has) || lower.includes('h.265')) codec = 'HEVC'
  else if (['avc', 'x264', 'h264'].some(has) || lower.includes('h.264')) codec = 'AVC'
  else if (has('av1')) codec = 'AV1'
  let audio: string | null = null
  if (has('atmos')) audio = 'Atmos'
  else if (lower.includes('dts-hd')) audio = 'DTS-HD'
  else if (has('dts')) audio = 'DTS'
  else if (has('ddp') || lower.includes('ddp5') || has('eac3')) audio = 'DDP'
  else if (has('aac')) audio = 'AAC'
  if (audio !== null) {
    const channels = ['7.1', '5.1', '2.0'].find((s) => lower.includes(s))
    if (channels !== undefined) audio = `${audio} ${channels}`
  }
  const languages: string[] = []
  // Regional indicators are converted to ISO country codes, then mapped to
  // language codes where the country/language spellings differ.
  let regional: string | null = null
  for (const ch of name) {
    const cp = ch.codePointAt(0) ?? 0
    if (cp >= 0x1f1e6 && cp <= 0x1f1ff) {
      const letter = String.fromCharCode(0x41 + cp - 0x1f1e6)
      if (regional !== null) {
        const country = `${regional}${letter}`
        regional = null
        const code = FLAG_LANGUAGES[country] ?? country
        if (!languages.includes(code)) languages.push(code)
      } else {
        regional = letter
      }
    } else {
      regional = null
    }
  }
  for (const [code, names] of LANGUAGE_WORDS) {
    if (names.some(has) && !languages.includes(code)) languages.push(code)
  }
  let tracker: string | null = null
  for (const line of lines(name)) {
    const pair = splitOnce(line, '🌐')
    if (pair !== null) {
      const text = trim(pair[1])
      tracker = text === '' ? null : text
      break
    }
  }
  const first = lines(name)[0] ?? name
  const releaseName = trim(first.split(/[👤💾🌐⚙]/u)[0] ?? name)
  return { releaseName, codec, audio, languages, tracker }
}

const CODEC_LABELS: Record<Codec, string> = { H265: 'HEVC', H264: 'AVC', Av1: 'AV1', Vp9: 'VP9', Xvid: 'XviD' }

const AUDIO_LABELS: Record<AudioFormat, string> = {
  Aac: 'AAC',
  Dd: 'DD',
  Ddp: 'DDP',
  Dts: 'DTS',
  DtsHd: 'DTS-HD',
  TrueHd: 'TrueHD',
  Flac: 'FLAC',
  Opus: 'Opus',
}

/** Display tags for a release. They are hints only, never proof of anything. */
export function releaseInfo(name: string, fileName: string | null): ReleaseInfo {
  const tags = parseReleaseTags(name)
  const traits = parseReleaseTraits(name, fileName)
  const hdr: string[] = []
  if (traits.hdr.dolbyVision) hdr.push('Dolby Vision')
  if (traits.hdr.hdr10Plus) hdr.push('HDR10+')
  if (traits.hdr.hdr10) hdr.push('HDR10')
  if (traits.hdr.hlg) hdr.push('HLG')
  return {
    resolution: traits.resolution !== null ? RESOLUTION_LABELS[traits.resolution] : null,
    // The display tags read plain words; the release traits also read split
    // spellings such as "H 265" or "AAC2 0", so they fill any gap.
    codec: tags.codec ?? (traits.codec !== null ? CODEC_LABELS[traits.codec] : null),
    audio: tags.audio ?? (traits.audio !== null ? AUDIO_LABELS[traits.audio] : null),
    source: traits.source !== null ? SOURCE_LABELS[traits.source] : null,
    hdr,
    languages: tags.languages,
    tracker: tags.tracker,
  }
}
