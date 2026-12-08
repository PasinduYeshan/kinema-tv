package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import org.junit.Assert.assertEquals
import org.junit.Test

class TasteTest {
    private fun watched(vararg titles: Pair<TitleRef, List<Genre>>) = LibraryData(
        history = titles.mapIndexed { i, (t, _) -> HistoryEntry(t, at = 1000L - i) },
        genres = titles.associate { (t, g) -> t.id to g.map { it.name } },
    )

    @Test
    fun withoutHistoryCrimeShowsAndComedyMovies() {
        assertEquals(listOf(GenreRow(Genre.Crime, Kind.Series), GenreRow(Genre.Comedy, Kind.Movie)), LibraryData().genreRows())
        assertEquals("Crime shows", GenreRow(Genre.Crime, Kind.Series).title)
    }

    @Test
    fun mostWatchedGenresLatelyWithDramaCountingLess() {
        val data = watched(
            TitleRef("a", Kind.Series, "A") to listOf(Genre.Drama, Genre.Mystery),
            TitleRef("b", Kind.Series, "B") to listOf(Genre.Drama, Genre.Mystery),
            TitleRef("c", Kind.Movie, "C") to listOf(Genre.Drama, Genre.Action),
            // Thriller has no TV row, so a thriller show adds nothing.
            TitleRef("d", Kind.Series, "D") to listOf(Genre.Thriller),
        )
        assertEquals(listOf(GenreRow(Genre.Mystery, Kind.Series), GenreRow(Genre.Action, Kind.Movie)), data.genreRows())
    }

    @Test
    fun oneGenreFilledUpWithADefaultThatIsNotTheSameGenre() {
        val data = watched(TitleRef("a", Kind.Series, "A") to listOf(Genre.Crime))
        assertEquals(listOf(GenreRow(Genre.Crime, Kind.Series), GenreRow(Genre.Comedy, Kind.Movie)), data.genreRows())
    }
}
