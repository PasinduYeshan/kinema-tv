// Port of MergeDetailTest.kt, plus Catalog's provider order, caches and loads.
import { Catalog, genreRowsFor, mergeDetail, type Person, type TmdbExtras } from '../../src/data/catalog'
import { ProviderError } from '../../src/data/http'
import { DEFAULT_PREFS, type MetadataProvider, type Prefs } from '../../src/data/settings'
import {
  Genres,
  Regions,
  type CastMember,
  type Category,
  type EpisodeInfo,
  type Genre,
  type Kind,
  type Listing,
  type Page,
  type Sort,
  type TitleDetail,
  type TitleRef,
} from '../../src/model/models'

const ref: TitleRef = { id: 'tt1234567', kind: 'Series', name: 'Show' }
const ep = (s: number, e: number): EpisodeInfo => ({ season: s, episode: e, title: `E${e}` })
const detailOf = (sources: string[], more: Partial<TitleDetail> = {}): TitleDetail => ({ ref, genres: [], episodes: [], sources, ...more })

/** A provider that answers from memory; [splitEpisodes] mimics TMDB, which loads them separately. */
class Fake implements TmdbExtras {
  readonly calls: string[] = []
  active = true
  rows: TitleRef[] = []
  offered: Listing[] = []
  sortsFor: (c: Category, k: Kind) => Sort[] = () => []
  personList: Person[] = []
  castList: CastMember[] = []
  /** Holds detail answers until released, to watch a load in progress. */
  gate: Promise<void> | null = null

  constructor(
    readonly name: string,
    public answer: TitleDetail | null,
    private readonly splitEpisodes = false,
    private readonly fails = false,
  ) {}

  get seasonsSeparately(): boolean {
    return this.splitEpisodes
  }

  async popular(kind: Kind, page = 1): Promise<TitleRef[]> {
    this.calls.push(`popular(${kind},${page})`)
    return this.rows
  }
  async genre(kind: Kind, genre: Genre): Promise<TitleRef[]> {
    this.calls.push(`genre(${kind},${genre.name})`)
    return this.rows
  }
  async search(kind: Kind, query: string): Promise<TitleRef[]> {
    this.calls.push(`search(${kind},${query})`)
    return this.rows.filter((t) => t.kind === kind)
  }
  offers(listing: Listing): boolean {
    return this.offered.includes(listing)
  }
  async listing(kind: Kind, listing: Listing): Promise<TitleRef[]> {
    this.calls.push(`listing(${kind},${listing})`)
    return this.rows
  }
  sorts(category: Category, kind: Kind): Sort[] {
    return this.sortsFor(category, kind)
  }
  async browse(_c: Category, kind: Kind, sort: Sort, page: number): Promise<Page> {
    this.calls.push(`browse(${kind},${sort},${page})`)
    return { items: this.rows, more: true }
  }
  async detail(_ref: TitleRef, episodes = true): Promise<TitleDetail | null> {
    this.calls.push(`detail(episodes=${episodes})`)
    if (this.gate) await this.gate
    if (this.fails) throw ProviderError.network()
    const d = this.answer
    if (!d) return null
    return this.splitEpisodes && !episodes ? { ...d, episodes: [] } : d
  }
  async episodes(_ref: TitleRef, seasons?: ReadonlySet<number> | null): Promise<EpisodeInfo[]> {
    const all = this.answer?.episodes ?? []
    if (seasons == null) {
      this.calls.push('episodes')
      return all
    }
    this.calls.push(`episodes([${[...seasons].join(', ')}])`)
    return all.filter((e) => seasons.has(e.season))
  }
  async check(): Promise<void> {
    this.calls.push('check')
  }
  async people(query: string): Promise<Person[]> {
    this.calls.push(`people(${query})`)
    return this.personList
  }
  async cast(): Promise<CastMember[]> {
    this.calls.push('cast')
    return this.castList
  }
  async similar(): Promise<TitleRef[]> {
    this.calls.push('similar')
    return this.rows
  }
}

