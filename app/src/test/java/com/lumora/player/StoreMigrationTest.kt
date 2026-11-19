package com.lumora.player

import android.content.Context
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StoreMigrationTest {
    private lateinit var preferences: android.content.SharedPreferences

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication() as Context
        preferences = context.getSharedPreferences("lumora-migration-fixture", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
    }

    @Test
    fun readsAllLegacyCollectionsAndKeepsEncryptedSecretsOpaque() {
        val item = Item("movie-1", "Movie", "Films", "", "vod", srcId = "source-1")
        val source = JSONObject()
            .put("id", "source-1")
            .put("name", "Legacy")
            .put("type", "xtream")
            .put("url", "http://example.test")
            .put("user", "user")
            .put("pass", "enc1:password-ciphertext")
            .put("mac", "enc1:mac-ciphertext")
        val sourceArray = JSONArray().put(source)
        val itemArray = JSONArray().put(item.toJson())
        val progressArray = JSONArray().put(
            JSONObject()
                .put("item", item.toJson())
                .put("pos", 12L)
                .put("dur", 100L)
                .put("ts", 99L)
        )
        val viewsArray = JSONArray().put(JSONObject().put("item", item.toJson()).put("count", 3))
        val downloadsArray = JSONArray().put(
            JSONObject()
                .put("item", item.toJson())
                .put("id", 7L)
                .put("path", "/movies/movie.mp4")
                .put("total", 1000L)
                .put("done", true)
        )

        preferences.edit()
            .putString("sources", sourceArray.toString())
            .putString("favs", itemArray.toString())
            .putString("progress", progressArray.toString())
            .putString("views", viewsArray.toString())
            .putString("downloads", downloadsArray.toString())
            .putString("favs_source_source-1", itemArray.toString())
            .putString("recentSearches", "news\u0001sports")
            .putBoolean("askedNotif", true)
            .commit()

        val migrated = LegacyStoreMigration.read(preferences)

        assertEquals("enc1:password-ciphertext", migrated.sources.single().pass)
        assertEquals("enc1:mac-ciphertext", migrated.sources.single().mac)
        assertEquals(listOf(item), migrated.favorites)
        assertEquals(listOf(item), migrated.favoritesBySource["source-1"])
        assertEquals(12L, migrated.progress.single().pos)
        assertEquals(3, migrated.views.single().count)
        assertTrue(migrated.downloads.single().done)
        assertEquals("news\u0001sports", migrated.strings["recentSearches"])
        assertEquals(true, migrated.booleans["askedNotif"])
    }

    @Test
    fun typedDocumentRoundTripsAndEmptyDocumentIsDetectable() {
        val item = Item("1", "One", "Group", "", "live", srcId = "source")
        val original = StoreDocument(
            sources = listOf(StoredSource("source", "Source", "m3u", "http://example.test")),
            favorites = listOf(item),
            strings = mapOf("theme" to "3"),
            booleans = mapOf("resume" to true)
        )
        val json = Json { encodeDefaults = true }

        val restored = json.decodeFromString<StoreDocument>(json.encodeToString(original))

        assertEquals(original, restored)
        assertFalse(original.isEmpty())
        assertTrue(StoreDocument().isEmpty())
    }

    @Test
    fun legacyDataPresenceIsUsedForMigrationDecision() {
        assertFalse(LegacyStoreMigration.hasData(preferences))
        preferences.edit().putString("pin", "hashed-pin").commit()
        assertTrue(LegacyStoreMigration.hasData(preferences))
    }

    @Test
    fun migrationSelectionPrefersDataStoreThenFallbackThenLegacy() {
        val legacy = StoreDocument(strings = mapOf("selected" to "legacy"))
        val fallback = StoreDocument(strings = mapOf("selected" to "fallback"))
        val dataStore = StoreDocument(strings = mapOf("selected" to "datastore"))

        assertEquals(dataStore, Store.chooseStoreDocument(dataStore, fallback, legacy))
        assertEquals(fallback, Store.chooseStoreDocument(null, fallback, legacy))
        assertEquals(legacy, Store.chooseStoreDocument(StoreDocument(), StoreDocument(), legacy))
    }
}
