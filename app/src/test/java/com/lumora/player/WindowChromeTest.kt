package com.lumora.player

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WindowChromeTest {
    @Test
    fun orientationChangeSkipsARepeatedRequest() {
        assertNull(
            orientationChange(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ),
        )
    }

    @Test
    fun orientationChangeRequestsPortraitWhenLeavingFullscreen() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            orientationChange(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ),
        )
    }
}
