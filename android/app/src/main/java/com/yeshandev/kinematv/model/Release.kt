package com.yeshandev.kinematv.model

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Release dates as the providers give them: Cinemeta `released`
 * (`2026-12-18T00:00:00.000Z`), TMDB `release_date` / `first_air_date`
 * (`2026-12-18`). Days are compared as `yyyy-MM-dd` text.
 */
object Release {
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

    /** The `yyyy-MM-dd` part of [raw], or null when it isn't a date. */
    fun date(raw: String?): String? = raw?.take(10)?.takeIf { DATE.matches(it) }

    /** Today on this TV, as `yyyy-MM-dd`. */
    fun today(nowMs: Long = System.currentTimeMillis()): String {
        // Every poster asks when it first shows; the answer changes once a day.
        todayCache?.let { (at, day) -> if (nowMs - at in 0 until TODAY_KEPT_MS) return day }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nowMs).also { todayCache = nowMs to it }
    }

    @Volatile private var todayCache: Pair<Long, String>? = null
    private const val TODAY_KEPT_MS = 60_000L

    /**
     * True when the title comes out after [today]: its date is later, or it has
     * no date and its year is a later one. Such a title has no sources yet.
     */
    fun notOutYet(title: TitleRef, today: String): Boolean {
        date(title.released)?.let { return it > today }
        val year = title.year?.take(4)?.toIntOrNull() ?: return false
        return year > (today.take(4).toIntOrNull() ?: return false)
    }

    /** "18 Dec" for a date this year or next, short enough for a poster badge. */
    fun shortDay(raw: String?): String? = format(raw, "d MMM")

    /** "18 Dec 2026". */
    fun fullDay(raw: String?): String? = format(raw, "d MMM yyyy")

    private fun format(raw: String?, pattern: String): String? {
        val day = date(raw) ?: return null
        val parsed = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(day) }.getOrNull() ?: return null
        return SimpleDateFormat(pattern, Locale.UK).format(parsed)
    }
}
