// Port of the bridge's language_name and common_languages (core/src/media.rs)
// over kinema-core tracks.rs (language_name) and subtitle_languages.rs, plus
// iso639_1 (Tizen only).
import { asciiLower, asciiUpper, trim, utf8Length } from './text'

export interface Language {
  code: string
  name: string
}

/**
 * Languages offered for selection, in display order: ISO 639-1 code and its
 * three-letter aliases (bibliographic and terminology forms).
 */
export const LANGUAGES: ReadonlyArray<readonly [string, readonly string[]]> = [
  ['en', ['eng']],
  ['es', ['spa']],
  ['fr', ['fre', 'fra']],
  ['de', ['ger', 'deu']],
  ['it', ['ita']],
  ['pt', ['por']],
  ['nl', ['dut', 'nld']],
  ['sv', ['swe']],
  ['no', ['nor']],
  ['da', ['dan']],
  ['fi', ['fin']],
  ['is', ['ice', 'isl']],
  ['pl', ['pol']],
  ['cs', ['cze', 'ces']],
  ['sk', ['slo', 'slk']],
  ['sl', ['slv']],
  ['hr', ['hrv']],
  ['sr', ['srp']],
  ['bs', ['bos']],
  ['bg', ['bul']],
  ['ro', ['rum', 'ron']],
  ['hu', ['hun']],
  ['el', ['gre', 'ell']],
  ['tr', ['tur']],
  ['ru', ['rus']],
  ['uk', ['ukr']],
  ['lt', ['lit']],
  ['lv', ['lav']],
  ['et', ['est']],
  ['sq', ['alb', 'sqi']],
  ['ca', ['cat']],
  ['eu', ['baq', 'eus']],
  ['gl', ['glg']],
  ['ar', ['ara']],
  ['he', ['heb']],
  ['fa', ['per', 'fas']],
  ['hi', ['hin']],
  ['bn', ['ben']],
  ['ta', ['tam']],
  ['te', ['tel']],
  ['ml', ['mal']],
  ['kn', ['kan']],
  ['mr', ['mar']],
  ['gu', ['guj']],
  ['pa', ['pan']],
  ['ur', ['urd']],
  ['ne', ['nep']],
  ['si', ['sin']],
  ['zh', ['chi', 'zho']],
  ['ja', ['jpn']],
  ['ko', ['kor']],
  ['th', ['tha']],
  ['vi', ['vie']],
  ['id', ['ind']],
  ['ms', ['may', 'msa']],
  ['tl', ['fil', 'tgl']],
  ['sw', ['swa']],
  ['af', ['afr']],
]

/** Primary subtag of a language tag: `en` of `en-US` or `en_us`. */
const primarySubtag = (code: string): string => trim(code).split(/[-_]/)[0] ?? ''

/** Canonical ISO 639-1 code for `input`, or null when it is not a known language. */
export function normalizeCode(input: string): string | null {
  const base = asciiLower(primarySubtag(input))
  const found = LANGUAGES.find(([code, aliases]) => code === base || aliases.includes(base))
  return found === undefined ? null : found[0]
}

/** Languages offered for selection, in display order. */
export function commonLanguages(): Language[] {
  return LANGUAGES.map(([code]) => ({ code, name: displayName(code) }))
}

/** Readable English name for a code ("English"); the capitalized code if unnamed. */
export function displayName(code: string): string {
  return languageName(code) ?? asciiUpper(code)
}

/**
 * "en", "eng", "en-IN", "zh-Hant" → a readable English name. Unknown codes fall
 * back to the code in capitals; "und"/"mul"/"zxx" mean no language.
 */
export function languageName(code: string): string | null {
  const trimmed = trim(code)
  const [first = '', ...rest] = trimmed.split(/[-_]/)
  const base = asciiLower(first)
  if (base === '' || base === 'und' || base === 'mul' || base === 'zxx' || base === 'mis') return null
  const name = BASE_LANGUAGES[base]
  if (name === undefined) return asciiUpper(trimmed)
  let qualifier: string | null = null
  for (const part of rest) {
    // Rust matches on the byte length of the subtag.
    const length = utf8Length(part)
    if (length === 4) qualifier = scriptName(part)
    else if (length === 2 || length === 3) qualifier = REGIONS[asciiUpper(part)] ?? asciiUpper(part)
    if (qualifier !== null) break
  }
  return qualifier === null ? name : `${name} (${qualifier})`
}

const SCRIPTS = lookup({ hans: 'Simplified', hant: 'Traditional', latn: 'Latin', cyrl: 'Cyrillic' })

const scriptName = (script: string): string | null => SCRIPTS[asciiLower(script)] ?? null

const REGIONS = lookup({
  US: 'US',
  GB: 'UK',
  UK: 'UK',
  IN: 'India',
  LK: 'Sri Lanka',
  AU: 'Australia',
  CA: 'Canada',
  BR: 'Brazil',
  PT: 'Portugal',
  ES: 'Spain',
  MX: 'Mexico',
  '419': 'Latin America',
  FR: 'France',
  BE: 'Belgium',
  CH: 'Switzerland',
  DE: 'Germany',
  AT: 'Austria',
  CN: 'China',
  TW: 'Taiwan',
  HK: 'Hong Kong',
  SG: 'Singapore',
  MY: 'Malaysia',
})

/** A map without a prototype, so codes such as "constructor" stay unknown. */
function lookup(values: Record<string, string>): Record<string, string | undefined> {
  return Object.assign(Object.create(null) as Record<string, string | undefined>, values)
}

