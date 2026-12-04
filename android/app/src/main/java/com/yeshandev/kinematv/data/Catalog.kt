package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.providers.Cinemeta
import com.yeshandev.kinematv.providers.MetadataSource
import com.yeshandev.kinematv.providers.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Metadata from the ordered provider list: the first active provider is
 * primary (search and browse); the others only fill in what is missing.
 */
class Catalog(private val settings: Settings, secrets: SecretStore) {
    private val cinemeta = Cinemeta()
    private val tmdb = Tmdb({ secrets.get(Secret.Tmdb) })
    private val details = ConcurrentHashMap<String, TitleDetail>()

    private fun source(p: MetadataProvider): MetadataSource = when (p) {
        MetadataProvider.Cinemeta -> cinemeta
        MetadataProvider.Tmdb -> tmdb
    }

    private fun ordered(): List<MetadataSource> = settings.state.value.providers.map(::source).filter { it.active }

    val primaryName: String get() = ordered().firstOrNull()?.name ?: cinemeta.name

    /**
     * Browse rows are kept in memory for [ROW_TTL_MS], so switching tabs or coming
     * back from a title shows them at once instead of downloading them again.
     */
    private val rows = ConcurrentHashMap<String, Pair<Long, List<TitleRef>>>()

    /** The cached row, if it is still fresh. Lets a screen draw it on the first frame. */
    fun cachedRow(kind: Kind, genre: Genre? = null): List<TitleRef>? =
        rows[rowKey(kind, genre)]?.takeIf { now() - it.first < ROW_TTL_MS }?.second

    /** Popular titles, or popular titles of one genre. */
    suspend fun row(kind: Kind, genre: Genre? = null): List<TitleRef> {
        cachedRow(kind, genre)?.let { return it }
        val primary = ordered().firstOrNull() ?: cinemeta
        val list = if (genre == null) primary.popular(kind, 1) else primary.genre(kind, genre)
        rows[rowKey(kind, genre)] = now() to list
        return list
    }

    private fun rowKey(kind: Kind, genre: Genre?) = "$primaryName|$kind|${genre?.name ?: "popular"}"

    private fun now() = android.os.SystemClock.elapsedRealtime()

    /** The last few searches, so going back to the results doesn't search again. */
    private val searches = object : LinkedHashMap<String, Pair<Long, Pair<List<TitleRef>, List<TitleRef>>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Pair<List<TitleRef>, List<TitleRef>>>>) = size > 12
    }

    private fun searchKey(query: String) = "$primaryName|${query.trim().lowercase()}"

    fun cachedSearch(query: String): Pair<List<TitleRef>, List<TitleRef>>? = synchronized(searches) {
        searches[searchKey(query)]?.takeIf { now() - it.first < SEARCH_TTL_MS }?.second
    }

    /** Searches movies and series in parallel on the primary provider. */
    suspend fun search(query: String): Pair<List<TitleRef>, List<TitleRef>> {
        cachedSearch(query)?.let { return it }
        val primary = ordered().firstOrNull() ?: cinemeta
        val result = coroutineScope {
            val movies = async { primary.search(Kind.Movie, query) }
            val series = async { primary.search(Kind.Series, query) }
            movies.await() to series.await()
        }
        synchronized(searches) { searches[searchKey(query)] = now() to result }
        return result
    }

    /** Primary detail first, then each other provider fills only missing fields. Enrichment failures are quiet. */
    suspend fun detail(ref: TitleRef): TitleDetail {
        details[ref.id]?.let { return it }
        val providers = ordered().ifEmpty { listOf(cinemeta) }
        var base: TitleDetail? = null
        var firstError: Exception? = null
        for (p in providers) {
            try {
                base = p.detail(base?.ref ?: ref) ?: continue
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstError == null) firstError = e
            }
        }
        var merged = base ?: throw (firstError ?: ProviderException.Service(primaryName, "this title wasn't found"))
        for (p in providers) {
            if (p.name in merged.sources) continue
            // A cancelled load must not be cached as a title without its other sources.
            val extra = try { p.detail(merged.ref) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: continue
            if (extra.ref.imdbId != null && merged.ref.imdbId != null && extra.ref.imdbId != merged.ref.imdbId) continue
            merged = merged.copy(
                ref = merged.ref.copy(
                    id = merged.ref.imdbId ?: extra.ref.imdbId ?: merged.ref.id,
                    poster = merged.ref.poster ?: extra.ref.poster,
                    year = merged.ref.year ?: extra.ref.year,
                ),
                description = merged.description ?: extra.description,
                background = merged.background ?: extra.background,
                genres = merged.genres.ifEmpty { extra.genres },
                runtime = merged.runtime ?: extra.runtime,
                rating = merged.rating ?: extra.rating,
                episodes = merged.episodes.ifEmpty { extra.episodes },
                sources = merged.sources + p.name,
            )
        }
        details[ref.id] = merged
        details[merged.ref.id] = merged
        return merged
    }

    suspend fun checkTmdb() = tmdb.check()

    companion object {
        const val ROW_TTL_MS = 30 * 60 * 1000L
        const val SEARCH_TTL_MS = 10 * 60 * 1000L
    }
}
