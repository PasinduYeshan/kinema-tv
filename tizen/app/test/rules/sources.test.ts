// Ports of kinema-core sources.rs tests (mod tests and release_tag_tests), the
// ImdbId test of catalog.rs, and the bridge tests for choose_file and
// release_info in core/src/lib.rs. FileSelection variants (Ambiguous with its
// indices vs NotFound) are not visible through chooseFile, so the selection
// tests call the exported selectFile / selectFileWithHint helpers.
import { CoreError, chooseFile, releaseInfo, type Debrid, type DebridFile, type Target } from '../../src/rules'
import {
  type FileSelection,
  type FileSelectionMethod,
  type PlaybackTarget,
  fileSelectionError,
  infoHash,
  parseReleaseTags,
  playbackTarget,
  selectFile,
  selectFileWithHint,
} from '../../src/rules/sources'

const movie = (): PlaybackTarget => playbackTarget({ imdbId: 'tt1234567', season: null, episode: null })
const episode = (season: number, ep: number): PlaybackTarget => playbackTarget({ imdbId: 'tt1234567', season, episode: ep })

const files = (paths: string[]): DebridFile[] => paths.map((path, i) => ({ id: String(i), path, size: (i + 1) * 100 }))

const unique = (index: number): FileSelection => ({ kind: 'Unique', index })
const ambiguous = (indices: number[]): FileSelection => ({ kind: 'Ambiguous', indices })
const NOT_FOUND: FileSelection = { kind: 'NotFound' }

function hinted(
  target: PlaybackTarget,
  pack: DebridFile[],
  provider: Debrid,
  index: number | null,
  name: string | null,
): [FileSelection, FileSelectionMethod] {
  return selectFileWithHint(target, pack, provider, { fileIndex: index, filename: name })
}

function rdPack(paths: string[]): DebridFile[] {
  return files(paths).map((file, i) => ({ ...file, id: String(i + 1) }))
}

const strict = (season: number, ep: number, path: string): FileSelection => selectFile(episode(season, ep), files([path]))

