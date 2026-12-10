// Port of OpenSubtitlesTest.kt (OpenSubtitlesQueryTest and OpenSubtitlesFlowTest).
import { ProviderError } from '../../src/data/http'
import { allowedApiHost, canonicalQuery, OpenSubtitles, parseResults } from '../../src/providers/openSubtitles'
import { fakeServer } from './fakeServer'
import { APP_NAME, APP_VERSION } from '../../src/app'

describe('OpenSubtitles query', () => {
  it('makes an episode query canonical', () => {
    const q = { imdb: 903747, season: 1, episode: 2, languages: ['PT-BR', 'en', 'en', 'x!'], movieHash: 0xabcn }
    expect(canonicalQuery(q)).toBe('episode_number=2&languages=en,pt-br&moviehash=0000000000000abc&parent_imdb_id=903747&season_number=1')
  })

  it('lowercases and encodes a text query', () => {
    expect(canonicalQuery({ imdb: null, text: '  The   Matrix: Reloaded ', languages: ['en'] })).toBe('languages=en&query=the+matrix%3A+reloaded')
  })

  it('refuses an empty query', () => {
    expect(() => canonicalQuery({ imdb: null })).toThrowError(expect.objectContaining({ kind: 'Service' }))
  })

  it('parses every file and skips bad items', () => {
    const body = JSON.parse(`
      {"data":[
        {"attributes":{"language":"EN","release":"Show.S01E02.1080p","download_count":12,
          "hearing_impaired":true,"moviehash_match":true,
          "files":[{"file_id":7,"file_name":"Show.S01E02.srt"},{"file_id":8},{"file_name":"no-id.srt"}]}},
        {"attributes":{"files":[{"file_id":9}]}},
        {"nothing":true}]}`)
    const r = parseResults(body)
    expect(r.map((s) => s.fileId)).toEqual([7, 8])
    expect(r[0]!.language).toBe('en')
    expect(r[0]!.format).toBe('srt')
    expect(r[0]!.hearingImpaired && r[0]!.moviehashMatch).toBe(true)
    expect(r[1]!.fileName).toBeNull()
  })

  it('allows only the two API hosts', () => {
    expect(allowedApiHost('https://vip-api.opensubtitles.com/')).toBe('vip-api.opensubtitles.com')
    expect(allowedApiHost('https://example.invalid')).toBeNull()
  })
})

describe('OpenSubtitles flow', () => {
  const client = (login: [string, string] | null = null) =>
    new OpenSubtitles(
      () => 'key',
      () => login,
      { apiBase: 'http://os.test/api/v1/', vipBase: 'http://os.test/vip/api/v1/', linkHost: 'os.test', linkHttps: false, spacingMs: 0 },
    )

  it('signs in, searches and downloads', async () => {
    const s = fakeServer()
    const os = client(['user', 'secret'])
    s.reply(200, { token: 'tok', base_url: 'vip-api.opensubtitles.com', user: { allowed_downloads: 20, remaining_downloads: 19 } })
    s.reply(200, { data: [{ attributes: { language: 'en', files: [{ file_id: 5, file_name: 'a.srt' }] } }] })
    s.reply(200, { link: 'http://os.test/file/a.srt', file_name: 'a.srt', remaining: 18 })
    s.reply(200, '1\n00:00:01,000 --> 00:00:02,000\nHi\n')
    const results = await os.search({ imdb: 1, languages: ['en'] })
    expect(results).toHaveLength(1)
    const file = await os.download(5)
    expect(file.remaining).toBe(18)
    expect(file.fileName).toBe('a.srt')
    expect(file.bytes).toBeInstanceOf(Uint8Array)
    expect(new TextDecoder().decode(file.bytes)).toContain('Hi')

    const login = s.take()
    expect(login.url.pathname).toBe('/api/v1/login')
    expect(login.headers['Api-Key']).toBe('key')
    expect(login.headers['User-Agent']!.startsWith(`${APP_NAME} v${APP_VERSION}`)).toBe(true)
    const search = s.take()
    // The login moved later requests to the VIP host.
    expect(search.url.pathname).toBe('/vip/api/v1/subtitles')
    expect(search.url.search).toBe('?imdb_id=1&languages=en')
    expect(search.headers.Authorization).toBe('Bearer tok')
    expect(s.take().url.pathname).toBe('/vip/api/v1/download')
    // The file host gets neither the key nor the token.
    const link = s.take()
    expect(link.headers['Api-Key']).toBeUndefined()
    expect(link.headers.Authorization).toBeUndefined()
  })

  it('does not send a rejected login again', async () => {
    const s = fakeServer()
    const os = client(['user', 'wrong'])
    s.reply(401)
    for (let i = 0; i < 2; i++) {
      const e = await os.checkLogin().catch((x: unknown) => x)
      expect(e).toBeInstanceOf(ProviderError)
      expect((e as ProviderError).kind).toBe('Service')
      expect((e as ProviderError).message).toContain('username or password')
    }
    expect(s.requestCount).toBe(1)
  })

  it('asks to sign in for an anonymous download, and says when the allowance resets', async () => {
    const s = fakeServer()
    const os = client()
    s.reply(401)
    await expect(os.download(1)).rejects.toMatchObject({ kind: 'Service', message: expect.stringContaining('sign in') })
    s.reply(406, { reset_time_utc: '2026-12-04T00:00:00Z' })
    await expect(os.download(1)).rejects.toMatchObject({ kind: 'Service', message: expect.stringContaining('2026-12-04') })
  })

  it('refuses a download link to another host', async () => {
    const s = fakeServer()
    const os = client()
    s.reply(200, { link: 'https://example.invalid/a.srt' })
    await expect(os.download(1)).rejects.toMatchObject({ kind: 'Malformed' })
    expect(s.requestCount).toBe(1)
  })
})