describe('mergeDetail', () => {
  it('Cinemeta alone gives its page first and needs no more requests', async () => {
    const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta'], { description: 'story', episodes: [ep(1, 1)] }))
    const firsts: TitleDetail[] = []
    const d = await mergeDetail([cinemeta], ref, 'Cinemeta', { first: (x) => firsts.push(x) })
    expect(firsts).toHaveLength(1)
    expect(d.episodes).toEqual([ep(1, 1)])
    expect(d.sources).toEqual(['Cinemeta'])
    expect(cinemeta.calls).toEqual(['detail(episodes=false)'])
  })

  it("TMDB fills missing fields without loading its seasons when Cinemeta has episodes", async () => {
    const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta'], { episodes: [ep(1, 1)] }))
    const tmdb = new Fake('TMDB', detailOf(['TMDB'], { background: 'b.jpg', rating: 'TMDB 8.0', episodes: [ep(1, 1), ep(1, 2)] }), true)
    const d = await mergeDetail([cinemeta, tmdb], ref, 'Cinemeta')
    expect(d.background).toBe('b.jpg')
    expect(d.rating).toBe('TMDB 8.0')
    expect(d.episodes).toEqual([ep(1, 1)])
    expect(d.sources).toEqual(['Cinemeta', 'TMDB'])
    expect(tmdb.calls).toEqual(['detail(episodes=false)'])
  })

  it('TMDB first shows its page before episodes and keeps its own episodes', async () => {
    const tmdb = new Fake('TMDB', detailOf(['TMDB'], { episodes: [ep(1, 1), ep(1, 2)] }), true)
    const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta'], { episodes: [ep(1, 1)] }))
    let first: TitleDetail | null = null
    const d = await mergeDetail([tmdb, cinemeta], ref, 'TMDB', { first: (x) => (first = x) })
    expect(first!.episodes).toEqual([])
    expect(d.episodes).toEqual([ep(1, 1), ep(1, 2)])
    expect(tmdb.calls).toEqual(['detail(episodes=false)', 'episodes'])
  })

  it('asking for one season loads only that season', async () => {
    const tmdb = new Fake('TMDB', detailOf(['TMDB'], { episodes: [ep(1, 1), ep(2, 1), ep(2, 2), ep(3, 1)] }), true)
    const d = await mergeDetail([tmdb], ref, 'TMDB', { seasons: new Set([2]) })
    expect(d.episodes).toEqual([ep(2, 1), ep(2, 2)])
    expect(tmdb.calls).toEqual(['detail(episodes=false)', 'episodes([2])'])
  })

  it('a failing primary falls back to the next provider', async () => {
    const tmdb = new Fake('TMDB', null, false, true)
    const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta'], { episodes: [ep(1, 1)] }))
    const d = await mergeDetail([tmdb, cinemeta], ref, 'TMDB')
    expect(d.sources).toEqual(['Cinemeta'])
    expect(d.episodes).toEqual([ep(1, 1)])
    expect(d.background ?? null).toBeNull()
  })

  it('no provider knowing the title is an error', async () => {
    const e = await mergeDetail([new Fake('Cinemeta', null)], ref, 'Cinemeta').catch((x: unknown) => x)
    expect(e).toBeInstanceOf(ProviderError)
    expect((e as ProviderError).kind).toBe('Service')
  })

  it('skips an enricher that names another IMDb title', async () => {
    const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta']))
    const other = new Fake('TMDB', { ...detailOf(['TMDB'], { background: 'b.jpg' }), ref: { ...ref, id: 'tt7654321' } })
    const d = await mergeDetail([cinemeta, other], ref, 'Cinemeta')
    expect(d.background ?? null).toBeNull()
    expect(d.sources).toEqual(['Cinemeta'])
  })
})

