// Port of android/.../data/TasteTest.kt.
import { type GenreRow, genreRowTitle, genreRows } from '../../src/data/taste'
import { emptyLibrary, type LibraryData } from '../../src/data/library'
import { type Genre, type TitleRef, Genres } from '../../src/model/models'

const watched = (...titles: [TitleRef, Genre[]][]): LibraryData => ({
  ...emptyLibrary(),
  history: titles.map(([title], i) => ({ title, at: 1000 - i })),
  genres: Object.fromEntries(titles.map(([title, g]) => [title.id, g.map((x) => x.name)])),
})

const row = (genre: Genre, kind: GenreRow['kind']): GenreRow => ({ genre, kind })

describe('Taste', () => {
  it('without history crime shows and comedy movies', () => {
    expect(genreRows(emptyLibrary())).toEqual([row(Genres.Crime, 'Series'), row(Genres.Comedy, 'Movie')])
    expect(genreRowTitle(row(Genres.Crime, 'Series'))).toBe('Crime shows')
  })

  it('most watched genres lately with drama counting less', () => {
    const data = watched(
      [{ id: 'a', kind: 'Series', name: 'A' }, [Genres.Drama, Genres.Mystery]],
      [{ id: 'b', kind: 'Series', name: 'B' }, [Genres.Drama, Genres.Mystery]],
      [{ id: 'c', kind: 'Movie', name: 'C' }, [Genres.Drama, Genres.Action]],
      // Thriller has no TV row, so a thriller show adds nothing.
      [{ id: 'd', kind: 'Series', name: 'D' }, [Genres.Thriller]],
    )
    expect(genreRows(data)).toEqual([row(Genres.Mystery, 'Series'), row(Genres.Action, 'Movie')])
  })

  it('one genre filled up with a default that is not the same genre', () => {
    const data = watched([{ id: 'a', kind: 'Series', name: 'A' }, [Genres.Crime]])
    expect(genreRows(data)).toEqual([row(Genres.Crime, 'Series'), row(Genres.Comedy, 'Movie')])
  })
})
