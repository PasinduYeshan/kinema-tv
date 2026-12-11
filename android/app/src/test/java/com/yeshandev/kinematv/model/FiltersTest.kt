package com.yeshandev.kinematv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    @Test
    fun yearsCoverWholeDecadesAndTheYearsBeforeAndNow() {
        assertEquals("2010-01-01" to "2019-12-31", Years.Y2010s.range(2026))
        assertEquals("2026-01-01" to "2026-12-31", Years.ThisYear.range(2026))
        assertEquals("2025-01-01" to "2025-12-31", Years.LastYear.range(2026))
        assertEquals(null to "1979-12-31", Years.Before1980.range(2026))
        assertEquals(null to null, Years.All.range(2026))
    }

    @Test
    fun summaryReadsAsOneLine() {
        assertEquals("All genres", Filters().summary)
        assertEquals("Crime, in Korean, from the 2010s, rated 7+", Filters(Genre.Crime, Years.Y2010s, MinRating.Seven, Origin.Korean).summary)
        assertEquals("All genres, made in India", Filters(origin = Origin.India).summary)
    }

    @Test
    fun keysRoundTripAndBadOnesAreRefused() {
        val f = Filters(Genre.SciFi, Years.Before1980, MinRating.Eight, Origin.SriLanka)
        assertEquals(f, Filters.parse(f.key))
        assertEquals(Filters(), Filters.parse(Filters().key))
        assertNull(Filters.parse("Nope|All|All|All"))
        assertNull(Filters.parse("only|three|parts"))
    }

    @Test
    fun tilesStartWithTheirOwnFilters() {
        assertEquals(Filters(), Filters.of(Category.All))
        assertEquals(Filters(genre = Genre.Crime), Filters.of(Category.OfGenre(Genre.Crime)))
        assertEquals(Filters(genre = Genre.Animation, origin = Origin.Japanese), Filters.of(Category.OfRegion(Region.Anime)))
        assertNull(Filters.of(Category.Person(1, "Someone")))
        assertTrue(Category.tiles.first() == Category.All)
        assertEquals(Category.All, Category.parse("all"))
    }
}
