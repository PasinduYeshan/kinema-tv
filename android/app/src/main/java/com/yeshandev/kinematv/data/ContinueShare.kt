package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.TitleRef
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * One Continue watching item as another app on the TV (a home screen such as
 * Foyer) sees it: what to show, how far it got, and the link that resumes it.
 */
data class ContinueRow(
    val title: TitleRef,
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    val durationMs: Long?,
    val updatedAt: Long,
    /** A wide picture for the card. Known only for IMDb titles, from the same image service Cinemeta uses. */
    val backdrop: String?,
    val link: String,
)

/** The Continue watching row, newest first, as [continueWatching] shows it inside the app. */
fun LibraryData.continueRows(limit: Int = 20): List<ContinueRow> =
    continueWatching().take(limit).mapNotNull { title ->
        val at = resumePoint(title.id) ?: return@mapNotNull null
        val updated = entry(title.id, at.season, at.episode)?.updatedAt ?: 0L
        ContinueRow(
            title = title,
            season = at.season,
            episode = at.episode,
            positionMs = at.positionMs,
            durationMs = at.durationMs,
            updatedAt = updated,
            backdrop = title.imdbId?.let { "https://images.metahub.space/background/medium/$it/img" },
            link = ResumeLink(title.id, title.kind, at.season, at.episode).toString(),
        )
    }

/** A title the library knows by ID (history, recently opened or the watchlist), or null. */
fun LibraryData.knownTitle(id: String): TitleRef? =
    history.firstOrNull { it.title.id == id }?.title
        ?: recent.firstOrNull { it.id == id }
        ?: titles.firstOrNull { it.title.id == id }?.title

/**
 * `kinema://play/<id>?kind=series&s=2&e=4`: opens the title and starts it where it
 * was left. Only the ID, kind and episode travel in the link; the rest comes
 * from the library.
 */
data class ResumeLink(val id: String, val kind: Kind, val season: Int? = null, val episode: Int? = null) {
    override fun toString(): String {
        val query = buildList {
            add("kind=" + if (kind == Kind.Series) "series" else "movie")
            if (season != null && episode != null) {
                add("s=$season")
                add("e=$episode")
            }
        }.joinToString("&")
        return "$SCHEME://$HOST/${URLEncoder.encode(id, "UTF-8")}?$query"
    }

    companion object {
        const val SCHEME = "kinema"
        const val HOST = "play"

        /** The link, or null for anything that isn't a well-formed Kinema play link. */
        fun parse(link: String?): ResumeLink? {
            val uri = runCatching { URI(link ?: return null) }.getOrNull() ?: return null
            if (uri.scheme != SCHEME || uri.host != HOST) return null
            val id = uri.rawPath?.removePrefix("/")?.takeIf { it.isNotEmpty() && '/' !in it }
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.takeIf { it.isNotBlank() && it.length <= 200 } ?: return null
            val query = uri.rawQuery.orEmpty().split('&').mapNotNull {
                val (k, v) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: return@mapNotNull null
                k to v
            }.toMap()
            val kind = when (query["kind"]) {
                "series" -> Kind.Series
                "movie" -> Kind.Movie
                else -> return null
            }
            val season = query["s"]?.toIntOrNull()?.takeIf { it >= 0 }
            val episode = query["e"]?.toIntOrNull()?.takeIf { it >= 0 }
            return if (kind == Kind.Series && season != null && episode != null) ResumeLink(id, kind, season, episode)
            else ResumeLink(id, kind)
        }
    }
}
