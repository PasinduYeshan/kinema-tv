// Port of kinema-core episode_continuity/traits.rs: release traits parsed from
// raw release and file names. Used by releaseInfo and rankLike.
import { asciiLower, basename, charCount, isAlphanumeric, isNumber, lines, tokens, trim, trimEnd, isWhitespace } from './text'

/** Video height class. */
export type Resolution = 'P480' | 'P576' | 'P720' | 'P1080' | 'P1440' | 'P2160'

/** Where the video came from. */
export type Source = 'Remux' | 'BluRay' | 'WebDl' | 'WebRip' | 'Hdtv' | 'Dvd'

/** Video codec family. */
export type Codec = 'H264' | 'H265' | 'Av1' | 'Vp9' | 'Xvid'

/** Audio format family; channel layout is not compared. */
export type AudioFormat = 'Aac' | 'Dd' | 'Ddp' | 'Dts' | 'DtsHd' | 'TrueHd' | 'Flac' | 'Opus'

/** High-dynamic-range flags. Equal only when every flag is equal. */
export interface HdrFlags {
  hdr10: boolean
  hdr10Plus: boolean
  dolbyVision: boolean
  hlg: boolean
}

/**
 * Traits of a release. `null` / empty means "not found", which never counts as
 * a match against anything (including another missing trait).
 */
export interface ReleaseTraits {
  /** Lowercased release group. */
  group: string | null
  resolution: Resolution | null
  source: Source | null
  codec: Codec | null
  hdr: HdrFlags
  audio: AudioFormat | null
}

export const RESOLUTION_LABELS: Record<Resolution, string> = {
  P480: '480p',
  P576: '576p',
  P720: '720p',
  P1080: '1080p',
  P1440: '1440p',
  P2160: '2160p',
}

export const SOURCE_LABELS: Record<Source, string> = {
  Remux: 'Remux',
  BluRay: 'BluRay',
  WebDl: 'WEB-DL',
  WebRip: 'WEBRip',
  Hdtv: 'HDTV',
  Dvd: 'DVD',
}

const noHdr = (): HdrFlags => ({ hdr10: false, hdr10Plus: false, dolbyVision: false, hlg: false })

/** No flag was found. This means "unknown", not "SDR". */
export const hdrIsEmpty = (hdr: HdrFlags): boolean => !hdr.hdr10 && !hdr.hdr10Plus && !hdr.dolbyVision && !hdr.hlg

export const hdrEquals = (a: HdrFlags, b: HdrFlags): boolean =>
  a.hdr10 === b.hdr10 && a.hdr10Plus === b.hdr10Plus && a.dolbyVision === b.dolbyVision && a.hlg === b.hlg

/**
 * Parses the release (torrent) name; any trait it lacks is then read from the
 * optional file name. Only the first line of a name is used and indexer
 * annotations after `👤 💾 🌐 ⚙` are dropped. File names may carry a path.
 */
export function parseReleaseTraits(releaseName: string, fileName: string | null = null): ReleaseTraits {
  const release = parseOne(clean(releaseName))
  if (fileName === null) return release
  const file = parseOne(basename(clean(fileName)))
  return {
    group: release.group ?? file.group,
    resolution: release.resolution ?? file.resolution,
    source: release.source ?? file.source,
    codec: release.codec ?? file.codec,
    hdr: hdrIsEmpty(release.hdr) ? file.hdr : release.hdr,
    audio: release.audio ?? file.audio,
  }
}

const ANNOTATION = /[👤💾🌐⚙]/u

/** First line, before any indexer annotation, trimmed. */
export function clean(name: string): string {
  return trim((lines(name)[0] ?? '').split(ANNOTATION)[0] ?? '')
}

const VIDEO_EXTENSIONS = ['mkv', 'mp4', 'avi', 'm4v', 'mov', 'webm', 'ts', 'wmv']

function stripExtension(name: string): string {
  const at = name.lastIndexOf('.')
  if (at < 0) return name
  return VIDEO_EXTENSIONS.includes(asciiLower(name.slice(at + 1))) ? name.slice(0, at) : name
}

