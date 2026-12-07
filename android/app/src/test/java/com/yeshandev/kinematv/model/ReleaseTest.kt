package com.yeshandev.kinematv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun movie(released: String? = null, year: String? = null) =
        TitleRef("tt1", Kind.Movie, "A film", year = year, released = released)

    @Test
    fun readsBothProviderDateShapes() {
        assertEquals("2026-12-18", Release.date("2026-12-18T00:00:00.000Z"))
        assertEquals("2026-12-18", Release.date("2026-12-18"))
        assertNull(Release.date("2026"))
        assertNull(Release.date(""))
        assertNull(Release.date(null))
    }

    @Test
    fun aLaterDateIsNotOutYet() {
        assertTrue(Release.notOutYet(movie("2026-12-18T00:00:00.000Z"), "2026-12-07"))
        assertFalse(Release.notOutYet(movie("2026-12-07"), "2026-12-07"))
        assertFalse(Release.notOutYet(movie("2026-03-01"), "2026-12-07"))
    }

    @Test
    fun withoutADateOnlyALaterYearCounts() {
        assertTrue(Release.notOutYet(movie(year = "2027"), "2026-12-07"))
        assertFalse(Release.notOutYet(movie(year = "2026"), "2026-12-07"))
        // A series' year range starts with the year it began.
        assertFalse(Release.notOutYet(movie(year = "2019–2024"), "2026-12-07"))
        assertFalse(Release.notOutYet(movie(), "2026-12-07"))
    }

    @Test
    fun theDateWinsOverTheYear() {
        assertFalse(Release.notOutYet(movie("2026-11-01", year = "2027"), "2026-12-07"))
    }

    @Test
    fun formatsDays() {
        assertEquals("18 Dec", Release.shortDay("2026-12-18T00:00:00.000Z"))
        assertEquals("18 Dec 2026", Release.fullDay("2026-12-18"))
        assertNull(Release.fullDay("2026-13-40"))
        assertNull(Release.shortDay(null))
    }
}
