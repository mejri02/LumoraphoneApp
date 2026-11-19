package com.lumora.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

interface SourcesStorage {
    fun sources(): List<Source>
    fun saveSources(sources: List<Source>)
    fun activeSourceId(): String
    fun setActiveSourceId(id: String)
    fun migrate(sourceId: String)
}

class LegacySourcesStorage @Inject constructor(
    private val store: Store
) : SourcesStorage {
    override fun sources(): List<Source> = store.sources()

    override fun saveSources(sources: List<Source>) {
        store.saveSources(sources)
    }

    override fun activeSourceId(): String = store.getString("activeSrc")

    override fun setActiveSourceId(id: String) {
        store.putString("activeSrc", id)
    }

    override fun migrate(sourceId: String) {
        store.migrate(sourceId)
    }
}

data class SourcesState(
    val sources: List<Source> = emptyList(),
    val activeId: String = ""
)

@Singleton
class SourcesRepository @Inject constructor(
    private val storage: SourcesStorage
) {
    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<SourcesState> = _state.asStateFlow()

    fun load(): List<Source> = _state.value.sources

    fun activeId(): String = _state.value.activeId

    fun select(id: String) {
        storage.migrate(id)
        storage.setActiveSourceId(id)
        _state.value = _state.value.copy(activeId = id)
    }

    fun save(source: Source): List<Source> {
        val next = _state.value.sources.toMutableList()
        val index = next.indexOfFirst { it.id == source.id }
        if (index >= 0) next[index] = source else next.add(source)
        storage.saveSources(next)
        _state.value = _state.value.copy(sources = next)
        return next
    }

    fun saveAll(sources: List<Source>) {
        storage.saveSources(sources)
        _state.value = _state.value.copy(sources = sources)
    }

    fun remove(id: String): List<Source> {
        val next = _state.value.sources.filterNot { it.id == id }
        storage.saveSources(next)
        _state.value = _state.value.copy(sources = next)
        return next
    }

    fun reload() {
        _state.value = loadState()
    }

    private fun loadState(): SourcesState {
        val sources = storage.sources()
        return SourcesState(sources, storage.activeSourceId().ifEmpty { sources.firstOrNull()?.id.orEmpty() })
    }
}
