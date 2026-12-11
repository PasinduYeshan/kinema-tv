package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.CastMember
import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Listing
import com.yeshandev.kinematv.model.Page
import com.yeshandev.kinematv.model.Release
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef
import com.yeshandev.kinematv.providers.Cinemeta
import com.yeshandev.kinematv.providers.MetadataSource
import com.yeshandev.kinematv.providers.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Metadata from the ordered provider list: the first active provider is
 * primary (search and browse); the others only fill in what is missing.
 */
class Catalog(private val settings: Settings, secrets: SecretStore) {
    private val cinemeta = Cinemeta()
    private val tmdb = Tmdb({ secrets.get(Secret.Tmdb) })
    // Each title's page, kept for the last titles opened or rested on: a poster that keeps
    // focus loads its whole title, episodes included, so an unbounded map grows all session.
    private val details = BoundedCache<String, TitleDetail>(TITLES_KEPT)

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
    private val rows = BoundedCache<String, Pair<Long, List<TitleRef>>>(ROWS_KEPT)

    /** The cached row, if it is still fresh. Lets a screen draw it on the first frame. */
    fun cachedRow(kind: Kind, genre: Genre? = null): List<TitleRef>? =
        rows[rowKey(kind, genre)]?.takeIf { now() - it.first < ROW_TTL_MS }?.second

    /** Popular titles, or popular titles of one genre. */
    suspend fun row(kind: Kind, genre: Genre? = null): List<TitleRef> {
        cachedRow(kind, genre)?.let { return it }
        val primary = ordered().firstOrNull() ?: cinemeta
        val list = out(if (genre == null) primary.popular(kind, 1) else primary.genre(kind, genre))
        rows[rowKey(kind, genre)] = now() to list
        return list
    }

    /** Browse rows hold only titles that are out: one that isn't has no sources yet. Search keeps them. */
    private fun out(list: List<TitleRef>): List<TitleRef> {
        val today = Release.today()
        return list.filterNot { Release.notOutYet(it, today) }
    }

    private fun rowKey(kind: Kind, genre: Genre?) = "$primaryName|$kind|${genre?.name ?: "popular"}"

    /** The provider that gives [listing]: the primary if it can, else the first other active one. Null hides the row. */
    fun listingSource(listing: Listing): String? = ordered().firstOrNull { it.offers(listing) }?.name

    fun cachedListing(kind: Kind, listing: Listing): List<TitleRef>? =
        listingKey(kind, listing)?.let { key -> rows[key]?.takeIf { now() - it.first < ROW_TTL_MS }?.second }

    /** Trending or Top rated; empty when no active provider offers it. */
    suspend fun listing(kind: Kind, listing: Listing): List<TitleRef> {
        cachedListing(kind, listing)?.let { return it }
        val source = ordered().firstOrNull { it.offers(listing) } ?: return emptyList()
        val list = out(source.listing(kind, listing))
        rows["${source.name}|$kind|${listing.name}"] = now() to list
        return list
    }

    private fun listingKey(kind: Kind, listing: Listing) = listingSource(listing)?.let { "$it|$kind|${listing.name}" }

    /** The provider that lists [category]'s [kind] in [sort]: the primary when it can. */
    private fun browser(category: Category, kind: Kind, sort: Sort? = null): MetadataSource? =
        ordered().ifEmpty { listOf(cinemeta) }.firstOrNull { s -> s.sorts(category, kind).let { if (sort == null) it.isNotEmpty() else sort in it } }

    /** The orders [category]'s [kind] can be listed in, the default first; empty when no provider has it. */
    fun sorts(category: Category, kind: Kind): List<Sort> = browser(category, kind)?.sorts(category, kind).orEmpty()

    /** Movies, then shows: the kinds [category] has. Empty hides it. */
    fun kinds(category: Category): List<Kind> = listOf(Kind.Movie, Kind.Series).filter { browser(category, it) != null }

    /** The category tiles to show: those some active provider can list. */
    fun categories(): List<Category> = Category.tiles.filter { kinds(it).isNotEmpty() }

    private fun browseKey(category: Category, kind: Kind, sort: Sort, page: Int) =
        browser(category, kind, sort)?.let { "${it.name}|${category.key}|$kind|${sort.name}|$page" }

    fun cachedPage(category: Category, kind: Kind, sort: Sort, page: Int): Page? =
        browseKey(category, kind, sort, page)?.let { key -> pages[key]?.takeIf { now() - it.first < ROW_TTL_MS }?.second }

