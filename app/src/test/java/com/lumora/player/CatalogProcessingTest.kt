package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogProcessingTest {
    @Test
    fun liveChannelsStayAlphabeticalRegardlessOfSelectedSort() {
        val items = listOf(
            Item("1", "Zulu", "", "", "live", added = 10),
            Item("2", "Alpha", "", "", "live", added = 1)
        )

        assertEquals(listOf("Alpha", "Zulu"), sortCatalogItems(items, "latest").map { it.name })
    }

    @Test
    fun nonLiveCatalogHonorsRatingSort() {
        val items = listOf(
            Item("1", "Alpha", "", "", "vod", rating = 4.0),
            Item("2", "Zulu", "", "", "vod", rating = 8.0)
        )

        assertEquals(listOf("Zulu", "Alpha"), sortCatalogItems(items, "rating").map { it.name })
    }

    @Test
    fun gridDeduplicatesAndCapsAfterOrdering() {
        val first = Item("1", "First", "", "", "vod", added = 1)
        val duplicate = first.copy(name = "Duplicate", added = 3)
        val second = Item("2", "Second", "", "", "vod", added = 2)

        val result = gridCatalogItems(listOf(first, duplicate, second), "latest", limit = 2)

        assertEquals(listOf("Duplicate", "Second"), result.map { it.name })
    }

    @Test
    fun gridCanPreserveCallerOrdering() {
        val items = listOf(
            Item("2", "Zulu", "", "", "live"),
            Item("1", "Alpha", "", "", "live")
        )

        assertEquals(
            listOf("Zulu", "Alpha"),
            gridCatalogItems(items, "name", preserveOrder = true).map { it.name }
        )
    }

    @Test
    fun boundedGridSortMatchesFullSortForEverySortMode() {
        val items = (0 until 500).map { index ->
            Item(
                id = (index % 83).toString(),
                name = "Title ${(index * 17) % 101}",
                group = "Group ${index % 9}",
                logo = "",
                kind = if (index % 4 == 0) "live" else "vod",
                srcId = "source-${index % 3}",
                added = (index * 37L) % 119L,
                rating = ((index * 13) % 51) / 10.0
            )
        }

        for (sort in listOf("latest", "oldest", "rating", "name")) {
            val expected = sortCatalogItems(items, sort).distinctBy { it.key }.take(37)
            assertEquals(expected, gridCatalogItems(items, sort, limit = 37))
        }
    }
    @Test
    fun nonFiniteProviderRatingsAreNormalizedBeforeSortingAndStorage() {
        assertEquals(0.0, normalizedRating(Double.NaN), 0.0)
        assertEquals(0.0, normalizedRating(Double.POSITIVE_INFINITY), 0.0)
        assertEquals(8.5, normalizedRating(8.5), 0.0)
    }

}
