package com.yeshandev.kinematv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchesTest {
    @Test
    fun newestFirstWithoutRepeatsAndAtMostEight() {
        var list = emptyList<String>()
        for (q in listOf("dune", "from", "Dune")) list = RecentSearches.remember(list, q)
        assertEquals(listOf("Dune", "from"), list)
        for (i in 1..10) list = RecentSearches.remember(list, "q$i")
        assertEquals(RecentSearches.MAX, list.size)
        assertEquals("q10", list.first())
    }
}