    /** One page of a category page; an empty last page when no provider lists it. */
    suspend fun browse(category: Category, kind: Kind, sort: Sort, page: Int): Page {
        cachedPage(category, kind, sort, page)?.let { return it }
        val source = browser(category, kind, sort) ?: return Page(emptyList(), more = false)
        val result = source.browse(category, kind, sort, page).let { it.copy(items = out(it.items)) }
        pages["${source.name}|${category.key}|$kind|${sort.name}|$page"] = now() to result
        return result
    }

    private val pages = BoundedCache<String, Pair<Long, Page>>(ROWS_KEPT)

    /**
     * The provider that lists [kind] narrowed by [filters] in [sort]: the first in the
     * user's order that can, so a plain genre page stays with the primary and a
     * filtered one goes to TMDB.
     */
    private fun finder(kind: Kind, filters: Filters, sort: Sort): MetadataSource? =
        ordered().ifEmpty { listOf(cinemeta) }.firstOrNull { it.canFind(kind, filters, sort) }

    /** Whether Year, Rating and Language can be set: only TMDB lists by them. */
    val filtersActive: Boolean get() = tmdb.active

    /** The genres [kind] can be narrowed to. */
    fun genres(kind: Kind): List<Genre> = Genre.entries.filter { finder(kind, Filters(genre = it), Sort.Popular) != null }

    /** The orders [kind] with [filters] can be listed in, Popular first; empty when no provider can list it. */
    fun findSorts(kind: Kind, filters: Filters): List<Sort> = Sort.entries.filter { finder(kind, filters, it) != null }

    private fun findKey(kind: Kind, filters: Filters, sort: Sort, page: Int) =
        finder(kind, filters, sort)?.let { "${it.name}|find|$kind|${filters.key}|${sort.name}|$page" }

    fun cachedFind(kind: Kind, filters: Filters, sort: Sort, page: Int): Page? =
        findKey(kind, filters, sort, page)?.let { key -> pages[key]?.takeIf { now() - it.first < ROW_TTL_MS }?.second }

    /** One page of [kind] narrowed by [filters]; an empty last page when no provider can list it. */
    suspend fun find(kind: Kind, filters: Filters, sort: Sort, page: Int): Page {
        cachedFind(kind, filters, sort, page)?.let { return it }
        val source = finder(kind, filters, sort) ?: return Page(emptyList(), more = false)
        val result = source.find(kind, filters, sort, page).let { it.copy(items = out(it.items)) }
        pages["${source.name}|find|$kind|${filters.key}|${sort.name}|$page"] = now() to result
        return result
    }