describe('sources.rs', () => {
  it('filename hint wins over pack ambiguity and index', () => {
    const pack = files(['a/First.mkv', 'b/Second.MKV'])
    expect(hinted(movie(), pack, 'RealDebrid', 0, 'C:\\release\\SECOND.mkv')).toEqual([unique(1), 'filename'])
    expect(hinted(episode(1, 2), files(['01.mkv', '02.mkv']), 'AllDebrid', null, '02.mkv')[0]).toEqual(unique(1))
  })

  it('duplicate basenames require agreeing reliable index', () => {
    const pack = files(['a/Movie.mkv', 'b/Movie.mkv'])
    // ID 1, not position 0
    expect(hinted(movie(), pack, 'RealDebrid', 0, 'movie.mkv')[0]).toEqual(unique(1))
    for (const provider of ['RealDebrid', 'AllDebrid'] as const) {
      expect(hinted(movie(), pack, provider, null, 'movie.mkv')[0]).toEqual(ambiguous([0, 1]))
    }
    expect(hinted(movie(), pack, 'AllDebrid', 0, 'movie.mkv')[0]).toEqual(ambiguous([0, 1]))
  })

  it('resolutions are not markers', () => {
    for (const name of [
      '[Grp] Show 01 [BDRip 1448x1080 x264 FLAC].mkv',
      'Show 01 966x720.mkv',
      'Show 01 1920x1080.mkv',
    ]) {
      expect(hinted(episode(1, 1), rdPack([name]), 'RealDebrid', 0, name)[0], name).toEqual(unique(0))
    }
    // A real marker next to a resolution still reads.
    expect(strict(1, 5, 'Show 1x05 1920x1080.mkv')).toEqual(unique(0))
    expect(strict(1, 5, 'Show.S01E05.1448x1080.mkv')).toEqual(unique(0))
    // Resolution-only names are no marker for the strict rule.
    expect(strict(1, 1, 'Show 1448x1080.mkv')).toEqual(NOT_FOUND)
  })

  it('s digit inside a word is not a malformed marker', () => {
    const name = 'Show 01 Title (1080p x265 q22 FS88 Joy).mkv'
    expect(hinted(episode(1, 1), rdPack([name]), 'RealDebrid', 0, name)[0]).toEqual(unique(0))
    // The marker reader ignores it beside a real marker too.
    expect(strict(1, 1, 'Show.S01E01.FS88.mkv')).toEqual(unique(0))
    // A glued full marker is still seen, and still contradicts.
    expect(hinted(episode(1, 2), rdPack(['ShowS01E03.mkv']), 'RealDebrid', 0, 'ShowS01E03.mkv')[0]).toEqual(NOT_FOUND)
    // A leading malformed `s<digit>` token still refuses.
    expect(hinted(episode(1, 1), rdPack(['Show.S01Special.mkv']), 'RealDebrid', 0, 'Show.S01Special.mkv')[0]).toEqual(
      NOT_FOUND,
    )
  })

  it('revision suffix is allowed', () => {
    expect(strict(1, 5, '[Grp] Show - S01E05v2.mkv')).toEqual(unique(0))
    expect(strict(1, 5, 'Show 1x05v2.mkv')).toEqual(unique(0))
    expect(strict(1, 6, 'Show 1x05v2.mkv')).toEqual(NOT_FOUND)
    const name = '[Grp] Show - S01E01v2.mkv'
    expect(hinted(episode(1, 1), rdPack([name]), 'RealDebrid', 0, name)[0]).toEqual(unique(0))
  })

  it('combined and contradicting markers stay refused', () => {
    for (const name of [
      'Show.S01E01E02.mkv',
      'Show.S01E01-02.mkv',
      'Show - [1x16 - 1x17] - Two Parts.mkv',
      'Show.S01E01.S01E02.mkv',
      'Show.S01E05v2E06.mkv',
      'Show.S01E05.06.mkv',
      "Show.2nd.season.ep.-04x13~'Name'.(BDRip).avi",
    ]) {
      for (const [s, e] of [
        [1, 1],
        [1, 2],
        [1, 5],
        [1, 16],
        [1, 17],
        [2, 13],
      ] as const) {
        expect(strict(s, e, name), `${name} ${s}x${e}`).toEqual(NOT_FOUND)
        expect(hinted(episode(s, e), rdPack([name]), 'RealDebrid', 0, name)[0], `${name} hint ${s}x${e}`).toEqual(NOT_FOUND)
      }
    }
  })

  it("index-only hint needs the file's own matching marker", () => {
    const pack = rdPack(['Show/01.mkv', 'Show/02.mkv', 'Show/03.mkv'])
    // Unnumbered files cannot verify an index: no selection.
    expect(hinted(episode(1, 2), pack, 'RealDebrid', 1, null)).toEqual([NOT_FOUND, 'none'])
    const marked = rdPack(['Show.S01E01.mkv', 'Show.S01E02.mkv', 'Show.S01E03.mkv'])
    expect(hinted(episode(1, 2), marked, 'RealDebrid', 1, null)).toEqual([unique(1), 'file_index'])
    // Wrong index: the marker rejects it; the strict rule finds the file.
    expect(hinted(episode(1, 3), marked, 'RealDebrid', 1, null)[0]).toEqual(unique(2))
    // A blank filename counts as index-only.
    const blank = selectFileWithHint(episode(1, 2), pack, 'RealDebrid', { fileIndex: 1, filename: '  ' })
    expect(blank[0]).toEqual(NOT_FOUND)
    // AllDebrid IDs are never indices.
    expect(hinted(episode(1, 2), marked, 'AllDebrid', 0, null)[1]).toBe('heuristic')
  })

  it('named hint with index still allows unnumbered files', () => {
    const pack = rdPack(['Show/01.mkv', 'Show/02.mkv'])
    expect(hinted(episode(1, 2), pack, 'RealDebrid', 1, '02.mkv')).toEqual([unique(1), 'filename'])
  })

  it('hints never admit extras, non-video or conflicting episode markers', () => {
    for (const name of [
      'sample.mkv',
      'trailers/Movie.mp4',
      'movie.txt',
      'Show.S01E03.mkv',
      'Show.S01E02E03.mkv',
      'Show.S01E02-03.mkv',
      'ShowS01E03.mkv',
    ]) {
      const pack = files([name]).map((file) => ({ ...file, id: '1' }))
      expect(hinted(episode(1, 2), pack, 'RealDebrid', 0, name)[0], name).toEqual(NOT_FOUND)
    }
    // Invalid hints may still fall back to a different, strictly matched file.
    expect(hinted(episode(1, 2), files(['sample.mkv', 'Show.S01E02.mkv']), 'RealDebrid', null, 'sample.mkv')).toEqual([
      unique(1),
      'heuristic',
    ])
  })

  it('Real-Debrid index uses the one-based ID, not the array position', () => {
    const pack = files(['third.mkv', 'first.mkv', 'second.mkv']).map((file, i) => ({ ...file, id: ['3', '1', '2'][i] ?? '' }))
    for (const [hint, expected] of [
      [0, 1],
      [1, 2],
      [2, 0],
    ] as const) {
      expect(hinted(movie(), pack, 'RealDebrid', hint, null)).toEqual([unique(expected), 'file_index'])
    }
    for (const index of [3, 0xffff_ffff]) {
      expect(hinted(movie(), pack, 'RealDebrid', index, null)[0]).toEqual(ambiguous([0, 1, 2]))
    }
  })

  it('AllDebrid tree positions are not torrent indices', () => {
    const pack = files(['folder/a.mkv', 'b.mkv'])
    expect(hinted(movie(), pack, 'AllDebrid', 0, null)).toEqual([ambiguous([0, 1]), 'none'])
    expect(hinted(movie(), pack, 'AllDebrid', 0, 'b.mkv')[0]).toEqual(unique(1))
  })

  it('missing hints preserve strict selection and errors', () => {
    for (const target of [movie(), episode(1, 2)]) {
      const pack = files(['Show.S01E02.mkv', 'Show.S01E03.mkv'])
      expect(selectFileWithHint(target, pack, 'RealDebrid', null)[0]).toEqual(selectFile(target, pack))
    }
    expect(fileSelectionError(unique(0))).toBeNull()
    for (const selection of [NOT_FOUND, ambiguous([0, 1])]) {
      expect(fileSelectionError(selection)).toBe("Couldn't identify the file in this torrent — try another stream.")
    }
  })

  it('hashes validate exactly and canonicalize', () => {
    const lower = '0123456789abcdef0123456789abcdef01234567'
    const hash = infoHash(lower.toUpperCase())
    expect(hash).toBe(lower)
    expect(new Set([hash, infoHash(lower)]).size).toBe(1)
    for (const bad of ['', 'a'.repeat(39), 'a'.repeat(41), 'g'.repeat(40), 'é'.repeat(20), ` ${lower}`, `${lower}\n`]) {
      expect(infoHash(bad), JSON.stringify(bad)).toBeNull()
    }
  })

  it('identities distinguish kind, season, episode and specials', () => {
    // MediaKind::Series is the Episode variant here.
    expect(movie().kind).toBe('Movie')
    expect(episode(0, 1).kind).toBe('Episode')
    expect(movie().imdbId).toBe(episode(1, 1).imdbId)
    const ids = [movie(), episode(0, 1), episode(1, 1), episode(1, 2)].map((t) => JSON.stringify(t))
    expect(new Set(ids).size).toBe(4)
  })

  it('movies exclude non-video extras and never guess the largest', () => {
    const pack = files(['readme.txt', 'Samples/movie.MKV', 'movie-trailer.mp4', 'Movie.MKV'])
    expect(selectFile(movie(), pack)).toEqual(unique(3))
    expect(selectFile(movie(), files(['a.mkv', 'b.mp4']))).toEqual(ambiguous([0, 1]))
    expect(selectFile(movie(), files(['a.mp4.exe', 'sample.mkv', 'folder.mkv/noextension', 'trailer\\a.mkv']))).toEqual(
      NOT_FOUND,
    )
    expect(selectFile(movie(), [])).toEqual(NOT_FOUND)
  })

  it('episode matching is exact and supports specials and both notations', () => {
    const pack = files(['Show.S01E02.mkv', 'Show.S01E020.mkv', 'Show.1x02.mp4', 'Show.S02E02.mkv', 'Show.S00E02.mkv'])
    expect(selectFile(episode(1, 2), pack)).toEqual(ambiguous([0, 2]))
    expect(selectFile(episode(0, 2), pack)).toEqual(unique(4))
    expect(selectFile(episode(1, 20), pack)).toEqual(unique(1))
    expect(selectFile(episode(1, 3), pack)).toEqual(NOT_FOUND)
    expect(selectFile(episode(1, 2), files(['Show.s1e2.1080p.MKV']))).toEqual(unique(0))
  })

  it('episode matching rejects guesses, ranges and partial tokens', () => {
    for (const name of [
      '02.mkv',
      'Season 1/02.mkv',
      'ShowS01E02.mkv',
      'Show.S01E02E03.mkv',
      'Show.S01E02-03.mkv',
      'Show.1x02-03.mkv',
      'Show.S01E02-E03.mkv',
      'Show.S01E02.S01E03.mkv',
      'Show.S01E02sample.mkv',
      'Show.S4294967296E02.mkv',
      'Show.S01E4294967296.mkv',
      'Show.S01E02.trailer.mkv',
    ]) {
      expect(selectFile(episode(1, 2), files([name])), name).toEqual(NOT_FOUND)
    }
    expect(selectFile(episode(1, 2), files(['Show/Show.1x02.720p.x264.mkv']))).toEqual(unique(0))
  })
})

