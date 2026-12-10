// Port of the bridge's track_labels and carry_tracks (core/src/media.rs) over
// kinema-core tracks.rs and tracks/carryover.rs.
import { languageName, normalizeCode } from './languages'
import {
  asciiLower,
  charCount,
  eqIgnoreAsciiCase,
  isAlphanumeric,
  isAsciiAlphabetic,
  isAsciiAlphanumeric,
  isAsciiDigit,
  isWhitespace,
  trim,
  trimEnd,
} from './text'

export type Role = 'Audio' | 'Subtitle'

/**
 * One audio or subtitle track as the player reports it. `codec` uses mpv's
 * names ("subrip", "eac3"); `source` names where an added file came from.
 */
export interface Track {
  id: number
  role: Role
  title: string | null
  lang: string | null
  codec: string | null
  channels: number | null
  selected: boolean
  external: boolean
  forced: boolean
  hearingImpaired: boolean
  source: string | null
}

/** Menu text: `primary` names the track, `detail` is the dimmed source/format. */
export interface TrackLabel {
  primary: string
  detail: string | null
}

/** Track IDs to select; null leaves the player's own choice. */
export interface TrackPlan {
  audio: number | null
  subtitle: number | null
}

/**
 * Names of what is playing, used only to shorten added files' names for
 * display ("Immortal.2026.720p.WEBRip" → "720p WEBRip"). Never identity.
 */
export interface MediaNames {
  /** Catalog title, or a local file's name without extension. */
  title: string
  episodeName: string | null
}

/** Longest title or file name shown before it is shortened with "…". */
export const MAX_TITLE_CHARS = 40

/**
 * Menu labels for tracks of one role, in order. `title` is what is playing,
 * used only to shorten added files' names. Rows that would read the same are
 * numbered.
 */
export function trackLabels(role: Role, tracks: Track[], title: string | null, episodeName: string | null): TrackLabel[] {
  const names: MediaNames | null = title === null ? null : { title, episodeName }
  const labels = tracks.map((t) => trackLabel(role, t, names))
  const primaries = labels.map((l) => l.primary)
  const seen = new Map<string, number>()
  for (const label of labels) {
    const total = primaries.filter((p) => p === label.primary).length
    if (total < 2) continue
    const index = (seen.get(label.primary) ?? 0) + 1
    seen.set(label.primary, index)
    label.primary = numbered(label.primary, index)
  }
  return labels
}

/** "English · SDH" numbers its name part: "English 2 · SDH". */
function numbered(primary: string, index: number): string {
  const at = primary.indexOf(' · ')
  return at < 0 ? `${primary} ${index}` : `${primary.slice(0, at)} ${index} · ${primary.slice(at + 3)}`
}

function trackLabel(role: Role, track: Track, names: MediaNames | null): TrackLabel {
  const language = track.lang === null ? null : languageName(track.lang)
  const layout = role === 'Audio' && track.channels !== null ? channelLayout(track.channels) : null
  const trimmed = track.title === null ? null : trim(track.title)
  const raw = trimmed === '' ? null : trimmed
  // An added file's name minus the playing title: its release details.
  const release = raw !== null && track.external && names !== null ? releaseDetails(fileStem(raw), names, track.lang) : null
  const stem = raw !== null && track.external ? spaced(fileStem(raw)) : null
  const candidate = stem ?? raw
  const title =
    candidate !== null &&
    meaningfulTitle(candidate, track.lang, language) &&
    (layout === null || !eqIgnoreAsciiCase(candidate, layout))
      ? candidate
      : null
  const parts: string[] = []
  if (language !== null && track.external) {
    parts.push(language)
    if (release !== null) parts.push(shorten(release))
  } else if (language !== null && title !== null) {
    parts.push(language, shorten(title))
  } else if (language !== null) {
    parts.push(language)
  } else if (title !== null) {
    // A file's name is the only name it has, less what is playing.
    parts.push(shorten(release ?? title))
  } else {
    parts.push(`Track ${track.id}`)
  }
  if (layout !== null) parts.push(layout)
  if (track.forced) parts.push('Forced')
  if (track.hearingImpaired) parts.push('SDH')
  const format = track.codec === null ? null : codecName(role, track.codec)
  const source = track.source === null ? '' : trim(track.source)
  const origin = source === '' ? 'File' : source
  let detail: string | null
  if (track.external) detail = format !== null ? `${origin} · ${format}` : origin
  else detail = role === 'Subtitle' ? 'Built-in' : format
  return { primary: parts.join(' · '), detail }
}