    private val peopleFound = object : LinkedHashMap<String, List<Category.Person>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Category.Person>>) = size > 20
    }

    /** People whose names match [query], for search suggestions; empty without TMDB. */
    suspend fun people(query: String): List<Category.Person> {
        if (!tmdb.active) return emptyList()
        val key = query.trim().lowercase()
        synchronized(peopleFound) { peopleFound[key] }?.let { return it }
        return tmdb.people(query).also { synchronized(peopleFound) { peopleFound[key] = it } }
    }

    /**
     * Our genres of a title, from the page already loaded or else one light request
     * to the first provider that knows it. Empty when none of its genres are ours.
     */
    suspend fun genresOf(ref: TitleRef): List<Genre> {
        val names = knownDetail(ref)?.genres ?: ordered().ifEmpty { listOf(cinemeta) }.firstNotNullOfOrNull { s ->
            quietly { s.detail(ref, episodes = false) }?.genres?.takeIf { it.isNotEmpty() }
        }
        return names.orEmpty().mapNotNull(Genre::fromName).distinct()
    }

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

    /** A title's page as far as it has loaded: the full detail, else the first provider's answer. */
    fun knownDetail(ref: TitleRef): TitleDetail? = details[ref.id] ?: loads[ref.id]?.state?.value

    /** True once [detail] would return at once. */
    fun hasDetail(ref: TitleRef): Boolean = details.containsKey(ref.id)

    /** The full detail: every provider merged. */
    suspend fun detail(ref: TitleRef): TitleDetail = details[ref.id] ?: load(ref).job.await()

    /**
     * The detail as it arrives: the primary provider's answer first, so the page
     * can draw, then the merged one. Ends after the merged one; fails only when
     * no provider knows the title.
     */
    fun detailUpdates(ref: TitleRef): Flow<TitleDetail> = channelFlow {
        details[ref.id]?.let { send(it); return@channelFlow }
        val load = load(ref)
        val partial = launch { load.state.collect { if (it != null) send(it) } }
        val full = load.job.await()
        partial.cancel()
        send(full)
    }

    /**
     * Starts loading a title in the background, such as when its card has focus
     * for a moment, and hands the result to [loaded] (to fetch its backdrop, say).
     */
    fun prefetch(ref: TitleRef, loaded: (TitleDetail) -> Unit = {}) {
        if (details.containsKey(ref.id)) return
        val load = load(ref)
        scope.launch { runCatching { load.job.await() }.getOrNull()?.let(loaded) }
    }

    /**
     * A show as far as playing one episode needs: its details and the episode's season,
     * plus the next season when the episode ends its season (for Next episode). Opening
     * Continue watching or the player costs a request or two, not one per season. The
     * full detail is used when it is already loaded.
     */
    suspend fun around(ref: TitleRef, season: Int?, episode: Int?): TitleDetail {
        details[ref.id]?.let { return it }
        // A provider that sends every episode with the title (Cinemeta) makes the whole load cheap already.
        if (ref.kind != Kind.Series || season == null || episode == null || ordered().firstOrNull()?.seasonsSeparately != true) return detail(ref)
        return partialGates.getOrPut(ref.id) { Mutex() }.withLock {
            details[ref.id]?.let { return@withLock it }
            var part = partial[ref.id] ?: Partial(
                mergeDetail(ordered().ifEmpty { listOf(cinemeta) }, ref, primaryName, seasons = setOf(season)),
                setOf(season),
            )
            suspend fun add(s: Int) {
                if (s in part.seasons) return
                val more = quietly { firstWithEpisodes(part.detail.ref, setOf(s)) }.orEmpty()
                part = Partial(part.detail.copy(episodes = (part.detail.episodes + more).distinctBy { it.season to it.episode }), part.seasons + s)
            }
            add(season)
            if (season > 0 && part.detail.episodeAfter(season, episode) == null) add(season + 1)
            partial[ref.id] = part
            part.detail
        }
    }

    /** Starts [around] in the background, as [prefetch] does for the whole title. */
    fun prefetchAround(ref: TitleRef, season: Int?, episode: Int?, loaded: (TitleDetail) -> Unit = {}) {
        if (details.containsKey(ref.id)) return
        scope.launch { runCatching { around(ref, season, episode) }.getOrNull()?.let(loaded) }
    }

    private class Partial(val detail: TitleDetail, val seasons: Set<Int>)
    private val partial = BoundedCache<String, Partial>(TITLES_KEPT)
    private val partialGates = BoundedCache<String, Mutex>(TITLES_KEPT)

    private suspend fun firstWithEpisodes(ref: TitleRef, seasons: Set<Int>): List<EpisodeInfo> {
        for (p in ordered().ifEmpty { listOf(cinemeta) }) {
            val list = quietly { p.episodes(ref, seasons) }.orEmpty()
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    private class Load(val state: MutableStateFlow<TitleDetail?>, val job: Deferred<TitleDetail>)

    /** One load per title at a time, shared by the page, the player and prefetching. */
    private val loads = ConcurrentHashMap<String, Load>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun load(ref: TitleRef): Load = loads.computeIfAbsent(ref.id) {
        val state = MutableStateFlow<TitleDetail?>(null)
        val job = scope.async(start = CoroutineStart.LAZY) { merged(ref) { state.value = it } }
        Load(state, job).also { l ->
            job.invokeOnCompletion { loads.remove(ref.id, l) }
            job.start()
        }
    }

    private suspend fun merged(ref: TitleRef, first: (TitleDetail) -> Unit): TitleDetail {
        val merged = mergeDetail(ordered().ifEmpty { listOf(cinemeta) }, ref, primaryName, first = first)
        details[ref.id] = merged
        details[merged.ref.id] = merged
        return merged
    }

    suspend fun checkTmdb() = tmdb.check()

    /** Whether cast and More like this can be shown: they come from TMDB. */
    val extrasActive: Boolean get() = tmdb.active

    private val casts = BoundedCache<String, List<CastMember>>(TITLES_KEPT)
    private val similars = BoundedCache<String, List<TitleRef>>(TITLES_KEPT)

    /** The main cast, loaded the first time it is asked for and kept for recent titles. */
    suspend fun cast(ref: TitleRef): List<CastMember> = casts[ref.id] ?: tmdb.cast(ref).also { casts[ref.id] = it }

    /** Titles like this one, loaded the first time they are asked for and kept for recent titles. */
    suspend fun similar(ref: TitleRef): List<TitleRef> = similars[ref.id] ?: tmdb.similar(ref).also { similars[ref.id] = it }

    companion object {
        const val ROW_TTL_MS = 30 * 60 * 1000L
        const val SEARCH_TTL_MS = 10 * 60 * 1000L

        /** Titles whose details stay in memory. */
        const val TITLES_KEPT = 60

        /** Browse rows and category pages that stay in memory: every row of Home, Shows and Movies, and more. */
        const val ROWS_KEPT = 120
    }
}

/**
 * Primary detail first, then each other provider fills only missing fields.
 * Enrichment and the episode list load in parallel, after [first] has the
 * primary answer; their failures are quiet.
 */
internal suspend fun mergeDetail(
    providers: List<MetadataSource>,
    ref: TitleRef,
    primaryName: String,
    /** Only these seasons' episodes, for a provider that loads them separately; null for all. */
    seasons: Set<Int>? = null,
    first: (TitleDetail) -> Unit = {},
): TitleDetail = coroutineScope {
    var base: TitleDetail? = null
    var from: MetadataSource? = null
    var firstError: Exception? = null
    for (p in providers) {
        try {
            base = p.detail(base?.ref ?: ref, episodes = false) ?: continue
            from = p
            break
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (firstError == null) firstError = e
        }
    }
    val primary = base ?: throw (firstError ?: ProviderException.Service(primaryName, "this title wasn't found"))
    first(primary)

    suspend fun <T> quiet(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    val others = providers.filter { it !== from && it.name !in primary.sources }
    // The primary's own episodes first; another provider's only if it has none.
    val ownEpisodes = async {
        if (primary.ref.kind == Kind.Series && primary.episodes.isEmpty()) quiet { from!!.loadEpisodes(primary.ref, seasons) }.orEmpty() else primary.episodes
    }
    val extras = others.map { p -> p to async { quiet { p.detail(primary.ref, episodes = false) } } }

    var merged = primary
    for ((p, pending) in extras) {
        val extra = pending.await() ?: continue
        if (extra.ref.imdbId != null && merged.ref.imdbId != null && extra.ref.imdbId != merged.ref.imdbId) continue
        merged = merged.copy(
            ref = merged.ref.copy(
                id = merged.ref.imdbId ?: extra.ref.imdbId ?: merged.ref.id,
                poster = merged.ref.poster ?: extra.ref.poster,
                year = merged.ref.year ?: extra.ref.year,
                released = merged.ref.released ?: extra.ref.released,
            ),
            description = merged.description ?: extra.description,
            background = merged.background ?: extra.background,
            genres = merged.genres.ifEmpty { extra.genres },
            runtime = merged.runtime ?: extra.runtime,
            rating = joinRatings(merged.rating, extra.rating),
            episodes = merged.episodes.ifEmpty { extra.episodes },
            sources = merged.sources + p.name,
            originalLanguage = merged.originalLanguage ?: extra.originalLanguage,
            countryLanguage = merged.countryLanguage ?: extra.countryLanguage,
            trailer = merged.trailer ?: extra.trailer,
        )
    }
    var episodes = ownEpisodes.await().ifEmpty { merged.episodes }
    if (merged.ref.kind == Kind.Series && episodes.isEmpty()) {
        for ((p, _) in extras) {
            episodes = quiet { p.loadEpisodes(merged.ref, seasons) }.orEmpty()
            if (episodes.isNotEmpty()) break
        }
    }
    merged.copy(episodes = episodes)
}

/** Each site's rating once, IMDb first: "IMDb 7.8 · TMDB 7.5". Null when there is none. */
internal fun joinRatings(vararg ratings: String?): String? =
    ratings.filterNotNull().flatMap { it.split(" · ") }.filter { it.isNotBlank() }
        .distinctBy { it.substringBefore(' ') }
        .sortedBy { if (it.startsWith("IMDb ")) 0 else 1 }
        .joinToString(" · ").ifEmpty { null }

private suspend fun MetadataSource.loadEpisodes(ref: TitleRef, seasons: Set<Int>?): List<EpisodeInfo> =
    if (seasons == null) episodes(ref) else episodes(ref, seasons)
