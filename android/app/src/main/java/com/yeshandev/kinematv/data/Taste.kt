package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef

/** A genre row on Home: the genre and whether it lists shows or movies. */
data class GenreRow(val genre: Genre, val kind: Kind) {
    val title: String get() = "${genre.label} ${if (kind == Kind.Movie) "movies" else "shows"}"
}

/** The titles in the history, newest first, each once. */
fun LibraryData.historyTitles(limit: Int = 12): List<TitleRef> =
    history.asSequence().map { it.title }.distinctBy { it.id }.take(limit).toList()

/**
 * Home's two genre rows: the genres most watched lately, a newer title counting
 * for more. Drama counts for less, since most titles are dramas. Without enough
 * history the rows are Crime shows and Comedy movies.
 */
fun LibraryData.genreRows(count: Int = 2): List<GenreRow> {
    val scores = HashMap<GenreRow, Double>()
    historyTitles().forEachIndexed { i, title ->
        val weight = 1.0 / (1 + i * 0.25)
        genres[title.id].orEmpty().mapNotNull { name -> Genre.entries.firstOrNull { it.name == name } }
            // Only genres the provider has rows for.
            .filter { it in Genre.rows(title.kind) }
            .forEach { g -> scores.merge(GenreRow(g, title.kind), weight * if (g == Genre.Drama) 0.3 else 1.0, Double::plus) }
    }
    val picked = scores.entries.sortedByDescending { it.value }.map { it.key }
        .fold(mutableListOf<GenreRow>()) { acc, row -> if (acc.none { it.genre == row.genre }) acc += row; acc }
    return (picked + DEFAULT_ROWS).distinctBy { it.genre }.take(count)
}

private val DEFAULT_ROWS = listOf(GenreRow(Genre.Crime, Kind.Series), GenreRow(Genre.Comedy, Kind.Movie), GenreRow(Genre.Action, Kind.Movie))
