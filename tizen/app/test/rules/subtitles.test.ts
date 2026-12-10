// Ports of kinema-core subtitle_search.rs and subtitles.rs tests, and the
// subtitle half of the bridge test in core/src/media.rs. SubtitleTarget and
// admit_subtitle are not visible whole through the bridge functions, so their
// tests call the exported subtitleTargetFromPlayback / admitSubtitle helpers;
// movie_hash's u64 is checked through movieHashValue, and the hex form the
// bridge port returns through movieHash.
import { CoreError, movieHash, movieHashChunk, rankSubtitles, subtitleRejection, subtitleTarget, type Subtitle } from '../../src/rules'
import { playbackTarget } from '../../src/rules/sources'
import {
  MAX_SUBTITLE_BYTES,
  MOVIE_HASH_CHUNK,
  SUBTITLE_FORMATS,
  admitSubtitle,
  movieHashValue,
  subtitleFormatExtension,
  subtitleFormatFromExtension,
  subtitleTargetFromPlayback,
  type SubtitleCandidate,
} from '../../src/rules/subtitles'
import { asciiUpper } from '../../src/rules/text'
import { APP_NAME } from '../../src/app'

function result(id: number, language: string, extra: Partial<Subtitle> = {}): Subtitle {
  return {
    fileId: id,
    language,
    release: '',
    fileName: null,
    downloadCount: 0,
    hearingImpaired: false,
    foreignPartsOnly: false,
    aiTranslated: false,
    machineTranslated: false,
    fromTrusted: false,
    moviehashMatch: false,
    format: null,
    ...extra,
  }
}

const ids = (results: Subtitle[]): number[] => results.map((r) => r.fileId)

describe('subtitle_search.rs', () => {
  it('imdb conversion strips prefix and zeros', () => {
    const movie = playbackTarget({ imdbId: 'tt0133093', season: null, episode: null })
    expect(subtitleTargetFromPlayback(movie)).toEqual({ kind: 'Movie', imdb: 133093 })
    const episode = playbackTarget({ imdbId: 'tt0903747', season: 2, episode: 5 })
    expect(subtitleTargetFromPlayback(episode)).toEqual({ kind: 'Episode', seriesImdb: 903747, season: 2, episode: 5 })
  })

  it('imdb conversion rejects zero and overflow', () => {
    for (const id of ['tt0000000', 'tt99999999999']) {
      expect(subtitleTargetFromPlayback(playbackTarget({ imdbId: id, season: null, episode: null })), id).toBeNull()
    }
  })

  it('ranking orders language then quality', () => {
    const hash = result(1, 'en', { moviehashMatch: true })
    const popular = result(2, 'en', { downloadCount: 900 })
    const trusted = result(3, 'en', { fromTrusted: true })
    const ai = result(4, 'en', { aiTranslated: true, moviehashMatch: false, downloadCount: 10_000 })
    const fr = result(5, 'fr')
    const de = result(6, 'de')
    const ranked = rankSubtitles([de, ai, popular, fr, trusted, hash], ['fr', 'en'])
    expect(ids(ranked)).toEqual([5, 1, 3, 2, 4, 6])
  })

  it('ranking is stable and drops machine translations', () => {
    const machine = result(9, 'en', { machineTranslated: true })
    expect(ids(rankSubtitles([result(1, 'en'), machine, result(2, 'en')], ['en']))).toEqual([1, 2])
    expect(rankSubtitles([], ['en'])).toEqual([])
  })

  it('ranking keeps unlisted languages grouped in first-seen order', () => {
    expect(ids(rankSubtitles([result(1, 'de'), result(2, 'es'), result(3, 'de')], ['en']))).toEqual([1, 3, 2])
  })

  const synthetic = (seed: number): Uint8Array => Uint8Array.from({ length: MOVIE_HASH_CHUNK }, (_, i) => (i * 31 + seed) & 0xff)

  it('movie hash matches reference loop', () => {
    const head = synthetic(3)
    const tail = synthetic(200)
    const size = 5_000_000_123n
    let expected = size
    for (const bytes of [head, tail]) {
      for (let i = 0; i < MOVIE_HASH_CHUNK / 8; i++) {
        let word = 0n
        for (let b = 0; b < 8; b++) word |= BigInt(bytes[i * 8 + b] ?? 0) << BigInt(8 * b)
        expected = BigInt.asUintN(64, expected + word)
      }
    }
    expect(movieHashValue(size, head, tail)).toBe(expected)
    expect(movieHash(Number(size), head, tail)).toBe(expected.toString(16).padStart(16, '0'))
  })

  it('movie hash of zero data is the size and wraps', () => {
    const zeros = new Uint8Array(MOVIE_HASH_CHUNK)
    const size = BigInt(MOVIE_HASH_CHUNK)
    expect(movieHashValue(size, zeros, zeros)).toBe(size)
    expect(movieHash(MOVIE_HASH_CHUNK, zeros, zeros)).toBe('0000000000010000')
    const ones = new Uint8Array(MOVIE_HASH_CHUNK).fill(0xff)
    // 2 * 8192 words of u64::MAX wrap to -16384; plus size 65536.
    expect(movieHashValue(size, ones, ones)).toBe(BigInt.asUintN(64, size - 2n * BigInt(MOVIE_HASH_CHUNK / 8)))
    expect(movieHash(MOVIE_HASH_CHUNK, ones, ones)).toBe('000000000000c000')
  })

  it('movie hash rejects short files and wrong slices', () => {
    const chunk = new Uint8Array(MOVIE_HASH_CHUNK).fill(1)
    expect(movieHash(65_535, chunk, chunk)).toBeNull()
    expect(movieHash(1 << 20, chunk.subarray(0, 100), chunk)).toBeNull()
    expect(movieHash(1 << 20, chunk, new Uint8Array(0))).toBeNull()
  })
})

