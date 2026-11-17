package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamHeadersTest {
    @Test fun plainUrlIsUntouched() {
        val t = splitStreamHeaders("http://a.com/live.ts")
        assertEquals("http://a.com/live.ts", t.url)
        assertTrue(t.headers.isEmpty())
    }

    @Test fun splitsUserAgentAndReferer() {
        val t = splitStreamHeaders("http://a.com/live.m3u8|User-Agent=MyPlayer/1.0&Referer=http://site.com/")
        assertEquals("http://a.com/live.m3u8", t.url)
        assertEquals("MyPlayer/1.0", t.headers["User-Agent"])
        assertEquals("http://site.com/", t.headers["Referer"])
    }

    @Test fun headerNamesAreNormalized() {
        val t = splitStreamHeaders("http://a.com/x.ts|user-agent=A|referrer=http://r/")
        assertEquals("A", t.headers["User-Agent"])
        assertEquals("http://r/", t.headers["Referer"])
    }

    @Test fun unknownSuffixIsNotTreatedAsHeaders() {
        val t = splitStreamHeaders("http://a.com/x.ts|token=1")
        assertEquals("http://a.com/x.ts|token=1", t.url)
        assertTrue(t.headers.isEmpty())
    }

    @Test fun invalidHeaderValuesAreDropped() {
        val t = splitStreamHeaders("http://a.com/x.ts|User-Agent=caf\u00e9&Referer=http://ok/")
        assertTrue("User-Agent" !in t.headers)
        assertEquals("http://ok/", t.headers["Referer"])
    }
}
