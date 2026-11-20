package com.lumora.player

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Database
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Room
import androidx.room.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Entity(
    tableName = "catalog_items",
    indices = [
        Index(value = ["itemKey"], unique = true),
        Index(value = ["sourceKey", "sourceId", "kind"]),
        Index(value = ["sourceKey", "kind", "groupName"]),
        Index(value = ["sourceKey", "kind", "normalizedName"])
    ]
)
data class CatalogItemEntity(
    @PrimaryKey(autoGenerate = true)
    val databaseId: Long = 0L,
    val itemKey: String,
    val sourceKey: String,
    val sourceId: String,
    val kind: String,
    val groupName: String,
    val normalizedName: String,
    val id: String,
    val name: String,
    val logo: String,
    val ext: String,
    val url: String,
    val season: Int,
    val num: Int,
    val added: Long,
    val rating: Double,
    val plot: String,
    val info: String,
    val parent: String,
    val cmd: String
)

@Fts4(
    contentEntity = CatalogItemEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    prefix = [2, 3]
)
@Entity(tableName = "catalog_items_fts")
data class CatalogItemFts(
    val name: String,
    val normalizedName: String,
    val groupName: String
)

@Entity(tableName = "catalog_snapshots", primaryKeys = ["sourceKey", "kind"])
data class CatalogSnapshotEntity(
    val sourceKey: String,
    val kind: String,
    val updatedAt: Long
)

@Dao
interface CatalogDao {
    @Query(
        """
        SELECT * FROM catalog_items
        WHERE sourceKey = :sourceKey AND kind = :kind
        ORDER BY normalizedName COLLATE NOCASE
        """
    )
    suspend fun items(sourceKey: String, kind: String): List<CatalogItemEntity>

    @Query(
        """
        SELECT catalog_items.* FROM catalog_items
        INNER JOIN catalog_items_fts ON catalog_items.rowid = catalog_items_fts.rowid
        WHERE catalog_items.sourceKey = :sourceKey
          AND catalog_items.kind = :kind
          AND catalog_items_fts MATCH :match
        ORDER BY catalog_items.normalizedName COLLATE NOCASE
        """
    )
    suspend fun search(sourceKey: String, kind: String, match: String): List<CatalogItemEntity>

    @Query(
        """
        SELECT * FROM catalog_items
        WHERE sourceKey = :sourceKey AND kind = :kind
        ORDER BY
            CASE WHEN :sort = 'latest' THEN added END DESC,
            CASE WHEN :sort = 'oldest' THEN added END ASC,
            CASE WHEN :sort = 'rating' THEN rating END DESC,
            normalizedName COLLATE NOCASE
        """
    )
    fun pagingItems(sourceKey: String, kind: String, sort: String): PagingSource<Int, CatalogItemEntity>

    @Query(
        """
        SELECT * FROM catalog_items
        WHERE sourceKey = :sourceKey AND kind = :kind AND groupName = :groupName
        ORDER BY
            CASE WHEN :sort = 'latest' THEN added END DESC,
            CASE WHEN :sort = 'oldest' THEN added END ASC,
            CASE WHEN :sort = 'rating' THEN rating END DESC,
            normalizedName COLLATE NOCASE
        """
    )
    fun pagingItemsByGroup(
        sourceKey: String,
        kind: String,
        groupName: String,
        sort: String
    ): PagingSource<Int, CatalogItemEntity>

    @Query(
        """
        SELECT catalog_items.* FROM catalog_items
        INNER JOIN catalog_items_fts ON catalog_items.rowid = catalog_items_fts.rowid
        WHERE catalog_items.sourceKey = :sourceKey
          AND catalog_items.kind = :kind
          AND catalog_items_fts MATCH :match
        ORDER BY catalog_items.normalizedName COLLATE NOCASE
        """
    )
    fun pagingSearch(sourceKey: String, kind: String, match: String): PagingSource<Int, CatalogItemEntity>