const trimBrackets = (text: string): string => text.replace(/^[[\]()]+|[[\]()]+$/g, '')

/** A title worth showing: not a web address/watermark and not just the language. */
function meaningfulTitle(raw: string, code: string | null, language: string | null): boolean {
  const title = trimBrackets(trim(raw))
  if (title === '') return false
  const lower = asciiLower(title)
  if (lower.includes('www.') || lower.includes('http://') || lower.includes('https://')) return false
  // A single dotted token ending in a letters-only suffix: "YTS.MX", "site.org".
  if (!Array.from(title).some(isWhitespace)) {
    const dot = title.lastIndexOf('.')
    if (dot > 0) {
      const tail = title.slice(dot + 1)
      if (tail.length >= 2 && tail.length <= 10 && Array.from(tail).every(isAsciiAlphabetic)) return false
    }
  }
  const same = (other: string | null): boolean => other !== null && lower === asciiLower(other)
  return !(same(code) || same(language))
}

const isSeparator = (c: string | undefined): boolean => c !== undefined && (isWhitespace(c) || '._-[]()·'.includes(c))

const trimEndSeparators = (text: string): string => {
  const chars = Array.from(text)
  while (chars.length > 0 && isSeparator(chars[chars.length - 1])) chars.pop()
  return chars.join('')
}

/**
 * The part of a file stem after the playing title (and a following year,
 * episode tag or episode name), with dot/underscore separators made spaces.
 * Null when the stem does not start with the title or nothing is left.
 */
export function releaseDetails(stem: string, names: MediaNames, lang: string | null): string | null {
  const titleEnd = matchWords(stem, 0, names.title)
  if (titleEnd === null) return null
  let at = titleEnd
  for (;;) {
    const start = skipSeparators(stem, at)
    const next =
      yearEnd(stem, start) ??
      episodeTagEnd(stem, start) ??
      (names.episodeName === null ? null : matchWords(stem, start, names.episodeName))
    if (next !== null && next > start) at = next
    else break
  }
  let rest = trimEndSeparators(stem.slice(skipSeparators(stem, at)))
  // A trailing language tag ("….en") is already the language column.
  const code = lang === null ? '' : trim(lang)
  if (code !== '') {
    const chars = Array.from(rest)
    let split = -1
    for (let i = chars.length - 1; i >= 0; i--) {
      if (isSeparator(chars[i])) {
        split = i
        break
      }
    }
    if (split >= 0 && eqIgnoreAsciiCase(chars.slice(split + 1).join(''), code)) {
      rest = trimEndSeparators(chars.slice(0, split).join(''))
    }
  }
  if (rest === '' || eqIgnoreAsciiCase(rest, lang ?? '')) return null
  return spaced(rest)
}

/** Index of the first non-separator at or after `from`, else the length. */
function skipSeparators(text: string, from: number): number {
  let i = from
  while (i < text.length) {
    const c = String.fromCodePoint(text.codePointAt(i) ?? 0)
    if (!isSeparator(c)) return i
    i += c.length
  }
  return text.length
}

/**
 * Matches `words`' letters and digits at `from`, ignoring case, punctuation and
 * separators; ends on a word boundary. Returns the index after the match.
 */
