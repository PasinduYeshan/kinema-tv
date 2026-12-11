package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.model.Category
import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Filters
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.Listing
import com.yeshandev.kinematv.model.Page
import com.yeshandev.kinematv.model.Sort
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef

/** A metadata provider. Inactive providers (missing credential) are skipped, not errors. */
interface MetadataSource {
    val name: String
    val active: Boolean
    suspend fun popular(kind: Kind, page: Int = 1): List<TitleRef>
    /** Popular titles of one genre; empty when this provider has no such genre for [kind]. */
    suspend fun genre(kind: Kind, genre: Genre): List<TitleRef>
    suspend fun search(kind: Kind, query: String): List<TitleRef>

    /** Whether this provider can give [listing] now. Most offer none. */
    fun offers(listing: Listing): Boolean = false

    /** The titles of [listing]; only called when [offers] says so. */
    suspend fun listing(kind: Kind, listing: Listing): List<TitleRef> = emptyList()

    /** Whether this provider can list [kind] narrowed by [filters], in [sort]. */
    fun canFind(kind: Kind, filters: Filters, sort: Sort): Boolean = false

    /** One page of [kind] narrowed by [filters], counted from 1; only called when [canFind] says so. */
    suspend fun find(kind: Kind, filters: Filters, sort: Sort, page: Int): Page = Page(emptyList(), more = false)

    /** The orders this provider can list [category]'s [kind] in, the default first. Empty: it can't list it. */
    fun sorts(category: Category, kind: Kind): List<Sort> =
        Filters.of(category)?.let { f -> Sort.entries.filter { canFind(kind, f, it) } }.orEmpty()

    /** One page of [category], counted from 1; only called with a sort [sorts] gives. */
    suspend fun browse(category: Category, kind: Kind, sort: Sort, page: Int): Page =
        Filters.of(category)?.let { find(kind, it, sort, page) } ?: Page(emptyList(), more = false)
    /**
     * Null when this provider doesn't know the title. With [episodes] false a
     * provider that needs extra requests for them may leave them out; get them
     * with [episodes] then.
     */
    suspend fun detail(ref: TitleRef, episodes: Boolean = true): TitleDetail?

    /** A series' episodes, for a detail that was loaded without them. */
    suspend fun episodes(ref: TitleRef): List<EpisodeInfo> = detail(ref)?.episodes.orEmpty()

    /** True when episodes cost a request per season, so loading fewer seasons is worth it. */
    val seasonsSeparately: Boolean get() = false

    /**
     * Only the episodes of [seasons]. A provider that loads a season per request
     * (TMDB) asks for just those; others filter their whole list.
     */
    suspend fun episodes(ref: TitleRef, seasons: Set<Int>): List<EpisodeInfo> = episodes(ref).filter { it.season in seasons }
}
