package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.BoundedCache
import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.arr
import com.yeshandev.kinematv.data.get
import com.yeshandev.kinematv.data.long
import com.yeshandev.kinematv.data.str
import com.yeshandev.kinematv.data.text
import com.yeshandev.kinematv.model.CastMember
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Listing
import com.yeshandev.kinematv.model.Page
import com.yeshandev.kinematv.model.Release
import com.yeshandev.kinematv.model.Score
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.model.tmdb
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * TMDB with the user's own API Read Access Token. Without a token it is
 * inactive. "This product uses the TMDB API but is not endorsed or certified by TMDB."
 */
class Tmdb(
    private val token: () -> String?,
    private val base: HttpUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
) : MetadataSource {
    override val name = "TMDB"
    override val active get() = !token().isNullOrBlank()
    override val seasonsSeparately get() = true

    private fun kindPath(kind: Kind) = if (kind == Kind.Movie) "movie" else "tv"

    private suspend fun call(path: String, vararg query: Pair<String, String>): JsonElement {
        val t = token()?.takeIf { it.isNotBlank() && it.all { c -> c in '!'..'~' } }
            ?: throw ProviderException.CredentialRejected(name)
        val url = base.newBuilder().addPathSegments(path).addQueryParameter("language", "en-US").apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $t")
            .header("Accept", "application/json")
            .build()
        return Http.getJson(request, name, 2L * 1024 * 1024)
    }

    /** Checks the token authenticates. */
    suspend fun check() {
        if (call("authentication")["success"].let { it?.toString() } != "true") {
            throw ProviderException.CredentialRejected(name)
        }
    }

    override suspend fun popular(kind: Kind, page: Int): List<TitleRef> =
        results(call("${kindPath(kind)}/popular", "page" to page.toString()), kind)

    override suspend fun genre(kind: Kind, genre: Genre): List<TitleRef> {
        val id = genre.tmdb(kind) ?: return emptyList()
        return results(
            call("discover/${kindPath(kind)}", "with_genres" to id.toString(), "sort_by" to "popularity.desc", "include_adult" to "false", "page" to "1"),
            kind,
        )
    }

    override fun offers(listing: Listing): Boolean = active

    override suspend fun listing(kind: Kind, listing: Listing): List<TitleRef> = when (listing) {
        Listing.Trending -> results(call("trending/${kindPath(kind)}/week"), kind)
        // Highest rated with enough votes to mean it: TMDB's own top list lets a new
        // title with a few hundred votes lead.
        Listing.TopRated -> results(
            call(
                "discover/${kindPath(kind)}",
                "sort_by" to "vote_average.desc",
                "vote_count.gte" to if (kind == Kind.Movie) "5000" else "2000",
                "include_adult" to "false",
                "page" to "1",
            ),
            kind,
        )
    }

    override suspend fun search(kind: Kind, query: String): List<TitleRef> =
        results(
            call("search/${kindPath(kind)}", "query" to query.trim().take(200), "page" to "1", "include_adult" to "false"),
            kind,
        )

    private fun results(body: JsonElement, kind: Kind): List<TitleRef> {
        val rows = body["results"].arr() ?: throw ProviderException.Malformed(name)
        // Lists are keyed by ID, so a repeated row is dropped.
        return rows.take(20).mapNotNull { ref(it, kind) }.distinctBy { it.id }
    }

    private fun ref(r: JsonElement, kind: Kind): TitleRef? {
        val id = r["id"].long()?.takeIf { it > 0 } ?: return null
        val title = (if (kind == Kind.Movie) r["title"] else r["name"]).text() ?: return null
        val date = (if (kind == Kind.Movie) r["release_date"] else r["first_air_date"]).text()
        return TitleRef(
            id = "tmdb:${kindPath(kind)}:$id",
            kind = kind,
            name = title,
            poster = image(r["poster_path"].str()),
            year = date?.take(4),
            released = date,
            // TMDB lists a score of 0 for a title nobody has voted on.
            score = r["vote_average"].toString().toDoubleOrNull()?.takeIf { it > 0 && it <= 10 && (r["vote_count"].long() ?: 1) > 0 }?.let { Score(it, "TMDB") },
        )
    }

    override fun canFind(kind: Kind, filters: Filters, sort: Sort): Boolean =
        active && (filters.genre == null || filters.genre.tmdb(kind) != null)

    override fun sorts(category: Category, kind: Kind): List<Sort> = when {
        !active -> emptyList()
        // A person's titles come in one list, most popular first.
        category is Category.Person -> listOf(Sort.Popular)
        else -> super.sorts(category, kind)
    }

    override suspend fun browse(category: Category, kind: Kind, sort: Sort, page: Int): Page =
        if (category is Category.Person) Page(if (page == 1) credits(category.id, kind) else emptyList(), more = false)
        else super.browse(category, kind, sort, page)

    override suspend fun find(kind: Kind, filters: Filters, sort: Sort, page: Int): Page {
        val date = if (kind == Kind.Movie) "primary_release_date" else "first_air_date"
        val today = Release.today()
        val (from, to) = filters.years.range(today.take(4).toInt())
        val query = mutableListOf<Pair<String, String>>()
        filters.genre?.let { g -> query += "with_genres" to (g.tmdb(kind) ?: return Page(emptyList(), more = false)).toString() }
        filters.origin.language?.let { query += "with_original_language" to it }
        filters.origin.country?.let { query += "with_origin_country" to it }
        // Each limit below asks for a number of votes; the largest wins.
        val votes = mutableListOf<Int>()
        // A score means little with a handful of votes.
        filters.rating.value?.let { query += "vote_average.gte" to it.toString(); votes += if (kind == Kind.Movie) 200 else 100 }
        var until = to
        when (sort) {
            Sort.Popular -> query += "sort_by" to "popularity.desc"
            // Enough votes to mean something, fewer than the Top rated row asks: a genre is a smaller pool.
            Sort.TopRated -> { query += "sort_by" to "vote_average.desc"; votes += if (kind == Kind.Movie) 500 else 200 }
            // Out already, and with a few votes, so the list isn't filled with titles nobody has seen.
            Sort.Newest -> { query += "sort_by" to "$date.desc"; until = minOf(until ?: today, today); votes += 10 }
        }
        from?.let { query += "$date.gte" to it }
        until?.let { query += "$date.lte" to it }
        query += "include_adult" to "false"
        query += "page" to page.toString()
        suspend fun ask(floor: Int?) =
            call("discover/${kindPath(kind)}", *(query + listOfNotNull(floor?.let { "vote_count.gte" to it.toString() })).toTypedArray())
        val wanted = votes.maxOrNull()
        val key = "$kind|${filters.key}|${sort.name}"
        val known = floors[key]
        val body = if (wanted == null || known != null || page > 1) {
            ask(known ?: wanted)
        } else {
            // A narrow search (one language, a few years) has few titles with that many votes:
            // ask for fewer until enough come back. Later pages keep the floor page 1 settled on.
            var floor: Int = wanted
            var reply = ask(floor)
            while ((reply["total_results"].long() ?: 0) < ENOUGH && floor > FEWEST_VOTES) {
                floor = maxOf(FEWEST_VOTES, floor / 5)
                reply = ask(floor)
            }
            floors[key] = floor
            reply
        }
        val pages = body["total_pages"].long() ?: 1
        return Page(results(body, kind), more = page < pages && page < MAX_PAGES, total = body["total_results"].long()?.toInt())
    }

    /** People whose names match [query], best known first: actors and directors only. */
    suspend fun people(query: String): List<Category.Person> {
        if (!active) return emptyList()
        val rows = call("search/person", "query" to query.trim().take(200), "page" to "1", "include_adult" to "false")["results"].arr()
            ?: throw ProviderException.Malformed(name)
        return rows.mapNotNull { r ->
            val id = r["id"].long()?.takeIf { it > 0 } ?: return@mapNotNull null
            val person = r["name"].text() ?: return@mapNotNull null
            if (r["known_for_department"].text() !in setOf("Acting", "Directing")) return@mapNotNull null
            // Someone people would search for, not every extra who shares a word of the name.
            if ((r["popularity"].toString().toDoubleOrNull() ?: 0.0) < MIN_PERSON_POPULARITY) return@mapNotNull null
            Category.Person(id, person)
        }.distinctBy { it.id }.take(5)
    }

    /** What one person acted in or directed, most popular first. */
    private suspend fun credits(person: Long, kind: Kind): List<TitleRef> {
        val body = call("person/$person/combined_credits")
        val media = kindPath(kind)
        val rows = body["cast"].arr().orEmpty() + body["crew"].arr().orEmpty().filter { it["job"].text() == "Director" }
        return rows
            .filter { it["media_type"].text() == media }
            // Talk shows and award nights list everyone who sat on a couch once.
            .filterNot { kind == Kind.Series && it["genre_ids"].arr().orEmpty().any { g -> g.long() in TALK_GENRES } }
            // Playing themselves: interviews, documentaries, award shows.
            .filterNot { it["character"].text()?.let(SELF::containsMatchIn) == true }
            // Real roles first (a few episodes, or high in the billing, or directing), then the most popular.
            .sortedWith(
                compareBy<JsonElement> {
                    val major = it["job"].text() == "Director" ||
                        (if (kind == Kind.Series) (it["episode_count"].long() ?: 0) >= 3 else (it["order"].long() ?: Long.MAX_VALUE) <= 10)
                    if (major) 0 else 1
                }.thenByDescending { it["popularity"].toString().toDoubleOrNull() ?: 0.0 },
            )
            .mapNotNull { ref(it, kind) }
            .distinctBy { it.id }
            .take(60)
    }

    /** IMDb ID to TMDB ID. More than one match is an error, never "take the first". */
    private suspend fun find(imdb: String, kind: Kind): Long? {
        val key = if (kind == Kind.Movie) "movie_results" else "tv_results"
        val rows = call("find/$imdb", "external_source" to "imdb_id")[key].arr()
            ?: throw ProviderException.Malformed(name)
        return when (rows.size) {
            0 -> null
            1 -> rows[0]["id"].long()?.takeIf { it > 0 } ?: throw ProviderException.Malformed(name)
            else -> throw ProviderException.Malformed(name)
        }
    }

    /** IMDb ID to TMDB ID and a series' season numbers, so loading episodes later needs no repeat. */
    private val ids = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val seasonNumbers = java.util.concurrent.ConcurrentHashMap<Long, List<Int>>()

    /** The vote floor each recent filtered list settled on, so all its pages agree. */
    private val floors = BoundedCache<String, Int>(50)

    private suspend fun tmdbId(ref: TitleRef): Long? =
        ref.id.removePrefix("tmdb:${kindPath(ref.kind)}:").toLongOrNull()
            ?: ref.imdbId?.let { imdb -> ids["${ref.kind}|$imdb"] ?: find(imdb, ref.kind)?.also { ids["${ref.kind}|$imdb"] = it } }

    override suspend fun episodes(ref: TitleRef): List<EpisodeInfo> {
        if (!active || ref.kind != Kind.Series) return emptyList()
        val id = tmdbId(ref) ?: return emptyList()
        val numbers = seasonNumbers[id] ?: return detail(ref, episodes = true)?.episodes.orEmpty()
        return seasons(id, numbers)
    }

    override suspend fun episodes(ref: TitleRef, seasons: Set<Int>): List<EpisodeInfo> {
        if (!active || ref.kind != Kind.Series) return emptyList()
        val id = tmdbId(ref) ?: return emptyList()
        val numbers = seasonNumbers[id] ?: run { detail(ref, episodes = false); seasonNumbers[id] } ?: return emptyList()
        return seasons(id, numbers.filter { it in seasons })
    }

    override suspend fun detail(ref: TitleRef, episodes: Boolean): TitleDetail? {
        if (!active) return null
        val tmdbId = tmdbId(ref) ?: return null
        val kind = kindPath(ref.kind)
        // The video list is small, and says whether there is a trailer before the page draws its buttons.
        val body = call("$kind/$tmdbId", "append_to_response" to "external_ids,videos")
        val top = body["imdb_id"].text()
        val external = body["external_ids"]["imdb_id"].text()
        if (top != null && external != null && top != external) throw ProviderException.Malformed(name)
        val imdb = (top ?: external)?.takeIf { TitleRef.IMDB.matches(it) }
        // A title found by IMDb ID must map back to the same ID.
        if (ref.imdbId != null && imdb != null && imdb != ref.imdbId) throw ProviderException.Malformed(name)
        val title = (if (ref.kind == Kind.Movie) body["title"] else body["name"]).text() ?: ref.name
        val date = (if (ref.kind == Kind.Movie) body["release_date"] else body["first_air_date"]).text()
        val runtime = (body["runtime"].long() ?: body["episode_run_time"].arr()?.firstNotNullOfOrNull { it.long()?.takeIf { m -> m > 0 } })
            ?.takeIf { it > 0 }?.let { "$it min" }
        val list = if (ref.kind == Kind.Series) {
            val numbers = seasonList(body).also { seasonNumbers[tmdbId] = it }
            if (episodes) seasons(tmdbId, numbers) else emptyList()
        } else {
            emptyList()
        }
        return TitleDetail(
            ref = ref.copy(
                id = imdb ?: ref.imdbId ?: ref.id,
                name = title,
                poster = image(body["poster_path"].str()) ?: ref.poster,
                year = date?.take(4) ?: ref.year,
                released = date ?: ref.released,
            ),
            description = body["overview"].text(),
            background = image(body["backdrop_path"].str(), size = "w1280"),
            genres = body["genres"].arr().orEmpty().mapNotNull { it["name"].text() }.take(8),
            runtime = runtime,
            rating = body["vote_average"].toString().toDoubleOrNull()?.takeIf { it > 0 }?.let { "TMDB %.1f".format(it) },
            episodes = list,
            sources = listOf(name),
            originalLanguage = body["original_language"].text()?.lowercase()?.takeIf { LANGUAGE.matches(it) },
            trailer = trailer(body["videos"]["results"].arr().orEmpty()),
        )
    }

    /** The main cast in billing order, up to twelve. Empty when TMDB has none. */
    suspend fun cast(ref: TitleRef): List<CastMember> {
        if (!active) return emptyList()
        val id = tmdbId(ref) ?: return emptyList()
        return call("${kindPath(ref.kind)}/$id/credits")["cast"].arr().orEmpty()
            .sortedBy { it["order"].long() ?: Long.MAX_VALUE }
            .mapNotNull { c ->
                val name = c["name"].text() ?: return@mapNotNull null
                CastMember(name, c["character"].text(), image(c["profile_path"].str(), size = "w185"))
            }
            .distinctBy { it.name }
            .take(12)
    }

    /** TMDB's recommendations for the title, else its similar titles. */
    suspend fun similar(ref: TitleRef): List<TitleRef> {
        if (!active) return emptyList()
        val id = tmdbId(ref) ?: return emptyList()
        val path = "${kindPath(ref.kind)}/$id"
        return results(call("$path/recommendations", "page" to "1"), ref.kind)
            .ifEmpty { results(call("$path/similar", "page" to "1"), ref.kind) }
    }

    private fun seasonList(body: JsonElement): List<Int> = body["seasons"].arr().orEmpty()
        .mapNotNull { s -> s["season_number"].long()?.toInt()?.takeIf { (s["episode_count"].long() ?: 0) > 0 } }
        .filter { it in 0..1000 }
        .distinct()

    /** Seasons already loaded, so the title page reuses the one the Resume screen loaded. */
    private val seasonCache = java.util.concurrent.ConcurrentHashMap<Pair<Long, Int>, List<EpisodeInfo>>()

    private suspend fun seasons(tvId: Long, numbers: List<Int>): List<EpisodeInfo> = coroutineScope {
        // Six at a time: a long show's seasons arrive in two rounds instead of four.
        val gate = Semaphore(6)
        numbers.map { n ->
            async {
                seasonCache[tvId to n] ?: gate.withPermit {
                    val season = call("tv/$tvId/season/$n")
                    season["episodes"].arr().orEmpty().mapNotNull { e ->
                        val number = e["episode_number"].long()?.toInt()?.takeIf { it in 1..1000 } ?: return@mapNotNull null
                        EpisodeInfo(
                            season = n,
                            episode = number,
                            title = e["name"].text() ?: "Episode $number",
                            overview = e["overview"].text(),
                            thumbnail = image(e["still_path"].str()),
                            released = e["air_date"].text(),
                        )
                    }.also { seasonCache[tvId to n] = it }
                }
            }
        }.awaitAll().flatten().distinctBy { it.season to it.episode }
    }

    companion object {
        private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")

        /**
         * The trailer to open: a YouTube video, a trailer before a teaser, an
         * official one first. Null when there is none.
         */
        fun trailer(videos: List<JsonElement>): String? = videos
            .filter { it["site"].text() == "YouTube" && it["key"].text()?.let(YOUTUBE_ID::matches) == true }
            .filter { it["type"].text() == "Trailer" || it["type"].text() == "Teaser" }
            .sortedWith(compareBy({ if (it["type"].text() == "Trailer") 0 else 1 }, { if (it["official"].toString() == "true") 0 else 1 }))
            .firstOrNull()["key"].text()

        private const val MIN_PERSON_POPULARITY = 2.0

        /** A filtered list with fewer titles than this asks again with a lower vote floor. */
        private const val ENOUGH = 20L

        /** The lowest vote floor: below it, a score is one or two people's opinion. */
        private const val FEWEST_VOTES = 10

        /** Pages of a category, at 20 titles each. */
        private const val MAX_PAGES = 20

        /** TMDB's TV genres News and Talk. */
        private val TALK_GENRES = setOf(10763L, 10767L)
        private val SELF = Regex("^(self|himself|herself|themselves)\\b", RegexOption.IGNORE_CASE)

        private val PATH = Regex("/[A-Za-z0-9_.-]{1,255}")
        private val LANGUAGE = Regex("[a-z]{2}")

        /**
         * Only plain `.jpg`/`.png` paths. w500 suits posters and episode stills;
         * a backdrop shown full screen takes w1280, sharp on a 1080p TV.
         */
        fun image(path: String?, size: String = "w500"): String? {
            if (path == null || !PATH.matches(path) || ".." in path) return null
            if (!path.endsWith(".jpg") && !path.endsWith(".png")) return null
            return "https://image.tmdb.org/t/p/$size$path"
        }
    }
}
