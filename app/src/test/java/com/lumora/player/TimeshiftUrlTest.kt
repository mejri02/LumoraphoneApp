package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeshiftUrlTest {
    private val src = Source("1", "n", "xtream", "http://h:80", "u", "p")
    private val item = Item("55", "Ch", "g", "", "live", srcId = "1")

    @Test
    fun buildsTimeshiftAddress() {
        val p = Programme("Show", "", 1000L, 4600L, "2026-11-17 20:30:00", true)
        assertEquals("http://h:80/timeshift/u/p/60/2026-11-17:20-30/55.ts", Xtream.timeshiftUrl(src, item, p))
    }

    @Test
    fun usesHlsExtensionWhenSourceIsHls() {
        val p = Programme("Show", "", 0L, 1800L, "2026-11-17 08:05:00", true)
        assertEquals("http://h:80/timeshift/u/p/30/2026-11-17:08-05/55.m3u8", Xtream.timeshiftUrl(src.copy(format = "m3u8"), item, p))
    }
}
