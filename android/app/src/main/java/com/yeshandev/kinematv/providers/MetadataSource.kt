package com.yeshandev.kinematv.providers

import com.yeshandev.kinematv.model.EpisodeInfo
import com.yeshandev.kinematv.model.Genre
import com.yeshandev.kinematv.model.Kind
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
    /**
     * Null when this provider doesn't know the title. With [episodes] false a
     * provider that needs extra requests for them may leave them out; get them
     * with [episodes] then.
     */
    suspend fun detail(ref: TitleRef, episodes: Boolean = true): TitleDetail?

    /** A series' episodes, for a detail that was loaded without them. */
    suspend fun episodes(ref: TitleRef): List<EpisodeInfo> = detail(ref)?.episodes.orEmpty()
}
