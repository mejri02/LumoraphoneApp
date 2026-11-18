package com.lumora.player

import android.app.Application
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

interface DownloadsStorage {
    fun downloads(): MutableList<Download>
    fun saveDownloads(downloads: List<Download>)
}

class LegacyDownloadsStorage @Inject constructor(
    private val store: Store
) : DownloadsStorage {
    override fun downloads(): MutableList<Download> = store.downloads()

    override fun saveDownloads(downloads: List<Download>) {
        store.saveDownloads(downloads)
    }
}

@Singleton
class DownloadsRepository @Inject constructor(
    private val application: Application,
    private val storage: DownloadsStorage
) {
    private val _downloads = MutableStateFlow<List<Download>>(storage.downloads())
    val downloads: StateFlow<List<Download>> = _downloads.asStateFlow()

    fun load(): MutableList<Download> = storage.downloads()

    fun save(downloads: List<Download>) {
        storage.saveDownloads(downloads)
        _downloads.value = downloads.toList()
    }

    fun directory(): File =
        (application.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(application.filesDir, "movies")).apply { mkdirs() }
}
