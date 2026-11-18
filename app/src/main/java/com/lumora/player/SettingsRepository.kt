package com.lumora.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Typed access to the existing SharedPreferences-backed settings.
 *
 * This is deliberately an adapter for Phase 7c. The storage format is unchanged so existing
 * installs, backup files, and the one-version legacy fallback keep working.
 */
interface SettingsStorage {
    fun getString(key: String, default: String = ""): String
    fun putString(key: String, value: String)
    fun getBool(key: String, default: Boolean = false): Boolean
    fun putBool(key: String, value: Boolean)
}

class LegacySettingsStorage @Inject constructor(
    private val store: Store
) : SettingsStorage {
    override fun getString(key: String, default: String): String = store.getString(key, default)

    override fun putString(key: String, value: String) {
        store.putString(key, value)
    }

    override fun getBool(key: String, default: Boolean): Boolean = store.getBool(key, default)

    override fun putBool(key: String, value: Boolean) {
        store.putBool(key, value)
    }
}

data class SettingsState(
    val refreshHours: Int = 6,
    val sort: String = "count",
    val itemSort: String = "latest",
    val resumeOn: Boolean = true,
    val accentIdx: Int = 0,
    val themeIdx: Int = 0,
    val castOn: Boolean = true,
    val autoNext: Boolean = true,
    val keepOn: Boolean = true,
    val gridSize: Int = 1,
    val backgroundDimming: Int = 40,
    val wifiOnly: Boolean = false,
    val insecureTls: Boolean = false,
    val speed: Float = 1f,
    val smartDecoderOn: Boolean = true,
    val playlistEditorOn: Boolean = true,
    val mergeFavoritesOn: Boolean = false,
    val aspectMode: String = "fit",
    val recentSearches: List<String> = emptyList()
)

@Singleton
class SettingsRepository @Inject constructor(
    private val storage: SettingsStorage
) {
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    fun getString(key: String, default: String = ""): String = storage.getString(key, default)

    fun getBool(key: String, default: Boolean = false): Boolean = storage.getBool(key, default)

    fun putString(key: String, value: String) {
        storage.putString(key, value)
        _state.value = readState()
    }

    fun putBool(key: String, value: Boolean) {
        storage.putBool(key, value)
        _state.value = readState()
    }

    fun reload() {
        _state.value = readState()
    }

    fun setRefreshHours(value: Int) = putString("refreshH", value.toString())

    fun setSort(value: String) = putString("sort", value)

    fun setItemSort(value: String) = putString("itemSort", value)

    fun setResume(value: Boolean) = putBool("resume", value)

    fun setAccent(value: Int) = putString("accent", value.toString())

    fun setTheme(value: Int) = putString("uiTheme", value.toString())

    fun setCastOn(value: Boolean) = putBool("castOn", value)

    fun setAutoNext(value: Boolean) = putBool("autoNext", value)

    fun setKeepOn(value: Boolean) = putBool("keepOn", value)

    fun setGridSize(value: Int) = putString("grid", value.toString())

    fun setBackgroundDimming(value: Int) = putString("backgroundDimming", value.toString())

    fun setWifiOnly(value: Boolean) = putBool("wifiOnly", value)

    fun setInsecureTls(value: Boolean) = putBool("insecureTls", value)

    fun setSpeed(value: Float) = putString("speed", value.toString())

    fun setSmartDecoder(value: Boolean) = putBool("smartDecoderOn", value)

    fun setPlaylistEditor(value: Boolean) = putBool("playlistEditorOn", value)

    fun setMergeFavorites(value: Boolean) = putBool("mergeFavoritesOn", value)

    fun setAspectMode(value: String) = putString("aspect", value)

    fun recentSearches(): List<String> =
        getString("recentSearches")
            .split('\u0001')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .take(8)

    fun setRecentSearches(value: List<String>) {
        putString("recentSearches", value.joinToString("\u0001"))
    }

    private fun readState(): SettingsState {
        return SettingsState(
            refreshHours = getString("refreshH", "6").toIntOrNull() ?: 6,
            sort = getString("sort", "count"),
            itemSort = getString("itemSort", "latest"),
            resumeOn = getBool("resume", true),
            accentIdx = getString("accent", "0").toIntOrNull() ?: 0,
            themeIdx = getString("uiTheme", "0").toIntOrNull()?.coerceIn(0, THEME_COUNT - 1) ?: 0,
            castOn = getBool("castOn", true),
            autoNext = getBool("autoNext", true),
            keepOn = getBool("keepOn", true),
            gridSize = getString("grid", "1").toIntOrNull()?.coerceIn(0, 2) ?: 1,
            backgroundDimming = getString("backgroundDimming", "40").toIntOrNull()?.coerceIn(0, 80) ?: 40,
            wifiOnly = getBool("wifiOnly", false),
            insecureTls = getBool("insecureTls", false),
            speed = getString("speed", "1").toFloatOrNull()?.coerceIn(0.5f, 2f) ?: 1f,
            smartDecoderOn = getBool("smartDecoderOn", true),
            playlistEditorOn = getBool("playlistEditorOn", true),
            mergeFavoritesOn = getBool("mergeFavoritesOn", false),
            aspectMode = getString("aspect", "fit"),
            recentSearches = recentSearches()
        )
    }
}