function parseOne(raw: string): ReleaseTraits {
  const name = stripExtension(raw)
  const lower = name.toLowerCase().split('hdr10+').join('hdr10plus').split('dd+').join('ddp')
  const words = tokens(lower)
  const traits: ReleaseTraits = {
    group: null,
    resolution: firstSome(words, resolutionAt),
    source: firstSome(words, sourceAt),
    codec: firstSome(words, codecAt),
    hdr: noHdr(),
    audio: firstSome(words, audioAt),
  }
  words.forEach((token, i) => {
    switch (token) {
      case 'hdr':
      case 'hdr10':
        traits.hdr.hdr10 = true
        break
      case 'hdr10plus':
        traits.hdr.hdr10Plus = true
        break
      case 'dv':
      case 'dovi':
        traits.hdr.dolbyVision = true
        break
      case 'dolby':
        if (words[i + 1] === 'vision') traits.hdr.dolbyVision = true
        break
      case 'hlg':
        traits.hdr.hlg = true
        break
    }
  })
  const hasOtherTraits = traits.resolution !== null || traits.source !== null || traits.codec !== null || traits.audio !== null
  traits.group = groupOf(name, hasOtherTraits)
  return traits
}

function firstSome<T>(words: string[], f: (words: string[], i: number) => T | null): T | null {
  for (let i = 0; i < words.length; i++) {
    const found = f(words, i)
    if (found !== null) return found
  }
  return null
}

function resolutionAt(words: string[], i: number): Resolution | null {
  const token = words[i] ?? ''
  switch (token) {
    case '2160p':
    case '2160i':
    case '4k':
      return 'P2160'
    case '1440p':
      return 'P1440'
    case '1080p':
    case '1080i':
      return 'P1080'
    case '720p':
    case '720i':
      return 'P720'
    case '576p':
    case '576i':
      return 'P576'
    case '480p':
    case '480i':
      return 'P480'
  }
  // `1920x1080`, `1448x1080`: classify by height.
  const x = token.indexOf('x')
  if (x < 0) return null
  const width = token.slice(0, x)
  const heightText = token.slice(x + 1)
  if (width.length < 3 || width.length > 4 || !isNumber(width)) return null
  if (!isNumber(heightText) || heightText.length < 3) return null
  const height = Number(heightText)
  if (height > 0xffff_ffff) return null
  if (height >= 2000) return 'P2160'
  if (height >= 1300) return 'P1440'
  if (height >= 900) return 'P1080'
  if (height >= 650) return 'P720'
  if (height >= 520) return 'P576'
  if (height >= 400) return 'P480'
  return null
}

function sourceAt(words: string[], i: number): Source | null {
  const next = words[i + 1]
  switch (words[i]) {
    case 'remux':
    case 'bdremux':
      return 'Remux'
    case 'bluray':
    case 'bdrip':
    case 'brrip':
    case 'bd':
    case 'bdmv':
      return 'BluRay'
    case 'blu':
      return next === 'ray' ? 'BluRay' : null
    case 'webrip':
    case 'webr':
      return 'WebRip'
    case 'web':
      return next === 'rip' ? 'WebRip' : 'WebDl'
    case 'webdl':
      return 'WebDl'
    case 'hdtv':
    case 'pdtv':
    case 'dsr':
      return 'Hdtv'
    case 'dvdrip':
    case 'dvd':
    case 'dvd5':
    case 'dvd9':
      return 'Dvd'
    default:
      return null
  }
}

function codecAt(words: string[], i: number): Codec | null {
  const next = words[i + 1]
  switch (words[i]) {
    case 'x265':
    case 'h265':
    case 'hevc':
      return 'H265'
    case 'x264':
    case 'h264':
    case 'avc':
      return 'H264'
    case 'h':
    case 'x':
      return next === '265' ? 'H265' : next === '264' ? 'H264' : null
    case 'av1':
      return 'Av1'
    case 'vp9':
      return 'Vp9'
    case 'xvid':
    case 'divx':
      return 'Xvid'
    default:
      return null
  }
}

