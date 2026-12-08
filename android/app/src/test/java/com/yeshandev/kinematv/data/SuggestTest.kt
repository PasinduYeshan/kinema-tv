package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Region
import com.yeshandev.kinematv.model.TitleRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestTest {
    private fun t(id: String, name: String, kind: Kind = Kind.Movie) = TitleRef(id, kind, name)

    private val both = listOf(Kind.Series, Kind.Movie)
    private val kinds = mapOf(
        Category.OfGenre(Genre.Crime) to both,
        Category.OfGenre(Genre.Comedy) to both,
        Category.OfGenre(Genre.Drama) to both,
        Category.OfGenre(Genre.SciFi) to both,
        Category.OfGenre(Genre.Reality) to listOf(Kind.Series),
        Category.OfRegion(Region.Korean) to both,
    )

    private fun p(id: String, name: String, kind: Kind = Kind.Movie) = TitleRef(id, kind, name, poster = "https://image.tmdb.org/t/p/w500/$id.jpg")

    @Test
    fun exactThenStartingNamesComeFirstThenShowsAndMoviesTakeTurns() {
        val movies = listOf(p("m1", "El Camino: A Breaking Bad Movie"), p("m2", "Breaking Bad: The Movie"), p("m3", "Bad Boys"))
        val shows = listOf(p("s1", "Breaking Bad", Kind.Series), p("s2", "Breaking Point", Kind.Series))
        // The exact name, then the name that starts with it; the rest keep each provider's order, shows and movies taking turns.
        assertEquals(listOf("s1", "m2", "m1", "s2", "m3"), mergeResults(movies, shows, "breaking bad").map { it.id })
        // A whole-word match ("Le Cri") ranks no higher than the provider put it.
        val cri = mergeResults(listOf(p("m1", "Criminal")), listOf(p("s1", "Le Cri", Kind.Series), p("s2", "Cri Cri", Kind.Series)), "cri")
        assertEquals(listOf("m1", "s2", "s1"), cri.map { it.id })
    }

    @Test
    fun titlesWithoutAPosterAreLeftOutUnlessTheyAreTheNameSearched() {
        val merged = mergeResults(listOf(t("m1", "Le Cri"), t("m2", "Cri"), p("m3", "Criminal")), emptyList(), "cri")
        assertEquals(listOf("m2", "m3"), merged.map { it.id })
        assertEquals(0, matchTier("Breaking Bad", "breaking bad"))
        assertEquals(0, matchTier("The Bear", "bear"))
        assertEquals(1, matchTier("Breaking Bad", "brea"))
        assertEquals(1, matchTier("The Sopranos", "sop"))
        assertEquals(2, matchTier("Better Call Saul", "saul"))
        assertEquals(3, matchTier("Dune", "bad"))
    }

    @Test
    fun aCategoryWordGivesShowsAndMoviesAndAKindWordPicksOne() {
        assertEquals(
            listOf(Suggestion.OfCategory(Category.OfGenre(Genre.Crime), Kind.Series), Suggestion.OfCategory(Category.OfGenre(Genre.Crime), Kind.Movie)),
            categoriesFor("cri", kinds),
        )
        assertEquals(listOf(Suggestion.OfCategory(Category.OfGenre(Genre.Crime), Kind.Movie)), categoriesFor("crime mov", kinds))
        assertEquals(listOf(Suggestion.OfCategory(Category.OfGenre(Genre.Comedy), Kind.Series)), categoriesFor("comedy series", kinds))
        // Reality has only shows.
        assertEquals(listOf(Suggestion.OfCategory(Category.OfGenre(Genre.Reality), Kind.Series)), categoriesFor("reality", kinds))
        // Other words people use.
        assertEquals(Category.OfGenre(Genre.SciFi), categoriesFor("science fic", kinds).first().category)
        assertEquals(Category.OfRegion(Region.Korean), categoriesFor("kdrama", kinds).first().category)
        // "drama" is Drama, not Korean by way of "k-drama".
        assertEquals(setOf(Category.OfGenre(Genre.Drama)), categoriesFor("drama", kinds).map { it.category }.toSet())
        assertTrue(categoriesFor("c", kinds).isEmpty())
        assertTrue(categoriesFor("dune", kinds).isEmpty())
    }

    @Test
    fun beforeTypingTheRecentSearchesAndWhileTypingRecentCategoriesPeopleThenTitles() {
        val recent = listOf("criminal", "the bear", "crime")
        assertEquals(recent.map { Suggestion.Recent(it) }, suggestions("", recent, kinds, emptyList(), emptyList()))

        val person = Category.Person(1, "Cristin Milioti")
        val titles = listOf(t("s1", "Criminal Minds", Kind.Series), t("m1", "Dune"), t("m2", "Crimson Peak"), t("m3", "Critters"), t("m4", "Crisis"))
        val list = suggestions("cri", recent, kinds, titles, listOf(person, Category.Person(2, "Someone Else")))
        assertEquals(
            listOf(
                Suggestion.Recent("criminal"),
                Suggestion.Recent("crime"),
                Suggestion.OfCategory(Category.OfGenre(Genre.Crime), Kind.Series),
                Suggestion.OfCategory(Category.OfGenre(Genre.Crime), Kind.Movie),
                Suggestion.Person(person),
                Suggestion.Title(titles[0]),
                Suggestion.Title(titles[2]),
                Suggestion.Title(titles[3]),
            ),
            list,
        )
        // The query itself isn't suggested back.
        assertTrue(suggestions("crime", recent, kinds, emptyList(), emptyList()).none { it == Suggestion.Recent("crime") })
    }
}
