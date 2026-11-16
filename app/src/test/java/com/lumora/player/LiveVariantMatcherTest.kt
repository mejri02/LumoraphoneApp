package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVariantMatcherTest {
    @Test fun matchesCommonQualityLabelsAndPrefersLowerResolution() {
        val source = "provider-a"
        val current = Item("1", "News HD 1080p", "World", "", "live", srcId = source)
        val fhd = Item("2", "News FHD", "World", "", "live", srcId = source)
        val hd = Item("3", "News [720p]", "World", "", "live", srcId = source)
        val fourK = Item("4", "News (4K)", "World", "", "live", srcId = source)
        val unrelated = Item("5", "News Extra HD", "World", "", "live", srcId = source)

        assertEquals(listOf(hd), liveVariantCandidates(current, listOf(current, fhd, hd, fourK, unrelated)))
    }

    @Test fun doesNotCrossSourcesOrCategories() {
        val current = Item("1", "Sports 4K", "Sports", "", "live", srcId = "a")
        val otherSource = Item("2", "Sports HD", "Sports", "", "live", srcId = "b")
        val otherGroup = Item("3", "Sports HD", "Other", "", "live", srcId = "a")

        assertTrue(liveVariantCandidates(current, listOf(otherSource, otherGroup)).isEmpty())
    }

    @Test fun keepsResolutionTokensOutOfUnrelatedWords() {
        val current = Item("1", "News", "News", "", "live", srcId = "a")
        val candidate = Item("2", "News FHD", "News", "", "live", srcId = "a")
        assertEquals("news", liveVariantTitle("HD News"))
        assertEquals(listOf(candidate), liveVariantCandidates(current, listOf(candidate)))
    }

    @Test fun preservesNonQualityTagsAndUsesUnlabeledSiblingAsLastFallback() {
        val current = Item("1", "World News [UK] 4K", "World", "", "live", srcId = "a")
        val fullHd = Item("2", "World News [UK] FHD", "World", "", "live", srcId = "a")
        val hd = Item("3", "World News [UK] 720p", "World", "", "live", srcId = "a")
        val untagged = Item("4", "World News [UK]", "World", "", "live", srcId = "a")
        val wrongRegion = Item("5", "World News [US] HD", "World", "", "live", srcId = "a")

        assertEquals(
            listOf(fullHd, hd, untagged),
            liveVariantCandidates(current, listOf(current, fullHd, hd, untagged, wrongRegion))
        )
    }
}
