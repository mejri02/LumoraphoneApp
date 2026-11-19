package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGestureLogicTest {
    @Test
    fun verticalGesturesRequireVerticalDominanceAfterTouchSlop() {
        assertEquals(GestureAxis.NONE, classifyGesture(2f, 3f, 8f))
        assertEquals(GestureAxis.VERTICAL, classifyGesture(4f, 20f, 8f))
        assertEquals(GestureAxis.HORIZONTAL, classifyGesture(20f, 4f, 8f))
    }

    @Test
    fun upwardDragRaisesLevelAndDownwardDragLowersIt() {
        assertEquals(0.75f, verticalGestureProgress(0.5f, 100f, 400f), 0.001f)
        assertEquals(0.25f, verticalGestureProgress(0.5f, -100f, 400f), 0.001f)
        assertEquals(1f, verticalGestureProgress(0.9f, 1000f, 400f), 0.001f)
        assertEquals(0f, verticalGestureProgress(0.1f, -1000f, 400f), 0.001f)
    }

    @Test
    fun steppedIndexRejectsOutOfBoundsMoves() {
        assertEquals(1, steppedIndex(3, 0, 1))
        assertEquals(0, steppedIndex(3, 1, -1))
        assertNull(steppedIndex(3, 0, -1))
        assertNull(steppedIndex(3, 2, 1))
    }

    @Test
    fun liveZappingReusesThePlayerOnlyWithinTheSameSource() {
        assertTrue(canReuseLivePlayer(true, "live", "live", "source", "source", false))
        assertFalse(canReuseLivePlayer(false, "live", "live", "source", "source", false))
        assertFalse(canReuseLivePlayer(true, "vod", "live", "source", "source", false))
        assertFalse(canReuseLivePlayer(true, "live", "live", "source", "other", false))
        assertFalse(canReuseLivePlayer(true, "live", "live", "source", "source", true))
    }
}
