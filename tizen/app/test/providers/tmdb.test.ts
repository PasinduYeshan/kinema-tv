// Port of TmdbBrowseTest.kt, TmdbDetailTest.kt and ProvidersTest.kt's TmdbImageTest.
import { Genres, Regions, SORTS, ownLanguage, type TitleRef } from '../../src/model/models'
import { Tmdb, tmdbImage, tmdbTrailer } from '../../src/providers/tmdb'
import { fakeServer } from './fakeServer'

const BASE = 'https://tmdb.test/'

describe('TMDB browse', () => {
  const page = { page: 2, total_pages: 3, results: [{ id: 1, name: 'One', first_air_date: '2020-01-01', poster_path: '/a.jpg' }] }

  it('asks discover for a genre page with its genre, order and page', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    s.reply(200, page)
    const result = await tmdb.browse({ type: 'OfGenre', genre: Genres.Crime }, 'Series', 'TopRated', 2)
    expect(result.items.map((t) => t.id)).toEqual(['tmdb:tv:1'])
    expect(result.more).toBe(true)
    const url = s.take().url
    expect(url.pathname).toBe('/discover/tv')
    expect(url.searchParams.get('with_genres')).toBe('80')
    expect(url.searchParams.get('sort_by')).toBe('vote_average.desc')
    expect(url.searchParams.get('vote_count.gte')).toBe('200')
    expect(url.searchParams.get('page')).toBe('2')
  })

  it('filters regions by language or country, and Newest is out already', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    s.reply(200, { total_pages: 1, results: [] })
    const last = await tmdb.browse({ type: 'OfRegion', region: Regions.Indian }, 'Movie', 'Newest', 1)
    expect(last.more).toBe(false)
    const indian = s.take().url
    expect(indian.searchParams.get('with_origin_country')).toBe('IN')
    expect(indian.searchParams.get('sort_by')).toBe('primary_release_date.desc')
    expect(indian.searchParams.get('primary_release_date.lte')).toMatch(/^\d{4}-\d{2}-\d{2}$/)

    s.reply(200, { total_pages: 1, results: [] })
    await tmdb.browse({ type: 'OfRegion', region: Regions.Anime }, 'Series', 'Popular', 1)
    const anime = s.take().url
    expect(anime.searchParams.get('with_original_language')).toBe('ja')
    expect(anime.searchParams.get('with_genres')).toBe('16')
  })

  it('lists what depends on the genre and the token', () => {
    const tmdb = new Tmdb(() => 'token', BASE)
    expect(tmdb.sorts({ type: 'OfGenre', genre: Genres.Thriller }, 'Movie')).toEqual(SORTS)
    // TMDB has no Thriller genre for TV.
    expect(tmdb.sorts({ type: 'OfGenre', genre: Genres.Thriller }, 'Series')).toEqual([])
    expect(tmdb.sorts({ type: 'Person', id: 1, name: 'Someone' }, 'Movie')).toEqual(['Popular'])
    expect(new Tmdb(() => null, BASE).sorts({ type: 'OfGenre', genre: Genres.Crime }, 'Movie')).toEqual([])
  })

  it("puts a person's real roles first and leaves out talk shows and playing themselves", async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    s.reply(200, {
      cast: [
        { id: 1, media_type: 'tv', name: 'Guest Spot', episode_count: 1, popularity: 900, poster_path: '/1.jpg' },
        { id: 2, media_type: 'tv', name: 'Main Role', episode_count: 8, popularity: 50, poster_path: '/2.jpg' },
        { id: 3, media_type: 'tv', name: 'Late Show', episode_count: 4, popularity: 500, genre_ids: [10767] },
        { id: 4, media_type: 'tv', name: 'Awards', episode_count: 3, popularity: 400, character: 'Self - Presenter' },
        { id: 5, media_type: 'movie', title: 'A Film', order: 0, popularity: 100 },
      ],
      crew: [],
    })
    const shows = await tmdb.browse({ type: 'Person', id: 9, name: 'Someone' }, 'Series', 'Popular', 1)
    expect(shows.items.map((t) => t.name)).toEqual(['Main Role', 'Guest Spot'])
    expect(shows.more).toBe(false)
    expect(s.take().url.pathname).toBe('/person/9/combined_credits')
  })
})

