package com.yeshandev.kinematv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MIN = 60_000L

class SkipRuleTest {
    private val duration = 45 * MIN
    private val intro = Segment(SegmentKind.Intro, 60_000, 110_000)
    private val credits = Segment(SegmentKind.Credits, 43 * MIN, 45 * MIN)

    @Test
    fun keepsTimesThatFitTheFile() {
        assertEquals(listOf(intro, credits), SkipRule.usable(listOf(credits, intro), duration))
    }

    @Test
    fun dropsTimesThatDoNotFitTheFile() {
        val odd = listOf(
            Segment(SegmentKind.Intro, 50 * MIN, 51 * MIN), // past the end
            Segment(SegmentKind.Intro, 30 * MIN, 31 * MIN), // intro in the second half
            Segment(SegmentKind.Recap, 0, 2_000), // too short
            Segment(SegmentKind.Credits, 20 * MIN, 45 * MIN), // credits in the first half
            Segment(SegmentKind.Credits, 25 * MIN, 45 * MIN), // more than 15 minutes from the end
        )
        assertEquals(emptyList<Segment>(), SkipRule.usable(odd, duration))
        assertEquals(emptyList<Segment>(), SkipRule.usable(listOf(intro), 0))
    }

    @Test
    fun creditsRunningPastTheFileEndAtItsEnd() {
        val long = Segment(SegmentKind.Credits, 44 * MIN, 47 * MIN)
        assertEquals(listOf(long.copy(endMs = duration)), SkipRule.usable(listOf(long), duration))
    }

    @Test
    fun introAtTheStartOfTheFileIsKept() {
        val atZero = Segment(SegmentKind.Intro, 0, 30_000)
        assertEquals(atZero, SkipRule.activeAt(SkipRule.usable(listOf(atZero), duration), 0))
    }

    @Test
    fun buttonShowsDuringTheIntroButNotInItsLastMoment() {
        val usable = listOf(intro, credits)
        assertNull(SkipRule.activeAt(usable, 59_999))
        assertEquals(intro, SkipRule.activeAt(usable, 60_000))
        assertEquals(intro, SkipRule.activeAt(usable, 110_000 - SkipRule.END_MARGIN_MS - 1))
        assertNull(SkipRule.activeAt(usable, 110_000 - SkipRule.END_MARGIN_MS))
        assertNull(SkipRule.activeAt(usable, 20 * MIN))
    }

    @Test
    fun creditsStayActiveToTheEnd() {
        val usable = listOf(intro, credits)
        assertEquals(credits, SkipRule.activeAt(usable, 43 * MIN))
        assertEquals(credits, SkipRule.activeAt(usable, duration))
    }

    @Test
    fun nextChangeIsTheNextStartOrEnd() {
        val usable = listOf(intro, credits)
        assertEquals(60_000L, SkipRule.nextChange(usable, 0))
        assertEquals(110_000 - SkipRule.END_MARGIN_MS, SkipRule.nextChange(usable, 60_000))
        assertEquals(43 * MIN, SkipRule.nextChange(usable, 2 * MIN))
        assertNull(SkipRule.nextChange(usable, 44 * MIN))
        assertNull(SkipRule.nextChange(emptyList(), 0))
    }
}
