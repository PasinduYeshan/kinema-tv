package com.yeshandev.kinematv.model

/** The years a page lists: this year, last year, a decade, or everything before 1980. */
enum class Years(val label: String, val phrase: String?) {
    All("Any year", null),
    ThisYear("This year", "from this year"),
    LastYear("Last year", "from last year"),
    Y2020s("2020s", "from the 2020s"),
    Y2010s("2010s", "from the 2010s"),
    Y2000s("2000s", "from the 2000s"),
    Y1990s("1990s", "from the 1990s"),
    Y1980s("1980s", "from the 1980s"),
    Before1980("Before 1980", "from before 1980"),
    ;

    /** The first and last day (yyyy-MM-dd), null where there is no limit. [year] is the current year. */
    fun range(year: Int): Pair<String?, String?> = when (this) {
        All -> null to null
        ThisYear -> "$year-01-01" to "$year-12-31"
        LastYear -> "${year - 1}-01-01" to "${year - 1}-12-31"
        Before1980 -> null to "1979-12-31"
        else -> label.take(4).toInt().let { "$it-01-01" to "${it + 9}-12-31" }
    }
}

/** The lowest score a title may have, out of 10. */
enum class MinRating(val label: String, val value: Int?) {
    All("Any rating", null),
    Eight("8+", 8),
    Seven("7+", 7),
    Six("6+", 6),
    Five("5+", 5),
}

/** Where a title is from: the language it was made in, or the country that made it. */
enum class Origin(val label: String, val language: String? = null, val country: String? = null) {
    All("Any"),
    English("English", language = "en"),
    Hindi("Hindi", language = "hi"),
    Tamil("Tamil", language = "ta"),
    Telugu("Telugu", language = "te"),
    Malayalam("Malayalam", language = "ml"),
    Sinhala("Sinhala", language = "si"),
    Korean("Korean", language = "ko"),
    Japanese("Japanese", language = "ja"),
    Chinese("Chinese", language = "zh"),
    Spanish("Spanish", language = "es"),
    French("French", language = "fr"),
    German("German", language = "de"),
    India("India", country = "IN"),
    SriLanka("Sri Lanka", country = "LK"),
    UnitedStates("United States", country = "US"),
    UnitedKingdom("United Kingdom", country = "GB"),
    SouthKorea("South Korea", country = "KR"),
    Japan("Japan", country = "JP"),
    ;

    /** "in Korean", "made in India"; null for any. */
    val phrase: String? get() = when {
        language != null -> "in $label"
        country != null -> "made in $label"
        else -> null
    }

    companion object {
        val languages: List<Origin> get() = entries.filter { it.language != null }
        val countries: List<Origin> get() = entries.filter { it.country != null }
    }
}

/** What a filtered page lists, besides Movies or Shows and the order. */
data class Filters(
    val genre: Genre? = null,
    val years: Years = Years.All,
    val rating: MinRating = MinRating.All,
    val origin: Origin = Origin.All,
) {
    /** Only a genre, or nothing, is set: Cinemeta can list that too. */
    val genreOnly: Boolean get() = years == Years.All && rating == MinRating.All && origin == Origin.All

    val isEmpty: Boolean get() = genre == null && genreOnly

    /** Stands for these filters in a cache key or saved state. */
    val key: String get() = listOf(genre?.name ?: "", years.name, rating.name, origin.name).joinToString("|")

    /** "Crime, in Korean, from the 2010s, rated 7+"; "All genres" when nothing is set. */
    val summary: String get() =
        (listOf(genre?.label ?: "All genres") + listOfNotNull(origin.phrase, years.phrase, rating.value?.let { "rated $it+" })).joinToString(", ")

    companion object {
        /** The filters a category's page starts with; null for a person, whose page has none. */
        fun of(category: Category): Filters? = when (category) {
            Category.All -> Filters()
            is Category.OfGenre -> Filters(genre = category.genre)
            is Category.OfRegion -> category.region.filters
            is Category.Person -> null
        }

        fun parse(key: String): Filters? {
            val p = key.split('|')
            if (p.size != 4) return null
            return Filters(
                genre = p[0].takeIf { it.isNotEmpty() }?.let { g -> Genre.entries.firstOrNull { it.name == g } ?: return null },
                years = Years.entries.firstOrNull { it.name == p[1] } ?: return null,
                rating = MinRating.entries.firstOrNull { it.name == p[2] } ?: return null,
                origin = Origin.entries.firstOrNull { it.name == p[3] } ?: return null,
            )
        }
    }
}

/** A genre's TMDB ID for [kind]; null when TMDB has no such genre for it. */
fun Genre.tmdb(kind: Kind): Int? = if (kind == Kind.Movie) tmdbMovie else tmdbTv
