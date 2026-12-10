// Port of ProvidersTest.kt (indexers, Cinemeta encoding, image URLs, debrid cache,
// Real-Debrid, AllDebrid). TmdbImageTest is in tmdb.test.ts.
import { imageUrl, ProviderError } from '../../src/data/http'
import { strictEncode } from '../../src/providers/cinemeta'
import { AllDebrid, DebridCache, RealDebrid, type Prepared } from '../../src/providers/debrid'
import { markerSeeders, parseStreams, quality, redact } from '../../src/providers/indexers'
import { fakeFetch } from '../support/fakeFetch'
import { fakeServer } from './fakeServer'

const H1 = 'a'.repeat(40)
const H2 = 'B'.repeat(40)

describe('indexer parsing', () => {
  it('parses hints, drops duplicates and direct links', () => {
    const body = JSON.parse(`{"streams":[
      {"infoHash":"${H1}","fileIdx":4,"name":"Torrentio\\n1080p",
       "description":"Release.Movie.2026.WEB-DL.x265\\n👤 99 💾 2 GB",
       "sizebytes":2147483648,"behaviorHints":{"filename":"Release.Movie.2026.mkv"}},
      {"infoHash":"${H1}","fileIdx":4,"name":"dup"},
      {"url":"magnet:?xt=urn:btih:${H2}&dn=x","fileIdx":1,"title":"Other 👤331 💾18.45 GB"},
      {"infoHash":null,"externalUrl":"https://example.invalid/direct"}]}`)
    const r = parseStreams(body, 'Torrentio')
    expect(r.omitted).toBe(2)
    expect(r.streams).toHaveLength(2)
    const [first, second] = r.streams
    expect(first!.quality).toBe('1080p')
    expect(first!.size).toBe(2147483648)
    expect(first!.seeders).toBe(99)
    expect(first!.filename).toBe('Release.Movie.2026.mkv')
    expect(second!.infoHash).toBe(H2.toLowerCase())
    expect(second!.seeders).toBe(331)
    expect(second!.size).toBe(18_450_000_000)
  })

  it('rejects the response for a bad hash', () => {
    expect(() => parseStreams({ streams: [{ infoHash: 'xyz' }] }, 'Torrentio')).toThrowError(expect.objectContaining({ kind: 'Malformed' }))
  })

  it('redacts links in labels', () => {
    expect(redact('see https://x.example/a now')).toBe('see [redacted] now')
  })

  it('reads 4k as 2160p', () => {
    expect(quality('peerflix 4k remux')).toBe('2160p')
    expect(quality('cam')).toBeNull()
  })

  it('ignores a repeated marker', () => {
    expect(markerSeeders('👤 1 👤 2')).toBeNull()
  })
})

describe('Cinemeta encoding', () => {
  it('escapes every non-alphanumeric byte', () => {
    expect(strictEncode('a&genre=Action')).toBe('a%26genre%3DAction')
    expect(strictEncode('a/b?c#雪 %')).toBe('a%2Fb%3Fc%23%E9%9B%AA%20%25')
  })
})

describe('DebridCache', () => {
  it('expires entries, and a scope reset clears them', () => {
    let now = 0
    const cache = new DebridCache(() => now)
    const prepared: Prepared = { service: 'RD', hash: H1, jobId: 'job', files: [{ id: '1', path: '/a.mkv', size: 10 }] }
    const scope = cache.scope()
    cache.putJob(prepared, scope)
    expect(cache.job('RD', H1, scope)).toEqual(prepared)
    now += 5 * 60_000
    expect(cache.job('RD', H1, scope)).toBeNull()
    cache.putUrl('RD', H1, prepared.files[0]!, 'https://x', scope)
    cache.reset()
    expect(cache.url('RD', H1, prepared.files[0]!, cache.scope())).toBeNull()
    cache.putJob(prepared, scope)
    expect(cache.job('RD', H1, cache.scope())).toBeNull()
  })
})

