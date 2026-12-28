package com.watube.yard.util

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveEdgeTest {
    @Test
    fun `a few seconds of drift are still the live`() {
        assertEquals(0, LiveEdge.delayMs(positionMs = 60_000, livePositionMs = 60_000))
        assertEquals(0, LiveEdge.delayMs(positionMs = 45_000, livePositionMs = 60_000))
    }

    @Test
    fun `ahead of the default position is the live too`() {
        assertEquals(0, LiveEdge.delayMs(positionMs = 70_000, livePositionMs = 60_000))
    }

    @Test
    fun `going back shows the whole delay`() {
        assertEquals(15_001, LiveEdge.delayMs(positionMs = 44_999, livePositionMs = 60_000))
        assertEquals(3_600_000, LiveEdge.delayMs(positionMs = 0, livePositionMs = 3_600_000))
    }
}