describe('sources.rs release tags', () => {
  it('release tags read flags, names, audio and tracker', () => {
    const info = releaseInfo('Film.1080p.H.265.DDP5.1.Atmos 🇬🇧 🇮🇹 English\n🌐 TorrentGalaxy', null)
    expect(info.codec).toBe('HEVC')
    expect(info.audio).toBe('Atmos 5.1')
    expect(info.languages).toEqual(['EN', 'IT'])
    expect(info.tracker).toBe('TorrentGalaxy')
  })

  it('release tags do not guess from substrings', () => {
    // release_matches_filter is not ported; its three checks are read from
    // the tags it matches against (codec and languages).
    const flagged = releaseInfo('Movie.x265 🇮🇹', null)
    expect(flagged.codec).toBe('HEVC')
    expect(flagged.languages).toContain('IT')
    expect(flagged.languages).not.toContain('EN')
    const plain = releaseInfo('Frenchman.Englishman.2026', null)
    expect(plain.codec).toBeNull()
    expect(plain.languages).toEqual([])
    // release_name is not part of ReleaseInfo.
    expect(parseReleaseTags('Frenchman.Englishman.2026').releaseName).toBe('Frenchman.Englishman.2026')
    expect(releaseInfo('Movie.AV1.Japanese 🇯🇵', null).languages).toEqual(['JA'])
  })
})

