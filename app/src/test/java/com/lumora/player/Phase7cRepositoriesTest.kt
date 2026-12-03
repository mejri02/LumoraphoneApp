package com.lumora.player

import android.app.Application
import android.content.Context
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class FakeSettingsStorage(
    private val strings: MutableMap<String, String> = mutableMapOf(),
    private val booleans: MutableMap<String, Boolean> = mutableMapOf(),
) : SettingsStorage {
    override fun getString(key: String, default: String): String = strings[key] ?: default

    override fun putString(key: String, value: String) {
        strings[key] = value
    }

    override fun getBool(key: String, default: Boolean): Boolean = booleans[key] ?: default

    override fun putBool(key: String, value: Boolean) {
        booleans[key] = value
    }
}

private class FakeSourcesStorage(
    var value: MutableList<Source> = mutableListOf(),
    var active: String = "",
) : SourcesStorage {
    override fun sources(): List<Source> = value.toList()

    override fun saveSources(sources: List<Source>) {
        value = sources.toMutableList()
    }

    override fun activeSourceId(): String = active

    override fun setActiveSourceId(id: String) {
        active = id
    }

    override fun migrate(sourceId: String) = Unit
}

private class FakeLibraryStorage : LibraryStorage {
    val favorites = mutableMapOf<String, MutableList<Item>>()
    val progress = mutableMapOf<String, MutableList<Progress>>()
    val views = mutableMapOf<String, MutableList<Viewed>>()

    override fun favorites(sourceId: String): MutableList<Item> =
        favorites[sourceId].orEmpty().toMutableList()

    override fun saveFavorites(sourceId: String, items: List<Item>) {
        favorites[sourceId] = items.toMutableList()
    }

    override fun progress(sourceId: String): MutableList<Progress> =
        progress[sourceId].orEmpty().toMutableList()

    override fun saveProgress(sourceId: String, items: List<Progress>) {
        progress[sourceId] = items.toMutableList()
    }

    override fun views(sourceId: String): MutableList<Viewed> =
        views[sourceId].orEmpty().toMutableList()

    override fun saveViews(sourceId: String, items: List<Viewed>) {
        views[sourceId] = items.toMutableList()
    }
}

private class FakeDownloadsStorage(
    var value: MutableList<Download> = mutableListOf(),
) : DownloadsStorage {
    override fun downloads(): MutableList<Download> = value.toMutableList()

    override fun saveDownloads(downloads: List<Download>) {
        value = downloads.toMutableList()
    }
}

class SettingsRepositoryTest {
    @Test
    fun stateFlowReflectsTypedUpdates() = runTest {
        val repository = SettingsRepository(FakeSettingsStorage())
        repository.state.test {
            assertEquals(40, awaitItem().backgroundDimming)
            repository.setBackgroundDimming(65)
            assertEquals(65, awaitItem().backgroundDimming)
            repository.setCastOn(false)
            assertFalse(awaitItem().castOn)
        }
    }
}

class ParentalControlTest {
    @Test
    fun legacyPinIsUpgradedAndWrongAttemptsLock() {
        val storage = FakeSettingsStorage(mutableMapOf("pin" to "1234"))
        val settings = SettingsRepository(storage)
        val parental = ParentalControl(settings)
        val stored = parental.loadPin()
        assertTrue(Pin.isHashed(stored))
        assertFalse(parental.tryPin("0000", stored, nowMillis = 1_000L))
        assertTrue(parental.tryPin("1234", stored, nowMillis = 1_001L))
    }
}

class SourcesRepositoryTest {
    @Test
    fun savesAndSelectsWithoutChangingSourceData() = runTest {
        val first = Source("one", "One", "m3u", "http://one")
        val storage = FakeSourcesStorage(mutableListOf(first), "one")
        val repository = SourcesRepository(storage)
        repository.state.test {
            assertEquals("one", awaitItem().activeId)
            val second = Source("two", "Two", "xtream", "http://two")
            repository.save(second)
            assertEquals(2, awaitItem().sources.size)
            repository.select("two")
            assertEquals("two", awaitItem().activeId)
        }
    }
}

class CatalogRepositoryTest {
    @Test
    fun cacheKeyIncludesCredentialsAndStaleUsesRefreshWindow() = runTest {
        val storage = mockk<CatalogStorage>()
        val context = mockk<Context>(relaxed = true)
        coEvery { storage.time(any(), any()) } returns 1_000L
        val repository = CatalogRepository(storage, context)
        val source = Source("id", "name", "xtream", "http://host", user = "u", pass = "p")
        val changed = source.copy(pass = "different")
        assertTrue(repository.cacheKey(source) != repository.cacheKey(changed))
        assertFalse(repository.isStale(source, "vod", refreshHours = 6, nowMillis = 1_000L + 60_000L))
        assertTrue(repository.isStale(source, "vod", refreshHours = 1, nowMillis = 3_601_001L))
    }
}

class LibraryRepositoryTest {
    @Test
    fun loadAndSaveUpdatesTheSelectedSourceState() = runTest {
        val storage = FakeLibraryStorage()
        val repository = LibraryRepository(storage)
        val item = Item("1", "Movie", "Films", "", "vod", srcId = "source")
        repository.state.test {
            assertEquals("", awaitItem().sourceId)
            repository.load("source")
            assertEquals("source", awaitItem().sourceId)
            repository.saveFavorites("source", listOf(item))
            assertEquals(listOf(item), awaitItem().favorites)
        }
    }
}

class DownloadsRepositoryTest {
    @Test
    fun savePublishesTheDownloadList() = runTest {
        val storage = FakeDownloadsStorage()
        val application = mockk<Application>(relaxed = true)
        every { application.getExternalFilesDir(any()) } returns null
        every { application.filesDir } returns File(System.getProperty("java.io.tmpdir"), "lumora-test")
        val repository = DownloadsRepository(application, storage)
        val item = Item("1", "Movie", "Films", "", "vod", srcId = "source")
        repository.downloads.test {
            assertEquals(emptyList<Download>(), awaitItem())
            repository.save(listOf(Download(item, 1L, "/tmp/movie")))
            assertEquals(1, awaitItem().size)
            assertNotNull(repository.directory())
        }
    }
}

class PlayerControllerTest {
    @Test
    fun controllerStartsDetachedAndCanBeReleased() {
        val context = mockk<Context>(relaxed = true)
        val controller = PlayerController(context)
        assertFalse(controller.state.value.attached)
        controller.release()
        assertFalse(controller.state.value.attached)
    }
}
