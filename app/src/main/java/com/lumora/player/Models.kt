package com.lumora.player

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

@Serializable
data class Source(
    val id: String,
    val name: String,
    val type: String,
    val url: String,
    val user: String = "",
    val pass: String = "",
    val format: String = "auto",
    val mac: String = "",
    val proxy: String = ""
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("type", type)
        .put("url", url).put("user", user).put("pass", pass).put("format", format).put("mac", mac).put("proxy", proxy)

    companion object {
        fun from(o: JSONObject) = Source(
            o.getString("id"), o.optString("name"), o.optString("type", "xtream"), o.optString("url"),
            o.optString("user"), o.optString("pass"), o.optString("format", "auto"),
            o.optString("mac"), o.optString("proxy")
        )
    }
}

@Serializable
data class Item(
    val id: String,
    val name: String,
    val group: String,
    val logo: String,
    val kind: String,
    val ext: String = "",
    val url: String = "",
    val srcId: String = "",
    val season: Int = 0,
    val num: Int = 0,
    val added: Long = 0L,
    val rating: Double = 0.0,
    val plot: String = "",
    val info: String = "",
    val parent: String = "",
    val cmd: String = ""
) {
    val key: String get() = "$srcId|$kind|$id"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("group", group)
        .put("logo", logo).put("kind", kind).put("ext", ext).put("url", url).put("srcId", srcId)
        .put("season", season).put("num", num).put("added", added)
        // "NaN".toDoubleOrNull() is NaN and JSONObject.put throws on it, which would crash saving a favorite.
        .put("rating", normalizedRating(rating))
        .put("plot", plot).put("info", info).put("parent", parent).put("cmd", cmd)

    companion object {
        fun from(o: JSONObject) = Item(
            o.optString("id"), o.optString("name"), o.optString("group"), o.optString("logo"),
            o.optString("kind", "live"), o.optString("ext"), o.optString("url"), o.optString("srcId"),
            o.optInt("season"), o.optInt("num"), o.optLong("added"), normalizedRating(o.optDouble("rating", 0.0)),
            o.optString("plot"), o.optString("info"), o.optString("parent"), o.optString("cmd")
        )
    }
}

@Serializable
data class Progress(val item: Item, val pos: Long, val dur: Long, val ts: Long)

data class Meta(
    val plot: String = "", val genre: String = "", val year: String = "", val rating: Double = 0.0,
    val duration: String = "", val cast: String = "", val director: String = "", val backdrop: String = "",
    val poster: String = ""
)

data class GroupRef(val kind: String, val name: String)

@Serializable
data class Viewed(val item: Item, val count: Int)

@Serializable
data class Download(val item: Item, val id: Long, val path: String, val total: Long = 0L, val done: Boolean = false)

object Store {
    private const val DATA_STORE_FILE = "lumora.preferences_pb"
    private const val DOCUMENT_KEY_NAME = "store_document_v1"
    private const val FALLBACK_KEY = "document_v1"

    private lateinit var sp: SharedPreferences
    private lateinit var fallbackSp: SharedPreferences
    @Volatile private var dataStore: DataStore<Preferences>? = null
    @Volatile private var dataStoreHealthy = false
    private var document = StoreDocument()
    private var documentVersion = 0L
    private val documentLock = Any()
    private val writeMutex = Mutex()
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initializationJob: Job? = null
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Encrypted secrets that could not be decrypted (Keystore hiccup, restored device). They are kept
     * as they were so saving the sources never overwrites a good password with an empty one.
     */
    private val undecryptable = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Starts Store initialization without reading DataStore on the caller's thread.
     *
     * The potentially blocking DataStore read, SharedPreferences fallback read, and legacy
     * migration run on the IO scope. The public Store API remains synchronous: callers can read
     * and update the in-memory document immediately, while writes are persisted asynchronously.
     */
    fun init(c: Context) {
        val context = c.applicationContext
        synchronized(documentLock) {
            if (!::sp.isInitialized) {
                sp = context.getSharedPreferences("lumora", Context.MODE_PRIVATE)
                fallbackSp = context.getSharedPreferences("lumora_legacy_fallback", Context.MODE_PRIVATE)
            }
            if (initializationJob == null) {
                initializationJob = writeScope.launch { initialize(context) }
            }
        }
    }