    @Query(
        """
        SELECT groupName, COUNT(*) AS itemCount
        FROM catalog_items
        WHERE sourceKey = :sourceKey AND kind = :kind
        GROUP BY groupName
        ORDER BY groupName COLLATE NOCASE
        """
    )
    suspend fun categoryCounts(sourceKey: String, kind: String): List<CategoryCountRow>

    @Query("SELECT updatedAt FROM catalog_snapshots WHERE sourceKey = :sourceKey AND kind = :kind")
    suspend fun snapshotTime(sourceKey: String, kind: String): Long?

    @Query("SELECT COUNT(*) FROM catalog_snapshots")
    suspend fun snapshotCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<CatalogItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnapshot(snapshot: CatalogSnapshotEntity)

    @Query("DELETE FROM catalog_items WHERE sourceKey = :sourceKey AND kind = :kind")
    suspend fun deleteItems(sourceKey: String, kind: String)

    @Query("DELETE FROM catalog_snapshots WHERE sourceKey = :sourceKey AND kind = :kind")
    suspend fun deleteSnapshot(sourceKey: String, kind: String)

    @Query("DELETE FROM catalog_items WHERE sourceKey = :sourceKey")
    suspend fun deleteSourceItems(sourceKey: String)

    @Query("DELETE FROM catalog_snapshots WHERE sourceKey = :sourceKey")
    suspend fun deleteSourceSnapshots(sourceKey: String)

    @Query("DELETE FROM catalog_items")
    suspend fun deleteAllItems()

    @Query("DELETE FROM catalog_snapshots")
    suspend fun deleteAllSnapshots()

    @Transaction
    suspend fun replace(sourceKey: String, kind: String, items: List<CatalogItemEntity>, updatedAt: Long) {
        deleteItems(sourceKey, kind)
        deleteSnapshot(sourceKey, kind)
        if (items.isNotEmpty()) insertItems(items)
        insertSnapshot(CatalogSnapshotEntity(sourceKey, kind, updatedAt))
    }

    @Transaction
    suspend fun deleteSource(sourceKey: String) {
        deleteSourceItems(sourceKey)
        deleteSourceSnapshots(sourceKey)
    }

    @Transaction
    suspend fun clear() {
        deleteAllItems()
        deleteAllSnapshots()
    }
}

data class CategoryCountRow(
    val groupName: String,
    val itemCount: Int
)

@Database(
    entities = [
        CatalogItemEntity::class,
        CatalogItemFts::class,
        CatalogSnapshotEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao

    companion object {
        fun create(context: Context): CatalogDatabase =
            Room.databaseBuilder(context, CatalogDatabase::class.java, "catalog.db")
                .build()
    }
}

data class CatalogCategory(
    val name: String,
    val count: Int
)

internal fun catalogCacheKey(source: Source): String {
    val raw = "${source.type}|${source.url.trim().trimEnd('/')}|${source.user.trim()}|${source.pass}|" +
        "${source.format}|${source.mac}|${source.proxy}"
    return "${source.id}_${sha256Prefix(raw)}"
}

private fun sha256Prefix(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8))
    .take(12)
    .joinToString("") { "%02x".format(it) }

fun Item.toCatalogEntity(sourceKey: String): CatalogItemEntity = CatalogItemEntity(
    itemKey = key,
    sourceKey = sourceKey,
    sourceId = srcId,
    kind = kind,
    groupName = group,
    normalizedName = name.trim().lowercase(),
    id = id,
    name = name,
    logo = logo,
    ext = ext,
    url = url,
    season = season,
    num = num,
    added = added,
    rating = normalizedRating(rating),
    plot = plot,
    info = info,
    parent = parent,
    cmd = cmd
)

fun CatalogItemEntity.toItem(): Item = Item(
    id = id,
    name = name,
    group = groupName,
    logo = logo,
    kind = kind,
    ext = ext,
    url = url,
    srcId = sourceId,
    season = season,
    num = num,
    added = added,
    rating = normalizedRating(rating),
    plot = plot,
    info = info,
    parent = parent,
    cmd = cmd
)

