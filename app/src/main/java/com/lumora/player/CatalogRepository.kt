package com.lumora.player

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

interface CatalogStorage {
    suspend fun time(sourceKey: String, kind: String): Long
    suspend fun read(sourceKey: String, kind: String): List<Item>?
    suspend fun write(sourceKey: String, kind: String, items: List<Item>)
    fun clear()
    fun clearSource(sourceKey: String)
}

class LegacyCatalogStorage @Inject constructor(
    private val cache: CatalogCache
) : CatalogStorage {
    override suspend fun time(sourceKey: String, kind: String): Long = withContext(Dispatchers.IO) { cache.time(sourceKey, kind) }

    override suspend fun read(sourceKey: String, kind: String): List<Item>? = cache.read(sourceKey, kind)

    override suspend fun write(sourceKey: String, kind: String, items: List<Item>) {
        cache.write(sourceKey, kind, items)
    }

    override fun clear() {
        cache.clear()
    }

    override fun clearSource(sourceKey: String) {
        cache.clearSource(sourceKey)
    }
}

@Singleton
class CatalogRepository @Inject constructor(
    private val storage: CatalogStorage,
    @ApplicationContext private val context: Context
) {
    data class NetworkCatalog(
        val items: Map<String, List<Item>>
    )

    fun cacheKey(source: Source): String = catalogCacheKey(source)

    suspend fun isStale(source: Source, kind: String, refreshHours: Int, nowMillis: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            val timestamp = storage.time(cacheKey(source), kind)
            if (timestamp == 0L) true
            else refreshHours > 0 && nowMillis - timestamp > refreshHours * 3_600_000L
        }

    suspend fun time(source: Source, kind: String): Long =
        withContext(Dispatchers.IO) { storage.time(cacheKey(source), kind) }

    suspend fun read(source: Source, kind: String): List<Item>? =
        withContext(Dispatchers.IO) { storage.read(cacheKey(source), kind) }

    suspend fun write(source: Source, kind: String, items: List<Item>) {
        withContext(Dispatchers.IO) { storage.write(cacheKey(source), kind, items) }
    }

    /**
     * Fetches one catalog tab, or all three tabs for an M3U source. The protocol-specific parsing
     * remains in Xtream, Stalker, and M3u; this repository owns the catalog data boundary.
     */
    suspend fun fetch(source: Source, kind: String): NetworkCatalog {
        if (source.type == "xtream" || source.type == "stalker") {
            val list = if (source.type == "xtream") {
                Xtream.catalog(source, kind)
            } else {
                Stalker.catalog(source, kind)
            }
            return NetworkCatalog(mapOf(kind to list))
        }

        val playlistDir = java.io.File(context.filesDir, "playlists")
        val parentContext = currentCoroutineContext()
        val result = Net.stream(
            source.url.trim(),
            300,
            allowedPlaylistDir = playlistDir
        ) { reader ->
            M3u.parse(reader.buffered().lineSequence(), source.id) { parentContext.ensureActive() }
        }
        return NetworkCatalog(
            mapOf(
                "live" to result.first,
                "vod" to result.second,
                "series" to emptyList()
            )
        )
    }

    fun clear() = storage.clear()

    fun clearSource(source: Source) = storage.clearSource(cacheKey(source))

    fun clearSourceKey(sourceKey: String) = storage.clearSource(sourceKey)
}
