package com.yeshandev.kinematv.model

import kotlinx.serialization.Serializable

enum class Kind { Movie, Series }

/**
 * A browse row by genre. Each provider names genres differently: Cinemeta uses
 * IMDb genre names, TMDB numeric IDs that differ for movies and TV.
 */
enum class Genre(val label: String, val cinemeta: String, val tmdbMovie: Int?, val tmdbTv: Int?) {
    Action("Action", "Action", 28, 10759),
    Comedy("Comedy", "Comedy", 35, 35),
    Drama("Drama", "Drama", 18, 18),
    Crime("Crime", "Crime", 80, 80),
    Thriller("Thriller", "Thriller", 53, null),
    SciFi("Sci-fi", "Sci-Fi", 878, 10765),
    Horror("Horror", "Horror", 27, null),
    Mystery("Mystery", "Mystery", 9648, 9648),
    Animation("Animation", "Animation", 16, 16),
    Romance("Romance", "Romance", 10749, null),
    Family("Family", "Family", 10751, 10751),
    Documentary("Documentary", "Documentary", 99, 99),
    Reality("Reality", "Reality-TV", null, 10764),
    ;

    companion object {
        /** Rows on the Movies and Shows tabs, in order. */
        fun rows(kind: Kind): List<Genre> = when (kind) {
            Kind.Movie -> listOf(Action, Comedy, Thriller, Drama, SciFi, Horror, Animation, Romance, Family, Documentary)
            Kind.Series -> listOf(Drama, Comedy, Crime, SciFi, Action, Mystery, Animation, Reality, Documentary)
        }
    }
}

/** A ready-made list some providers offer besides Popular. Never stood in for by another list. */
enum class Listing(val label: String) { Trending("Trending"), TopRated("Top rated") }

/**
 * A title as shown on a card. `id` is the IMDb ID (`tt…`) whenever one is
 * known; sources can only be looked up by IMDb ID. A TMDB-only title uses
 * `tmdb:<movie|tv>:<id>` until its IMDb mapping is found.
 */
@Serializable
data class TitleRef(
    val id: String,
    val kind: Kind,
    val name: String,
    val poster: String? = null,
    val year: String? = null,
    /** First release, as the provider gives it (see [Release]). */
    val released: String? = null,
) {
    val imdbId: String? get() = id.takeIf { IMDB.matches(it) }

    companion object {
        val IMDB = Regex("tt\\d{7,}")
    }
}

data class EpisodeInfo(
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String? = null,
    val thumbnail: String? = null,
    val released: String? = null,
)

data class TitleDetail(
    val ref: TitleRef,
    val description: String? = null,
    val background: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    val rating: String? = null,
    val episodes: List<EpisodeInfo> = emptyList(),
    /** Providers that actually contributed data, for the footer. */
    val sources: List<String> = emptyList(),
    /** The original language as a provider states it (TMDB), two lowercase letters. */
    val originalLanguage: String? = null,
    /** The main language of the production country, a guess for when nothing states it. */
    val countryLanguage: String? = null,
    /** The YouTube video ID of the title's trailer (TMDB). */
    val trailer: String? = null,
) {
    /** The film's own audio language: stated if known, else guessed from its country. */
    val ownLanguage: String? get() = originalLanguage ?: countryLanguage

    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
    fun episodesIn(season: Int) = episodes.filter { it.season == season }.sortedBy { it.episode }

    /**
     * The regular episode listed after this one, from the real list, so seasons
     * numbered other than 1..N (absolute numbering, gaps) still work. Specials
     * (season 0) have none.
     */
    fun episodeAfter(season: Int, episode: Int): EpisodeInfo? {
        if (season <= 0) return null
        return episodes.filter { it.season > 0 }
            .sortedWith(compareBy({ it.season }, { it.episode }))
            .firstOrNull { it.season > season || (it.season == season && it.episode > episode) }
    }
}

/** Someone in a title's cast: their name, who they play, and a photo when there is one. */
data class CastMember(val name: String, val role: String? = null, val photo: String? = null)

/** One catalog row on Home. */
data class Shelf(val title: String, val items: List<TitleRef>)

/** What to play: a movie, or one episode of a series. */
data class PlayTarget(val title: TitleRef, val season: Int? = null, val episode: Int? = null) {
    val label: String
        get() = if (season != null && episode != null) "S%02dE%02d".format(season, episode) else title.name
}

/** One stream from an indexer. Size, seeders and quality are unverified hints. */
data class StreamCandidate(
    val infoHash: String,
    val fileIndex: Int? = null,
    val filename: String? = null,
    val name: String,
    val quality: String? = null,
    val size: Long? = null,
    val seeders: Int? = null,
    /** Recorded in a cinema (CAM, TeleSync, screener): never listed. */
    val cinema: Boolean = false,
)
