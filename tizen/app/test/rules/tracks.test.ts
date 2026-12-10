// Ports of kinema-core tracks.rs tests (track_label / meaningful_title through
// trackLabels; release_details directly, since trackLabels shortens long
// results), tracks/carryover.rs tests through carryTracks, and the bridge tests
// in core/src/media.rs. The language_name test is in languages.test.ts.
import { carryTracks, trackLabels, type Role, type Track, type TrackLabel } from '../../src/rules'
import { type MediaNames, releaseDetails } from '../../src/rules/tracks'

function sub(id: number, title: string | null, lang: string | null, extra: Partial<Track> = {}): Track {
  return {
    id,
    role: 'Subtitle',
    title,
    lang,
    codec: null,
    channels: null,
    selected: false,
    external: false,
    forced: false,
    hearingImpaired: false,
    source: null,
    ...extra,
  }
}

const label = (primary: string, detail: string | null): TrackLabel => ({ primary, detail })

/** `track_label` alone: one row is never numbered. */
const single = (role: Role, track: Track, title: string | null = null, episodeName: string | null = null): TrackLabel =>
  trackLabels(role, [track], title, episodeName)[0] as TrackLabel

describe('tracks.rs', () => {
  it('watermarks and repeated languages are not titles', () => {
    // meaningful_title(t, "eng", "English") decides whether the row shows the title.
    for (const junk of ['www.1TamilMV.style', '[www.example.org]', 'YTS.MX', 'site.com', 'https://example.test/subs', 'English', 'ENG']) {
      expect(single('Subtitle', sub(1, junk, 'eng')).primary, junk).toBe('English')
    }
    for (const kept of ['Commentary', 'Signs & Songs', 'S.H.I.E.L.D', 'Dr. Who notes', "Director's cut"]) {
      expect(single('Subtitle', sub(1, kept, 'eng')).primary, kept).toBe(`English · ${kept}`)
    }
  })

  it('subtitle rows lead with language and show source', () => {
    const watermark = sub(1, 'www.1TamilMV.style', 'en-IN')
    const file = sub(2, 'Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26.srt', null, {
      external: true,
      codec: 'subrip',
    })
    const taggedFile = sub(3, 'Movie.en.ass', 'en', { external: true, codec: 'ass' })
    const commentary = sub(4, 'Commentary', 'eng', { forced: true, hearingImpaired: true, codec: 'hdmv_pgs_subtitle' })
    expect(trackLabels('Subtitle', [watermark, file, taggedFile, commentary, sub(9, null, null)], null, null)).toEqual([
      label('English (India)', 'Built-in'),
      label('Immortal 2026 720p 10bit DS4K AMZN…', 'File · SRT'),
      label('English', 'File · ASS'),
      label('English · Commentary · Forced · SDH', 'Built-in'),
      label('Track 9', 'Built-in'),
    ])
  })

  it('downloaded subtitles name their source, not the file', () => {
    const online = (source: string | null): Track =>
      sub(5, 'The.Outsider.S01E04.1080p.WEB-DL.x264-GRP', 'en', { external: true, codec: 'subrip', source })
    const detail = (source: string | null): TrackLabel => single('Subtitle', online(source), 'The Outsider')
    expect(detail('OpenSubtitles')).toEqual(label('English · 1080p WEB-DL x264-GRP', 'OpenSubtitles · SRT'))
    expect(detail(null)).toEqual(label('English · 1080p WEB-DL x264-GRP', 'File · SRT'))
    // The source only describes external tracks; a blank one reads "File".
    expect(single('Subtitle', sub(1, null, 'en', { source: 'OpenSubtitles' })).detail).toBe('Built-in')
    expect(single('Subtitle', sub(2, null, 'en', { source: '  ', external: true })).detail).toBe('File')
  })

  it('identical rows are numbered in order', () => {
    const sdh = sub(3, null, 'en', { hearingImpaired: true })
    const labels = trackLabels('Subtitle', [sub(1, null, 'en'), sub(2, 'www.x.site', 'eng'), sdh, sdh, sub(5, null, 'fr')], null, null)
    expect(labels.map((l) => l.primary)).toEqual(['English 1', 'English 2', 'English 1 · SDH', 'English 2 · SDH', 'French'])
  })

  it('release details drop the playing title, year and episode', () => {
    const movie: MediaNames = { title: 'Immortal', episodeName: null }
    expect(releaseDetails('Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26', movie, null)).toBe(
      '720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26',
    )
    expect(releaseDetails('immortal.(2026).1080p.WEB-DL.DDP5.1.H.264.en', movie, 'en')).toBe('1080p WEB-DL DDP5.1 H.264')
    expect(releaseDetails('Immortal_2026_720p.10bit', movie, null)).toBe('720p 10bit')
    const episode: MediaNames = { title: 'The Outsider', episodeName: 'Que Viene el Coco' }
    for (const stem of [
      'The.Outsider.S01E04.Que.Viene.el.Coco.1080p.AMZN',
      'the outsider - s01.e04 - 1080p AMZN',
      'The Outsider 1x04 1080p.AMZN',
      'The.Outsider.2020.S01E04E05.1080p.AMZN',
    ]) {
      expect(releaseDetails(stem, episode, null), stem).toBe('1080p AMZN')
    }
    // Names with punctuation match their dotted file-name form.
    const marvel: MediaNames = { title: 'Spider-Man: No Way Home', episodeName: null }
    expect(releaseDetails('Spider.Man.No.Way.Home.2021.2160p', marvel, null)).toBe('2160p')
    // No match, a partial word, or nothing left: keep the original name.
    for (const stem of ['Outsider.S01E04.1080p', 'Immortals.2011.720p', 'Immortal.2026', 'Immortal.2026.en']) {
      expect(releaseDetails(stem, movie, 'en'), stem).toBeNull()
    }
    expect(releaseDetails('The.Outsider.S01E04', episode, null)).toBeNull()
  })

  it('added files show release details after the language', () => {
    const file = (id: number, name: string, lang: string | null): Track => sub(id, name, lang, { external: true, codec: 'subrip' })
    const labels = trackLabels(
      'Subtitle',
      [
        file(1, 'Immortal 2026 720p 10bit DS4K AMZN WEBRip TAM-HIN AAC5.1 x26.srt', null),
        file(2, 'Immortal.2026.1080p.WEB-DL.en.srt', 'en'),
        file(3, 'Immortal.2026.en.srt', 'en'),
        file(4, 'Unrelated.Release.srt', null),
        sub(5, 'www.x.site', 'en'),
      ],
      'Immortal',
      null,
    )
    expect(labels.map((l) => l.primary)).toEqual([
      '720p 10bit DS4K AMZN WEBRip TAM-HIN…',
      'English · 1080p WEB-DL',
      'English 1',
      'Unrelated Release',
      'English 2',
    ])
  })

  it('audio rows show layout and codec', () => {
    const surround = sub(1, 'Tamil', 'tam', { channels: 6, codec: 'eac3' })
    const stereo = sub(2, 'Stereo', 'en', { channels: 2, codec: 'aac' })
    const odd = sub(3, null, null, { channels: 3, codec: 'weird' })
    expect(trackLabels('Audio', [surround, stereo, odd], null, null)).toEqual([
      label('Tamil · 5.1', 'E-AC-3'),
      label('English · Stereo', 'AAC'),
      label('Track 3', null),
    ])
  })
})