describe('subtitles.rs', () => {
  const file = (extension: string | null, size: number): SubtitleCandidate => ({ extension, isFile: true, size })

  it('extensions round trip case-insensitively', () => {
    for (const format of SUBTITLE_FORMATS) {
      expect(subtitleFormatFromExtension(subtitleFormatExtension(format))).toBe(format)
      expect(subtitleFormatFromExtension(asciiUpper(subtitleFormatExtension(format)))).toBe(format)
    }
    for (const other of ['', 'mkv', 'txt', 'idx', 'srt.bak', 'zip']) {
      expect(subtitleFormatFromExtension(other), other).toBeNull()
    }
  })

  it('admission rejects each failure explicitly', () => {
    expect(admitSubtitle(file('srt', 1))).toEqual({ ok: 'Srt' })
    expect(admitSubtitle(file('Sup', MAX_SUBTITLE_BYTES))).toEqual({ ok: 'Pgs' })
    expect(admitSubtitle(file(null, 10))).toEqual({ err: 'NotSubtitle' })
    expect(admitSubtitle(file('mkv', 10))).toEqual({ err: 'NotSubtitle' })
    expect(admitSubtitle({ extension: 'srt', isFile: false, size: 10 })).toEqual({ err: 'NotFile' })
    expect(admitSubtitle(file('ass', 0))).toEqual({ err: 'Empty' })
    expect(admitSubtitle(file('vtt', MAX_SUBTITLE_BYTES + 1))).toEqual({ err: 'TooLarge' })
  })
})

describe('core/src/media.rs', () => {
  it('languages normalize and target parses (subtitle half)', () => {
    // normalize_languages is not part of this port.
    expect(subtitleTarget({ imdbId: 'tt0903747', season: 1, episode: 2 })).toEqual({ imdb: 903747, season: 1, episode: 2 })
    expect(subtitleRejection('srt', 10)).toBeNull()
    expect(subtitleRejection('exe', 10)).not.toBeNull()
  })

  it('subtitle target throws on an invalid IMDb id and maps a movie', () => {
    expect(() => subtitleTarget({ imdbId: '0133093', season: null, episode: null })).toThrow(CoreError)
    expect(subtitleTarget({ imdbId: 'tt0133093', season: null, episode: null })).toEqual({ imdb: 133093, season: null, episode: null })
    expect(subtitleTarget({ imdbId: 'tt0000000', season: null, episode: null })).toBeNull()
  })

  it('rejection messages and chunk size', () => {
    expect(subtitleRejection(null, 10)).toBe(`That file isn't a subtitle format ${APP_NAME} can load.`)
    expect(subtitleRejection('srt', 0)).toBe('The subtitle file is empty.')
    expect(subtitleRejection('srt', MAX_SUBTITLE_BYTES + 1)).toBe('The subtitle file is too large.')
    expect(movieHashChunk()).toBe(65_536)
  })
})
