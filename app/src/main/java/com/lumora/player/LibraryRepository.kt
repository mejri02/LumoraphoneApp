package com.lumora.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

interface LibraryStorage {
    fun favorites(sourceId: String): MutableList<Item>
    fun saveFavorites(sourceId: String, items: List<Item>)
    fun progress(sourceId: String): MutableList<Progress>
    fun saveProgress(sourceId: String, items: List<Progress>)
    fun views(sourceId: String): MutableList<Viewed>
    fun saveViews(sourceId: String, items: List<Viewed>)
}

class LegacyLibraryStorage @Inject constructor(
    private val store: Store
) : LibraryStorage {
    override fun favorites(sourceId: String): MutableList<Item> = store.favsFor(sourceId)

    override fun saveFavorites(sourceId: String, items: List<Item>) {
        store.saveFavsFor(sourceId, items)
    }

    override fun progress(sourceId: String): MutableList<Progress> = store.progressFor(sourceId)

    override fun saveProgress(sourceId: String, items: List<Progress>) {
        store.saveProgressFor(sourceId, items)
    }

    override fun views(sourceId: String): MutableList<Viewed> = store.viewsFor(sourceId)

    override fun saveViews(sourceId: String, items: List<Viewed>) {
        store.saveViewsFor(sourceId, items)
    }
}

data class LibraryState(
    val sourceId: String = "",
    val favorites: List<Item> = emptyList(),
    val progress: List<Progress> = emptyList(),
    val viewed: List<Viewed> = emptyList()
)

@Singleton
class LibraryRepository @Inject constructor(
    private val storage: LibraryStorage
) {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun load(sourceId: String): LibraryState {
        val next = LibraryState(
            sourceId = sourceId,
            favorites = storage.favorites(sourceId),
            progress = storage.progress(sourceId),
            viewed = storage.views(sourceId)
        )
        _state.value = next
        return next
    }

    fun favorites(sourceId: String): List<Item> = storage.favorites(sourceId)

    fun progress(sourceId: String): List<Progress> = storage.progress(sourceId)

    fun views(sourceId: String): List<Viewed> = storage.views(sourceId)

    fun saveFavorites(sourceId: String, items: List<Item>) {
        storage.saveFavorites(sourceId, items)
        if (_state.value.sourceId == sourceId) _state.value = _state.value.copy(favorites = items)
    }

    fun saveProgress(sourceId: String, items: List<Progress>) {
        storage.saveProgress(sourceId, items)
        if (_state.value.sourceId == sourceId) _state.value = _state.value.copy(progress = items)
    }

    fun saveViews(sourceId: String, items: List<Viewed>) {
        storage.saveViews(sourceId, items)
        if (_state.value.sourceId == sourceId) _state.value = _state.value.copy(viewed = items)
    }
}