describe('Real-Debrid', () => {
  const noWait = async () => undefined
  const BASE = 'https://rd.test/rest/1.0/'
  const rd = (token: string | null = 'token') => new RealDebrid(() => token, BASE, noWait)

  it('prepares, then resolves the selected file by position', async () => {
    const s = fakeServer()
    const client = rd()
    s.reply(201, { id: 'J1' })
    s.reply(200, { status: 'waiting_files_selection', files: [{ id: 1, path: '/x.txt', bytes: 2 }, { id: 7, path: '/s/e.mkv', bytes: 123 }] })
    const prepared = await client.prepare(H1)
    expect(prepared.files.map((f) => f.id)).toEqual(['1', '7'])

    s.reply(200, { status: 'waiting_files_selection', files: [{ id: 1, path: '/x.txt', bytes: 2 }, { id: 7, path: '/s/e.mkv', bytes: 123 }] })
    s.reply(204)
    s.reply(200, {
      status: 'downloaded',
      files: [
        { id: 1, path: '/x.txt', bytes: 2, selected: 0 },
        { id: 7, path: '/s/e.mkv', bytes: 123, selected: 1 },
      ],
      links: ['https://rd.example/l1'],
    })
    s.reply(200, { download: 'https://cdn.example/media', filesize: 123 })
    expect(await client.resolve(prepared, prepared.files[1]!)).toBe('https://cdn.example/media')

    expect(s.take().method).toBe('POST') // addMagnet
    s.take() // info
    s.take() // info
    const select = s.take()
    expect(select.url.pathname.endsWith('selectFiles/J1')).toBe(true)
    expect(select.body).toBe('files=7')
    expect(select.headers.Authorization).toBe('Bearer token')
  })

  it("rejects a token with characters a header can't carry, without sending", async () => {
    const s = fakeServer()
    const e = await rd('secret42\u200bvalue').check().catch((x: unknown) => x)
    expect(e).toMatchObject({ kind: 'CredentialRejected' })
    expect((e as Error).message).not.toContain('secret42')
    expect(s.requestCount).toBe(0)
  })

  it('refuses a job ID that is not a plain ID', async () => {
    const s = fakeServer()
    s.reply(201, { id: '../user' })
    await expect(rd().prepare(H1)).rejects.toMatchObject({ kind: 'Malformed' })
    expect(s.requestCount).toBe(1)
  })

  it('lists only downloaded torrents and adds nothing', async () => {
    const s = fakeServer()
    s.reply(200, [
      { id: 'A', hash: H2, status: 'downloaded' },
      { id: 'B', hash: 'c'.repeat(40), status: 'downloading' },
      { id: 'C', hash: 'bad', status: 'downloaded' },
    ])
    expect(await rd().ready()).toEqual(new Set([H2.toLowerCase()]))
    const request = s.take()
    expect(request.method).toBe('GET')
    expect(request.url.pathname.endsWith('/torrents')).toBe(true)

    // An account with no torrents answers 204.
    s.reply(204)
    expect(await rd().ready()).toEqual(new Set())
  })

  it('reports a rejected token', async () => {
    const s = fakeServer()
    s.reply(401)
    await expect(rd('bad').check()).rejects.toMatchObject({ kind: 'CredentialRejected' })
  })
})

describe('AllDebrid', () => {
  const noWait = async () => undefined
  const ad = () => new AllDebrid(() => 'key', 'https://ad.test/', noWait)

  it('flattens the tree and matches by path and size', async () => {
    const f = fakeFetch()
    f.reply(200, { status: 'success', data: { magnets: [{ id: 42 }] } })
    f.reply(200, { status: 'success', data: { magnets: { id: 42, statusCode: 4 } } })
    const tree = {
      status: 'success',
      data: { magnets: [{ id: '42', files: [{ n: 'season', e: [{ n: 'one.mkv', s: 123, l: 'https://ad.example/1' }, { n: 'two.mkv', s: 456, l: 'https://ad.example/2' }] }] }] },
    }
    f.reply(200, tree)
    const client = ad()
    const prepared = await client.prepare(H1)
    expect(prepared.files.map((x) => x.path)).toEqual(['season/one.mkv', 'season/two.mkv'])
    expect(prepared.files.map((x) => x.id)).toEqual(['0', '1'])

    f.reply(200, tree)
    f.reply(200, { status: 'success', data: { link: 'https://cdn.example/two', filesize: 456 } })
    expect(await client.resolve(prepared, prepared.files[1]!)).toBe('https://cdn.example/two')
    expect(f.sent[0]!.headers.Authorization).toBe('Bearer key')
  })

  it('lists only ready magnets', async () => {
    const f = fakeFetch()
    f.reply(200, { status: 'success', data: { magnets: [{ id: 1, hash: H1, statusCode: 4 }, { id: 2, hash: H2, statusCode: 1 }] } })
    expect(await ad().ready()).toEqual(new Set([H1]))
    expect(f.sent[0]!.url.endsWith('v4.1/magnet/status')).toBe(true)
    expect(f.sent[0]!.body).toBe('status=ready')

    f.reply(200, { status: 'success', data: { magnets: { 1: { id: 1, hash: H2, statusCode: 4 }, 2: { id: 2, hash: 'bad', statusCode: 4 } } } })
    expect(await ad().ready()).toEqual(new Set([H2.toLowerCase()]))

    f.reply(200, { status: 'success', data: {} })
    expect(await ad().ready()).toEqual(new Set())
  })

  it('reports an auth error code as a rejected key', async () => {
    const f = fakeFetch()
    f.reply(200, { status: 'error', error: { code: 'AUTH_BAD_APIKEY', message: 'x' } })
    await expect(ad().check()).rejects.toMatchObject({ kind: 'CredentialRejected' })
  })

  it('refuses a key a header cannot carry, without sending', async () => {
    const f = fakeFetch()
    await expect(new AllDebrid(() => 'bad key\n', 'https://ad.test/', noWait).check()).rejects.toBeInstanceOf(ProviderError)
    expect(f.sent).toHaveLength(0)
  })

  it('does not follow a redirect with the key', async () => {
    const f = fakeFetch()
    f.reply(302, '', { Location: 'https://elsewhere.test/' })
    await expect(ad().check()).rejects.toMatchObject({ kind: 'Service' })
  })
})

describe('imageUrl', () => {
  it('asks for plain http over https and drops other schemes', () => {
    expect(imageUrl('http://img.example/p.jpg')).toBe('https://img.example/p.jpg')
    expect(imageUrl('HTTP://img.example/p.jpg')).toBe('https://img.example/p.jpg')
    expect(imageUrl('https://img.example/p.jpg')).toBe('https://img.example/p.jpg')
    expect(imageUrl('file:///data/x.jpg')).toBeNull()
    expect(imageUrl('https://user:pw@img.example/p.jpg')).toBeNull()
  })
})