@Singleton
class RoomCatalogStorage @Inject constructor(
    private val database: CatalogDatabase,
    private val cache: CatalogCache
) : CatalogStorage {
    private val roomUnavailable = AtomicBoolean(false)

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The legacy -> Room import runs off the main thread; every Room access waits for it.
    private val migration: Job = ioScope.launch {
        runCatching { migrateLegacyCatalogs() }.onFailure { roomUnavailable.set(true) }
    }

    override suspend fun time(sourceKey: String, kind: String): Long {
        migration.join()
        if (roomUnavailable.get()) return fallbackTime(sourceKey, kind)
        return try {
            database.catalogDao().snapshotTime(sourceKey, kind) ?: 0L
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            roomUnavailable.set(true)
            fallbackTime(sourceKey, kind)
        }
    }

    override suspend fun read(sourceKey: String, kind: String): List<Item>? {
        migration.join()
        if (roomUnavailable.get()) return fallbackRead(sourceKey, kind)
        return try {
            val dao = database.catalogDao()
            val cached = dao.items(sourceKey, kind)
            if (cached.isNotEmpty() || dao.snapshotTime(sourceKey, kind) != null) {
                cached.map(CatalogItemEntity::toItem)
            } else {
                fallbackRead(sourceKey, kind)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            roomUnavailable.set(true)
            fallbackRead(sourceKey, kind)
        }
    }

    override suspend fun write(sourceKey: String, kind: String, items: List<Item>) {
        migration.join()
        if (roomUnavailable.get()) {
            cache.write(sourceKey, kind, items)
            cache.writeFallback(sourceKey, kind, items)
            return
        }
        try {
            val timestamp = System.currentTimeMillis()
            database.catalogDao().replace(sourceKey, kind, items.map { it.toCatalogEntity(sourceKey) }, timestamp)
            cache.writeFallback(sourceKey, kind, items)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            roomUnavailable.set(true)
            cache.write(sourceKey, kind, items)
            cache.writeFallback(sourceKey, kind, items)
        }
    }

    override fun clear() {
        ioScope.launch {
            migration.join()
            if (!roomUnavailable.get()) {
                runCatching { database.catalogDao().clear() }.onFailure { roomUnavailable.set(true) }
            }
        }
        cache.clear()
    }

    override fun clearSource(sourceKey: String) {
        ioScope.launch {
            migration.join()
            if (!roomUnavailable.get()) {
                runCatching { database.catalogDao().deleteSource(sourceKey) }
                    .onFailure { roomUnavailable.set(true) }
            }
        }
        cache.clearSource(sourceKey)
    }

    private suspend fun migrateLegacyCatalogs() {
        // Store is initialized asynchronously during Application.onCreate. Do not snapshot the
        // source list before its DataStore/fallback/legacy ordering has completed.
        if (Store.isInitialized()) Store.ready.first { it }
        val dao = database.catalogDao()
        if (dao.snapshotCount() > 0) return
        val imported = mutableListOf<Pair<String, String>>()
        val sources = Store.sources()
        for (source in sources) {
            val sourceKey = catalogCacheKey(source)
            for (kind in listOf("live", "vod", "series")) {
                val items = cache.read(sourceKey, kind) ?: continue
                cache.copyToFallback(sourceKey, kind)
                dao.replace(sourceKey, kind, items.map { it.toCatalogEntity(sourceKey) }, cache.time(sourceKey, kind))
                imported += sourceKey to kind
            }
        }
        // The fallback copy is retained for one-version recovery; the old primary files are removed
        // only after every imported snapshot has been committed to Room.
        imported.forEach { (sourceKey, kind) -> cache.deletePrimary(sourceKey, kind) }
    }

    private fun fallbackTime(sourceKey: String, kind: String): Long =
        cache.fallbackTime(sourceKey, kind).takeIf { it > 0L } ?: cache.time(sourceKey, kind)

    private suspend fun fallbackRead(sourceKey: String, kind: String): List<Item>? =
        cache.readFallback(sourceKey, kind) ?: cache.read(sourceKey, kind)
}