describe('catalog.rs ImdbId', () => {
  const target = (imdbId: string): Target => ({ imdbId, season: null, episode: null })

  it('IMDb IDs require the exact prefix and ASCII digits', () => {
    for (const value of ['tt0000000', 'tt1234567', 'tt123456789012']) {
      expect(playbackTarget(target(value)).imdbId).toBe(value)
      expect(() => chooseFile(target(value), [], 'RealDebrid', null)).not.toThrow()
    }
    for (const value of [
      '',
      'tt',
      'tt123456',
      '1234567',
      'TT1234567',
      'nm1234567',
      ' tt1234567',
      'tt1234567 ',
      'tt123456a',
      'tt1234567\n',
      'tt１２３４５６７',
      'tt١٢٣٤٥٦٧',
      'tt+1234567',
    ]) {
      expect(() => chooseFile(target(value), [], 'RealDebrid', null), JSON.stringify(value)).toThrow(CoreError)
    }
  })
})

describe('bridge (core/src/lib.rs)', () => {
  it('release_info names source and HDR formats', () => {
    const info = releaseInfo('From.S02.2160p.MGMP.REGRADE.WEBRip.DDP5.1.DV.HDR10Plus.x265-Xan', null)
    expect(info.source).toBe('WEBRip')
    expect(info.hdr).toEqual(['Dolby Vision', 'HDR10+'])
    const sdr = releaseInfo('From.S02E01.2160p.WEB-DL.H265-GGEZ', null)
    expect(sdr.source).toBe('WEB-DL')
    expect(sdr.hdr).toEqual([])
    const spaced = releaseInfo('FROM 2022 S02E01 Strangers in a Strange Land 2160p MGMP WEB-DL AAC2 0 H 265', null)
    expect(spaced.codec).toBe('HEVC')
    expect(spaced.audio).toBe('AAC')
  })

  const file = (id: string, path: string): DebridFile => ({ id, path, size: 1_000 })

  it('picks the marked episode and refuses a guess', () => {
    const target: Target = { imdbId: 'tt0903747', season: 1, episode: 2 }
    const choice = chooseFile(target, [file('1', 'Show/Show.S01E01.mkv'), file('2', 'Show/Show.S01E02.mkv')], 'AllDebrid', null)
    expect(choice.chosen).toBe(1)
    const none = chooseFile(target, [file('1', 'a.mkv')], 'AllDebrid', null)
    expect(none.chosen === null && none.error !== null).toBe(true)
  })

  it('rejects bad ids', () => {
    const target: Target = { imdbId: 'nope', season: null, episode: null }
    expect(() => chooseFile(target, [], 'RealDebrid', null)).toThrow(CoreError)
    try {
      chooseFile(target, [], 'RealDebrid', null)
    } catch (e) {
      expect((e as CoreError).variant).toBe('InvalidImdbId')
    }
  })
})
