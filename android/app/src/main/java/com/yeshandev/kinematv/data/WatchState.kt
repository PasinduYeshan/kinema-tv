package com.yeshandev.kinematv.data

import com.yeshandev.kinematv.model.TitleRef
import java.text.SimpleDateFormat
import java.util.Calendar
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
    byTitle[id].orEmpty().map { (key, p) ->
        val k = parseProgressKey(key)
        TitleProgress(k.season, k.episode, p.positionMs, p.durationMs, p.watched) to p.updatedAt
    }

/** When a movie or episode of the title was last finished (played to the end or marked); null if never. */
fun LibraryData.lastFinishedAt(id: String): Long? =
    byTitle[id].orEmpty().filter { it.value.watched }.maxOfOrNull { it.value.updatedAt }

/**
 * True for a playback that stopped partway and still resumes. One left before a later
 * episode was finished does not: that series carries on after the finished one instead.
 */
fun LibraryData.resumable(id: String, p: Progress): Boolean =
    !p.watched && p.positionMs > 0 && p.updatedAt > (lastFinishedAt(id) ?: Long.MIN_VALUE)

/** The resumable playback of a title (any episode) touched last: where Continue watching resumes. */
fun LibraryData.resumePoint(id: String): TitleProgress? {
    val finishedAt = lastFinishedAt(id) ?: Long.MIN_VALUE
    return playbacks(id).filter { it.first.unfinished && it.second > finishedAt }.maxByOrNull { it.second }?.first
}

/** The playback of a title touched last, finished or not; null when it was never played. */
fun LibraryData.lastPlayed(id: String): TitleProgress? =
    playbacks(id).filter { it.first.unfinished || it.first.watched }.maxByOrNull { it.second }?.first

/** Titles with a resumable position, newest first, without the ones taken off the row. */
fun LibraryData.continueWatching(): List<TitleRef> {
    val latest = HashMap<String, Long>()
    for ((id, entries) in byTitle) {
        if (id in hiddenFromContinue) continue
        val finishedAt = entries.filter { it.value.watched }.maxOfOrNull { it.value.updatedAt } ?: Long.MIN_VALUE
        entries.filter { !it.value.watched && it.value.positionMs > 0 && it.value.updatedAt > finishedAt }
            .maxOfOrNull { it.value.updatedAt }
            ?.let { latest[id] = it }
    }
    val known = (history.map { it.title } + recent + titles.map { it.title }).reversed().associateBy { it.id }
    return latest.entries.sortedByDescending { it.value }.mapNotNull { known[it.key] }
}

/**
 * The history after a save from the player: the movie or episode moves to the
 * top with the time. A playback joins only once it has run a minute or
 * finished, so opening one by mistake leaves no entry.
 */
fun LibraryData.historyAfterPlaying(title: TitleRef, season: Int?, episode: Int?, positionMs: Long, watched: Boolean, now: Long): List<HistoryEntry> {
    val same = { e: HistoryEntry -> e.title.id == title.id && e.season == season && e.episode == episode }
    if (history.none(same) && !watched && positionMs < HISTORY_AFTER_MS) return history
    return (listOf(HistoryEntry(title, season, episode, now)) + history.filterNot(same)).take(HISTORY_MAX)
}

/**
 * A first history from the progress saved before there was one: each movie or
 * episode played for a minute or to the end, newest first. Episodes only
 * marked watched (no position or length) and titles with no saved name are
 * left out.
 */
fun LibraryData.seededHistory(): List<HistoryEntry> {
    val known = (recent + titles.map { it.title }).reversed().associateBy { it.id }
    return progress.mapNotNull { (key, p) ->
        val played = p.positionMs >= HISTORY_AFTER_MS || (p.watched && p.durationMs != null)
        if (!played) return@mapNotNull null
        val k = parseProgressKey(key)
        val title = known[k.id] ?: return@mapNotNull null
        HistoryEntry(title, k.season, k.episode, p.updatedAt)
    }.sortedByDescending { it.at }.take(HISTORY_MAX)
}

const val HISTORY_AFTER_MS = 60_000L
const val HISTORY_MAX = 300

/** Where a history entry stands now: "Watched", or the time left. */
fun LibraryData.historyStatus(e: HistoryEntry): String? {
    val p = entry(e.title.id, e.season, e.episode) ?: return null
    if (p.watched) return "Watched"
    val d = p.durationMs?.takeIf { it > 0 } ?: return null
    return timeLeft((d - p.positionMs).coerceAtLeast(0))
}

/** A day heading for the history: "Today", "Yesterday", "Wednesday 3 December", or with the year when it isn't this one. */
fun historyDay(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    fun day(ms: Long) = Calendar.getInstance(zone).apply { timeInMillis = ms }
    val a = day(at)
    val n = day(now)
    val sameYear = a.get(Calendar.YEAR) == n.get(Calendar.YEAR)
    if (sameYear && a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)) return "Today"
    val y = day(now).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (a.get(Calendar.YEAR) == y.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)) return "Yesterday"
    val pattern = if (sameYear) "EEEE d MMMM" else "d MMMM yyyy"
    return SimpleDateFormat(pattern, Locale.UK).apply { timeZone = zone }.format(at)
}

/** The time of day in the TV's own style: "21:40" or "9:40 PM". */
fun historyTime(at: Long, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, locale).apply { timeZone = zone }.format(at)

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