function table(entries: Array<[string, string[]]>): Record<string, string | undefined> {
  const map: Record<string, string> = {}
  for (const [name, codes] of entries) {
    for (const code of codes) map[code] = name
  }
  return lookup(map)
}

const BASE_LANGUAGES = table([
  ['English', ['en', 'eng']],
  ['Tamil', ['ta', 'tam']],
  ['Hindi', ['hi', 'hin']],
  ['Telugu', ['te', 'tel']],
  ['Malayalam', ['ml', 'mal']],
  ['Kannada', ['kn', 'kan']],
  ['Sinhala', ['si', 'sin']],
  ['Bengali', ['bn', 'ben']],
  ['Marathi', ['mr', 'mar']],
  ['Gujarati', ['gu', 'guj']],
  ['Punjabi', ['pa', 'pan']],
  ['Urdu', ['ur', 'urd']],
  ['Nepali', ['ne', 'nep']],
  ['Spanish', ['es', 'spa']],
  ['French', ['fr', 'fre', 'fra']],
  ['German', ['de', 'ger', 'deu']],
  ['Italian', ['it', 'ita']],
  ['Portuguese', ['pt', 'por']],
  ['Dutch', ['nl', 'dut', 'nld']],
  ['Swedish', ['sv', 'swe']],
  ['Norwegian', ['no', 'nor']],
  ['Norwegian Bokmål', ['nb', 'nob']],
  ['Norwegian Nynorsk', ['nn', 'nno']],
  ['Danish', ['da', 'dan']],
  ['Finnish', ['fi', 'fin']],
  ['Icelandic', ['is', 'ice', 'isl']],
  ['Polish', ['pl', 'pol']],
  ['Czech', ['cs', 'cze', 'ces']],
  ['Slovak', ['sk', 'slo', 'slk']],
  ['Slovenian', ['sl', 'slv']],
  ['Croatian', ['hr', 'hrv']],
  ['Serbian', ['sr', 'srp']],
  ['Bosnian', ['bs', 'bos']],
  ['Macedonian', ['mk', 'mac', 'mkd']],
  ['Bulgarian', ['bg', 'bul']],
  ['Romanian', ['ro', 'rum', 'ron']],
  ['Hungarian', ['hu', 'hun']],
  ['Greek', ['el', 'gre', 'ell']],
  ['Turkish', ['tr', 'tur']],
  ['Russian', ['ru', 'rus']],
  ['Ukrainian', ['uk', 'ukr']],
  ['Belarusian', ['be', 'bel']],
  ['Lithuanian', ['lt', 'lit']],
  ['Latvian', ['lv', 'lav']],
  ['Estonian', ['et', 'est']],
  ['Albanian', ['sq', 'alb', 'sqi']],
  ['Armenian', ['hy', 'arm', 'hye']],
  ['Georgian', ['ka', 'geo', 'kat']],
  ['Basque', ['eu', 'baq', 'eus']],
  ['Catalan', ['ca', 'cat']],
  ['Galician', ['gl', 'glg']],
  ['Irish', ['ga', 'gle']],
  ['Welsh', ['cy', 'wel', 'cym']],
  ['Arabic', ['ar', 'ara']],
  ['Hebrew', ['he', 'heb']],
  ['Persian', ['fa', 'per', 'fas']],
  ['Kurdish', ['ku', 'kur']],
  ['Chinese', ['zh', 'chi', 'zho']],
  ['Cantonese', ['yue']],
  ['Mandarin', ['cmn']],
  ['Japanese', ['ja', 'jpn']],
  ['Korean', ['ko', 'kor']],
  ['Thai', ['th', 'tha']],
  ['Vietnamese', ['vi', 'vie']],
  ['Indonesian', ['id', 'ind']],
  ['Malay', ['ms', 'may', 'msa']],
  ['Filipino', ['fil', 'tl', 'tgl']],
  ['Burmese', ['my', 'bur', 'mya']],
  ['Khmer', ['km', 'khm']],
  ['Lao', ['lo', 'lao']],
  ['Mongolian', ['mn', 'mon']],
  ['Kazakh', ['kk', 'kaz']],
  ['Uzbek', ['uz', 'uzb']],
  ['Azerbaijani', ['az', 'aze']],
  ['Swahili', ['sw', 'swa']],
  ['Amharic', ['am', 'amh']],
  ['Afrikaans', ['af', 'afr']],
  ['Zulu', ['zu', 'zul']],
  ['Latin', ['la', 'lat']],
])

// Tizen only: languages with distinct ISO 639-2 B and T codes that
// commonLanguages() does not list, so every B/T pair maps.
const OTHER_BT_LANGUAGES: ReadonlyArray<readonly [string, readonly string[]]> = [
  ['hy', ['arm', 'hye']],
  ['my', ['bur', 'mya']],
  ['ka', ['geo', 'kat']],
  ['mk', ['mac', 'mkd']],
  ['mi', ['mao', 'mri']],
  ['cy', ['wel', 'cym']],
  ['bo', ['tib', 'bod']],
]

/**
 * Tizen only, not in kinema-core: the ISO 639-1 code for an ISO 639-2 code (B
 * or T form) or a 2-letter code, for every language [commonLanguages] lists
 * and every language with distinct B and T codes. Case, surrounding space and a
 * region tag are ignored, as in [normalizeCode]. `und`, `mul`, `zxx`, empty and
 * unknown codes give null.
 */
export function iso639_1(code: string): string | null {
  const base = asciiLower(primarySubtag(code))
  const found = [...LANGUAGES, ...OTHER_BT_LANGUAGES].find(([iso1, aliases]) => iso1 === base || aliases.includes(base))
  return found === undefined ? null : found[0]
}
