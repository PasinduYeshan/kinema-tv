import { net } from '../../src/data/http'
import {
  distinctFiles,
  loadDownloaded,
  resultDetail,
  resultTitle,
  streamHash,
  subtitleQueryFor,
} from '../../src/player/externalSubtitles'
import { MOVIE_HASH_CHUNK, movieHashValue, type Subtitle } from '../../src/rules/subtitles'
import { APP_NAME } from '../../src/app'

const sub = (over: Partial<Subtitle> = {}): Subtitle => ({
  fileId: 1,
  language: 'en',
  release: 'Show.S01E02.1080p.WEB',
  fileName: null,
  downloadCount: 1234,
  hearingImpaired: false,
  foreignPartsOnly: false,
  aiTranslated: false,
  machineTranslated: false,
  fromTrusted: false,
  moviehashMatch: false,
  format: 'srt',
  ...over,
})

describe('streamHash', () => {
  const realFetch = net.fetch
  afterEach(() => {
    net.fetch = realFetch
  })

  const size = 3 * MOVIE_HASH_CHUNK + 17
  const file = new Uint8Array(size).map((_, i) => (i * 31 + 7) & 0xff)
  /** A host that serves byte ranges of [file]; records the Range headers. */
  function serve(status = 206): string[] {
    const ranges: string[] = []
    net.fetch = async (_url, init) => {
      const range = (init?.headers as Record<string, string>).Range!
      ranges.push(range)
      const [, from, to] = /bytes=(\d+)-(\d+)/.exec(range)!.map(Number) as [number, number, number]
      if (status !== 206) return new Response(file, { status })
      return new Response(file.slice(from, to + 1), { status: 206, headers: { 'Content-Range': `bytes ${from}-${to}/${size}` } })
    }
    return ranges
  }

  it('hashes the first and last 64 KiB from two range requests', async () => {
    const ranges = serve()
    const hash = await streamHash('https://host.example/file.mkv')
    expect(ranges).toEqual([`bytes=0-${MOVIE_HASH_CHUNK - 1}`, `bytes=${size - MOVIE_HASH_CHUNK}-${size - 1}`])
    expect(hash).toBe(movieHashValue(BigInt(size), file.slice(0, MOVIE_HASH_CHUNK), file.slice(size - MOVIE_HASH_CHUNK)))
  })

  it('gives null when the host ignores ranges', async () => {
    serve(200)
    expect(await streamHash('https://host.example/file.mkv')).toBeNull()
  })

  it('gives null for a file smaller than one chunk', async () => {
    net.fetch = async () => new Response(new Uint8Array(100), { status: 206, headers: { 'Content-Range': 'bytes 0-99/100' } })
    expect(await streamHash('https://host.example/file.mkv')).toBeNull()
  })

  it('gives null without a total size', async () => {
    net.fetch = async () => new Response(new Uint8Array(MOVIE_HASH_CHUNK), { status: 206, headers: { 'Content-Range': 'bytes 0-65535/*' } })
    expect(await streamHash('https://host.example/file.mkv')).toBeNull()
  })

  it('never throws', async () => {
    net.fetch = async () => {
      throw new TypeError('network down')
    }
    expect(await streamHash('https://host.example/file.mkv')).toBeNull()
  })

  it('gives null once the caller aborts', async () => {
    const ac = new AbortController()
    ac.abort()
    net.fetch = async (_url, init) => {
      if (init?.signal?.aborted) throw new DOMException('aborted', 'AbortError')
      return new Response(null, { status: 500 })
    }
    expect(await streamHash('https://host.example/file.mkv', ac.signal)).toBeNull()
  })
})

