package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Region
import com.yeshandev.kinematv.model.TitleRef

/** One line in the list under the search keyboard. */
sealed class Suggestion {
    /** A search that led somewhere before; picking it searches it again. */
    data class Recent(val text: String) : Suggestion()

    /** A category's shows or movies; opens its page. */
    data class OfCategory(val category: Category, val kind: Kind) : Suggestion()

    data class Title(val ref: TitleRef) : Suggestion()

    /** A person's titles; opens their page. */
    data class Person(val person: Category.Person) : Suggestion()
}

private val SPACES = Regex("\\s+")

private fun norm(s: String) = s.trim().lowercase().replace(SPACES, " ")

private fun words(s: String) = norm(s).split(' ', '-', ':', '&').filter { it.isNotEmpty() }

/** Other words people type for a category. */
private val ALIASES: Map<Category, List<String>> = mapOf(
    Category.OfGenre(Genre.SciFi) to listOf("scifi", "science fiction", "sci fi"),
    Category.OfGenre(Genre.Family) to listOf("kids", "children"),
    Category.OfGenre(Genre.Animation) to listOf("cartoon", "animated"),
    Category.OfGenre(Genre.Documentary) to listOf("documentaries", "docs"),
    Category.OfGenre(Genre.Comedy) to listOf("comedies", "funny"),
    Category.OfGenre(Genre.Romance) to listOf("romantic", "love"),
    Category.OfGenre(Genre.Horror) to listOf("scary"),
    Category.OfRegion(Region.Korean) to listOf("k-drama", "kdrama", "korea"),
    Category.OfRegion(Region.Indian) to listOf("bollywood", "india", "hindi", "tamil", "telugu", "malayalam"),
    Category.OfRegion(Region.Anime) to listOf("japanese"),
)

private val MOVIE_WORDS = setOf("movie", "movies", "film", "films")
private val SHOW_WORDS = setOf("show", "shows", "series", "tv")

/** How well [name] matches [query]: 0 the same, 1 starts with it, 2 a word starts with it, 3 anything else. */
fun matchTier(name: String, query: String): Int {
    val n = norm(name)
    val q = norm(query)
    if (q.isEmpty()) return 3
    return when {
        n == q || n.removePrefix("the ") == q -> 0
        n.startsWith(q) || n.removePrefix("the ").startsWith(q) -> 1
        words(n).any { it.startsWith(q) } -> 2
        else -> 3
    }
}

/**
 * Movies and shows as one list, best match first: names that are the query, then
 * names that start with it, then the rest; within each, each provider's own order
 * (which counts popularity), shows and movies taking turns. A title with no poster
 * is left out unless it is the very name searched for: those are mostly obscure.
 */
fun mergeResults(movies: List<TitleRef>, shows: List<TitleRef>, query: String): List<TitleRef> {
    val ranked = movies.mapIndexed { i, t -> Triple(t, i, 1) } + shows.mapIndexed { i, t -> Triple(t, i, 0) }
    return ranked
        .map { Triple(it, matchTier(it.first.name, query).coerceAtMost(2), it.first) }
        .filter { (_, tier, t) -> t.poster != null || tier == 0 }
        .sortedWith(compareBy({ it.second }, { it.first.second }, { it.first.third }))
        .map { it.third }
        .distinctBy { it.id }
}

/**
 * The categories [query] names, with the kinds it asks for: "crime" gives Crime
 * shows and movies, "crime mov" Crime movies only. [kinds] gives what each can list.
 */
fun categoriesFor(query: String, kinds: Map<Category, List<Kind>>): List<Suggestion.OfCategory> {
    val all = words(query)
    if (all.isEmpty()) return emptyList()
    // A last word that is the start of "movies" or "shows" (three letters at least) picks the kind.
    val last = all.last()
    val pick = when {
        all.size > 1 && last.length >= 3 && MOVIE_WORDS.any { it.startsWith(last) } -> Kind.Movie
        all.size > 1 && last.length >= 2 && SHOW_WORDS.any { it.startsWith(last) } -> Kind.Series
        else -> null
    }
    val rest = (if (pick != null) all.dropLast(1) else all).joinToString(" ")
    if (rest.length < 2) return emptyList()
    return kinds.keys.filter { c ->
        // Any word of the name itself, but only the start of an alias ("drama" isn't Korean for "k-drama").
        (listOf(c.label) + ALIASES[c].orEmpty()).any { norm(it).startsWith(rest) } ||
            (rest.length >= 3 && words(c.label).any { it.startsWith(rest) })
    }.flatMap { c -> kinds[c].orEmpty().filter { pick == null || it == pick }.map { Suggestion.OfCategory(c, it) } }
}

/**
 * The list under the keyboard. Before typing: the recent searches. While typing: matching
 * recent searches, then categories and people (which the results beside it can't show),
 * then the best titles.
 */
fun suggestions(
    query: String,
    recent: List<String>,
    kinds: Map<Category, List<Kind>>,
    titles: List<TitleRef>,
    people: List<Category.Person>,
    max: Int = 8,
): List<Suggestion> {
    val q = norm(query)
    if (q.length < 2) return recent.take(max).map { Suggestion.Recent(it) }
    val past = recent.filter { norm(it) != q && norm(it).startsWith(q) }.take(2).map { Suggestion.Recent(it) }
    val categories = categoriesFor(query, kinds).take(2)
    val named = people.filter { matchTier(it.name, query) <= 2 }.take(2).map { Suggestion.Person(it) }
    val best = titles.filter { matchTier(it.name, query) <= 2 }.take(3).map { Suggestion.Title(it) }
    return (past + categories + named + best).take(max)
}