/** A catalog over fakes, with TMDB on or off and a clock the test moves. */
function setup(order: MetadataProvider[] = ['Cinemeta', 'Tmdb'], tmdbOn = false) {
  const cinemeta = new Fake('Cinemeta', detailOf(['Cinemeta'], { genres: ['Crime', 'Drama', 'Western'], episodes: [ep(1, 1)] }))
  cinemeta.sortsFor = (c, k) => (c.type !== 'OfGenre' || (c.genre === Genres.Reality && k === 'Movie') ? [] : ['Popular'])
  const tmdb = new Fake('TMDB', detailOf(['TMDB'], { episodes: [ep(1, 1), ep(1, 2), ep(2, 1), ep(3, 1)] }), true)
  tmdb.active = tmdbOn
  tmdb.offered = ['Trending', 'TopRated']
  tmdb.sortsFor = (c) => (c.type === 'Person' ? ['Popular'] : ['Popular', 'TopRated', 'Newest'])
  let prefs: Prefs = { ...DEFAULT_PREFS, providers: order }
  let clock = 0
  const catalog = new Catalog(() => prefs, () => null, { cinemeta, tmdb, now: () => clock })
  return {
    catalog,
    cinemeta,
    tmdb,
    tick: (ms: number) => (clock += ms),
    order: (o: MetadataProvider[]) => (prefs = { ...prefs, providers: o }),
  }
}

const title = (id: string, kind: Kind = 'Movie', released?: string): TitleRef => ({ id, kind, name: id, released })