function matchWords(text: string, from: number, words: string): number | null {
  // `char::to_lowercase` per character, which may give several characters.
  const wanted = Array.from(words)
    .filter(isAlphanumeric)
    .flatMap((c) => Array.from(c.toLowerCase()))
  if (wanted.length === 0) return null
  let next = 0
  let end = from
  let i = from
  while (i < text.length && next < wanted.length) {
    const c = String.fromCodePoint(text.codePointAt(i) ?? 0)
    if (isAlphanumeric(c)) {
      for (const lower of c.toLowerCase()) {
        if (wanted[next] !== lower) return null
        next++
      }
      end = i + c.length
    }
    i += c.length
  }
  if (next < wanted.length || isAlphanumeric(charAt(text, end))) return null
  return end
}

/** The code point starting at `index`, if any. */
const charAt = (text: string, index: number): string | undefined =>
  index < text.length ? String.fromCodePoint(text.codePointAt(index) ?? 0) : undefined

const boundary = (text: string, end: number): number | null => (isAlphanumeric(charAt(text, end)) ? null : end)

function digits(text: string, from: number, min: number, max: number): number | null {
  let count = 0
  while (isAsciiDigit(text[from + count])) count++
  return count >= min && count <= max ? from + count : null
}

/** "2026" from 1900 to 2099. */
function yearEnd(text: string, from: number): number | null {
  const end = digits(text, from, 4, 4)
  if (end === null) return null
  const century = text.slice(from, from + 2)
  return century === '19' || century === '20' ? boundary(text, end) : null
}

/** `b.eq_ignore_ascii_case(&lower)` for an ASCII letter. */
const isAsciiChar = (c: string | undefined, lower: string): boolean => c === lower || c === lower.toUpperCase()

/** "S01E04", "s1.e4", "S01E04E05" or "1x04". */
function episodeTagEnd(text: string, from: number): number | null {
  if (isAsciiChar(text[from], 's')) {
    let at = digits(text, from + 1, 1, 2)
    if (at === null) return null
    const after = text[at]
    if (after === '.' || after === ' ' || after === '_' || after === '-') at++
    let episodes = 0
    while (isAsciiChar(text[at], 'e')) {
      at = digits(text, at + 1, 1, 3)
      if (at === null) return null
      episodes++
    }
    return episodes > 0 ? boundary(text, at) : null
  }
  const at = digits(text, from, 1, 2)
  if (at === null || !isAsciiChar(text[at], 'x')) return null
  const end = digits(text, at + 1, 2, 3)
  return end === null ? null : boundary(text, end)
}

/** Dots and underscores become spaces, except decimal points ("AAC5.1", "H.264"). */
function spaced(text: string): string {
  if (text.includes(' ')) return text
  const chars = Array.from(text)
  return chars
    .map((c, i) => {
      const prev = chars[i - 1]
      const next = chars[i + 1]
      // "5.1"/"2.0" channel layouts and "H.264"/"H.265" codecs keep their dot.
      const layout = isAsciiDigit(prev) && isAsciiDigit(next) && !isAsciiAlphanumeric(chars[i + 2])
      const codec = (prev === 'H' || prev === 'h') && (i < 2 || !isAlphanumeric(chars[i - 2])) && isAsciiDigit(next)
      const decimal = c === '.' && (layout || codec)
      return (c === '.' || c === '_') && !decimal ? ' ' : c
    })
    .join('')
}

const TRACK_EXTENSIONS = ['srt', 'ass', 'ssa', 'vtt', 'sub', 'sup', 'idx', 'mka', 'ac3', 'aac', 'flac', 'mp3', 'opus', 'dts']

function fileStem(name: string): string {
  // mpv titles external tracks with the file name; drop a known extension.
  const dot = name.lastIndexOf('.')
  return dot > 0 && TRACK_EXTENSIONS.includes(asciiLower(name.slice(dot + 1))) ? name.slice(0, dot) : name
}

