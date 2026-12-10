// Port of IntroDbTest.kt.
import { ProviderError } from '../../src/data/http'
import type { TitleRef } from '../../src/model/models'
import { IntroDb } from '../../src/providers/introDb'
import { fakeServer } from './fakeServer'

const BASE = 'https://introdb.test/'
const show: TitleRef = { id: 'tt0903747', kind: 'Series', name: 'Show' }

describe('IntroDB', () => {
  it('reads the intro, recap and credits of an episode', async () => {
    const s = fakeServer()
    s.reply(
      200,
      `{"imdb_id":"tt0903747","season":1,"episode":2,
        "intro":{"start_sec":2.5,"end_sec":58,"start_ms":2500,"end_ms":58000,"confidence":0.9},
        "recap":null,
        "outro":{"start_ms":2580000,"end_ms":2700000},
        "no_recap":true}`,
    )
    const db = new IntroDb(BASE)
    const found = await db.segments(show, 1, 2)
    expect(found).toEqual([
      { kind: 'Intro', startMs: 2500, endMs: 58000 },
      { kind: 'Credits', startMs: 2580000, endMs: 2700000 },
    ])
    const asked = s.take().url
    expect(asked.pathname).toBe('/segments')
    expect(asked.searchParams.get('imdb_id')).toBe('tt0903747')
    expect(asked.searchParams.get('season')).toBe('1')
    expect(asked.searchParams.get('episode')).toBe('2')

    // Asked once: the second call is answered from memory.
    expect(await db.segments(show, 1, 2)).toEqual(found)
    expect(s.requestCount).toBe(1)
  })

  it('asks for a film without an episode', async () => {
    const s = fakeServer()
    s.reply(200, { intro: null, outro: null })
    const found = await new IntroDb(BASE).segments({ id: 'tt0133093', kind: 'Movie', name: 'Film' }, null, null)
    expect(found).toEqual([])
    const asked = s.take().url
    expect(asked.searchParams.get('is_movie')).toBe('true')
    expect(asked.searchParams.get('season')).toBeNull()
  })

  it('has no times for an unknown title', async () => {
    const s = fakeServer()
    s.reply(404, { error: 'not found' })
    expect(await new IntroDb(BASE).segments(show, 3, 1)).toEqual([])
  })

  it('does not ask for a title without an IMDb ID', async () => {
    const s = fakeServer()
    const found = await new IntroDb(BASE).segments({ id: 'tmdb:tv:1396', kind: 'Series', name: 'Show' }, 1, 1)
    expect(found).toEqual([])
    expect(s.requestCount).toBe(0)
  })

  it('leaves out bad times', () => {
    const body = JSON.parse('{"intro":{"start_ms":5000,"end_ms":1000},"recap":{"start_ms":"0","end_ms":"9"},"outro":{"start_ms":-1,"end_ms":10}}')
    expect(IntroDb.parse(body)).toEqual([])
  })

  it('reads a server error as no times, but not being rate limited', async () => {
    const s = fakeServer()
    s.reply(500)
    // A 500 is a "Service" failure, read as "no times" like a 404.
    expect(await new IntroDb(BASE).segments(show, 1, 1)).toEqual([])
    s.reply(429)
    const e = await new IntroDb(BASE).segments(show, 1, 3).catch((x: unknown) => x)
    expect(e).toBeInstanceOf(ProviderError)
    expect((e as ProviderError).kind).toBe('RateLimited')
  })
})