describe('TMDB detail', () => {
  const show = {
    id: 7,
    name: 'Show',
    imdb_id: null,
    external_ids: { imdb_id: 'tt1234567' },
    seasons: [
      { season_number: 1, episode_count: 2 },
      { season_number: 2, episode_count: 1 },
      { season_number: 3, episode_count: 0 },
    ],
  }
  const season1 = { episodes: [{ episode_number: 1, name: 'One' }, { episode_number: 2, name: 'Two' }] }
  const season2 = { episodes: [{ episode_number: 1, name: 'Three' }] }
  const pairs = (list: { season: number; episode: number }[]) => list.map((e) => `${e.season}:${e.episode}`)

  it('loads a detail without episodes in one request, then only the seasons', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    const ref: TitleRef = { id: 'tmdb:tv:7', kind: 'Series', name: 'Show' }
    s.reply(200, show)
    const d = (await tmdb.detail(ref, false))!
    expect(d.ref.id).toBe('tt1234567')
    expect(d.episodes).toEqual([])
    expect(s.requestCount).toBe(1)

    // Seasons load in parallel, so each reply goes by path rather than by order.
    s.dispatch((path) => (path === '/tv/7/season/1' ? season1 : path === '/tv/7/season/2' ? season2 : {}))
    const episodes = await tmdb.episodes(ref)
    expect(new Set(pairs(episodes))).toEqual(new Set(['1:1', '1:2', '2:1']))
    // Two season requests; the title itself isn't asked for again, and the empty season is skipped.
    expect(s.requestCount).toBe(3)
    const paths = [s.take(), s.take(), s.take()].map((r) => r.url.pathname)
    expect(paths[0]).toBe('/tv/7')
    expect(new Set(paths.slice(1))).toEqual(new Set(['/tv/7/season/1', '/tv/7/season/2']))
  })

  it('loads one season in one request, and the whole show later reuses it', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    const ref: TitleRef = { id: 'tmdb:tv:7', kind: 'Series', name: 'Show' }
    s.dispatch((path) => (path === '/tv/7' ? show : path === '/tv/7/season/1' ? season1 : path === '/tv/7/season/2' ? season2 : {}))
    await tmdb.detail(ref, false)
    const second = await tmdb.episodes(ref, new Set([2]))
    expect(pairs(second)).toEqual(['2:1'])
    expect([s.take(), s.take()].map((r) => r.url.pathname)).toEqual(['/tv/7', '/tv/7/season/2'])

    // The whole show asks only for the season it doesn't have yet.
    const all = await tmdb.episodes(ref)
    expect(new Set(pairs(all))).toEqual(new Set(['1:1', '1:2', '2:1']))
    expect(s.requestCount).toBe(3)
    expect(s.take().url.pathname).toBe('/tv/7/season/1')
  })

  it('picks an official YouTube trailer before a teaser', () => {
    const videos = [
      { site: 'Vimeo', type: 'Trailer', key: 'abcdefghijk', official: true },
      { site: 'YouTube', type: 'Teaser', key: 'teaser00001', official: true },
      { site: 'YouTube', type: 'Trailer', key: 'fanmade0001', official: false },
      { site: 'YouTube', type: 'Trailer', key: 'official001', official: true },
      { site: 'YouTube', type: 'Trailer', key: 'bad key!', official: true },
    ]
    expect(tmdbTrailer(videos)).toBe('official001')
    expect(tmdbTrailer(videos.filter((v) => JSON.stringify(v).includes('Teaser')))).toBe('teaser00001')
    expect(tmdbTrailer([])).toBeNull()
  })

  it('gives the cast in billing order, up to twelve, only when asked', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    const ref: TitleRef = { id: 'tmdb:movie:9', kind: 'Movie', name: 'Film' }
    const people = Array.from({ length: 15 }, (_, i) => 15 - i).map((n) => ({ name: `P${n}`, character: `R${n}`, order: n, profile_path: `/p${n}.jpg` }))
    s.reply(200, { cast: people })
    const cast = await tmdb.cast(ref)
    expect(cast).toHaveLength(12)
    expect(cast[0]!.name).toBe('P1')
    expect(cast[0]!.role).toBe('R1')
    expect(cast[0]!.photo).toBe('https://image.tmdb.org/t/p/w185/p1.jpg')
    expect(s.take().url.pathname).toBe('/movie/9/credits')
  })

  it('falls back to similar titles when there are no recommendations', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    const ref: TitleRef = { id: 'tmdb:tv:7', kind: 'Series', name: 'Show' }
    s.reply(200, { results: [] })
    s.reply(200, { results: [{ id: 8, name: 'Other', first_air_date: '2020-01-01' }] })
    const similar = await tmdb.similar(ref)
    expect(similar.map((t) => t.id)).toEqual(['tmdb:tv:8'])
    expect([s.take(), s.take()].map((r) => r.url.pathname)).toEqual(['/tv/7/recommendations', '/tv/7/similar'])
  })

  it('carries the release day and original language', async () => {
    const s = fakeServer()
    const tmdb = new Tmdb(() => 'token', BASE)
    s.reply(200, { id: 8, title: 'Le Bossu', imdb_id: 'tt7654321', release_date: '2027-02-03', original_language: 'FR' })
    const d = (await tmdb.detail({ id: 'tmdb:movie:8', kind: 'Movie', name: 'Le Bossu' }, false))!
    expect(d.ref.released).toBe('2027-02-03')
    expect(d.originalLanguage).toBe('fr')
    expect(ownLanguage(d)).toBe('fr')
  })
})

describe('TMDB images', () => {
  it('accepts only plain image paths', () => {
    expect(tmdbImage('/abc.jpg')).toBe('https://image.tmdb.org/t/p/w500/abc.jpg')
    expect(tmdbImage('/../x.jpg')).toBeNull()
    expect(tmdbImage('/abc.gif')).toBeNull()
    expect(tmdbImage('abc.jpg')).toBeNull()
  })
})

describe('TMDB credentials', () => {
  it('sends the short API key as api_key and the read access token as a bearer token', async () => {
    const s = fakeServer()
    const key = '0123456789abcdef0123456789ABCDEF'
    s.reply(200, { success: true })
    await new Tmdb(() => key, BASE).check()
    const short = s.take()
    expect(short.url.searchParams.get('api_key')).toBe(key)
    expect(short.headers.Authorization ?? null).toBeNull()

    s.reply(200, { success: true })
    await new Tmdb(() => 'eyJhbGciOiJIUzI1NiJ9.e30.sig', BASE).check()
    const long = s.take()
    expect(long.url.searchParams.get('api_key')).toBeNull()
    expect(long.headers.Authorization).toBe('Bearer eyJhbGciOiJIUzI1NiJ9.e30.sig')
  })
})