function shorten(text: string): string {
  if (charCount(text) <= MAX_TITLE_CHARS) return text
  let kept = Array.from(text).slice(0, MAX_TITLE_CHARS - 1).join('')
  // Prefer ending on a whole word when one ends past the halfway point.
  const space = kept.lastIndexOf(' ')
  if (space >= 0 && charCount(kept.slice(0, space)) > MAX_TITLE_CHARS / 2) kept = kept.slice(0, space)
  return `${trimEnd(kept)}…`
}

function channelLayout(channels: number): string | null {
  switch (channels) {
    case 1:
      return 'Mono'
    case 2:
      return 'Stereo'
    case 6:
      return '5.1'
    case 8:
      return '7.1'
    default:
      return null
  }
}

const SUBTITLE_CODECS: Record<string, string> = {
  subrip: 'SRT',
  srt: 'SRT',
  ass: 'ASS',
  ssa: 'ASS',
  webvtt: 'VTT',
  hdmv_pgs_subtitle: 'PGS',
  dvd_subtitle: 'VobSub',
  microdvd: 'SUB',
  mov_text: 'Text',
}

const AUDIO_CODECS: Record<string, string> = {
  aac: 'AAC',
  ac3: 'AC-3',
  eac3: 'E-AC-3',
  dts: 'DTS',
  truehd: 'TrueHD',
  flac: 'FLAC',
  opus: 'Opus',
  vorbis: 'Vorbis',
  mp3: 'MP3',
}

function codecName(role: Role, raw: string): string | null {
  const codec = asciiLower(raw)
  const table = role === 'Subtitle' ? SUBTITLE_CODECS : AUDIO_CODECS
  if (Object.prototype.hasOwnProperty.call(table, codec)) return table[codec] ?? null
  return role === 'Audio' && codec.startsWith('pcm') ? 'PCM' : null
}

/** What identifies a selected track across files: language and flags. */
interface TrackPreference {
  /** Canonical language (ISO 639-1 where known), never empty. */
  language: string
  forced: boolean
  hearingImpaired: boolean
}

/**
 * `null` when the track names no usable language (`und`, `mul`, empty).
 * Without a language there is nothing to match on, so a choice is not carried.
 */
function preferenceOf(track: Track): TrackPreference | null {
  const language = track.lang === null ? null : canonicalLanguage(track.lang)
  return language === null ? null : { language, forced: track.forced, hearingImpaired: track.hearingImpaired }
}

/**
 * `eng`, `en`, `en-IN` and `en_US` are one language. Unknown codes compare as
 * their lowercase primary subtag; `und`/`mul`/`zxx` name no language.
 */
function canonicalLanguage(code: string): string | null {
  const primary = asciiLower(trim(code).split(/[-_]/)[0] ?? '')
  if (primary === '' || primary === 'und' || primary === 'mul' || primary === 'zxx' || primary === 'mis') return null
  return normalizeCode(primary) ?? primary
}

/**
 * Carries the audio and subtitle choice of the previous file (`previous`) to
 * the tracks of the next one, by language and the forced and SDH flags.
 */
export function carryTracks(previous: Track[], next: Track[]): TrackPlan {
  // TrackCarry::capture: a sidecar subtitle the user added to the old file is
  // not carried, since it does not exist in the next.
  const captured = (role: Role): TrackPreference | null => {
    const track = previous.find((t) => t.role === role && t.selected && !t.external)
    return track === undefined ? null : preferenceOf(track)
  }
  // TrackCarry::plan: a kind whose matching track is already selected needs
  // no command, so it is omitted.
  const pick = (role: Role, preference: TrackPreference | null): number | null => {
    if (preference === null) return null
    const found = next.find((t) => {
      const p = t.role === role ? preferenceOf(t) : null
      return (
        p !== null &&
        p.language === preference.language &&
        p.forced === preference.forced &&
        p.hearingImpaired === preference.hearingImpaired
      )
    })
    return found === undefined || found.selected ? null : found.id
  }
  return { audio: pick('Audio', captured('Audio')), subtitle: pick('Subtitle', captured('Subtitle')) }
}
