import { buildTracks, type AvTrack } from '../../src/player/tracks'
import { audioAtStart, subtitleAtStart } from '../../src/player/start'
import { cleanSubtitle, subtitleMs } from '../../src/player/subtitles'
import type { MkvTrack } from '../../src/player/mkv'

// As the TV reported them for a 4K MKV with Italian and English AC3 and three text tracks.
const av: AvTrack[] = [
  { index: 0, type: 'VIDEO', extra_info: '{"fourCC":"video/x-h265"}' },
  { index: 1, type: 'AUDIO', extra_info: '{"language":"ita","channels":"6","fourCC":"audio/x-ac3"}' },
  { index: 2, type: 'AUDIO', extra_info: '{"language":"eng","channels":"6","fourCC":"audio/x-ac3"}' },
  { index: 3, type: 'TEXT', extra_info: '{"track_num":"0","track_lang":"","subtitle_type":"-1","fourCC":"text/plain"}' },
  { index: 4, type: 'TEXT', extra_info: '{"track_num":"1","track_lang":"","subtitle_type":"-1","fourCC":"text/plain"}' },
  { index: 5, type: 'TEXT', extra_info: '{"track_num":"2","track_lang":"","subtitle_type":"-1","fourCC":"text/plain"}' },
]
const sub = (number: number, language: string | null, more: Partial<MkvTrack> = {}): MkvTrack => ({
  number,
  type: 17,
  codecId: 'S_TEXT/UTF8',
  language,
  languageBcp47: null,
  name: null,
  forced: false,
  isDefault: false,
  hearingImpaired: false,
  ...more,
})
const mkv: MkvTrack[] = [
  { ...sub(1, 'eng'), type: 1, codecId: 'V_MPEGH/ISO/HEVC' },
  { ...sub(2, 'ita'), type: 2, codecId: 'A_AC3' },
  sub(4, 'ita', { forced: true, name: 'Forced' }),
  sub(5, 'ita'),
  sub(6, 'eng', { name: 'English' }),
]

describe('buildTracks', () => {
  it('takes audio from AVPlay and subtitles from the header by position', () => {
    const t = buildTracks(av, mkv, { audio: 2, subtitle: 5 })
    expect(t.map((x) => [x.id, x.role, x.lang, x.codec, x.selected])).toEqual([
      [1, 'Audio', 'ita', 'ac3', false],
      [2, 'Audio', 'eng', 'ac3', true],
      [3, 'Subtitle', 'ita', 'subrip', false],
      [4, 'Subtitle', 'ita', 'subrip', false],
      [5, 'Subtitle', 'eng', 'subrip', true],
    ])
    expect(t[2]).toMatchObject({ forced: true, title: 'Forced' })
    expect(t[0]!.channels).toBe(6)
  })

  it('leaves subtitles without a language when there is no header (MP4) or no match', () => {
    const t = buildTracks(av, [], { audio: null, subtitle: null }).filter((x) => x.role === 'Subtitle')
    expect(t.every((x) => x.lang === null && x.title === null && x.codec === 'subrip')).toBe(true)
    const short = buildTracks(av, mkv.slice(0, 3), { audio: null, subtitle: null }).filter((x) => x.role === 'Subtitle')
    expect(short.map((x) => x.lang)).toEqual(['ita', null, null])
  })
})

describe('start rules', () => {
  const tracks = buildTracks(av, mkv, { audio: null, subtitle: null })

  it('audio: carried, then the setting, then the title’s own language, then the first', () => {
    expect(audioAtStart(tracks, 1, 'en', 'en')).toBe(1)
    expect(audioAtStart(tracks, null, 'en', 'it')).toBe(2)
    expect(audioAtStart(tracks, null, null, 'it')).toBe(1)
    expect(audioAtStart(tracks, null, 'ja', null)).toBe(1)
    expect(audioAtStart(tracks, 99, null, 'en')).toBe(2)
    expect(audioAtStart([], null, 'en', null)).toBeNull()
  })

  it('subtitles: carried, else the wanted languages when on, else a forced track', () => {
    const on = { autoSubtitles: true, subtitleLanguages: ['en', 'it'] }
    const off = { autoSubtitles: false, subtitleLanguages: ['en'] }
    expect(subtitleAtStart(tracks, 4, off, 'ita')).toBe(4)
    expect(subtitleAtStart(tracks, null, on, 'ita')).toBe(5)
    expect(subtitleAtStart(tracks, null, { autoSubtitles: true, subtitleLanguages: ['it'] }, 'ita')).toBe(4)
    // Off: the forced Italian track still shows for Italian audio.
    expect(subtitleAtStart(tracks, null, off, 'ita')).toBe(3)
    // MP4: no languages, nothing forced, so none.
    expect(subtitleAtStart(buildTracks(av, [], { audio: null, subtitle: null }), null, on, 'eng')).toBeNull()
  })
})

describe('cleanSubtitle', () => {
  it('turns the TV’s line breaks into new lines and drops the trailing CR and NUL', () => {
    expect(cleanSubtitle("- Cos'è un magneto?\r<br>- Un mutante molto potente.\r\u0000")).toBe("- Cos'è un magneto?\n- Un mutante molto potente.")
    expect(cleanSubtitle('What is this place?\r\u0000')).toBe('What is this place?')
    expect(cleanSubtitle('<i>Hello</i> <font color="#fff">there</font>{\\an8}')).toBe('Hello there')
    expect(cleanSubtitle('\r\u0000')).toBe('')
  })

  it('keeps a usable duration', () => {
    expect(subtitleMs('3086')).toBe(3086)
    expect(subtitleMs('nope')).toBe(3000)
    expect(subtitleMs(999999)).toBe(15000)
  })
})
