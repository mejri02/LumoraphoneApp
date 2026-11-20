package com.lumora.player

import org.junit.Assert.*
import org.junit.Test

class M3uTest {
    @Test fun parsesValidEntriesAndIgnoresMalformedLinks() {
        val input = """
            #EXTM3U
            #EXTINF:-1 tvg-name="News" group-title="News",News Channel
            https://example.com/live.m3u8
            #EXTINF:-1,Invalid entry
            javascript:alert(1)
            #EXTINF:-1,Movie
            https://example.com/movie.mp4
        """.trimIndent()

        val (live, vod, series) = M3u.parse(input, "test-source")
        assertEquals(1, live.size)
        assertEquals("News Channel", live[0].name)
        assertEquals(1, vod.size)
        assertEquals("Movie", vod[0].name)
        assertTrue(series.isEmpty())
    }

    @Test fun keepsNonAsciiUrlsStripsHeaderSuffixAndAcceptsRtmp() {
        val input = """
            #EXTM3U
            #EXTINF:-1 group-title="Arabic",قناة
            http://example.com/live/قناة.m3u8
            #EXTINF:-1,Piped
            http://example.com/piped.ts|User-Agent=VLC
            #EXTINF:-1,Rtmp
            rtmp://example.com/live/stream
        """.trimIndent()
        val (live, _, _) = M3u.parse(input, "t")
        assertEquals(3, live.size)
        assertEquals("http://example.com/piped.ts", live[1].id)
        assertEquals("http://example.com/piped.ts|User-Agent=VLC", live[1].url)
    }

    @Test fun toleratesEmptyOrCorruptedPlaylist() {
        val (live, vod, series) = M3u.parse("not a playlist\nhttps://example.com/good.m3u8\nhttp://", "test")
        assertEquals(1, live.size)
        assertTrue(vod.isEmpty())
        assertTrue(series.isEmpty())
    }

    @Test fun apostropheInsideQuotedAttributeKeepsTheTitle() {
        val input = """
            #EXTM3U
            #EXTINF:-1 tvg-name="Kid's TV" group-title="Kids",Kids Channel
            https://example.com/live/kids.m3u8
        """.trimIndent()
        val (live, _, _) = M3u.parse(input, "t")
        assertEquals(1, live.size)
        assertEquals("Kids Channel", live[0].name)
        assertEquals("Kids", live[0].group)
    }

    @Test fun twentyFourSevenChannelsStayLive() {
        val input = """
            #EXTM3U
            #EXTINF:-1,Comedy 24x7
            https://example.com/live/comedy.m3u8
            #EXTINF:-1,Show 2x05
            https://example.com/live/show.m3u8
        """.trimIndent()
        val (live, vod, _) = M3u.parse(input, "t")
        assertEquals(listOf("Comedy 24x7"), live.map { it.name })
        assertEquals(listOf("Show 2x05"), vod.map { it.name })
    }
    @Test fun extGrpAppliesOnlyToTheNextEntry() {
        val input = """
            #EXTM3U
            #EXTGRP:News
            #EXTINF:-1,First channel
            https://example.com/first.ts
            #EXTINF:-1,Second channel
            https://example.com/second.ts
        """.trimIndent()

        val (live, _, _) = M3u.parse(input, "t")
        assertEquals(listOf("News", "Uncategorized"), live.map { it.group })
    }

}