describe('Catalog', () => {
  it('builds with no arguments, on Cinemeta alone', () => {
    const c = new Catalog()
    expect(c.primaryName).toBe('Cinemeta')
    expect(c.extrasActive).toBe(false)
  })

  it('reads the order from Settings and skips inactive providers', () => {
    const t = setup(['Tmdb', 'Cinemeta'])
    expect(t.catalog.primaryName).toBe('Cinemeta')
    t.tmdb.active = true
    expect(t.catalog.primaryName).toBe('TMDB')
    t.order(['Cinemeta', 'Tmdb'])
    expect(t.catalog.primaryName).toBe('Cinemeta')
    expect(new Catalog({ state: { ...DEFAULT_PREFS, providers: ['Tmdb', 'Cinemeta'] } }, () => ' tok ').primaryName).toBe('TMDB')
  })

  it('rows come from the primary, keep only titles that are out, and are cached for 30 minutes', async () => {
    const t = setup(['Tmdb', 'Cinemeta'], true)
    t.tmdb.rows = [title('tt0000001', 'Movie', '2000-01-01'), title('tt0000002', 'Movie', '2999-01-01')]
    expect(t.catalog.cachedRow('Movie')).toBeNull()
    expect((await t.catalog.row('Movie')).map((x) => x.id)).toEqual(['tt0000001'])
    await t.catalog.row('Movie')
    await t.catalog.row('Movie', Genres.Crime)
    expect(t.tmdb.calls).toEqual(['popular(Movie,1)', 'genre(Movie,Crime)'])
    expect(t.catalog.cachedRow('Movie')).toHaveLength(1)
    // Another primary has its own rows.
    t.order(['Cinemeta', 'Tmdb'])
    expect(t.catalog.cachedRow('Movie')).toBeNull()
    t.order(['Tmdb', 'Cinemeta'])
    t.tick(30 * 60 * 1000)
    expect(t.catalog.cachedRow('Movie')).toBeNull()
  })

  it('listings come from the first active provider that offers them', async () => {
    const t = setup()
    expect(t.catalog.listingSource('Trending')).toBeNull()
    expect(await t.catalog.listing('Series', 'Trending')).toEqual([])
    t.tmdb.active = true
    t.tmdb.rows = [title('tt0000003', 'Series')]
    expect(t.catalog.listingSource('Trending')).toBe('TMDB')
    expect(await t.catalog.listing('Series', 'Trending')).toEqual(t.tmdb.rows)
    expect(t.catalog.cachedListing('Series', 'Trending')).toEqual(t.tmdb.rows)
    await t.catalog.listing('Series', 'Trending')
    expect(t.tmdb.calls).toEqual(['listing(Series,Trending)'])
  })

  it('categories, kinds and sorts follow what the active providers can list', () => {
    const t = setup()
    const reality: Category = { type: 'OfGenre', genre: Genres.Reality }
    const anime: Category = { type: 'OfRegion', region: Regions.Anime }
    const crime: Category = { type: 'OfGenre', genre: Genres.Crime }
    expect(t.catalog.kinds(reality)).toEqual(['Series'])
    expect(t.catalog.kinds(anime)).toEqual([])
    expect(t.catalog.sorts(crime, 'Movie')).toEqual(['Popular'])
    expect(t.catalog.categories().every((c) => c.type === 'OfGenre')).toBe(true)
    t.tmdb.active = true
    // Cinemeta stays primary but TMDB lists what it can't.
    expect(t.catalog.sorts(crime, 'Movie')).toEqual(['Popular'])
    expect(t.catalog.kinds(anime)).toEqual(['Series', 'Movie'])
    expect(t.catalog.categories().some((c) => c.type === 'OfRegion')).toBe(true)
  })

  it('browse asks the provider that has the sort and caches the page', async () => {
    const t = setup(['Cinemeta', 'Tmdb'], true)
    const crime: Category = { type: 'OfGenre', genre: Genres.Crime }
    t.tmdb.rows = [title('tt0000004')]
    t.cinemeta.rows = [title('tt0000005')]
    expect((await t.catalog.browse(crime, 'Movie', 'TopRated', 1)).items).toEqual(t.tmdb.rows)
    expect((await t.catalog.browse(crime, 'Movie', 'Popular', 1)).items).toEqual(t.cinemeta.rows)
    expect(t.catalog.cachedPage(crime, 'Movie', 'TopRated', 1)?.items).toEqual(t.tmdb.rows)
    expect(await t.catalog.browse({ type: 'OfRegion', region: Regions.Korean }, 'Movie', 'Popular', 1)).toEqual({ items: t.tmdb.rows, more: true })
    t.tmdb.active = false
    expect(await t.catalog.browse(crime, 'Movie', 'TopRated', 1)).toEqual({ items: [], more: false })
  })

  it('search runs on the primary and is cached by query', async () => {
    const t = setup()
    t.cinemeta.rows = [title('tt0000006', 'Movie', '2999-01-01'), title('tt0000007', 'Series')]
    const [movies, series] = await t.catalog.search('Heat')
    expect(movies.map((x) => x.id)).toEqual(['tt0000006'])
    expect(series.map((x) => x.id)).toEqual(['tt0000007'])
    expect(t.catalog.cachedSearch(' heat ')).toEqual([movies, series])
    await t.catalog.search('HEAT')
    expect(t.cinemeta.calls).toEqual(['search(Movie,Heat)', 'search(Series,Heat)'])
    t.tick(10 * 60 * 1000)
    expect(t.catalog.cachedSearch('heat')).toBeNull()
  })

  it('people, cast and similar come from TMDB only, and are cached', async () => {
    const t = setup()
    expect(await t.catalog.people('nolan')).toEqual([])
    expect(t.tmdb.calls).toEqual([])
    t.tmdb.active = true
    t.tmdb.personList = [{ type: 'Person', id: 1, name: 'Christopher Nolan' }]
    t.tmdb.castList = [{ name: 'A' }]
    expect(await t.catalog.people('Nolan')).toEqual(t.tmdb.personList)
    await t.catalog.people(' nolan')
    expect(await t.catalog.cast(ref)).toEqual(t.tmdb.castList)
    await t.catalog.cast(ref)
    await t.catalog.similar(ref)
    await t.catalog.similar(ref)
    await t.catalog.checkTmdb()
    expect(t.tmdb.calls).toEqual(['people(Nolan)', 'cast', 'similar', 'check'])
  })

  it('one load per title, shared, with the primary answer known before the merge', async () => {
    const t = setup(['Cinemeta', 'Tmdb'], true)
    let release = () => undefined as void
    t.tmdb.gate = new Promise<void>((r) => (release = r))
    const updates: TitleDetail[] = []
    const stop = t.catalog.onDetail(ref, (d) => updates.push(d))
    const a = t.catalog.detail(ref)
    const b = t.catalog.detail(ref)
    t.catalog.prefetch(ref)
    await vi.waitFor(() => expect(updates).toHaveLength(1))
    expect(updates[0]!.sources).toEqual(['Cinemeta'])
    expect(t.catalog.knownDetail(ref)?.sources).toEqual(['Cinemeta'])
    expect(t.catalog.hasDetail(ref)).toBe(false)
    release()
    const [da, db] = await Promise.all([a, b])
    expect(da).toBe(db)
    expect(da.sources).toEqual(['Cinemeta', 'TMDB'])
    expect(updates.map((d) => d.sources)).toEqual([['Cinemeta'], ['Cinemeta', 'TMDB']])
    expect(t.cinemeta.calls).toEqual(['detail(episodes=false)'])
    expect(t.catalog.hasDetail(ref)).toBe(true)
    stop()
    const later: TitleDetail[] = []
    t.catalog.onDetail(ref, (d) => later.push(d))
    expect(later).toEqual([da])
  })

  it('an aborted wait leaves the load running for the others', async () => {
    const t = setup()
    let release = () => undefined as void
    t.cinemeta.gate = new Promise<void>((r) => (release = r))
    const abort = new AbortController()
    const waiting = t.catalog.detail(ref, abort.signal)
    const other = t.catalog.detail(ref)
    abort.abort()
    await expect(waiting).rejects.toBeDefined()
    release()
    expect((await other).sources).toEqual(['Cinemeta'])
  })

  it('onDetail reports a title no provider knows', async () => {
    const t = setup()
    t.cinemeta.answer = null
    const errors: unknown[] = []
    const updates: TitleDetail[] = []
    t.catalog.onDetail(ref, (d) => updates.push(d), (e) => errors.push(e))
    await vi.waitFor(() => expect(errors).toHaveLength(1))
    expect(updates).toEqual([])
  })

  it('around loads one season, and the next when the episode ends its season', async () => {
    const t = setup(['Tmdb', 'Cinemeta'], true)
    const d = await t.catalog.around(ref, 1, 2)
    expect(d.episodes).toEqual([ep(1, 1), ep(1, 2), ep(2, 1)])
    expect(t.tmdb.calls).toEqual(['detail(episodes=false)', 'episodes([1])', 'episodes([2])'])
    // Season 2 is in already; its last episode asks for season 3 only.
    const more = await t.catalog.around(ref, 2, 1)
    expect(more.episodes).toEqual([ep(1, 1), ep(1, 2), ep(2, 1), ep(3, 1)])
    expect(t.tmdb.calls.slice(3)).toEqual(['episodes([3])'])
    expect(t.catalog.hasDetail(ref)).toBe(false)
  })

  it('around loads the whole title from a provider that sends every episode', async () => {
    const t = setup()
    const d = await t.catalog.around(ref, 1, 1)
    expect(d.episodes).toEqual([ep(1, 1)])
    expect(t.catalog.hasDetail(ref)).toBe(true)
    const done: TitleDetail[] = []
    t.catalog.prefetchAround(ref, 1, 1, (x) => done.push(x))
    expect(done).toEqual([])
  })

  it('genresOf keeps our genres of a title, from the loaded page when there is one', async () => {
    const t = setup()
    expect(await t.catalog.genresOf(ref)).toEqual([Genres.Crime, Genres.Drama])
    expect(t.cinemeta.calls).toEqual(['detail(episodes=false)'])
    await t.catalog.detail(ref)
    t.cinemeta.calls.length = 0
    expect(await t.catalog.genresOf(ref)).toEqual([Genres.Crime, Genres.Drama])
    expect(t.cinemeta.calls).toEqual([])
  })

  it('genre rows per kind', () => {
    expect(genreRowsFor('Movie')).toContain(Genres.Thriller)
    expect(genreRowsFor('Series')).toContain(Genres.Reality)
    expect(genreRowsFor('Movie')).not.toContain(Genres.Reality)
  })
})
