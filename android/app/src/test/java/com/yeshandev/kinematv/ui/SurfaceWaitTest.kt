package com.yeshandev.kinematv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceWaitTest {
    @Test
    fun waitsForTheRealSurfaceBeforeTheFirstStart() {
        val wait = SurfaceWait(3_000)
        assertFalse(wait.allowStandIn(1_000))
        assertTrue(wait.holdReady(1_500))
        assertFalse(wait.allowStandIn(3_999))
    }

    @Test
    fun startsAsBeforeWhenTheSurfaceIsOverdue() {
        val wait = SurfaceWait(3_000)
        assertTrue(wait.holdReady(1_000))
        assertTrue(wait.allowStandIn(4_000))
        assertFalse(wait.holdReady(4_000))
    }

    @Test
    fun neverUsesAStandInOnceStarted() {
        val wait = SurfaceWait(3_000)
        wait.allowStandIn(1_000)
        wait.onStarted()
        // Leaving the app takes the surface away: the decoder is released, not moved to a stand-in.
        assertFalse(wait.allowStandIn(60_000))
        // A paused player without a decoder is not held as buffering.
        assertFalse(wait.holdReady(60_000))
    }
}
