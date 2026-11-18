package com.lumora.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

interface CatalogStorage {
    fun time(sourceKey: String, kind: String): Long
    suspend fun read(sourceKey: String, kind: String): List<Item>?
    suspend fun write(sourceKey: String, kind: String, items: List<Item>)
    fun clear()
    fun clearSource(sourceKey: String)
}

class LegacyCatalogStorage @Inject constructor(
    private val cache: CatalogCache
) : CatalogStorage {
    override fun time(sourceKey: String, kind: String): Long = cache.time(sourceKey, kind)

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
    private val storage: CatalogStorage
) {
    data class NetworkCatalog(
        val items: Map<String, List<Item>>
    )

    fun cacheKey(source: Source): String {
        val raw = "${source.type}|${source.url.trim().trimEnd('/')}|${source.user.trim()}|${source.pass}|" +
            "${source.format}|${source.mac}|${source.proxy}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return "${source.id}_$digest"
    }

    fun isStale(source: Source, kind: String, refreshHours: Int, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val timestamp = storage.time(cacheKey(source), kind)
        if (timestamp == 0L) return true
        if (refreshHours <= 0) return false
        return nowMillis - timestamp > refreshHours * 3_600_000L
    }

    fun time(source: Source, kind: String): Long = storage.time(cacheKey(source), kind)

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

        val result = Net.stream(source.url.trim(), 300) { reader ->
            M3u.parse(reader.buffered().lineSequence(), source.id)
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
