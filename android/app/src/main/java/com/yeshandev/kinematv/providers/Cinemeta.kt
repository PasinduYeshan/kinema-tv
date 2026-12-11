package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.data.Http
import com.yeshandev.kinematv.data.ProviderException
import com.yeshandev.kinematv.data.arr
import com.yeshandev.kinematv.data.get
import com.yeshandev.kinematv.data.imageUrl
import com.yeshandev.kinematv.data.long
import com.yeshandev.kinematv.data.str
import com.yeshandev.kinematv.data.strings
import com.yeshandev.kinematv.data.text
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Page
import com.yeshandev.kinematv.model.Score
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.SourceRules
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Cinemeta: public Stremio metadata, keyed by IMDb ID. No credential. */
class Cinemeta(private val base: HttpUrl = "https://v3-cinemeta.strem.io/".toHttpUrl()) : MetadataSource {
    override val name = "Cinemeta"
    override val active = true

    private fun type(kind: Kind) = if (kind == Kind.Movie) "movie" else "series"

    private fun get(vararg segments: String): Request {
        // Segments are already safe or strictly percent-encoded; don't encode twice.
        val url = base.newBuilder().apply { segments.forEach { addEncodedPathSegment(it) } }.build()
        return Request.Builder().url(url).header("Accept", "application/json").build()
    }

    override suspend fun popular(kind: Kind, page: Int): List<TitleRef> {
        val body = Http.getJson(get("catalog", type(kind), "top", "skip=${(page - 1) * 100}.json"), name, CAP, Http.catalog)
        return parseMetas(body, kind)
    }

    override suspend fun genre(kind: Kind, genre: Genre): List<TitleRef> {
        val body = Http.getJson(get("catalog", type(kind), "top", "genre=${strictEncode(genre.cinemeta)}.json"), name, CAP, Http.catalog)
        return parseMetas(body, kind)
    }

    /** By popularity, with a genre at most: IMDb has no movie genre called Reality-TV. */
    override fun canFind(kind: Kind, filters: Filters, sort: Sort): Boolean =
        sort == Sort.Popular && filters.genreOnly && !(filters.genre == Genre.Reality && kind == Kind.Movie)

    override suspend fun find(kind: Kind, filters: Filters, sort: Sort, page: Int): Page {
        val skip = (page - 1) * PAGE
        val extra = listOfNotNull(filters.genre?.let { "genre=${strictEncode(it.cinemeta)}" }, if (skip > 0) "skip=$skip" else null).joinToString("&")
        val request = if (extra.isEmpty()) get("catalog", type(kind), "top.json") else get("catalog", type(kind), "top", "$extra.json")
        val items = parseMetas(Http.getJson(request, name, CAP, Http.catalog), kind)
        // A page a little short of 50 still has more after it; an empty one is the end.
        return Page(items, more = items.size >= PAGE / 2 && page < MAX_PAGES)
    }

    override suspend fun search(kind: Kind, query: String): List<TitleRef> {
        // Every non-alphanumeric byte is escaped, so `&` and `=` can't act as extras.
        val body = Http.getJson(get("catalog", type(kind), "top", "search=${strictEncode(query)}.json"), name, CAP, Http.catalog)
        return parseMetas(body, kind)
    }

    override suspend fun detail(ref: TitleRef, episodes: Boolean): TitleDetail? {
        val imdb = ref.imdbId ?: return null
        val body = try {
            Http.getJson(get("meta", type(ref.kind), "$imdb.json"), name, CAP, Http.catalog)
        } catch (e: ProviderException.Service) {
            return null
        }
        val meta = body["meta"] ?: return null
        if (meta["id"].str() != imdb) throw ProviderException.Malformed(name)
        val episodes = meta["videos"].arr().orEmpty().mapNotNull { v ->
            val season = v["season"].long()?.toInt() ?: return@mapNotNull null
            val episode = v["episode"].long()?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
            EpisodeInfo(
                season = season,
                episode = episode,
                title = v["name"].text() ?: v["title"].text() ?: "Episode $episode",
                overview = v["overview"].text(),
                thumbnail = imageUrl(v["thumbnail"].str()),
                released = v["released"].text()?.take(10),
            )
        }.distinctBy { it.season to it.episode }
        return TitleDetail(
            ref = ref.copy(
                name = meta["name"].text() ?: ref.name,
                poster = imageUrl(meta["poster"].str()) ?: ref.poster,
                year = meta["releaseInfo"].text() ?: ref.year,
                released = meta["released"].text() ?: ref.released,
            ),
            description = meta["description"].text(),
            background = imageUrl(meta["background"].str()),
            genres = meta["genres"].strings().take(8),
            runtime = meta["runtime"].text(),
            rating = meta["imdbRating"].text()?.takeIf { it.toDoubleOrNull() != null }?.let { "IMDb $it" },
            episodes = episodes,
            sources = listOf(name),
            countryLanguage = SourceRules.countryLanguage(meta["country"].text()),
        )
    }

    private fun parseMetas(body: kotlinx.serialization.json.JsonElement, kind: Kind): List<TitleRef> {
        val metas = body["metas"].arr() ?: throw ProviderException.Malformed(name)
        // Kinema rejects a whole page for one bad row; here a bad row is only
        // left out, since these are display-only cards.
        return metas.take(500).mapNotNull { m ->
            val id = m["id"].str()?.takeIf { TitleRef.IMDB.matches(it) } ?: return@mapNotNull null
            if (m["type"].str() != type(kind)) return@mapNotNull null
            TitleRef(
                id = id,
                kind = kind,
                name = m["name"].text()?.take(500) ?: return@mapNotNull null,
                poster = imageUrl(m["poster"].str()),
                year = m["releaseInfo"].text(),
                released = m["released"].text(),
                score = m["imdbRating"].text()?.toDoubleOrNull()?.takeIf { it > 0 && it <= 10 }?.let { Score(it, "IMDb") },
            )
        }.distinctBy { it.id }
    }

    companion object {
        const val CAP = 2L * 1024 * 1024

        /** Titles in one page of a catalog. */
        private const val PAGE = 50
        private const val MAX_PAGES = 20

        fun strictEncode(text: String): String = buildString {
            for (b in text.trim().take(200).toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code) {
                    append(c.toChar())
                } else {
                    append('%').append("%02X".format(c))
                }
            }
        }
    }
}
