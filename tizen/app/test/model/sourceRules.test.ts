// Port of SourceRulesTest.kt.
import * as R from '../../src/model/sourceRules'

describe('SourceRules', () => {
  it('recognises cinema copies', () => {
    for (const t of [
      'Torrentio\nCAM Mutiny.2026.CAM.x264',
      'Torrentio\nSCR Mutiny 2026 1080p',
      'Mutiny.2026.HDTS.x264-NoGroup',
      'Mutiny 2026 TeleSync 720p',
      'Mutiny (2026) [HDCAM] [Dual]',
      'Mutiny.2026.TC.1080p',
      'Mutiny 2026 DVDSCR',
    ]) expect(R.isCinemaCopy(t), t).toBe(true)
  })

  it('does not take words that only contain the marks', () => {
    for (const t of [
      'Torrentio\n1080p Mutiny.2026.1080p.WEBRip.x265',
      'Scream.2022.2160p.WEB-DL',
      'Mutiny.2026.DTS-HD.MA.5.1.BluRay',
      'The Camera Man 2026 720p',
    ]) expect(R.isCinemaCopy(t), t).toBe(false)
  })

  it('gives the same release under another hash the same key', () => {
    const a = R.releaseKey('Mutiny.2026.1080p.WEB-DL\n👤 40 💾 1.6 GB', 1_610_000_000)
    const b = R.releaseKey('Mutiny 2026 1080p WEB DL', 1_630_000_000)
    expect(a).toBe(b)
    expect(a).not.toBe(R.releaseKey('Mutiny 2026 1080p WEB DL', 2_400_000_000))
    expect(a).not.toBe(R.releaseKey('Mutiny 2026 720p WEB DL', 1_610_000_000))
  })

  it("puts the film's own audio before yours", () => {
    expect(R.audioGroup(['FR'], 'fr', 'en')).toBe(0)
    expect(R.audioGroup(['EN', 'FR'], 'fr', 'en')).toBe(0)
    expect(R.audioGroup([], 'fr', 'en')).toBe(1)
    expect(R.audioGroup(['ES'], 'fr', 'en')).toBe(2)
    expect(R.audioGroup([], 'en', 'en')).toBe(0)
    expect(R.audioGroup(['ES'], 'en', null)).toBe(2)
    expect(R.audioGroup(['ES'], null, null)).toBe(2)
  })

  it('keeps the top few of each quality in order', () => {
    type S = { q: string; seeders: number | null }
    const s = (q: string, seeders: number | null): S => ({ q, seeders })
    const ordered = [s('4K', 10), s('4K', 9), s('4K', 1), s('4K', 8), s('4K', 7), s('4K', 6), s('1080p', null), s('1080p', 3)]
    expect(R.shortList(ordered, (i) => i.q, (i) => i.seeders, 3)).toEqual([s('4K', 10), s('4K', 9), s('4K', 8), s('1080p', null), s('1080p', 3)])
  })

  it('gives the main language of a country', () => {
    expect(R.countryLanguage('France, Belgium')).toBe('fr')
    expect(R.countryLanguage('United States')).toBe('en')
    expect(R.countryLanguage('India')).toBeNull()
    expect(R.countryLanguage(null)).toBeNull()
  })

  it('takes a release that names no language as English', () => {
    expect(R.audioLanguages([])).toEqual(new Set(['EN']))
    expect(R.audioLanguages(['hi', 'EN'])).toEqual(new Set(['HI', 'EN']))
  })

  it('offers the own language, then yours, then the most common', () => {
    const releases = [new Set(['EN']), new Set(['EN', 'IT']), new Set(['HI']), new Set(['ES']), new Set(['ES']), new Set(['JA'])]
    expect(R.audioChoices(releases, 'ja', 'hi')).toEqual(['JA', 'HI', 'EN', 'ES', 'IT'])
    expect(R.audioChoices(releases, 'ko', 'en')).toEqual(['EN', 'ES', 'IT', 'HI', 'JA'])
  })

  it('keeps DTS and TrueHD away from the built-in player', () => {
    expect(R.builtInAudio('DDP 5.1 Movie.2015.1080p.WEB-DL.DDP5.1.x264')).toBe(true)
    expect(R.builtInAudio('TrueHD 7.1')).toBe(false)
    expect(R.builtInAudio('Atmos Movie.2015.2160p.Remux.TrueHD.7.1.Atmos')).toBe(false)
    expect(R.builtInAudio('Movie 2015 1080p BluRay DTS-HD MA 5.1')).toBe(false)
    expect(R.builtInAudio('Movie.2015.1080p.WEB.MIDTSEASON')).toBe(true)
  })

  it('keeps a quality limit and below', () => {
    expect(R.withinQuality('1080p', '1080p')).toBe(true)
    expect(R.withinQuality('720p', '1080p')).toBe(true)
    expect(R.withinQuality('2160p', '1080p')).toBe(false)
    expect(R.withinQuality('2160p', '2160p')).toBe(true)
    expect(R.withinQuality('2160p', null)).toBe(true)
    expect(R.withinQuality(null, '1080p')).toBe(true)
  })

  type Src = { name: string; rank: number; plays: boolean }
  const src = (name: string, rank: number, plays = true): Src => ({ name, rank, plays })
  const next = (list: Src[], failed: Src, skip: (s: Src) => boolean = () => false) =>
    R.fallbacks(list, failed, (s) => s.rank, (s) => s.plays, (s) => s.name, skip).map((s) => s.name)

  it('falls back to the same quality, then lower, then higher', () => {
    const list = [src('4k', 4), src('a', 3), src('b', 3), src('c', 3), src('hd', 2), src('sd', 1)]
    expect(next(list, list[1]!)).toEqual(['b', 'c'])
    const alone = [src('4k', 4), src('a', 3), src('hd', 2), src('sd', 1)]
    expect(next(alone, alone[1]!)).toEqual(['hd', 'sd'])
    const top = [src('4k', 4), src('a', 3)]
    expect(next(top, top[1]!)).toEqual(['4k'])
  })

  it('prefers playable fallbacks and skips tried ones and the same release', () => {
    const list = [src('a', 3), src('dts', 3, false), src('b', 3), src('a', 3), src('c', 3)]
    expect(next(list, list[0]!)).toEqual(['b', 'c'])
    expect(next(list, list[0]!, (s) => s.name === 'b')).toEqual(['c', 'dts'])
    expect(next([src('a', 3)], src('a', 3))).toEqual([])
  })
})

