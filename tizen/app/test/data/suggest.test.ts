// Port of android/.../data/SuggestTest.kt.
import { categoriesFor, matchTier, mergeResults, suggestions, type PersonCategory, type Suggestion } from '../../src/data/suggest'
import { type Category, type Kind, type TitleRef, Genres, Regions } from '../../src/model/models'

const t = (id: string, name: string, kind: Kind = 'Movie'): TitleRef => ({ id, kind, name })
const p = (id: string, name: string, kind: Kind = 'Movie'): TitleRef => ({ id, kind, name, poster: `https://image.tmdb.org/t/p/w500/${id}.jpg` })

const genre = (g: keyof typeof Genres): Category => ({ type: 'OfGenre', genre: Genres[g] })
const region = (r: keyof typeof Regions): Category => ({ type: 'OfRegion', region: Regions[r] })
const ofCategory = (category: Category, kind: Kind): Suggestion => ({ type: 'OfCategory', category, kind })
const recentOf = (text: string): Suggestion => ({ type: 'Recent', text })

const both: Kind[] = ['Series', 'Movie']
const kinds = new Map<Category, Kind[]>([
  [genre('Crime'), both],
  [genre('Comedy'), both],
  [genre('Drama'), both],
  [genre('SciFi'), both],
  [genre('Reality'), ['Series']],
  [region('Korean'), both],
])

describe('Suggest', () => {
  it('exact then starting names come first, then shows and movies take turns', () => {
    const movies = [p('m1', 'El Camino: A Breaking Bad Movie'), p('m2', 'Breaking Bad: The Movie'), p('m3', 'Bad Boys')]
    const shows = [p('s1', 'Breaking Bad', 'Series'), p('s2', 'Breaking Point', 'Series')]
    // The exact name, then the name that starts with it; the rest keep each provider's order, shows and movies taking turns.
    expect(mergeResults(movies, shows, 'breaking bad').map((x) => x.id)).toEqual(['s1', 'm2', 'm1', 's2', 'm3'])
    // A whole-word match ("Le Cri") ranks no higher than the provider put it.
    const cri = mergeResults([p('m1', 'Criminal')], [p('s1', 'Le Cri', 'Series'), p('s2', 'Cri Cri', 'Series')], 'cri')
    expect(cri.map((x) => x.id)).toEqual(['m1', 's2', 's1'])
  })

  it('titles without a poster are left out unless they are the name searched', () => {
    const merged = mergeResults([t('m1', 'Le Cri'), t('m2', 'Cri'), p('m3', 'Criminal')], [], 'cri')
    expect(merged.map((x) => x.id)).toEqual(['m2', 'm3'])
    expect(matchTier('Breaking Bad', 'breaking bad')).toBe(0)
    expect(matchTier('The Bear', 'bear')).toBe(0)
    expect(matchTier('Breaking Bad', 'brea')).toBe(1)
    expect(matchTier('The Sopranos', 'sop')).toBe(1)
    expect(matchTier('Better Call Saul', 'saul')).toBe(2)
    expect(matchTier('Dune', 'bad')).toBe(3)
  })

  it('a category word gives shows and movies and a kind word picks one', () => {
    expect(categoriesFor('cri', kinds)).toEqual([ofCategory(genre('Crime'), 'Series'), ofCategory(genre('Crime'), 'Movie')])
    expect(categoriesFor('crime mov', kinds)).toEqual([ofCategory(genre('Crime'), 'Movie')])
    expect(categoriesFor('comedy series', kinds)).toEqual([ofCategory(genre('Comedy'), 'Series')])
    // Reality has only shows.
    expect(categoriesFor('reality', kinds)).toEqual([ofCategory(genre('Reality'), 'Series')])
    // Other words people use.
    expect(categoriesFor('science fic', kinds)[0]?.category).toEqual(genre('SciFi'))
    expect(categoriesFor('kdrama', kinds)[0]?.category).toEqual(region('Korean'))
    // "drama" is Drama, not Korean by way of "k-drama".
    expect(categoriesFor('drama', kinds).map((s) => s.category)).toEqual([genre('Drama'), genre('Drama')])
    expect(categoriesFor('c', kinds)).toEqual([])
    expect(categoriesFor('dune', kinds)).toEqual([])
  })

  it('before typing the recent searches, and while typing recent, categories, people, then titles', () => {
    const recent = ['criminal', 'the bear', 'crime']
    expect(suggestions('', recent, kinds, [], [])).toEqual(recent.map(recentOf))

    const person: PersonCategory = { type: 'Person', id: 1, name: 'Cristin Milioti' }
    const titles = [t('s1', 'Criminal Minds', 'Series'), t('m1', 'Dune'), t('m2', 'Crimson Peak'), t('m3', 'Critters'), t('m4', 'Crisis')]
    const list = suggestions('cri', recent, kinds, titles, [person, { type: 'Person', id: 2, name: 'Someone Else' }])
    expect(list).toEqual([
      recentOf('criminal'),
      recentOf('crime'),
      ofCategory(genre('Crime'), 'Series'),
      ofCategory(genre('Crime'), 'Movie'),
      { type: 'Person', person },
      { type: 'Title', ref: titles[0] },
      { type: 'Title', ref: titles[2] },
      { type: 'Title', ref: titles[3] },
    ])
    // The query itself isn't suggested back.
    expect(suggestions('crime', recent, kinds, [], [])).not.toContainEqual(recentOf('crime'))
  })
})