function track(id: number, role: Role, lang: string | null, selected: boolean, extra: Partial<Track> = {}): Track {
  return sub(id, null, lang, { role, selected, ...extra })
}

const NO_PLAN = { audio: null, subtitle: null }

describe('tracks/carryover.rs', () => {
  it('language is matched across codes, not IDs', () => {
    const before = [track(1, 'Audio', 'jpn', true), track(2, 'Subtitle', 'en', true)]
    // New IDs, a 3-letter code and a regional variant for the same languages.
    const after = [
      track(7, 'Audio', 'eng', false),
      track(8, 'Audio', 'ja', false),
      track(9, 'Subtitle', 'fr', false),
      track(10, 'Subtitle', 'eng', false),
    ]
    expect(carryTracks(before, after)).toEqual({ audio: 8, subtitle: 10 })
    expect(carryTracks(before, [track(3, 'Subtitle', 'en-US', false)]).subtitle).toBe(3)
  })

  it('flags must agree', () => {
    let before = [track(2, 'Subtitle', 'en', true, { forced: true })]
    const full = track(5, 'Subtitle', 'en', false)
    const signs = track(6, 'Subtitle', 'en', false, { forced: true })
    // A full English track is not a forced one.
    expect(carryTracks(before, [full]).subtitle).toBeNull()
    expect(carryTracks(before, [full, signs]).subtitle).toBe(6)
    // SDH is its own flag.
    expect(carryTracks(before, [{ ...full, hearingImpaired: true }]).subtitle).toBeNull()

    before = [track(2, 'Subtitle', 'en', true, { hearingImpaired: true })]
    const plain = track(5, 'Subtitle', 'en', false)
    const hearing = track(6, 'Subtitle', 'en', false, { hearingImpaired: true })
    expect(carryTracks(before, [plain, hearing]).subtitle).toBe(6)
  })

  it('no match leaves the default', () => {
    const before = [track(1, 'Audio', 'ja', true), track(2, 'Subtitle', 'de', true)]
    const after = [track(1, 'Audio', 'en', true), track(2, 'Subtitle', 'en', true)]
    expect(carryTracks(before, after)).toEqual(NO_PLAN)
    expect(carryTracks(before, [])).toEqual(NO_PLAN)
  })

  it('an already selected match needs no command', () => {
    expect(carryTracks([track(1, 'Audio', 'en', true)], [track(4, 'Audio', 'en', true)])).toEqual(NO_PLAN)
  })

  it('languageless, external and unselected tracks are not carried', () => {
    // TrackCarry::is_empty is not exposed: an empty capture plans nothing even
    // against unselected tracks that any carried English choice would match.
    const before = [
      track(1, 'Audio', null, true),
      track(2, 'Subtitle', 'und', true),
      track(3, 'Subtitle', 'en', true, { external: true }),
      track(4, 'Subtitle', 'en', false),
    ]
    const after = [track(5, 'Audio', 'en', false), track(6, 'Subtitle', 'en', false), track(7, 'Subtitle', 'und', false)]
    expect(carryTracks(before, after)).toEqual(NO_PLAN)
  })

  it('title and position never decide', () => {
    // Only the language and flags are inputs: a track carries no title here.
    expect(carryTracks([track(1, 'Subtitle', 'en', true)], [track(9, 'Subtitle', 'en', false)]).subtitle).toBe(9)
  })
})

describe('bridge (core/src/media.rs)', () => {
  const t = (id: number, role: Role, lang: string, selected: boolean): Track => track(id, role, lang, selected)

  it('labels lead with the language and number duplicates', () => {
    const labels = trackLabels('Subtitle', [t(1, 'Subtitle', 'eng', false), t(2, 'Subtitle', 'en', false)], null, null)
    expect(labels[0]?.primary).toBe('English 1')
    expect(labels[1]?.primary).toBe('English 2')
    expect(labels[0]?.detail).toBe('Built-in')
  })

  it('carry matches language, not id', () => {
    const previous = [t(1, 'Audio', 'jpn', true), t(2, 'Subtitle', 'eng', true)]
    const next = [t(10, 'Audio', 'eng', true), t(11, 'Audio', 'ja', false), t(12, 'Subtitle', 'en', false)]
    const plan = carryTracks(previous, next)
    expect(plan.audio).toBe(11)
    expect(plan.subtitle).toBe(12)
  })
})
