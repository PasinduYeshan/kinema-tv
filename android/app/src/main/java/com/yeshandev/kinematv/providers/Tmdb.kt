package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.arr
import com.yeshandev.kinematv.data.get
import com.yeshandev.kinematv.data.long
import com.yeshandev.kinematv.data.str
import com.yeshandev.kinematv.data.text
import com.yeshandev.kinematv.model.CastMember
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Listing
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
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
        val id = (if (kind == Kind.Movie) genre.tmdbMovie else genre.tmdbTv) ?: return emptyList()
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
        return rows.take(20).mapNotNull { r ->
            val id = r["id"].long()?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = (if (kind == Kind.Movie) r["title"] else r["name"]).text() ?: return@mapNotNull null
            val date = (if (kind == Kind.Movie) r["release_date"] else r["first_air_date"]).text()
            TitleRef(
                id = "tmdb:${kindPath(kind)}:$id",
                kind = kind,
                name = title,
                poster = image(r["poster_path"].str()),
                year = date?.take(4),
                released = date,
            )
        }.distinctBy { it.id }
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
