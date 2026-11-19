package com.lumora.player

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CatalogRoomTest {
    private lateinit var database: CatalogDatabase
    private lateinit var storage: RoomCatalogStorage

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication() as Context
        database = Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = RoomCatalogStorage(database, CatalogCache)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roomStorageRoundTripsItemsAndSnapshotTime() = runTest {
        val source = Source("source", "Source", "xtream", "https://example.test")
        val item = Item(
            id = "1",
            name = "News One",
            group = "News",
            logo = "",
            kind = "live",
            srcId = source.id
        )
        val sourceKey = catalogCacheKey(source)

        storage.write(sourceKey, "live", listOf(item))

        assertEquals(listOf(item), storage.read(sourceKey, "live"))
        assertTrue(storage.time(sourceKey, "live") > 0L)
    }

    @Test
    fun categoryCountsAndFullTextSearchUseRoomIndexes() = runTest {
        val source = Source("source", "Source", "xtream", "https://example.test")
        val sourceKey = catalogCacheKey(source)
        val items = listOf(
            Item("1", "Morning News", "News", "", "live", srcId = source.id),
            Item("2", "Evening News", "News", "", "live", srcId = source.id),
            Item("3", "Sports Daily", "Sports", "", "live", srcId = source.id)
        )
        database.catalogDao().replace(
            sourceKey,
            "live",
            items.map { it.toCatalogEntity(sourceKey) },
            10L
        )

        val categories = database.catalogDao().categoryCounts(sourceKey, "live")
        val matches = database.catalogDao().search(sourceKey, "live", "\"Morning\"*")

        assertEquals(listOf(CategoryCountRow("News", 2), CategoryCountRow("Sports", 1)), categories)
        assertEquals(listOf(items.first()), matches.map(CatalogItemEntity::toItem))
    }

    @Test
    fun roomPagingSourceLoadsCatalogRowsInSortedOrder() = runTest {
        val source = Source("source", "Source", "xtream", "https://example.test")
        val sourceKey = catalogCacheKey(source)
        val items = listOf(
            Item("1", "Zulu", "News", "", "live", srcId = source.id),
            Item("2", "Alpha", "News", "", "live", srcId = source.id)
        )
        database.catalogDao().replace(
            sourceKey,
            "live",
            items.map { it.toCatalogEntity(sourceKey) },
            10L
        )

        val result = database.catalogDao().pagingItems(sourceKey, "live", "name").load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = 10,
                placeholdersEnabled = false
            )
        )

        assertTrue(result is PagingSource.LoadResult.Page)
        val page = result as PagingSource.LoadResult.Page
        assertEquals(listOf("Alpha", "Zulu"), page.data.map { it.name })
    }

    @Test
    fun roomStorageReadsFallbackWhenRoomHasNoSnapshot() = runTest {
        val context = RuntimeEnvironment.getApplication() as Context
        val source = Source("fallback", "Fallback", "xtream", "https://fallback.test")
        val sourceKey = catalogCacheKey(source)
        val item = Item("1", "Fallback item", "News", "", "live", srcId = source.id)
        CatalogCache.init(context)
        CatalogCache.clear()
        CatalogCache.writeFallback(sourceKey, "live", listOf(item))

        assertEquals(listOf(item), storage.read(sourceKey, "live"))
        assertNull(database.catalogDao().snapshotTime(sourceKey, "live"))
    }

    @Test
    fun legacyPrimaryCacheIsImportedAndKeptAsFallback() = runTest {
        val context = RuntimeEnvironment.getApplication() as Context
        val source = Source("migrated", "Migrated", "xtream", "https://migrated.test")
        val sourceKey = catalogCacheKey(source)
        val item = Item("1", "Migrated item", "News", "", "live", srcId = source.id)
        Store.init(context)
        context.getSharedPreferences("lumora", Context.MODE_PRIVATE).edit().clear().commit()
        Store.saveSources(listOf(source))
        CatalogCache.init(context)
        CatalogCache.clear()
        CatalogCache.write(sourceKey, "live", listOf(item))

        database.close()
        database = Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = RoomCatalogStorage(database, CatalogCache)

        assertEquals(listOf(item), storage.read(sourceKey, "live"))
        assertNotNull(database.catalogDao().snapshotTime(sourceKey, "live"))
        assertNull(CatalogCache.read(sourceKey, "live"))
        assertEquals(listOf(item), CatalogCache.readFallback(sourceKey, "live"))
    }
}