function audioAt(words: string[], i: number): AudioFormat | null {
  const token = words[i] ?? ''
  const next = words[i + 1]
  const numericSuffix = (prefix: string): boolean => token.startsWith(prefix) && /^[0-9]*$/.test(token.slice(prefix.length))
  if (token === 'eac3' || token.startsWith('ddp')) return 'Ddp'
  if (token === 'ac3' || numericSuffix('dd')) return 'Dd'
  if (numericSuffix('aac')) return 'Aac'
  if (token === 'dtshd' || (token === 'dts' && next === 'hd')) return 'DtsHd'
  if (token === 'dts') return 'Dts'
  if (token === 'truehd') return 'TrueHd'
  if (numericSuffix('flac')) return 'Flac'
  if (token === 'opus') return 'Opus'
  return null
}

/** Words that appear where a group would, but name a trait or a release flag. */
const NOT_GROUPS = [
  'web', 'dl', 'webdl', 'rip', 'webrip', 'bluray', 'blu', 'ray', 'bdrip', 'brrip', 'remux', 'hdtv', 'dvd',
  'dvdrip', 'repack', 'proper', 'internal', 'multi', 'dual', 'dubbed', 'subbed', 'subs', 'sub', 'extended',
  'remastered', 'complete', 'season', 'hdr', 'hdr10', 'dv', 'sdr', 'atmos', '10bit', '8bit', 'eng', 'english',
  'x264', 'x265', 'h264', 'h265', 'hevc', 'avc', 'aac', 'ac3', 'ddp', 'dts', 'flac', 'mkv', 'mp4', 'avi',
  'video', 'raw',
]

function isTraitWord(token: string): boolean {
  return (
    NOT_GROUPS.includes(token) ||
    resolutionAt([token], 0) !== null ||
    sourceAt([token], 0) !== null ||
    codecAt([token], 0) !== null ||
    audioAt([token], 0) !== null ||
    isEpisodeLike(token)
  )
}

function isEpisodeLike(token: string): boolean {
  const rest = token.startsWith('ep') ? token.slice(2) : token.startsWith('e') ? token.slice(1) : null
  if (rest !== null && isNumber(rest)) return true
  const e = token.indexOf('e')
  const at = e >= 0 ? e : token.indexOf('x')
  if (at < 0) return false
  const a = token.slice(0, at)
  const b = token.slice(at + 1)
  const season = a.startsWith('s') ? a.slice(1) : a
  return isNumber(season) && isNumber(b)
}

function validGroup(text: string, allowSeparators: boolean): boolean {
  const length = charCount(text)
  if (length < 2 || length > 32) return false
  const allowed = (c: string): boolean => isAlphanumeric(c) || (allowSeparators && (c === '-' || c === '_' || c === ' ' || c === '.'))
  if (!Array.from(text).every(allowed)) return false
  const lower = text.toLowerCase()
  // Pure numbers (years, episode numbers) and 8-digit hex CRCs are not groups.
  if (isNumber(lower) || /^[0-9a-fA-F]{8}$/.test(lower)) return false
  return !tokens(lower).some(isTraitWord)
}

function groupOf(raw: string, hasOtherTraits: boolean): string | null {
  const name = trim(raw)
  // `[Group] Title ...`
  if (name.startsWith('[')) {
    const close = name.indexOf(']', 1)
    if (close >= 0) {
      const inner = trim(name.slice(1, close))
      if (validGroup(inner, true)) return inner.toLowerCase()
    }
  }
  // Trailing bracket groups: take the last valid one, then drop them all.
  let body = name
  let suffix: string | null = null
  while (body.endsWith(']')) {
    const open = body.lastIndexOf('[')
    if (open < 0) break
    const inner = trim(body.slice(open + 1, body.length - 1))
    if (suffix === null && validGroup(inner, true)) suffix = inner.toLowerCase()
    body = trimEnd(body.slice(0, open))
  }
  if (suffix !== null) return suffix
  // Scene style `...x265-GROUP`; needs another trait so a hyphenated title
  // alone is not read as a group.
  if (!hasOtherTraits) return null
  const dash = body.lastIndexOf('-')
  if (dash < 0) return null
  const head = body.slice(0, dash)
  const tail = body.slice(dash + 1)
  if (head === '' || isWhitespace(Array.from(head).pop()) || !validGroup(tail, false)) return null
  return tail.toLowerCase()
}
