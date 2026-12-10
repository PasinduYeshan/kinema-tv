import { DEFAULT_PREFS, readPrefs, Settings } from '../../src/data/settings'

describe('Settings', () => {
  it('reads each field with its own default', () => {
    expect(readPrefs(null)).toEqual(DEFAULT_PREFS)
    expect(readPrefs('{oops')).toEqual(DEFAULT_PREFS)
    const p = readPrefs(JSON.stringify({ indexer: 'Peerflix', playMode: 'Nope', subtitleLanguages: [], autoSubtitles: 'yes', audioLanguage: 'ja' }))
    expect(p.indexer).toBe('Peerflix')
    expect(p.playMode).toBe('List')
    expect(p.subtitleLanguages).toEqual(['en'])
    expect(p.autoSubtitles).toBe(true)
    expect(p.audioLanguage).toBe('ja')
  })

  it('keeps the saved provider order and adds any it lacks', () => {
    expect(readPrefs(JSON.stringify({ providers: ['Tmdb'] })).providers).toEqual(['Tmdb', 'Cinemeta'])
    expect(readPrefs(JSON.stringify({ providers: ['Nope', 'Cinemeta'] })).providers).toEqual(['Cinemeta', 'Tmdb'])
    expect(readPrefs(JSON.stringify({ debrid: 'RealDebrid', skipMode: 'Auto', autoplayNext: false }))).toMatchObject({ debrid: 'RealDebrid', skipMode: 'Auto', autoplayNext: false })
  })

  it('saves an update and tells listeners', () => {
    const items: Record<string, string> = {}
    const s = new Settings({ getItem: (k) => items[k] ?? null, setItem: (k, v) => void (items[k] = v) })
    let calls = 0
    s.subscribe(() => calls++)
    s.update((p) => ({ ...p, subtitleSize: 'Large' }))
    expect(calls).toBe(1)
    expect(readPrefs(items.settings!).subtitleSize).toBe('Large')
  })
})
