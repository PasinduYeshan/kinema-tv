// Ports of the language_name test of kinema-core tracks.rs and of
// subtitle_languages.rs tests, plus tests of iso639_1 (Tizen only).
// normalize_code returning nothing is not visible through a public function
// (carryTracks falls back to the raw subtag), so it is tested directly.
import { commonLanguages, iso639_1, languageName } from '../../src/rules'
import { LANGUAGES, displayName, normalizeCode } from '../../src/rules/languages'

describe('tracks.rs language_name', () => {
  it('language names cover alpha-2, alpha-3, regions, scripts and unknowns', () => {
    expect(languageName('en')).toBe('English')
    expect(languageName('ENG')).toBe('English')
    expect(languageName('en-IN')).toBe('English (India)')
    expect(languageName('en_us')).toBe('English (US)')
    expect(languageName('es-419')).toBe('Spanish (Latin America)')
    expect(languageName('pt-BR')).toBe('Portuguese (Brazil)')
    expect(languageName('zh-Hant')).toBe('Chinese (Traditional)')
    expect(languageName('fre')).toBe('French')
    expect(languageName('fra')).toBe('French')
    expect(languageName('tam')).toBe('Tamil')
    expect(languageName('en-ZZ')).toBe('English (ZZ)')
    expect(languageName('qaa')).toBe('QAA')
    for (const none of ['', ' ', 'und', 'mul', 'zxx']) {
      expect(languageName(none), JSON.stringify(none)).toBeNull()
    }
  })
})

describe('subtitle_languages.rs', () => {
  // default_is_english: tests SubtitleLanguages::default, which is not ported.

  it('normalizes case, aliases and region tags', () => {
    for (const [input, code] of [
      ['EN', 'en'],
      [' eng ', 'en'],
      ['fre', 'fr'],
      ['FRA', 'fr'],
      ['ger', 'de'],
      ['pt-BR', 'pt'],
      ['zh_TW', 'zh'],
      ['fil', 'tl'],
    ] as const) {
      expect(normalizeCode(input), input).toBe(code)
    }
  })

  it('rejects unknown and empty', () => {
    for (const input of ['', 'xx', 'und', 'english', 'e', '-en']) {
      expect(normalizeCode(input), JSON.stringify(input)).toBeNull()
    }
    // The SubtitleLanguages::new / parse errors are not ported (no such list type here).
  })

  // dedupes_preserving_first_occurrence_order: tests SubtitleLanguages, which is not ported.
  // editing_keeps_the_list_valid: tests SubtitleLanguages, which is not ported.

  it('table is consistent and named', () => {
    const seen = new Set<string>()
    for (const [code, aliases] of LANGUAGES) {
      expect(code).toHaveLength(2)
      expect(seen.has(code), `${code} listed twice`).toBe(false)
      seen.add(code)
      for (const alias of aliases) {
        expect(alias).toHaveLength(3)
        expect(seen.has(alias), `${alias} reused`).toBe(false)
        seen.add(alias)
      }
      // Every offered language has a real name, not the capitalized code.
      expect(displayName(code), code).not.toBe(code.toUpperCase())
    }
    expect(displayName('en')).toBe('English')
    expect(displayName('pt')).toBe('Portuguese')
    expect(commonLanguages().length).toBeGreaterThanOrEqual(50)
  })
})

describe('bridge common_languages', () => {
  it('lists every offered code with its display name, in order', () => {
    expect(commonLanguages()).toEqual(LANGUAGES.map(([code]) => ({ code, name: displayName(code) })))
    expect(commonLanguages()[0]).toEqual({ code: 'en', name: 'English' })
  })
  // languages_normalize_and_target_parses (core/src/media.rs): tests
  // normalize_languages, subtitle_target and subtitle_rejection, which are not ported.
})

describe('iso639_1 (Tizen only)', () => {
  it('maps the B and T forms of every pair that differs', () => {
    for (const [b, t, code] of [
      ['ger', 'deu', 'de'],
      ['fre', 'fra', 'fr'],
      ['chi', 'zho', 'zh'],
      ['dut', 'nld', 'nl'],
      ['cze', 'ces', 'cs'],
      ['gre', 'ell', 'el'],
      ['per', 'fas', 'fa'],
      ['rum', 'ron', 'ro'],
      ['slo', 'slk', 'sk'],
      ['alb', 'sqi', 'sq'],
      ['arm', 'hye', 'hy'],
      ['baq', 'eus', 'eu'],
      ['bur', 'mya', 'my'],
      ['geo', 'kat', 'ka'],
      ['ice', 'isl', 'is'],
      ['mac', 'mkd', 'mk'],
      ['mao', 'mri', 'mi'],
      ['may', 'msa', 'ms'],
      ['wel', 'cym', 'cy'],
      ['tib', 'bod', 'bo'],
    ] as const) {
      expect(iso639_1(b), b).toBe(code)
      expect(iso639_1(t), t).toBe(code)
    }
  })

  it('covers every language commonLanguages lists, by code and by alias', () => {
    for (const [code, aliases] of LANGUAGES) {
      expect(iso639_1(code), code).toBe(code)
      expect(iso639_1(code.toUpperCase()), code).toBe(code)
      for (const alias of aliases) expect(iso639_1(alias), alias).toBe(code)
    }
    expect(commonLanguages().every((l) => iso639_1(l.code) === l.code)).toBe(true)
  })

  it('returns 2-letter codes lower-cased and ignores case, space and region', () => {
    expect(iso639_1('EN')).toBe('en')
    expect(iso639_1('Ja')).toBe('ja')
    expect(iso639_1('ENG')).toBe('en')
    expect(iso639_1(' spa ')).toBe('es')
    expect(iso639_1('pt-BR')).toBe('pt')
    expect(iso639_1('zh_TW')).toBe('zh')
    expect(iso639_1('fil')).toBe('tl')
  })

  it('gives null for no language, empty and unknown codes', () => {
    for (const code of ['und', 'mul', 'zxx', 'UND', '', ' ', 'xx', 'qaa', 'english', 'e', '-en', 'constructor']) {
      expect(iso639_1(code), JSON.stringify(code)).toBeNull()
    }
  })
})
