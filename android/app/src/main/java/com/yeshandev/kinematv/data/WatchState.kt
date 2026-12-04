package com.yeshandev.kinematv.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** One saved playback of a title: which episode (none for a movie) and how far it got. */
data class TitleProgress(
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    val durationMs: Long?,
    val watched: Boolean,
) {
    val unfinished: Boolean get() = !watched && positionMs > 0

    /** How far in, 0..1, for an unfinished playback with a known length. */
    val fraction: Float? get() = durationMs?.takeIf { unfinished && it > 0 }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }

    val leftMs: Long? get() = durationMs?.takeIf { unfinished && it > 0 }?.let { (it - positionMs).coerceAtLeast(0) }

    /** "S1 E3", or null for a movie. */
    val episodeLabel: String? get() = episodeLabel(season, episode)
}

fun episodeLabel(season: Int?, episode: Int?): String? =
    if (season != null && episode != null) "S$season E$episode" else null

private fun LibraryData.playbacks(id: String): List<Pair<TitleProgress, Long>> =
    progress.mapNotNull { (key, p) ->
        if (key != id && !key.startsWith("$id:")) return@mapNotNull null
        val parts = key.removePrefix(id).split(':').drop(1).mapNotNull { it.toIntOrNull() }
        TitleProgress(parts.getOrNull(0), parts.getOrNull(1), p.positionMs, p.durationMs, p.watched) to p.updatedAt
    }

/** The unfinished playback of a title (any episode) touched last: where Continue watching resumes. */
fun LibraryData.resumePoint(id: String): TitleProgress? =
    playbacks(id).filter { it.first.unfinished }.maxByOrNull { it.second }?.first

/** The playback of a title touched last, finished or not; null when it was never played. */
fun LibraryData.lastPlayed(id: String): TitleProgress? =
    playbacks(id).filter { it.first.unfinished || it.first.watched }.maxByOrNull { it.second }?.first

/** "19 min left", "1 h 48 min left", "Under a minute left". */
fun timeLeft(ms: Long): String {
    val minutes = ((ms + 59_999) / 60_000).toInt()
    if (ms < 60_000) return "Under a minute left"
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min left"
        m == 0 -> "$h h left"
        else -> "$h h $m min left"
    }
}

/** Whether an episode's release date (date first, as the catalog gives it) falls within the [days] days up to [nowMs]. */
fun releasedRecently(released: String?, nowMs: Long, days: Int = 14): Boolean {
    val date = released?.take(10)?.takeIf { DATE.matches(it) } ?: return false
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val today = format.format(nowMs)
    val from = format.format(nowMs - days * 86_400_000L)
    return date in from..today
}

private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