describe('subtitleQueryFor', () => {
  it('asks by the series and episode for an episode', () => {
    expect(subtitleQueryFor({ imdbId: 'tt0903747', name: 'Breaking Bad', season: 1, episode: 2 }, ['en', 'es'], 5n)).toEqual({
      imdb: 903747,
      season: 1,
      episode: 2,
      text: null,
      languages: ['en', 'es'],
      movieHash: 5n,
    })
  })

  it('asks by name when there is no IMDb ID', () => {
    expect(subtitleQueryFor({ imdbId: null, name: 'Some Film' }, ['en'], null)).toMatchObject({ imdb: null, text: 'Some Film', movieHash: null })
  })
})

describe('result rows', () => {
  it('names the language and what sets a file apart', () => {
    expect(resultTitle(sub({ hearingImpaired: true, moviehashMatch: true }))).toBe('English · SDH · Matches this file')
    expect(resultTitle(sub({ language: 'xx', foreignPartsOnly: true }))).toBe('XX · Foreign parts only')
  })

  it('gives the release, AI translation and downloads', () => {
    expect(resultDetail(sub())).toBe('Show.S01E02.1080p.WEB · 1k downloads')
    expect(resultDetail(sub({ release: ' ', fileName: 'show.srt', aiTranslated: true, downloadCount: 2_500_000 }))).toBe('show.srt · AI translated · 2M downloads')
    expect(resultDetail(sub({ release: '', downloadCount: 7 }))).toBe('7 downloads')
  })

  it('keeps one row per file', () => {
    expect(distinctFiles([sub({ fileId: 1 }), sub({ fileId: 2 }), sub({ fileId: 1, language: 'es' })]).map((s) => [s.fileId, s.language])).toEqual([
      [1, 'en'],
      [2, 'en'],
    ])
  })
})

describe('loadDownloaded', () => {
  const srt = new TextEncoder().encode('1\n00:00:01,000 --> 00:00:02,500\nHello\n\n2\n00:00:03,000 --> 00:00:04,000\n<i>There</i>\n')

  it('parses an .srt into cues and an OpenSubtitles track', () => {
    const added = loadDownloaded(sub({ fileId: 9 }), { bytes: srt, fileName: 'Show.S01E02.1080p.WEB.en.srt' }, 100001)
    expect(added.fileId).toBe(9)
    expect(added.cues.map((c) => [c.startMs, c.endMs, c.text])).toEqual([
      [1000, 2500, 'Hello'],
      [3000, 4000, '<i>There</i>'],
    ])
    expect(added.track).toMatchObject({ id: 100001, role: 'Subtitle', lang: 'en', codec: 'subrip', external: true, selected: true, source: 'OpenSubtitles', title: 'Show.S01E02.1080p.WEB.en.srt' })
  })

  it("uses the result's format when the file has no name", () => {
    expect(loadDownloaded(sub({ format: 'srt' }), { bytes: srt, fileName: null }, 1).track.title).toBe('Show.S01E02.1080p.WEB')
  })

  it('reads windows-1252 files', () => {
    const bytes = new Uint8Array([...new TextEncoder().encode('1\n00:00:01,000 --> 00:00:02,000\nCaf'), 0xe9, 0x0a])
    expect(loadDownloaded(sub(), { bytes, fileName: 'a.srt' }, 1).cues[0]!.text).toBe('Café')
  })

  it('refuses what it cannot draw, with the reason to show', () => {
    expect(() => loadDownloaded(sub(), { bytes: srt, fileName: 'a.ass' }, 1)).toThrow("The player can't show ASS subtitles. Pick another.")
    expect(() => loadDownloaded(sub(), { bytes: new Uint8Array(), fileName: 'a.srt' }, 1)).toThrow('The subtitle file is empty.')
    expect(() => loadDownloaded(sub({ format: null }), { bytes: srt, fileName: 'a.zip' }, 1)).toThrow(`That file isn't a subtitle format ${APP_NAME} can load.`)
    expect(() => loadDownloaded(sub(), { bytes: new TextEncoder().encode('no cues here'), fileName: 'a.srt' }, 1)).toThrow('That subtitle file has no lines to show. Pick another.')
  })
})