describe('pickBest', () => {
  const base: R.PickTraits = { quality: 3, playable: true, ready: false, audio: 1, seeders: 50, remux: false, dolbyVisionOnly: false }
  type P = { id: string; t: R.PickTraits }
  const p = (id: string, t: Partial<R.PickTraits> = {}): P => ({ id, t: { ...base, ...t } })
  const pick = (list: P[], max: number | null = null) => R.pickBest(list, (x) => x.t, max)?.id ?? null

  it('takes the best quality within the limit', () => {
    const list = [p('hd', { quality: 2 }), p('4k', { quality: 4 }), p('fhd', { quality: 3 })]
    expect(pick(list)).toBe('4k')
    expect(pick(list, 3)).toBe('fhd')
    expect(pick([], 3)).toBeNull()
  })

  it('passes over audio the TV drops and languages you can not follow, unless nothing else is left', () => {
    expect(pick([p('dts', { quality: 4, playable: false }), p('ac3')])).toBe('ac3')
    expect(pick([p('spanish', { quality: 4, audio: 2 }), p('english', { audio: 1 })])).toBe('english')
    expect(pick([p('dts', { playable: false })])).toBe('dts')
  })

  it('puts Dolby Vision with no HDR10 below the same file in HDR10', () => {
    expect(pick([p('dv', { quality: 4, dolbyVisionOnly: true }), p('hdr', { quality: 4 })])).toBe('hdr')
  })

  it('within a quality, prefers the account, then the own language, then no remux, then seeders', () => {
    expect(pick([p('busy', { seeders: 900 }), p('ready', { ready: true, seeders: 3 })])).toBe('ready')
    expect(pick([p('yours', { seeders: 900 }), p('own', { audio: 0, seeders: 10 })])).toBe('own')
    expect(pick([p('remux', { remux: true, seeders: 900 }), p('web', { seeders: 10 })])).toBe('web')
    expect(pick([p('a', { seeders: 10 }), p('b', { seeders: 90 })])).toBe('b')
  })

  it('leaves out sources too thin to start, unless already in the account', () => {
    expect(pick([p('thin', { quality: 4, seeders: 1 }), p('ok')])).toBe('ok')
    expect(pick([p('thin', { quality: 4, seeders: 1, ready: true }), p('ok')])).toBe('thin')
    expect(pick([p('unknown', { quality: 4, seeders: null }), p('ok')])).toBe('unknown')
  })
})
