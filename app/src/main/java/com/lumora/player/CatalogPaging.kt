package com.lumora.player

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room-backed catalog queries for the grid and search screens. The existing AppVM list state stays
 * in place during the storage migration; new screens can collect these flows incrementally.
 */
@Singleton
class CatalogPaging @Inject constructor(
    private val database: CatalogDatabase
) {
    fun items(source: Source, kind: String, sort: String = "name", groupName: String = ""): Flow<PagingData<Item>> =
        Pager(PagingConfig(pageSize = 60, initialLoadSize = 120, enablePlaceholders = false)) {
            if (groupName.isBlank()) {
                database.catalogDao().pagingItems(catalogCacheKey(source), kind, sort)
            } else {
                database.catalogDao().pagingItemsByGroup(catalogCacheKey(source), kind, groupName, sort)
            }
        }.flow.map { page -> page.map(CatalogItemEntity::toItem) }

    fun search(source: Source, kind: String, query: String): Flow<PagingData<Item>> {
        val match = query.trim()
            .split(Regex("\\s+"))
            .filter(String::isNotBlank)
            .joinToString(" AND ") { token ->
                "\"${token.replace("\"", "\"\"")}\"*"
            }
        return Pager(PagingConfig(pageSize = 60, initialLoadSize = 120, enablePlaceholders = false)) {
            database.catalogDao().pagingSearch(catalogCacheKey(source), kind, match)
        }.flow.map { page -> page.map(CatalogItemEntity::toItem) }
    }

    suspend fun hasSnapshot(source: Source, kind: String): Boolean =
        database.catalogDao().snapshotTime(catalogCacheKey(source), kind) != null

    suspend fun categories(source: Source, kind: String): List<CatalogCategory> =
        database.catalogDao().categoryCounts(catalogCacheKey(source), kind)
            .map { CatalogCategory(it.groupName, it.itemCount) }
}
