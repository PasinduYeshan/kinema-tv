// Rust `str`/`char` semantics the ported rules rely on. JS string methods differ
// in small ways (`trim` and `\s` use a different whitespace set, `<` compares
// UTF-16 units), so the rules use these instead.

const ALPHANUMERIC = /^[\p{Alphabetic}\p{N}]$/u
const NON_ALPHANUMERIC = /[^\p{Alphabetic}\p{N}]/u
const WHITESPACE = /^\p{White_Space}$/u

/** `char::is_alphanumeric` for one code point. */
export const isAlphanumeric = (c: string | undefined): boolean => c !== undefined && ALPHANUMERIC.test(c)

/** `char::is_whitespace` for one code point. */
export const isWhitespace = (c: string | undefined): boolean => c !== undefined && WHITESPACE.test(c)

export const isAsciiDigit = (c: string | undefined): boolean => c !== undefined && c.length === 1 && c >= '0' && c <= '9'

export const isAsciiAlphabetic = (c: string | undefined): boolean => c !== undefined && /^[A-Za-z]$/.test(c)

export const isAsciiAlphanumeric = (c: string | undefined): boolean => c !== undefined && /^[A-Za-z0-9]$/.test(c)

/** Nonempty and only ASCII digits. */
export const isNumber = (text: string): boolean => /^[0-9]+$/.test(text)

/** `str::trim`: Unicode White_Space at both ends. */
export const trim = (text: string): string => text.replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '')

/** `str::trim_end`. */
export const trimEnd = (text: string): string => text.replace(/\p{White_Space}+$/u, '')

export const asciiLower = (text: string): string => text.replace(/[A-Z]+/g, (m) => m.toLowerCase())

export const asciiUpper = (text: string): string => text.replace(/[a-z]+/g, (m) => m.toUpperCase())

/** `str::eq_ignore_ascii_case`. */
export const eqIgnoreAsciiCase = (a: string, b: string): boolean => asciiLower(a) === asciiLower(b)

/** `s.split(|c: char| !c.is_alphanumeric()).filter(|t| !t.is_empty())`. */
export const tokens = (text: string): string[] => text.split(NON_ALPHANUMERIC).filter((t) => t !== '')

/** `str::split_once` at the first `separator`. */
export function splitOnce(text: string, separator: string): [string, string] | null {
  const at = text.indexOf(separator)
  return at < 0 ? null : [text.slice(0, at), text.slice(at + separator.length)]
}

/** `str::rsplit_once` at the last `separator`. */
export function rsplitOnce(text: string, separator: string): [string, string] | null {
  const at = text.lastIndexOf(separator)
  return at < 0 ? null : [text.slice(0, at), text.slice(at + separator.length)]
}

/** `path.rsplit(['/', '\\']).next()`: the part after the last slash of either kind. */
export const basename = (path: string): string => path.slice(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)

/**
 * `str::lines`: split at `\n`, dropping one `\r` before it. A final line ending
 * adds no empty line, and an empty string has no lines.
 */
export function lines(text: string): string[] {
  if (text === '') return []
  const parts = text.split('\n')
  const ended = parts.length > 1 && parts[parts.length - 1] === ''
  if (ended) parts.pop()
  return parts.map((line, i) => (i < parts.length - 1 || ended) && line.endsWith('\r') ? line.slice(0, -1) : line)
}

/** Number of code points (`chars().count()`). */
export const charCount = (text: string): number => Array.from(text).length

/** UTF-8 length in bytes (`str::len`). */
export function utf8Length(text: string): number {
  let bytes = 0
  for (const c of text) {
    const cp = c.codePointAt(0) ?? 0
    bytes += cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4
  }
  return bytes
}

/** `Ord for str`: UTF-8 byte order, which is code point order. */
export function compareStr(a: string, b: string): number {
  const n = Math.min(a.length, b.length)
  for (let i = 0; i < n; i++) {
    const x = a.charCodeAt(i)
    const y = b.charCodeAt(i)
    if (x === y) continue
    const xs = x >= 0xd800 && x <= 0xdfff
    const ys = y >= 0xd800 && y <= 0xdfff
    // A surrogate stands for a code point above U+FFFF, after every BMP unit.
    if (xs !== ys) return xs ? 1 : -1
    return x < y ? -1 : 1
  }
  return a.length === b.length ? 0 : a.length < b.length ? -1 : 1
}

/** `s.parse::<u32>()` of a digit-only string, or null on overflow or non-digits. */
export function parseU32(text: string): number | null {
  if (!isNumber(text)) return null
  const value = Number(text)
  return value <= 0xffff_ffff ? value : null
}