    private suspend fun initialize(context: Context) {
        val legacy = runCatching { LegacyStoreMigration.read(sp) }.getOrDefault(StoreDocument())
        val fallback = readFallback()
        val versionAtStart = synchronized(documentLock) { documentVersion }

        try {
            val store = PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile(DATA_STORE_FILE) }
            )
            dataStore = store
            val stored = readStoredDocument(store)
            val changedBeforeReady = synchronized(documentLock) { documentVersion != versionAtStart }
            val selected = if (changedBeforeReady) snapshot() else {
                chooseStoreDocument(stored, fallback, legacy)
            }

            synchronized(documentLock) {
                document = selected
            }

            var healthy = stored != null
            if (stored != selected) {
                writeMutex.withLock {
                    healthy = writeDataStore(selected) &&
                        readStoredDocument(store) == selected
                    saveFallback(selected)
                }
            } else {
                saveFallback(selected)
            }
            dataStoreHealthy = healthy
        } catch (error: Exception) {
            // A broken DataStore must not strand an existing account. The fallback snapshot is
            // kept in a separate SharedPreferences file for one version of safety. The original
            // legacy preferences are intentionally never deleted.
            dataStoreHealthy = false
            synchronized(documentLock) {
                if (documentVersion == versionAtStart) document = fallback?.takeIf { !it.isEmpty() } ?: legacy
            }
            saveFallback(snapshot())
            Timber.w(error, "Lumora DataStore unavailable; using migration fallback")
        } finally {
            _ready.value = true
        }
    }

    private suspend fun readStoredDocument(store: DataStore<Preferences>): StoreDocument? {
        val raw = store.data.first()[stringPreferencesKey(DOCUMENT_KEY_NAME)] ?: return null
        return json.decodeFromString<StoreDocument>(raw)
    }

    private fun readFallback(): StoreDocument? =
        if (::fallbackSp.isInitialized) {
            fallbackSp.getString(FALLBACK_KEY, null)?.let { raw ->
                runCatching { json.decodeFromString<StoreDocument>(raw) }.getOrNull()
            }
        } else {
            null
        }

    /**
     * Selects the first usable snapshot in the compatibility chain. Empty snapshots do not hide
     * older data, which is important when a previous migration only created an empty file.
     */
    internal fun chooseStoreDocument(
        dataStoreDocument: StoreDocument?,
        fallbackDocument: StoreDocument?,
        legacyDocument: StoreDocument
    ): StoreDocument =
        dataStoreDocument?.takeIf { !it.isEmpty() }
            ?: fallbackDocument?.takeIf { !it.isEmpty() }
            ?: legacyDocument

    private suspend fun writeDataStore(snapshot: StoreDocument): Boolean {
        val store = dataStore ?: return false
        return try {
            store.edit { preferences ->
                preferences[stringPreferencesKey(DOCUMENT_KEY_NAME)] = json.encodeToString(snapshot)
            }
            true
        } catch (error: Exception) {
            dataStoreHealthy = false
            Timber.w(error, "Lumora DataStore write failed")
            false
        }
    }

    private fun saveFallback(snapshot: StoreDocument) {
        if (!::fallbackSp.isInitialized) return
        fallbackSp.edit().putString(FALLBACK_KEY, json.encodeToString(snapshot)).commit()
    }

    private fun snapshot(): StoreDocument = synchronized(documentLock) { document }

    private fun update(transform: (StoreDocument) -> StoreDocument) {
        synchronized(documentLock) {
            document = transform(document)
            documentVersion++
        }
    }

    /**
     * Kept as a synchronous API for callers that need the old method name. Disk I/O is queued;
     * [flushBlocking] is reserved for lifecycle shutdown paths.
     */
    private fun persistNow() {
        persistAsync()
    }

    private fun persistAsync() {
        writeScope.launch {
            initializationJob?.join()
            writeMutex.withLock {
                val snapshot = snapshot()
                writeDataStore(snapshot)
                saveFallback(snapshot)
            }
        }
    }

    /** Flushes the latest in-memory snapshot for a lifecycle stop/pause when process death is likely. */
    fun flushBlocking() {
        if (!::sp.isInitialized) return
        runBlocking {
            initializationJob?.join()
            writeMutex.withLock {
                val snapshot = snapshot()
                writeDataStore(snapshot)
                saveFallback(snapshot)
            }
        }
    }

    fun sources(): MutableList<Source> {
        val out = mutableListOf<Source>()
        snapshot().sources.forEach { stored ->
            val pass = Vault.decryptOrNull(stored.pass)
            val mac = Vault.decryptOrNull(stored.mac)
            if (pass == null) undecryptable["${stored.id}|pass"] = stored.pass
            else undecryptable.remove("${stored.id}|pass")
            if (mac == null) undecryptable["${stored.id}|mac"] = stored.mac
            else undecryptable.remove("${stored.id}|mac")
            out += stored.toSource().copy(pass = pass ?: "", mac = mac ?: "")
        }
        return out
    }

    fun saveSources(l: List<Source>) {
        val stored = l.map {
            val pass = if (it.pass.isEmpty()) undecryptable["${it.id}|pass"] ?: "" else Vault.encrypt(it.pass)
            val mac = if (it.mac.isEmpty()) undecryptable["${it.id}|mac"] ?: "" else Vault.encrypt(it.mac)
            StoredSource.from(it, pass, mac)
        }
        update { it.copy(sources = stored) }
        // Keep the public operation synchronous in memory; the write is queued and flushed from
        // the activity stop path when process death is likely.
        persistNow()
    }

    fun favs(): MutableList<Item> = snapshot().favorites.toMutableList()

    fun saveFavs(l: List<Item>) {
        update { it.copy(favorites = l.toList()) }
        persistAsync()
    }

    fun favsFor(srcId: String): MutableList<Item> {
        if (srcId.isBlank()) return mutableListOf()
        val stored = snapshot()
        return if (stored.favoritesBySource.containsKey(srcId)) {
            stored.favoritesBySource[srcId].orEmpty().toMutableList()
        } else {
            stored.favorites.filter { it.srcId == srcId }.toMutableList()
        }
    }

    fun saveFavsFor(srcId: String, l: List<Item>) {
        if (srcId.isBlank()) return
        update { it.copy(favoritesBySource = it.favoritesBySource + (srcId to l.toList())) }
        persistAsync()
    }

    fun progressFor(srcId: String): MutableList<Progress> {
        if (srcId.isBlank()) return mutableListOf()
        val stored = snapshot()
        return if (stored.progressBySource.containsKey(srcId)) {
            stored.progressBySource[srcId].orEmpty().toMutableList()
        } else {
            stored.progress.filter { it.item.srcId == srcId }.toMutableList()
        }
    }

    fun saveProgressFor(srcId: String, l: List<Progress>) {
        if (srcId.isBlank()) return
        update { it.copy(progressBySource = it.progressBySource + (srcId to l.toList())) }
        persistAsync()
    }

    fun viewsFor(srcId: String): MutableList<Viewed> {
        if (srcId.isBlank()) return mutableListOf()
        val stored = snapshot()
        return if (stored.viewsBySource.containsKey(srcId)) {
            stored.viewsBySource[srcId].orEmpty().toMutableList()
        } else {
            stored.views.filter { it.item.srcId == srcId }.toMutableList()
        }
    }

    fun saveViewsFor(srcId: String, l: List<Viewed>) {
        if (srcId.isBlank()) return
        update { it.copy(viewsBySource = it.viewsBySource + (srcId to l.toList())) }
        persistAsync()
    }

    /** Copies old global lists into per-source lists once, without changing getter semantics. */
    fun migrate(srcId: String) {
        if (srcId.isBlank() || !isReady()) return
        val stored = snapshot()
        var changed = false
        val favorites = if (stored.favoritesBySource.containsKey(srcId)) {
            stored.favoritesBySource
        } else {
            changed = true
            stored.favoritesBySource + (srcId to stored.favorites.filter { it.srcId == srcId })
        }
        val progress = if (stored.progressBySource.containsKey(srcId)) {
            stored.progressBySource
        } else {
            changed = true
            stored.progressBySource + (srcId to stored.progress.filter { it.item.srcId == srcId })
        }
        val views = if (stored.viewsBySource.containsKey(srcId)) {
            stored.viewsBySource
        } else {
            changed = true
            stored.viewsBySource + (srcId to stored.views.filter { it.item.srcId == srcId })
        }
        if (changed) {
            update { it.copy(favoritesBySource = favorites, progressBySource = progress, viewsBySource = views) }
            persistAsync()
        }
    }

    /** True once the asynchronous DataStore/fallback selection has completed. */
    fun isReady(): Boolean = ready.value

    /** True after the application has scheduled Store initialization. */
    fun isInitialized(): Boolean = ::sp.isInitialized

    /** Removes every per-source list and strips the source from legacy global lists. */
    fun removeSourceData(srcId: String) {
        if (srcId.isBlank()) return
        undecryptable.remove("${srcId}|pass")
        undecryptable.remove("${srcId}|mac")
        update {
            it.copy(
                favorites = it.favorites.filterNot { item -> item.srcId == srcId },
                favoritesBySource = it.favoritesBySource - srcId,
                progress = it.progress.filterNot { progress -> progress.item.srcId == srcId },
                progressBySource = it.progressBySource - srcId,
                views = it.views.filterNot { viewed -> viewed.item.srcId == srcId },
                viewsBySource = it.viewsBySource - srcId
            )
        }
        persistAsync()
    }

    fun progress(): MutableList<Progress> = snapshot().progress.toMutableList()

    fun saveProgress(l: List<Progress>) {
        update { it.copy(progress = l.toList()) }
        persistAsync()
    }

    fun views(): MutableList<Viewed> = snapshot().views.toMutableList()

    fun saveViews(l: List<Viewed>) {
        update { it.copy(views = l.toList()) }
        persistAsync()
    }

    fun downloads(): MutableList<Download> = snapshot().downloads.toMutableList()

    fun saveDownloads(l: List<Download>) {
        update { it.copy(downloads = l.toList()) }
        persistAsync()
    }

    fun getBool(k: String, d: Boolean): Boolean = snapshot().booleans[k] ?: d

    fun putBool(k: String, v: Boolean) {
        update { it.copy(booleans = it.booleans + (k to v), strings = it.strings - k) }
        persistAsync()
    }

    fun getString(k: String, d: String = ""): String = snapshot().strings[k] ?: d

    fun putString(k: String, v: String) {
        update { it.copy(strings = it.strings + (k to v), booleans = it.booleans - k) }
        persistAsync()
    }

    /** Synchronous in-memory update; the disk write is queued and lifecycle-flushed if needed. */
    fun putStringNow(k: String, v: String) {
        update { it.copy(strings = it.strings + (k to v), booleans = it.booleans - k) }
        persistNow()
    }

    private fun stableKey(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .take(12).joinToString("") { "%02x".format(it) }

    private fun playlistKey(base: String, srcId: String, kind: String): String =
        "${base}_${stableKey("$srcId|$kind")}"

    /** Export playlist-editor preferences without exposing hashed source/item identifiers. */
    fun exportPlaylistCustomization(): JSONObject {
        val hidden = JSONObject()
        val renamed = JSONObject()
        snapshot().strings.forEach { (key, value) ->
            if (key.startsWith("hiddenGroups_") && value.isNotBlank()) {
                hidden.put(key, value)
            } else if (key.startsWith("playlistName_") && value.isNotBlank()) {
                renamed.put(key, value)
            }
        }
        return JSONObject().put("hiddenGroups", hidden).put("renamedItems", renamed)
    }

    /** Replaces playlist-editor preferences from a backup. */
    fun restorePlaylistCustomization(data: JSONObject) {
        if (!isReady()) return
        val hidden = data.optJSONObject("hiddenGroups") ?: JSONObject()
        val renamed = data.optJSONObject("renamedItems") ?: JSONObject()
        val current = snapshot().strings.toMutableMap()
        current.keys.removeAll { it.startsWith("hiddenGroups_") || it.startsWith("playlistName_") }
        val validHidden = Regex("^hiddenGroups_[a-f0-9]{24}$")
        val validRename = Regex("^playlistName_[a-f0-9]{24}$")
        for (key in hidden.keys()) {
            if (!validHidden.matches(key)) continue
            val raw = hidden.optString(key, "")
            try {
                val groups = JSONArray(raw)
                val clean = JSONArray()
                for (i in 0 until groups.length()) {
                    val group = groups.optString(i)
                    if (group.isNotBlank()) clean.put(group)
                }
                current[key] = clean.toString()
            } catch (_: Exception) {
                // Ignore a malformed customization entry without rejecting the whole backup.
            }
        }
        for (key in renamed.keys()) {
            if (!validRename.matches(key)) continue
            renamed.optString(key, "").trim().takeIf(String::isNotBlank)?.let { current[key] = it }
        }
        update { it.copy(strings = current) }
        persistAsync()
    }

    fun hiddenGroups(srcId: String, kind: String): Set<String> {
        val result = linkedSetOf<String>()
        try {
            val a = JSONArray(getString(playlistKey("hiddenGroups", srcId, kind), "[]"))
            for (i in 0 until a.length()) result.add(a.optString(i))
        } catch (_: Exception) {
        }
        return result
    }

    fun setGroupHidden(srcId: String, kind: String, group: String, hidden: Boolean) {
        if (srcId.isBlank()) return
        val groups = hiddenGroups(srcId, kind).toMutableSet()
        if (hidden) groups.add(group) else groups.remove(group)
        putString(playlistKey("hiddenGroups", srcId, kind), JSONArray(groups.toList()).toString())
    }

    fun renamedItem(item: Item): String? =
        getString("playlistName_${stableKey(item.key)}").takeIf { it.isNotBlank() }

    /** Reads rename preferences once for a catalog pass. */
    fun renamedItems(items: List<Item>): Map<String, String> {
        val saved = snapshot().strings.asSequence()
            .filter { (key, value) -> key.startsWith("playlistName_") && value.isNotBlank() }
            .associate { (key, value) -> key.removePrefix("playlistName_") to value }
        if (saved.isEmpty()) return emptyMap()
        return items.mapNotNull { item ->
            saved[stableKey(item.key)]?.let { item.key to it }
        }.toMap()
    }

    fun setItemName(item: Item, name: String) {
        if (item.srcId.isBlank()) return
        putString("playlistName_${stableKey(item.key)}", name.trim())
    }

    fun decoderMode(srcId: String, group: String): String {
        val key = "decoderMode_${stableKey("$srcId|$group")}"
        return getString(key, "auto").takeIf { it in setOf("auto", "hardware", "software") } ?: "auto"
    }

    fun setDecoderMode(srcId: String, group: String, mode: String) {
        if (srcId.isBlank() || group.isBlank()) return
        putString(
            "decoderMode_${stableKey("$srcId|$group")}",
            mode.takeIf { it in setOf("auto", "hardware", "software") } ?: "auto"
        )
    }
}


/** IPTV providers occasionally return NaN/Infinity ratings, which SQLite and sort order handle poorly. */
internal fun normalizedRating(value: Double): Double =
    value.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
