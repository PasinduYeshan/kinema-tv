// Ports of kinema-core episode_continuity/traits.rs tests. The release group,
// the audio family and whole-struct equality are not visible through
// releaseInfo (its audio prefers the display tags), so these call the exported
// parseReleaseTraits helper that releaseInfo and rankLike use.
import { type ReleaseTraits, hdrIsEmpty, parseReleaseTraits } from '../../src/rules/traits'

const p = (name: string): ReleaseTraits => parseReleaseTraits(name, null)

const NONE: ReleaseTraits = {
  group: null,
  resolution: null,
  source: null,
  codec: null,
  hdr: { hdr10: false, hdr10Plus: false, dolbyVision: false, hlg: false },
  audio: null,
}

describe('episode_continuity/traits.rs', () => {
  it('scene release has every trait', () => {
    const t = p('Show.Name.S01E05.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR10+.H.265-FLUX')
    expect(t.group).toBe('flux')
    expect(t.resolution).toBe('P2160')
    expect(t.source).toBe('WebDl')
    expect(t.codec).toBe('H265')
    expect(t.audio).toBe('Ddp')
    expect(t.hdr.dolbyVision && t.hdr.hdr10Plus && !t.hdr.hdr10 && !t.hdr.hlg).toBe(true)
  })

  it('bracket prefix and suffix groups', () => {
    let t = p('[SubsPlease] Show - 05 (1080p) [ABCD1234].mkv')
    expect(t.group).toBe('subsplease')
    expect(t.resolution).toBe('P1080')
    t = p('Show S01E05 1080p WEB-DL x264 [Rartv]')
    expect(t.group).toBe('rartv')
    expect(p('[Erai-raws] Show - 05 [1080p]').group).toBe('erai-raws')
  })

  it('non-groups are not groups', () => {
    for (const name of [
      'Show.S01E05.1080p.WEB-DL',
      'Show.S01E05.1080p.BluRay.x264',
      'Show - S01E05',
      'Show - Title.mkv',
      'Spider-Man',
      'Show.S01E05.1080p-720p',
      '[1080p] Show - 05',
      '[ABCD1234] Show',
      '[WEB-DL] Show',
      'Show.1080p.x265-10bit',
      'Show.1080p.x265-2019',
      'Show.1080p.x265-S01E05',
      'Show.S01-S03.1080p.WEB-DL.x265-E05',
    ]) {
      expect(p(name).group, name).toBeNull()
    }
  })

  it('missing traits stay missing', () => {
    expect(p('Show.S01E05')).toEqual(NONE)
    expect(p('')).toEqual(NONE)
    expect(hdrIsEmpty(p('Show 1080p').hdr)).toBe(true)
  })

  it('file name fills only missing traits', () => {
    let t = parseReleaseTraits('Show.S01.1080p.BluRay.x265-GRP', 'Show/Season 1/Show.S01E05.720p.WEB-DL.AAC2.0.H.264-OTHER.mkv')
    expect(t.group).toBe('grp')
    expect(t.resolution).toBe('P1080')
    expect(t.source).toBe('BluRay')
    expect(t.codec).toBe('H265')
    expect(t.audio).toBe('Aac')
    t = parseReleaseTraits('Show Season 1', 'Show.S01E05.720p-GRP.mkv')
    expect(t.group).toBe('grp')
    expect(t.resolution).toBe('P720')
  })

  it('indexer annotations and extra lines are dropped', () => {
    let t = p('Show.S01E05.1080p.WEB-DL.x264-GRP\n👤 12 💾 1.2 GB ⚙️ 4K Tracker')
    expect(t.group).toBe('grp')
    expect(t.resolution).toBe('P1080')
    t = p('Show 720p 👤 5 4K')
    expect(t.resolution).toBe('P720')
  })

  it('variants of each trait', () => {
    expect(p('a 4K').resolution).toBe('P2160')
    expect(p('a 1448x1080 b').resolution).toBe('P1080')
    expect(p('a 966x720 b').resolution).toBe('P720')
    expect(p('a Blu-Ray').source).toBe('BluRay')
    expect(p('a WEB Rip').source).toBe('WebRip')
    expect(p('a BDRemux').source).toBe('Remux')
    expect(p('a x265').codec).toBe('H265')
    expect(p('a H.264').codec).toBe('H264')
    expect(p('a AV1').codec).toBe('Av1')
    expect(p('a DD+5.1').audio).toBe('Ddp')
    expect(p('a DD5.1').audio).toBe('Dd')
    expect(p('a DTS-HD MA').audio).toBe('DtsHd')
    expect(p('a TrueHD').audio).toBe('TrueHd')
    expect(p('a Dolby Vision').hdr.dolbyVision).toBe(true)
    expect(p('a HLG').hdr.hlg).toBe(true)
    expect(p('a HDR').hdr.hdr10).toBe(true)
    // No substring guesses.
    expect(p('Moonwalk Webster Hdtvx').source).toBeNull()
    expect(p('Frenchman 2019').resolution).toBeNull()
  })

  it('parsing is deterministic on case and extension', () => {
    expect(p('SHOW.S01E05.1080P.WEB-DL.X265-GRP.MKV')).toEqual(p('show.s01e05.1080p.web-dl.x265-grp'))
  })
})
