@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.lumora.player

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import javax.inject.Inject

data class PlayReq(val url: String, val title: String, val kind: String, val item: Item?, val src: Source?)

data class DlInfo(val status: String, val percent: Int, val done: Long, val total: Long, val ready: Boolean, val failed: Boolean, val paused: Boolean = false)

val ADULT = Regex("xxx|adult|\\+18|18\\+|للكبار", RegexOption.IGNORE_CASE)

val ITEM_SORTS = listOf("latest" to "Latest", "oldest" to "Oldest", "rating" to "By rating", "name" to "By name")

fun fmtBytes(b: Long): String = when {
    b <= 0L -> "—"
    b >= 1073741824L -> "%.2f GB".format(Locale.US, b / 1073741824.0)
    b >= 1048576L -> "%.1f MB".format(Locale.US, b / 1048576.0)
    else -> "%d KB".format(Locale.US, b / 1024)
}

fun AppVM.locked(group: String): Boolean = pin.isNotEmpty() && !unlocked && ADULT.containsMatchIn(group)

private fun friendlyPlaybackError(error: PlaybackException, context: Context): String {
    val detail = (error.cause?.message ?: error.message ?: "").lowercase()
    return when {
        "timeout" in detail || "timed out" in detail -> context.getString(R.string.error_playback_timeout)
        "404" in detail || "not found" in detail -> context.getString(R.string.error_playback_not_found)
        "401" in detail || "403" in detail || "unauthorized" in detail || "forbidden" in detail -> context.getString(R.string.error_playback_forbidden)
        "cleartext" in detail -> context.getString(R.string.error_playback_cleartext)
        "resolve host" in detail || "unknownhost" in detail || "network" in detail || "connect" in detail -> context.getString(R.string.error_playback_network)
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> context.getString(R.string.error_playback_format)
        else -> context.getString(R.string.error_playback_generic)
    }
}

private fun adaptiveSelector(mode: String, brokenHw: Set<String>): MediaCodecSelector =
    object : MediaCodecSelector {
        override fun getDecoderInfos(
            mimeType: String,
            requiresSecureDecoder: Boolean,
            requiresTunnelingDecoder: Boolean
        ): List<MediaCodecInfo> {
            val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType, requiresSecureDecoder, requiresTunnelingDecoder
            )
            if (!mimeType.startsWith("video/")) return infos
            return when {
                mode == "software" || mimeType in brokenHw -> infos.sortedBy { it.hardwareAccelerated }
                mode == "hardware" -> infos.sortedByDescending { it.hardwareAccelerated }
                else -> infos
            }
        }
    }

@HiltViewModel
class AppVM @Inject constructor(app: Application) : AndroidViewModel(app) {
    private fun text(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private fun sourceCount(count: Int): String {
        val resources = getApplication<Application>().resources
        return resources.getQuantityString(R.plurals.source_count, count, count)
    }

    val sources = mutableStateListOf<Source>()
    val favs = mutableStateListOf<Item>()
    val progress = mutableStateListOf<Progress>()
    val viewed = mutableStateListOf<Viewed>()
    val downloads = mutableStateListOf<Download>()
    val catalog = mutableStateMapOf<String, List<Item>>()
    val loading = mutableStateMapOf<String, Boolean>()
    val catalogErrors = mutableStateMapOf<String, String>()
    val dlInfo = mutableStateMapOf<String, DlInfo>()

    val accents: List<Int> = listOf(0xFFE5173F.toInt(), 0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt(), 0xFF10B981.toInt())

    var activeSrc by mutableStateOf("")
    val accountExpiry = mutableStateMapOf<String, String>()
    val accountStatus = mutableStateMapOf<String, String>()
    val accountConn = mutableStateMapOf<String, String>()
    var message by mutableStateOf("")
    var playing by mutableStateOf<PlayReq?>(null)
    var detail by mutableStateOf<Item?>(null)
    var meta by mutableStateOf<Meta?>(null)
    var openGroup by mutableStateOf<GroupRef?>(null)
    var playList by mutableStateOf<List<Item>>(emptyList())
    var full by mutableStateOf(false)
    var pip by mutableStateOf(false)
    var actionItem by mutableStateOf<Item?>(null)
    var episodes by mutableStateOf<List<Item>>(emptyList())
    var episodesLoading by mutableStateOf(false)
    val updatedAt = mutableStateMapOf<String, Long>()
    var refreshHours by mutableStateOf(Store.getString("refreshH", "6").toIntOrNull() ?: 6)
    private var detailJob: Job? = null
    private var detailRequestId = 0
    var showSettings by mutableStateOf(false)
    var sort by mutableStateOf(Store.getString("sort", "count"))
    var itemSort by mutableStateOf(Store.getString("itemSort", "latest"))
    var resumeOn by mutableStateOf(Store.getBool("resume", true))
    // Stored hashed (see Pin.kt). Legacy clear-text PINs are upgraded right here.
    var pin by mutableStateOf(
        Store.getString("pin", "").let { raw ->
            if (raw.isNotEmpty() && !Pin.isHashed(raw)) {
                val h = if (raw.length == 4 && raw.all { c -> c.isDigit() }) Pin.hash(raw) else ""
                Store.putString("pin", h)
                h
            } else raw
        }
    )
    var unlocked by mutableStateOf(false)
    private var pinFails = Store.getString("pinFails", "0").toIntOrNull() ?: 0

    /** Seconds the PIN prompt stays locked after too many wrong tries (0 = not locked). */
    fun pinLockLeft(): Long {
        val until = Store.getString("pinLockUntil", "0").toLongOrNull() ?: 0L
        val now = System.currentTimeMillis()
        return if (until <= now) 0L else (until - now + 999L) / 1000L
    }

    /** Checks [entered] with brute-force protection. Returns true and resets the counter when right. */
    fun tryPin(entered: String): Boolean {
        if (pin.isEmpty()) return true
        if (pinLockLeft() > 0L) return false
        if (Pin.verify(entered, pin)) {
            pinFails = 0
            Store.putString("pinFails", "0")
            return true
        }
        pinFails++
        Store.putString("pinFails", pinFails.toString())
        val wait = Pin.lockSeconds(pinFails)
        if (wait > 0L) Store.putString("pinLockUntil", (System.currentTimeMillis() + wait * 1000L).toString())
        return false
    }
    var accentIdx by mutableStateOf(Store.getString("accent", "0").toIntOrNull() ?: 0)
    // Full UI theme; index 0 preserves the original Lumora appearance.
    var themeIdx by mutableStateOf(Store.getString("uiTheme", "0").toIntOrNull()?.coerceIn(0, THEME_COUNT - 1) ?: 0)
    var castOn by mutableStateOf(Store.getBool("castOn", true))
    var autoNext by mutableStateOf(Store.getBool("autoNext", true))
    var keepOn by mutableStateOf(Store.getBool("keepOn", true))
    var gridSize by mutableStateOf(Store.getString("grid", "1").toIntOrNull()?.coerceIn(0, 2) ?: 1)
    var backgroundDimming by mutableIntStateOf(
        Store.getString("backgroundDimming", "40").toIntOrNull()?.coerceIn(0, 80) ?: 40
    )
    var wifiOnly by mutableStateOf(Store.getBool("wifiOnly", false))
    // Opt-in: accept self-signed / expired certificates from IPTV providers (never for the Stalker relay).
    var insecureTls by mutableStateOf(Store.getBool("insecureTls", false).also { Net.allowInsecureTls = it })
    var speed by mutableStateOf(Store.getString("speed", "1").toFloatOrNull()?.coerceIn(0.5f, 2f) ?: 1f)
    var smartDecoderOn by mutableStateOf(Store.getBool("smartDecoderOn", true))
        private set
    var playlistEditorOn by mutableStateOf(Store.getBool("playlistEditorOn", true))
        private set
    var mergeFavoritesOn by mutableStateOf(Store.getBool("mergeFavoritesOn", false))
        private set
    var showPlaylistEditor by mutableStateOf(false)
    private var customizationVersion by mutableIntStateOf(0)

    // ---------- new 1.8 UI options ----------
    /** fit | zoom | fill — remembered between sessions. */
    var aspectMode by mutableStateOf(Store.getString("aspect", "fit"))

    fun cycleAspect() {
        aspectMode = when (aspectMode) {
            "fit" -> "zoom"
            "zoom" -> "fill"
            else -> "fit"
        }
        Store.putString("aspect", aspectMode)
    }

    fun changeAspect(mode: String) {
        aspectMode = if (mode == "zoom" || mode == "fill") mode else "fit"
        Store.putString("aspect", aspectMode)
    }

    fun aspectLabel(): String = when (aspectMode) {
        "zoom" -> "Zoom to fill"
        "fill" -> "Stretch"
        else -> "Fit to screen"
    }

    /** Last searches, newest first, stored as a single escaped preference string. */
    var recentSearches by mutableStateOf(loadRecentSearches())
        private set

    private fun loadRecentSearches(): List<String> =
        Store.getString("recentSearches", "").split('\u0001').map { it.trim() }.filter { it.isNotEmpty() }.take(8)

    fun addRecentSearch(q: String) {
        val v = q.trim()
        if (v.length < 2) return
        val next = (listOf(v) + recentSearches.filterNot { it.equals(v, true) }).take(8)
        recentSearches = next
        Store.putString("recentSearches", next.joinToString("\u0001"))
    }

    fun clearRecentSearches() {
        recentSearches = emptyList()
        Store.putString("recentSearches", "")
        message = text(R.string.message_search_history_cleared)
    }

    // ---------- sleep timer: pauses playback after the chosen number of minutes ----------
    var sleepAt by mutableStateOf(0L)
    private var sleepJob: Job? = null

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            sleepAt = 0L
            message = text(R.string.message_sleep_timer_off)
            return
        }
        sleepAt = System.currentTimeMillis() + minutes * 60_000L
        message = text(R.string.message_sleep_timer_set, minutes)
        sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            sleepAt = 0L
            saveCurrentProgress()
            exo?.pause()
            message = text(R.string.message_sleep_timer_ended)
        }
    }

    // ---------- player state: lives here so playback keeps going when minimized or in picture-in-picture ----------
    var exo: ExoPlayer? = null
    private var mediaSession: androidx.media3.session.MediaSession? = null
    var isPlaying by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var playerError by mutableStateOf("")
    var minimized by mutableStateOf(false)
    var showDownloads by mutableStateOf(false)
    private var playerUrl = ""
    private var playerItem: Item? = null
    private var playerKind = ""
    private var playerRetries = 0
    private var liveAutoRetryCount = 0
    private var liveFormatFallbackUsed = false
    private var resumeAt = 0L
    private val softwareForced = mutableSetOf<String>()
    private var resumed = false

    init {
        // Online subtitle API integration removed; subtitles are loaded from local files.
        sources.addAll(Store.sources())
        activeSrc = Store.getString("activeSrc").ifEmpty { sources.firstOrNull()?.id ?: "" }
        favs.addAll(Store.favsFor(activeSrc))
        progress.addAll(Store.progressFor(activeSrc))
        viewed.addAll(Store.viewsFor(activeSrc))
        downloads.addAll(Store.downloads())
        // One-time copy of the legacy global lists into per-source lists.
        Store.migrate(activeSrc)
    }

    fun src(): Source? = sources.firstOrNull { it.id == activeSrc } ?: sources.firstOrNull()
    fun srcOf(id: String): Source? = sources.firstOrNull { it.id == id }

    fun displayItem(item: Item): Item {
        @Suppress("UNUSED_VARIABLE") val refresh = customizationVersion
        if (!playlistEditorOn) return item
        return Store.renamedItem(item)?.let { item.copy(name = it) } ?: item
    }

    fun isCategoryHidden(kind: String, group: String, srcId: String = activeSrc): Boolean {
        @Suppress("UNUSED_VARIABLE") val refresh = customizationVersion
        return playlistEditorOn && Store.hiddenGroups(srcId, kind).contains(group)
    }

    fun isItemVisible(item: Item): Boolean = !isCategoryHidden(item.kind, item.group, item.srcId)

    private data class VisibleItemsCache(
        val raw: List<Item>,
        val sourceId: String,
        val customization: Int,
        val editorEnabled: Boolean,
        val result: List<Item>
    )
    private val visibleItemsCache = mutableMapOf<String, VisibleItemsCache>()

    fun visibleItems(kind: String): List<Item> {
        val raw = catalog[kind].orEmpty()
        val enabled = playlistEditorOn
        visibleItemsCache[kind]?.let { cached ->
            if (cached.raw === raw && cached.sourceId == activeSrc &&
                cached.customization == customizationVersion && cached.editorEnabled == enabled
            ) return cached.result
        }

        // Read category settings once, not once per channel/movie/episode.
        val hidden = if (enabled) Store.hiddenGroups(activeSrc, kind) else emptySet()
        val filtered = if (hidden.isEmpty()) raw else raw.filterNot { it.group in hidden }
        // Bulk lookup avoids a SharedPreferences read and SHA-256 calculation for every item
        // when the user has not renamed any playlist entries.
        val names = if (enabled) Store.renamedItems(filtered) else emptyMap()
        val result = if (names.isEmpty()) filtered else filtered.map { item ->
            names[item.key]?.let { item.copy(name = it) } ?: item
        }
        visibleItemsCache[kind] = VisibleItemsCache(raw, activeSrc, customizationVersion, enabled, result)
        return result
    }

    /** The Favorites screen can optionally combine the independent lists from all saved sources. */
    fun favoriteItems(): List<Item> {
        @Suppress("UNUSED_VARIABLE") val refresh = customizationVersion
        val list = if (playlistEditorOn && mergeFavoritesOn) {
            sources.flatMap { Store.favsFor(it.id) }
        } else {
            favs.toList()
        }
        return list.asSequence().distinctBy { it.key }.filter(::isItemVisible).map(::displayItem).toList()
    }

    fun setSmartDecoder(enabled: Boolean) {
        smartDecoderOn = enabled
        Store.putBool("smartDecoderOn", enabled)
        val current = playing
        if (current != null && exo != null) {
            releasePlayer()
            ensurePlayer(current)
        }
    }

    fun setPlaylistEditor(enabled: Boolean) {
        playlistEditorOn = enabled
        Store.putBool("playlistEditorOn", enabled)
        if (!enabled) showPlaylistEditor = false
        customizationVersion++
    }

    fun setMergeFavorites(enabled: Boolean) {
        mergeFavoritesOn = enabled
        Store.putBool("mergeFavoritesOn", enabled)
        customizationVersion++
    }

    fun setCategoryHidden(kind: String, group: String, hidden: Boolean) {
        Store.setGroupHidden(activeSrc, kind, group, hidden)
        customizationVersion++
    }

    fun setChannelName(item: Item, name: String) {
        Store.setItemName(item, name)
        detail?.takeIf { it.key == item.key }?.let { detail = displayItem(it) }
        playing?.takeIf { it.item?.key == item.key }?.let { req ->
            playing = req.copy(title = name.trim().ifBlank { item.name }, item = displayItem(item))
        }
        customizationVersion++
    }

    fun decoderMode(group: String): String = Store.decoderMode(activeSrc, group)

    fun setDecoderMode(group: String, mode: String) {
        Store.setDecoderMode(activeSrc, group, mode)
        customizationVersion++
        val current = playing
        if (smartDecoderOn && current?.src?.id == activeSrc && current.item?.group == group && exo != null) {
            releasePlayer()
            ensurePlayer(current)
        }
    }

    fun toast(m: String) {
        message = m
    }

    fun accentInt(): Int = accents[accentIdx.coerceIn(0, accents.size - 1)]
    fun changeAccent(i: Int) {
        accentIdx = i.coerceIn(0, accents.size - 1)
        Store.putString("accent", accentIdx.toString())
    }

    fun changeTheme(i: Int) {
        themeIdx = i.coerceIn(0, THEME_COUNT - 1)
        Store.putString("uiTheme", themeIdx.toString())
    }

    /** Same identity the view-model uses for caches and account info (the Settings screen needs it too). */
    fun cacheKey(s: Source): String = sourceCacheKey(s)

    private fun sourceCacheKey(s: Source): String {
        // Include credentials in cache identity so an edited Xtream account never sees old lists.
        val raw = "${s.type}|${s.url.trim().trimEnd('/')}|${s.user.trim()}|${s.pass}|${s.format}|${s.mac}|${s.proxy}"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .take(12).joinToString("") { "%02x".format(it) }
        return "${s.id}_$digest"
    }

    fun selectSource(id: String) {
        cancelDetailRequest()
        // A stream from the previous account must not keep playing with no screen to control it.
        sleepJob?.cancel()
        sleepAt = 0L
        releasePlayer()
        playing = null
        full = false
        minimized = false
        activeSrc = id
        Store.migrate(id)
        Store.putString("activeSrc", id)
        favs.clear()
        favs.addAll(Store.favsFor(id))
        progress.clear()
        progress.addAll(Store.progressFor(id))
        viewed.clear()
        viewed.addAll(Store.viewsFor(id))
        catalog.clear()
        loading.clear()
        catalogErrors.clear()
        updatedAt.clear()
        detail = null
        meta = null
        episodes = emptyList()
        episodesLoading = false
        openGroup = null
        playList = emptyList()
        unlocked = false
    }

    fun openCategory(ref: GroupRef) {
        openGroup = ref
        if (ref.name.isNotBlank()) {
            Store.putString("recentGroup:$activeSrc:${ref.kind}", ref.name)
        }
    }

    fun recentCategory(kind: String): String =
        Store.getString("recentGroup:$activeSrc:$kind")

    fun saveSource(s: Source) {
        val i = sources.indexOfFirst { it.id == s.id }
        // Cached lists are keyed by credentials; drop the old ones so edits do not leave orphans.
        if (i >= 0 && sourceCacheKey(sources[i]) != sourceCacheKey(s)) CatalogCache.clearSource(sourceCacheKey(sources[i]))
        if (i >= 0) sources[i] = s else sources.add(s)
        Store.saveSources(sources)
        catalog.clear()
        loading.clear()
        catalogErrors.clear()
        updatedAt.clear()
        selectSource(s.id)
        message = text(R.string.message_source_saved)
    }

    fun deleteSource(id: String) {
        // Remove cached lists and per-source favorites/progress so a later re-add starts clean.
        val gone = sources.firstOrNull { it.id == id }
        CatalogCache.clearSource(id)
        if (gone != null) CatalogCache.clearSource(cacheKey(gone))
        Store.removeSourceData(id)
        // The imported M3U file of this source is no longer needed.
        runCatching { java.io.File(getApplication<Application>().filesDir, "playlists/$id.m3u").delete() }
        sources.removeAll { it.id == id }
        Store.saveSources(sources)
        if (activeSrc == id) selectSource(sources.firstOrNull()?.id ?: "")
    }

    fun refreshAccountInfo(s: Source, force: Boolean = false) {
        if (s.type != "xtream") return
        val key = sourceCacheKey(s)
        // Already known (or loading): do not hit the provider again. Only a failed lookup is retried.
        if (!force && accountExpiry[key]?.let { it != text(R.string.error_account_expiry) } == true) return
        accountExpiry[key] = text(R.string.account_subscription_loading)
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    val raw = Net.text(Xtream.api(s), 30)
                    org.json.JSONObject(raw).optJSONObject("user_info")
                        ?: throw java.io.IOException(text(R.string.error_account_unavailable))
                }
                val exp = info.optString("exp_date").toLongOrNull() ?: 0L
                val status = info.optString("status").ifBlank { text(R.string.common_unknown) }
                accountStatus[key] = status
                val maxC = info.optString("max_connections").trim().takeUnless { it == "null" }.orEmpty()
                val actC = info.optString("active_cons").trim().takeUnless { it == "null" }.orEmpty()
                val created = info.optString("created_at").toLongOrNull() ?: 0L
                val parts = ArrayList<String>()
                if (maxC.isNotBlank()) {
                    parts.add(text(R.string.account_connections, if (actC.isNotBlank()) "$actC / $maxC" else maxC))
                }
                if (info.optString("is_trial") == "1") parts.add(text(R.string.error_trial_account))
                if (created > 0L) {
                    val createdDate = java.text.DateFormat.getDateInstance().format(java.util.Date(created * 1000L))
                    parts.add(text(R.string.account_created, createdDate))
                }
                accountConn[key] = parts.joinToString(" · ")
                accountExpiry[key] = if (exp > 0L) {
                    val date = java.text.DateFormat.getDateTimeInstance(
                        java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                    ).format(java.util.Date(exp * 1000L))
                    val remaining = exp * 1000L - System.currentTimeMillis()
                    if (remaining <= 0L) text(R.string.account_expired, date)
                    else {
                        val days = remaining / 86_400_000L
                        text(R.string.account_expires, date, days)
                    }
                } else text(R.string.error_expiry_not_provided)
            } catch (e: Exception) {
                accountExpiry[key] = text(R.string.error_account_expiry)
                accountStatus[key] = e.message ?: text(R.string.error_connection)
            }
        }
    }

    fun test(s: Source, done: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                if (s.type == "xtream") {
                    Xtream.login(s)
                } else if (s.type == "stalker") {
                    Stalker.login(s)
                } else {
                    // Read only the first few KB: playlists can be tens of MB and the test must stay fast.
                    val head = Net.stream(s.url.trim(), 60) { rd ->
                        val buf = CharArray(8192)
                        val n = rd.read(buf)
                        if (n > 0) String(buf, 0, n) else ""
                    }
                    if (!head.contains("#EXTM3U") && !head.contains("#EXTINF")) throw java.io.IOException(text(R.string.error_m3u_invalid))
                }
                done(null)
            } catch (e: Exception) {
                done(e.message ?: text(R.string.error_unknown))
            }
        }
    }

    private fun loadKey(s: Source, kind: String) = if (s.type == "m3u") "all" else kind

    fun isLoading(kind: String): Boolean {
        val s = src() ?: return false
        return loading[loadKey(s, kind)] == true
    }

    private fun stale(s: Source, kind: String): Boolean {
        val t = CatalogCache.time(sourceCacheKey(s), kind)
        if (t == 0L) return true
        if (refreshHours <= 0) return false
        return System.currentTimeMillis() - t > refreshHours * 3_600_000L
    }

    /** Opens the lists from the phone storage first (instant), then refreshes from the server only when they are old. */
    fun load(kind: String, force: Boolean = false) {
        val s = src() ?: return
        val key = loadKey(s, kind)
        if (loading[key] == true) return
        val have = catalog.containsKey(kind)
        if (have && !force && !stale(s, kind)) return
        loading[key] = true
        viewModelScope.launch {
            try {
                if (!have && !force) {
                    val kinds = if (s.type == "m3u") listOf("live", "vod", "series") else listOf(kind)
                    for (k in kinds) {
                        val c = CatalogCache.read(sourceCacheKey(s), k)
                        if (c != null && src()?.let { sourceCacheKey(it) } == sourceCacheKey(s)) {
                            catalog[k] = c
                            updatedAt[k] = CatalogCache.time(sourceCacheKey(s), k)
                        }
                    }
                }
                if (force || !catalog.containsKey(kind) || stale(s, kind)) {
                    if (s.type == "xtream" || s.type == "stalker") {
                        val list = if (s.type == "xtream") Xtream.catalog(s, kind) else Stalker.catalog(s, kind)
                        if (src()?.let { sourceCacheKey(it) } == sourceCacheKey(s)) {
                            catalog[kind] = list
                            updatedAt[kind] = System.currentTimeMillis()
                            catalogErrors.remove(kind)
                        }
                        CatalogCache.write(sourceCacheKey(s), kind, list)
                    } else {
                        val r = Net.stream(s.url.trim(), 300) { rd ->
                            M3u.parse(rd.buffered().lineSequence(), s.id)
                        }
                        CatalogCache.write(sourceCacheKey(s), "live", r.first)
                        CatalogCache.write(sourceCacheKey(s), "vod", r.second)
                        CatalogCache.write(sourceCacheKey(s), "series", emptyList())
                        if (src()?.let { sourceCacheKey(it) } == sourceCacheKey(s)) {
                            catalog["live"] = r.first
                            catalog["vod"] = r.second
                            catalog["series"] = emptyList()
                            catalogErrors.remove("live")
                            catalogErrors.remove("vod")
                            catalogErrors.remove("series")
                            val now = System.currentTimeMillis()
                            updatedAt["live"] = now; updatedAt["vod"] = now; updatedAt["series"] = now
                        }
                    }
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (src()?.let { sourceCacheKey(it) } == sourceCacheKey(s)) {
                    if (!catalog.containsKey(kind)) catalog[kind] = emptyList()
                    catalogErrors[kind] = if (e is OutOfMemoryError) text(R.string.error_playlist_too_large)
                    else e.message ?: text(R.string.error_network)
                    if (force || (catalog[kind]?.isEmpty() != false)) {
                        message = catalogErrors[kind].orEmpty()
                    }
                }
            }
            if (src()?.let { sourceCacheKey(it) } == sourceCacheKey(s)) loading[key] = false
        }
    }

    fun refreshAll() {
        listOf("live", "vod", "series").forEach { load(it, force = true) }
        message = text(R.string.message_lists_updating)
    }

    fun changeRefresh(h: Int) {
        refreshHours = h
        Store.putString("refreshH", h.toString())
    }

    fun clearCache() {
        CatalogCache.clear()
        catalog.clear()
        updatedAt.clear()
        message = text(R.string.message_lists_cleared)
    }

    // ---------- sorting of posters ----------
    fun changeItemSort(v: String) {
        itemSort = v
        Store.putString("itemSort", v)
    }

    fun sortItems(list: List<Item>, selectedSort: String = itemSort): List<Item> =
        sortCatalogItems(list, selectedSort)

    // ---------- favorites ----------
    fun isFav(it: Item): Boolean =
        if (it.srcId.isBlank() || it.srcId == activeSrc) favs.any { f -> f.key == it.key }
        else Store.favsFor(it.srcId).any { f -> f.key == it.key }

    fun toggleFav(it: Item) {
        if (it.srcId.isBlank()) return
        if (it.srcId != activeSrc) {
            // Offline files opened from Downloads keep the account id they were downloaded from.
            if (srcOf(it.srcId) == null) return
            val list = Store.favsFor(it.srcId).toMutableList()
            val i = list.indexOfFirst { f -> f.key == it.key }
            if (i >= 0) list.removeAt(i) else list.add(0, it)
            Store.saveFavsFor(it.srcId, list)
            customizationVersion++
            return
        }
        val i = favs.indexOfFirst { f -> f.key == it.key }
        if (i >= 0) favs.removeAt(i) else favs.add(0, it)
        Store.saveFavsFor(activeSrc, favs)
        customizationVersion++
    }

    // ---------- playback ----------
    /** Opens the detail page. Movies / episodes show Play; channels start immediately; series show seasons + episodes. */
    fun open(it: Item, auto: Boolean = false) {
        val shownItem = displayItem(it)
        val s = srcOf(shownItem.srcId) ?: src() ?: return
        val requestId = cancelDetailRequest()
        releasePlayer()
        playing = null
        full = false
        minimized = false
        meta = null
        episodes = emptyList()
        episodesLoading = false
        playList = emptyList()
        when (shownItem.kind) {
            "series" -> {
                detail = shownItem
                loadSeries(s, shownItem, null, auto)
            }
            "ep" -> {
                if (shownItem.parent.isNotEmpty()) {
                    val stub = Item(shownItem.parent, shownItem.name.substringBefore(" · "), shownItem.group, shownItem.logo, "series", srcId = shownItem.srcId)
                    detail = stub
                    loadSeries(s, stub, shownItem, true)
                } else {
                    detail = shownItem
                    play(shownItem)
                }
            }
            "live" -> {
                detail = shownItem
                val all = catalog["live"] ?: emptyList()
                playList = sortItems(all.filter { x -> x.group == shownItem.group && isItemVisible(x) }.map(::displayItem))
                play(shownItem)
            }
            else -> {
                detail = shownItem
                detailJob = viewModelScope.launch {
                    try {
                        if (s.type == "xtream" && shownItem.url.isEmpty()) {
                            val loadedMeta = Xtream.vodMeta(s, shownItem)
                            if (requestId == detailRequestId && detail?.key == shownItem.key) meta = loadedMeta
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
                if (auto) play(shownItem)
            }
        }
    }

    private fun loadSeries(s: Source, serie: Item, autoEp: Item?, autoFirst: Boolean) {
        val requestId = ++detailRequestId
        episodesLoading = true
        detailJob = viewModelScope.launch {
            try {
                val r = if (s.type == "stalker") Stalker.series(s, serie) else Xtream.series(s, serie)
                if (requestId != detailRequestId || detail?.key != serie.key) return@launch
                meta = r.first
                episodes = r.second
                playList = r.second
                if (autoEp != null) {
                    r.second.firstOrNull { e -> e.id == autoEp.id }?.let { e -> playEpisode(serie, e) }
                } else if (autoFirst) {
                    nextEpisodeFor(serie)?.let { e -> playEpisode(serie, e) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId == detailRequestId && detail?.key == serie.key) {
                    message = e.message ?: "Network error"
                }
            } finally {
                if (requestId == detailRequestId) episodesLoading = false
            }
        }
    }

    private fun cancelDetailRequest(): Int {
        detailRequestId++
        detailJob?.cancel()
        detailJob = null
        return detailRequestId
    }

    /** The episode to continue (last watched of this series) or the first one. */
    fun nextEpisodeFor(serie: Item): Item? {
        val last = progress.firstOrNull { p -> p.item.parent == serie.id && p.item.srcId == serie.srcId }
        val e = last?.let { l -> episodes.firstOrNull { x -> x.id == l.item.id } }
        return e ?: episodes.firstOrNull()
    }

    fun playEpisode(serie: Item, e: Item) {
        val named = e.copy(
            name = serie.name + " · S" + e.season + "E" + e.num,
            logo = e.logo.ifBlank { serie.logo }, parent = serie.id
        )
        play(named)
    }

    fun play(it: Item) {
        val shownItem = displayItem(it)
        val s = srcOf(shownItem.srcId) ?: src() ?: return
        liveFormatFallbackUsed = false
        liveAutoRetryCount = 0
        bumpView(it)
        if (s.type == "stalker") {
            viewModelScope.launch {
                try {
                    val url = Stalker.resolve(s, shownItem)
                    playOrCast(PlayReq(url, shownItem.name, shownItem.kind, shownItem, s))
                } catch (e: Exception) {
                    message = e.message ?: "Could not resolve Stalker stream"
                }
            }
        } else {
            playOrCast(PlayReq(Xtream.resolve(s, shownItem), shownItem.name, shownItem.kind, shownItem, s))
        }
    }

    fun playCatchup(item: Item, p: Programme) {
        val s = srcOf(item.srcId) ?: src() ?: return
        val req = PlayReq(Xtream.timeshiftUrl(s, item, p), item.name + " · " + p.title, "catchup", null, s)
        if (castOn && TvLink.paired()) cast(req.copy(kind = "vod"), 0L, false) else startPlayback(req)
    }

    fun canStep(delta: Int): Boolean {
        val cur = playing?.item ?: return false
        val i = playList.indexOfFirst { x -> x.id == cur.id }
        return i >= 0 && (i + delta) in playList.indices
    }

    fun step(delta: Int) {
        val cur = playing?.item ?: return
        val i = playList.indexOfFirst { x -> x.id == cur.id }
        val n = playList.getOrNull(i + delta) ?: return
        zapTo(n)
    }

    fun zapTo(n: Item) {
        val d = detail ?: return
        if (n.kind == "ep") playEpisode(d, n) else {
            detail = n
            meta = null
            play(n)
        }
    }

    /** Sends to the TV when "Play on TV" is on and a TV is linked; otherwise plays on this phone. */
    fun playOrCast(req: PlayReq) {
        if (!castOn || !TvLink.paired()) {
            startPlayback(req)
            return
        }
        message = text(R.string.message_tv_connecting)
        viewModelScope.launch {
            val ok = TvLink.sendWhenReachable("cast", castData(req, 0), 8000)
            if (ok) {
                message = text(R.string.message_tv_sent)
            } else {
                startPlayback(req)
                message = text(R.string.message_tv_offline_phone)
            }
        }
    }

    fun startPlayback(req: PlayReq) {
        playing = req
        minimized = false
        val scheme = runCatching { android.net.Uri.parse(req.url).scheme?.lowercase().orEmpty() }.getOrDefault("")
        if (scheme in setOf("rtmp", "rtmps", "rtmpe", "rtmpt", "rtp", "udp", "mms", "mmsh", "mmsu")) {
            releasePlayer()
            // Leaving `playing` set would leave an empty black player area on the detail page.
            playing = null
            message = text(R.string.message_unsupported_stream, scheme)
            return
        }
        ensurePlayer(req)
    }

    /** Builds one player per video. Playback state is kept here, not in the screen. */
    fun ensurePlayer(req: PlayReq) {
        if (exo != null && playerUrl == req.url) return
        releasePlayer()
        val ctx = getApplication<Application>()
        // Live: a dead connection must fail in ~20 s instead of hanging for the 60 s catalog timeout.
        val http = if (req.kind == "live") Net.clientFor(20) else Net.client
        val target = splitStreamHeaders(req.url)
        val httpFactory = OkHttpDataSource.Factory(http).setUserAgent(target.headers["User-Agent"] ?: Net.UA)
        val extraHeaders = target.headers.filterKeys { it != "User-Agent" }
        if (extraHeaders.isNotEmpty()) httpFactory.setDefaultRequestProperties(extraHeaders)
        val ds = DefaultDataSource.Factory(ctx, httpFactory)
        val mode = when {
            softwareForced.contains(req.url) -> "software"
            smartDecoderOn && req.kind == "live" -> Store.decoderMode(req.src?.id.orEmpty(), req.item?.group.orEmpty())
            else -> "auto"
        }
        val brokenHw = Store.getString("hwBrokenMimes", "").split(',').filter { it.isNotBlank() }.toSet()
        val renderers = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .forceDisableMediaCodecAsynchronousQueueing()
            .setMediaCodecSelector(adaptiveSelector(mode, brokenHw))
        val isLive = req.kind == "live"
        // Live TS from IPTV panels has frequent timestamp glitches; these flags make the TS
        // extractor recover on non-IDR key frames and detect access units without AUD markers.
        val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )
        val builder = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ds, extractors))
            .setHandleAudioBecomingNoisy(true)
            // Without this Wi-Fi can power-save mid-stream (screen dimmed/off) and the live feed stalls.
            .setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
        if (isLive) {
            // A bigger cushion (and a bigger refill after an underrun) absorbs provider jitter,
            // which is what makes a live match freeze and then jump.
            builder.setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(20_000, 60_000, 3_000, 6_000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
        }
        val p = builder.build()
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        playerUrl = req.url
        playerItem = req.item
        playerKind = req.kind
        playerRetries = 0
        resumed = false
        playerError = ""
        resumeAt = if (req.kind == "live" || !resumeOn) 0L else (req.item?.let { progressOf(it) } ?: 0L)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    if (!resumed) {
                        resumed = true
                        if (resumeAt > 0L) p.seekTo(resumeAt)
                    }
                    playerError = ""
                    playerRetries = 0
                } else if (state == Player.STATE_ENDED && exo === p) {
                    buffering = false
                    // The episode is fully watched: clear its progress, then queue the next one.
                    saveCurrentProgress()
                    autoAdvance(playerItem)
                }
            }

            override fun onIsPlayingChanged(v: Boolean) {
                isPlaying = v
                if (v && exo === p) {
                    // A successful recovery means the next interruption gets a fresh retry budget.
                    liveAutoRetryCount = 0
                    playerRetries = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (playerKind == "live" && exo === p) {
                    // Fell behind the live window (long stall/pause): just jump back to the live edge.
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        p.seekToDefaultPosition()
                        p.prepare()
                        return
                    }
                    // A short network glitch: reconnect quietly first. Switching stream format on every
                    // blip would restart the match for the viewer.
                    if (playerRetries < 2 && isTransientError(error)) {
                        handlePlaybackFailure(error, p)
                        return
                    }
                }
                // Xtream providers are inconsistent: some serve live channels only as TS,
                // others only as HLS. Try the other standard extension once before retries.
                val currentReq = playing
                val liveItem = playerItem
                val liveSource = currentReq?.src
                if (!liveFormatFallbackUsed && playerKind == "live" && liveItem != null && liveSource != null && liveSource.type == "xtream") {
                    val alternate = Xtream.alternateLive(liveSource, liveItem)
                    if (alternate.isNotBlank() && exo === p) {
                        liveFormatFallbackUsed = true
                        viewModelScope.launch {
                            if (exo === p) {
                                val next = currentReq.copy(url = alternate)
                                playing = next
                                releasePlayer()
                                ensurePlayer(next)
                            }
                        }
                        return
                    }
                }
                handlePlaybackFailure(error, p)
            }
        })
        // Live streams have no buffered timeline; non-1x playback often causes repeated stalls.
        p.setPlaybackSpeed(if (req.kind == "live") 1f else speed)
        p.setMediaItem(
            MediaItem.Builder().setUri(target.url)
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(req.title).build())
                .build()
        )
        p.playWhenReady = true
        exo = p
        p.prepare()
        // A media session gives lock-screen / Bluetooth / headset controls and a proper media notification.
        runCatching { mediaSession?.release() }
        mediaSession = runCatching { androidx.media3.session.MediaSession.Builder(ctx, p).build() }.getOrNull()
        PlaybackService.session = mediaSession
        PlaybackService.start(ctx, req.title)

        viewModelScope.launch {
            var lastFrames = -1
            var frozenSince = 0L
            var saved = false
            while (exo === p && playerUrl == req.url) {
                delay(1000L)
                if (exo !== p || playerUrl != req.url) break
                if (!p.isPlaying || !p.currentTracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_VIDEO)) {
                    lastFrames = -1
                    frozenSince = 0L
                    continue
                }
                val counters = p.videoDecoderCounters ?: continue
                counters.ensureUpdated()
                val frames = counters.renderedOutputBufferCount
                val now = System.currentTimeMillis()
                if (lastFrames < 0 || frames - lastFrames > 2) {
                    if (lastFrames >= 0 && softwareForced.contains(req.url) && !saved) {
                        val mime = p.videoFormat?.sampleMimeType
                        if (mime != null) {
                            val set = Store.getString("hwBrokenMimes", "").split(',').filter { it.isNotBlank() }.toMutableSet()
                            set.add(mime)
                            Store.putString("hwBrokenMimes", set.joinToString(","))
                            saved = true
                        }
                    }
                    lastFrames = frames
                    frozenSince = now
                    continue
                }
                if (frozenSince == 0L) frozenSince = now
                if (now - frozenSince >= 3000L) {
                    if (!softwareForced.add(req.url)) break
                    val position = p.currentPosition
                    val cur = playing ?: break
                    val live = req.kind == "live"
                    releasePlayer()
                    ensurePlayer(cur)
                    if (!live) resumeAt = position
                    break
                }
            }
        }

        // Some IPTV servers silently stop sending data without raising a player error.
        // Watch live playback for a prolonged stall and reconnect to the same channel.
        if (req.kind == "live") {
            viewModelScope.launch {
                var lastPosition = -1L
                var unchangedSince = 0L
                while (exo === p && playing?.url == req.url) {
                    delay(5000L)
                    if (exo !== p || playing?.url != req.url) break
                    if (!p.playWhenReady) {
                        lastPosition = p.currentPosition
                        unchangedSince = 0L
                        continue
                    }
                    val position = p.currentPosition
                    val activelyPlaying = p.isPlaying
                    if (activelyPlaying) {
                        lastPosition = position
                        unchangedSince = 0L
                        continue
                    }
                    if (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING) {
                        if (lastPosition < 0L || position != lastPosition) {
                            lastPosition = position
                            unchangedSince = System.currentTimeMillis()
                        } else if (unchangedSince == 0L) {
                            unchangedSince = System.currentTimeMillis()
                        } else {
                            val stalledFor = System.currentTimeMillis() - unchangedSince
                            if (stalledFor >= 15_000L) {
                                if (liveAutoRetryCount < 5) {
                                    liveAutoRetryCount++
                                    playerError = text(R.string.error_playback_live_reconnecting, liveAutoRetryCount)
                                    buffering = true
                                    delay((1000L * liveAutoRetryCount).coerceAtMost(5000L))
                                    if (exo === p && playing?.url == req.url && p.playWhenReady) {
                                        try {
                                            reconnectLive(p)
                                            lastPosition = -1L
                                            unchangedSince = System.currentTimeMillis()
                                        } catch (_: Exception) {
                                            playerError = text(R.string.error_playback_live_reconnect_failed)
                                        }
                                    }
                                } else {
                                    playerError = text(R.string.error_playback_live_retries_exhausted)
                                    buffering = false
                                    break
                                }
                            }
                        }
                    } else {
                        lastPosition = position
                        unchangedSince = 0L
                    }
                }
            }
        }
    }

    private fun isTransientError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        else -> false
    }

    /**
     * Real reconnect for a stalled live stream. ExoPlayer ignores prepare() unless the player is
     * IDLE, so the old watchdog calls did nothing: stop first, then start again at the live edge.
     */
    private fun reconnectLive(p: ExoPlayer) {
        p.stop()
        p.seekToDefaultPosition()
        p.prepare()
        p.playWhenReady = true
    }

    private fun handlePlaybackFailure(error: PlaybackException, p: ExoPlayer) {
        if (exo !== p) return
        // Keep retries asynchronous so the UI thread stays responsive. While retries remain the
        // viewer only sees "Reconnecting"; the real reason is shown once they are used up.
        val maxRetries = if (playerKind == "live") 5 else 3
        if (playerRetries < maxRetries) {
            playerRetries++
            val attempt = playerRetries
            val wait = (1000L * attempt).coerceAtMost(5000L)
            playerError = text(R.string.error_playback_reconnecting, attempt, maxRetries)
            viewModelScope.launch {
                delay(wait)
                if (exo === p && playerError.isNotEmpty() && p.playWhenReady) try {
                    // Without this the player resumes from its old (stale) position after an error.
                    if (playerKind == "live") p.seekToDefaultPosition()
                    p.prepare()
                    p.play()
                } catch (_: Exception) {
                    playerError = text(R.string.error_playback_reconnect_failed)
                }
            }
        } else {
            playerError = friendlyPlaybackError(error, getApplication<Application>())
            buffering = false
        }
    }

    fun releasePlayer() {
        saveCurrentProgress()
        PlaybackService.session = null
        runCatching { mediaSession?.release() }
        mediaSession = null
        exo?.release()
        exo = null
        PlaybackService.stop(getApplication())
        playerUrl = ""
        playerItem = null
        playerKind = ""
        isPlaying = false
        buffering = true
        playerError = ""
    }

    /** Plays the next episode of the open series when the current one ends (setting: auto-next). */
    private fun autoAdvance(finished: Item?) {
        if (!autoNext || finished == null || finished.kind != "ep") return
        val serie = detail ?: return
        val idx = episodes.indexOfFirst { it.id == finished.id }
        if (idx < 0) return
        val next = episodes.getOrNull(idx + 1) ?: return
        if (next.id == finished.id) return
        playEpisode(serie, next)
        message = text(R.string.message_next_episode)
    }

    fun saveCurrentProgress() {
        val p = exo ?: return
        val item = playerItem ?: return
        if (playerKind != "live") saveProgress(item, p.currentPosition, p.duration.coerceAtLeast(0L))
    }

    private var livePausedAt = 0L

    fun togglePlay() {
        val p = exo ?: return
        if (p.isPlaying) {
            livePausedAt = System.currentTimeMillis()
            p.pause()
            return
        }
        // Resuming a live channel after a pause would continue from the old moment (the match is
        // minutes behind). Jump back to the live edge instead; plain TS has no live window, so reopen it.
        if (playerKind == "live" && livePausedAt > 0L && System.currentTimeMillis() - livePausedAt > 3_000L) {
            if (p.isCurrentMediaItemLive) {
                p.seekToDefaultPosition()
                p.play()
            } else {
                reconnectLive(p)
            }
            livePausedAt = 0L
            return
        }
        livePausedAt = 0L
        p.play()
    }

    fun retryPlayback() {
        val req = playing ?: return
        val s = req.src
        val item = req.item
        // Stalker stream links carry a short-lived token, so replaying the old link fails
        // forever. Ask the portal for a fresh one before retrying.
        if (s != null && s.type == "stalker" && item != null && !req.url.startsWith("file:")) {
            releasePlayer()
            viewModelScope.launch {
                try {
                    val fresh = Stalker.resolve(s, item)
                    val next = req.copy(url = fresh)
                    playing = next
                    ensurePlayer(next)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    message = e.message ?: "Could not refresh the stream link"
                }
            }
            return
        }
        releasePlayer()
        ensurePlayer(req)
    }

    /** Back button while playing: the video moves to a small bar at the bottom and keeps playing. */
    fun minimize() {
        if (playing == null) return
        full = false
        minimized = true
    }

    fun expand() {
        minimized = false
    }

    fun closeDetail() {
        sleepJob?.cancel()
        sleepAt = 0L
        releasePlayer()
        playing = null
        detail = null
        full = false
        minimized = false
        meta = null
        episodesLoading = false
        cancelDetailRequest()
    }

    fun cast(p: PlayReq, startSec: Long, closePlayer: Boolean) {
        if (!TvLink.paired()) {
            message = text(R.string.message_link_tv_first)
            return
        }
        message = text(R.string.message_tv_connecting)
        viewModelScope.launch {
            val ok = TvLink.sendWhenReachable("cast", castData(p, startSec), 8000)
            message = text(if (ok) R.string.message_tv_sent else R.string.message_tv_unreachable)
            if (ok && closePlayer) { releasePlayer(); playing = null; full = false; minimized = false }
        }
    }

    private fun castData(p: PlayReq, startSec: Long): JSONObject {
        val s = p.src
        val srcJ = JSONObject().put("type", s?.type ?: "").put("url", s?.url ?: "").put("user", s?.user ?: "")
            .put("pass", s?.pass ?: "").put("mac", "").put("format", s?.format ?: "")
        val it = p.item
        val itemJ = JSONObject().put("id", it?.id ?: "").put("kind", it?.kind ?: "").put("name", p.title)
            .put("group", it?.group ?: "").put("ext", it?.ext ?: "")
        val data = JSONObject().put("url", splitStreamHeaders(p.url).url).put("title", p.title).put("kind", p.kind)
            .put("logo", it?.logo ?: "").put("ref", JSONObject().put("src", srcJ).put("item", itemJ))
        if (startSec > 0) data.put("start", startSec)
        return data
    }

    fun castItem(it: Item) {
        if (!TvLink.paired()) {
            message = text(R.string.message_link_tv_first)
            return
        }
        val s = srcOf(it.srcId) ?: src() ?: return
        val target = if (it.kind == "series") {
            nextEpisodeFor(it)?.let { e -> e.copy(name = it.name + " · S" + e.season + "E" + e.num, logo = e.logo.ifBlank { it.logo }, parent = it.id) }
        } else it
        if (target == null) {
            message = text(R.string.message_episodes_loading)
            return
        }
        viewModelScope.launch {
            // Stalker links come from the portal; building an Xtream-style URL would not work for them.
            val url = try {
                if (s.type == "stalker") Stalker.resolve(s, target) else Xtream.resolve(s, target)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message = e.message ?: "Could not resolve the stream"
                return@launch
            }
            cast(PlayReq(url, target.name, target.kind, target, s), (progressOf(target) ?: 0L) / 1000, true)
        }
    }

    fun sendSourceToTv(s: Source) {
        val m = JSONObject().put("type", s.type).put("url", s.url).put("user", s.user).put("pass", s.pass)
            .put("name", s.name).put("format", s.format).put("mac", s.mac)
        viewModelScope.launch {
            val ok = TvLink.sendWhenReachable("source", JSONObject().put("source", m))
            message = text(if (ok) R.string.message_tv_source_sent else R.string.message_tv_unreachable)
        }
    }

    // ---------- continue watching ----------
    fun saveProgress(item: Item, pos: Long, dur: Long) {
        if (item.srcId.isBlank() || item.kind == "live" || pos < 8_000L) return
        val finished = dur > 0 && pos > dur * 0.95
        val entry = Progress(item, pos, dur, System.currentTimeMillis())
        if (item.srcId == activeSrc) {
            progress.removeAll { p -> p.item.key == item.key }
            if (!finished) progress.add(0, entry)
            Store.saveProgressFor(activeSrc, progress)
        } else {
            // Offline plays carry the id of the account they came from; remember them there.
            val list = Store.progressFor(item.srcId).toMutableList()
            list.removeAll { p -> p.item.key == item.key }
            if (!finished) list.add(0, entry)
            Store.saveProgressFor(item.srcId, list)
        }
    }

    fun progressOf(item: Item): Long? {
        val p = if (item.srcId.isBlank() || item.srcId == activeSrc) progress.firstOrNull { x -> x.item.key == item.key }
        else Store.progressFor(item.srcId).firstOrNull { x -> x.item.key == item.key }
        return p?.pos?.takeIf { it > 0 }
    }

    fun continueWatching(): List<Progress> = progress.take(20).map { it.copy(item = displayItem(it.item)) }

    fun removeProgress(item: Item) {
        if (item.srcId.isBlank()) return
        if (item.srcId == activeSrc) {
            progress.removeAll { p -> p.item.key == item.key }
            Store.saveProgressFor(activeSrc, progress)
        } else {
            Store.saveProgressFor(item.srcId, Store.progressFor(item.srcId).filterNot { p -> p.item.key == item.key })
        }
    }

    fun clearProgress() {
        progress.clear()
        Store.saveProgressFor(activeSrc, progress)
    }

    // ---------- most viewed ----------
    fun bumpView(item: Item) {
        if (item.srcId.isBlank() || item.srcId != activeSrc) return
        if (item.kind != "live") return
        val i = viewed.indexOfFirst { v -> v.item.key == item.key }
        if (i >= 0) viewed[i] = viewed[i].copy(count = viewed[i].count + 1) else viewed.add(Viewed(item, 1))
        Store.saveViewsFor(activeSrc, viewed)
    }

    fun mostViewed(): List<Viewed> = viewed.sortedByDescending { v -> v.count }.take(12)

    // ---------- offline downloads: own resumable downloader (tap to pause, tap again to resume) ----------
    private val dlJobs = ConcurrentHashMap<String, Job>()
    private val dlCalls = ConcurrentHashMap<String, Call>()
    private val dlPaused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun dlDir(): File {
        val app = getApplication<Application>()
        return (app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(app.filesDir, "movies")).apply { mkdirs() }
    }

    /** After a restart nothing is running: unfinished downloads show as paused and continue from the saved part. */
    fun restoreDownloads() {
        downloads.removeAll { x -> x.path.isEmpty() }
        for (d in downloads) {
            val f = File(d.path)
            val size = if (f.exists()) f.length() else 0L
            dlInfo[d.item.key] = if (d.done && f.exists()) {
                DlInfo("Ready offline", 100, size, size, true, false)
            } else if (d.done) {
                DlInfo("File missing · tap to download again", 0, 0L, d.total, false, false, true)
            } else {
                val pct = if (d.total > 0L) ((size * 100) / d.total).toInt().coerceIn(0, 100) else 0
                DlInfo("Paused · tap to resume", pct, size, d.total, false, false, true)
            }
        }
    }

    /** The download button: starts, pauses while running, resumes when paused or failed. */
    fun download(item: Item) {
        val key = item.key
        var current = downloads.firstOrNull { x -> x.item.key == key }
        // A "ready" record whose file was deleted externally must be downloadable again.
        if (current != null && current.done && !File(current.path).exists()) {
            downloads.removeAll { x -> x.item.key == key }
            Store.saveDownloads(downloads)
            dlInfo.remove(key)
            current = null
        }
        val d = current
        when {
            d == null -> {
                if (srcOf(item.srcId) == null) {
                    message = text(R.string.message_source_removed)
                    return
                }
                if (wifiOnly && !onWifi()) {
                    message = text(R.string.message_wifi_only)
                    return
                }
                val file = File(dlDir(), downloadFileName(item))
                val nd = Download(item, System.currentTimeMillis(), file.absolutePath)
                downloads.add(0, nd)
                Store.saveDownloads(downloads)
                startDownload(nd)
                message = text(R.string.message_download_started)
            }
            d.done -> message = text(R.string.message_already_downloaded)
            dlJobs[key]?.isActive == true -> pauseDownload(d)
            else -> {
                if (wifiOnly && !onWifi()) {
                    message = text(R.string.message_wifi_only)
                    return
                }
                startDownload(d)
                message = text(R.string.message_download_resumed)
            }
        }
    }

    /** True when the phone is on Wi-Fi/Ethernet. Unknown states are treated as allowed. */
    private fun onWifi(): Boolean {
        return try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val net = cm.activeNetwork ?: return false
            val cap = cm.getNetworkCapabilities(net) ?: return false
            cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun startDownload(d: Download) {
        val key = d.item.key
        val s = srcOf(d.item.srcId)
        if (s == null) {
            setDl(key, DlInfo("Source missing", 0, 0L, 0L, false, true))
            return
        }
        dlPaused.remove(key)
        dlJobs[key]?.cancel()
        val file = File(d.path)
        dlJobs[key] = viewModelScope.launch(Dispatchers.IO) {
            val url = try {
                if (s.type == "stalker") Stalker.resolve(s, d.item) else Xtream.resolve(s, d.item)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                setDl(key, DlInfo("Failed (${e.message ?: "error"}) · tap to retry", 0, 0L, d.total, false, true))
                return@launch
            }
            runDownload(d, url, file)
        }
    }

    private suspend fun runDownload(d: Download, url: String, file: File) {
        val key = d.item.key
        var attempt = 0
        while (true) {
            // Do not spend mobile data when the Wi-Fi-only setting is on; the tap resumes later.
            if (wifiOnly && !onWifi()) {
                val size = if (file.exists()) file.length() else 0L
                dlPaused.add(key)
                setDl(key, DlInfo("Waiting for Wi-Fi · tap to resume", 0, size, d.total, false, false, true))
                return
            }
            try {
                downloadOnce(d, url, file, key)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dlCalls.remove(key)
                if (dlPaused.contains(key)) return
                attempt++
                val size = if (file.exists()) file.length() else 0L
                // A refused/missing file or a full disk will not fix itself: stop at once instead of 8 retries.
                if (attempt >= 8 || !isRetryableDownloadError(e)) {
                    setDl(key, DlInfo("Failed (${e.message ?: "error"}) · tap to retry", 0, size, d.total, false, true))
                    return
                }
                setDl(key, progressInfo(size, d.total).copy(status = "Connection lost, retrying ($attempt)…"))
                delay(2000L * attempt)
            }
        }
    }

    private fun isRetryableDownloadError(e: Exception): Boolean {
        val m = e.message.orEmpty()
        if (m.startsWith("Access denied") || m == "HTTP 404" || m == "HTTP 410" || m == "HTTP 400") return false
        if (m.contains("No space left", ignoreCase = true)) return false
        return true
    }

    private suspend fun downloadOnce(d: Download, url: String, file: File, key: String) {
        val have = if (file.exists()) file.length() else 0L
        setDl(key, progressInfo(have, d.total).copy(status = "Connecting…"))
        val target = splitStreamHeaders(url)
        val req = Request.Builder().url(target.url).header("User-Agent", Net.UA)
            .apply {
                target.headers.forEach { (k, v) -> header(k, v) }
                if (have > 0L) header("Range", "bytes=$have-")
            }
            .build()
        val call = Net.client.newCall(req)
        dlCalls[key] = call
        call.execute().use { r ->
            if (r.code == 416 && have > 0L) {
                val range = r.header("Content-Range").orEmpty()
                val match = Regex("""bytes \*/(\d+)""").find(range)
                val serverTotal = match?.groupValues?.get(1)?.toLongOrNull()
                if (serverTotal != null && have == serverTotal) {
                    finishDownload(d, have)
                    return
                }
                // The partial file does not match the server's file: start over from zero on the next try.
                runCatching { file.delete() }
                throw IOException("Restarting download")
            }
            if (!r.isSuccessful) throw IOException(if (r.code == 401 || r.code == 403) "Access denied" else "HTTP ${r.code}")
            val body = r.body ?: throw IOException("Empty response")
            val resumed = r.code == 206 && have > 0L
            val start = if (resumed) have else 0L
            val expected = body.contentLength()
            val total = if (expected > 0L) expected + start else 0L
            var done = start
            var last = 0L
            FileOutputStream(file, resumed).use { out ->
                body.byteStream().use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - last > 500L) {
                            last = now
                            setDl(key, progressInfo(done, total))
                        }
                    }
                }
            }
            if (total > 0L && done < total) throw IOException("Connection lost")
            finishDownload(d, done)
        }
    }

    private fun pauseDownload(d: Download) {
        val key = d.item.key
        dlPaused.add(key)
        dlCalls.remove(key)?.cancel()
        dlJobs.remove(key)?.cancel()
        val f = File(d.path)
        val size = if (f.exists()) f.length() else 0L
        val total = dlInfo[key]?.total?.takeIf { it > 0L } ?: d.total
        setDl(key, progressInfo(size, total).copy(status = "Paused · tap to resume", paused = true))
        message = text(R.string.downloads_paused)
    }

    private fun progressInfo(done: Long, total: Long): DlInfo {
        val pct = if (total > 0L) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        return DlInfo(if (total > 0L) "Downloading $pct%" else "Downloading…", pct, done, total, false, false, false)
    }

    private fun setDl(key: String, info: DlInfo) {
        viewModelScope.launch {
            if (dlPaused.contains(key) && !info.paused) return@launch
            if (downloads.any { x -> x.item.key == key }) dlInfo[key] = info
        }
    }

    private fun finishDownload(d: Download, size: Long) {
        val key = d.item.key
        dlCalls.remove(key)
        dlJobs.remove(key)
        dlPaused.remove(key)
        viewModelScope.launch {
            val i = downloads.indexOfFirst { x -> x.item.key == key }
            if (i >= 0) {
                downloads[i] = downloads[i].copy(total = size, done = true)
                Store.saveDownloads(downloads)
            }
            dlInfo[key] = DlInfo("Ready offline", 100, size, size, true, false)
        }
    }

    fun playOffline(d: Download) {
        val f = File(d.path)
        if (!f.exists()) {
            message = text(R.string.message_file_missing)
            return
        }
        showSettings = false
        showDownloads = false
        cancelDetailRequest()
        detail = d.item
        meta = null
        episodes = emptyList()
        episodesLoading = false
        playList = emptyList()
        startPlayback(PlayReq(Uri.fromFile(f).toString(), d.item.name, d.item.kind, d.item, srcOf(d.item.srcId)))
    }

    fun deleteDownload(d: Download) {
        val key = d.item.key
        dlJobs.remove(key)?.cancel()
        dlCalls.remove(key)?.cancel()
        dlPaused.remove(key)
        try {
            File(d.path).delete()
        } catch (_: Exception) {
        }
        downloads.removeAll { x -> x.item.key == key }
        dlInfo.remove(key)
        Store.saveDownloads(downloads)
    }

    // ---------- settings ----------
    fun changeSort(v: String) {
        sort = v
        Store.putString("sort", v)
    }

    /** [v] is either a new clear 4-digit PIN (or empty to remove it) or an already stored hash (restore). */
    fun changePin(v: String) {
        pin = if (v.isEmpty() || Pin.isHashed(v)) v else Pin.hash(v)
        unlocked = false
        pinFails = 0
        Store.putString("pin", pin)
        Store.putString("pinFails", "0")
    }

    fun setResume(v: Boolean) {
        resumeOn = v
        Store.putBool("resume", v)
    }

    fun changeCastOn(v: Boolean) {
        castOn = v
        Store.putBool("castOn", v)
        message = text(if (v) R.string.message_tv_playing_enabled else R.string.message_tv_playing_disabled)
    }

    fun clearFavs() {
        favs.clear()
        Store.saveFavsFor(activeSrc, favs)
    }

    fun changeAutoNext(v: Boolean) {
        autoNext = v
        Store.putBool("autoNext", v)
    }

    fun changeKeepOn(v: Boolean) {
        keepOn = v
        Store.putBool("keepOn", v)
    }

    fun changeGridSize(i: Int) {
        gridSize = i.coerceIn(0, 2)
        Store.putString("grid", gridSize.toString())
    }

    fun changeBackgroundDimming(percent: Int) {
        val clamped = percent.coerceIn(0, 80)
        backgroundDimming = clamped
        Store.putString("backgroundDimming", clamped.toString())
    }

    fun changeInsecureTls(v: Boolean) {
        insecureTls = v
        Net.allowInsecureTls = v
        Store.putBool("insecureTls", v)
        message = text(if (v) R.string.message_certificates_accepted else R.string.message_certificates_checked)
    }

    fun changeWifiOnly(v: Boolean) {
        wifiOnly = v
        Store.putBool("wifiOnly", v)
        message = text(if (v) R.string.message_wifi_downloads else R.string.message_mobile_downloads)
    }

    fun changeSpeed(v: Float) {
        speed = v.coerceIn(0.5f, 2f)
        Store.putString("speed", speed.toString())
        try {
            if (playerKind != "live") exo?.setPlaybackSpeed(speed)
        } catch (_: Exception) {
        }
    }

    fun cycleSpeed() {
        changeSpeed(when (speed) {
            1.25f -> 1.5f
            1.5f -> 2f
            2f -> 0.75f
            0.75f -> 1f
            else -> 1.25f
        })
    }

    fun speedLabel(): String = if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

    // ---------- backup: one JSON file with sources, favorites, progress, views and settings ----------
    fun exportBackup(): String {
        val root = JSONObject()
        root.put("app", "lumora")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())
        val srcArr = JSONArray()
        sources.forEach { srcArr.put(it.toJson()) }
        root.put("sources", srcArr)
        val favArr = JSONArray()
        val progArr = JSONArray()
        val viewArr = JSONArray()
        for (s in sources) {
            Store.favsFor(s.id).forEach { favArr.put(it.toJson()) }
            Store.progressFor(s.id).forEach {
                progArr.put(JSONObject().put("item", it.item.toJson()).put("pos", it.pos).put("dur", it.dur).put("ts", it.ts))
            }
            Store.viewsFor(s.id).forEach { v -> viewArr.put(JSONObject().put("item", v.item.toJson()).put("count", v.count)) }
        }
        root.put("favorites", favArr)
        root.put("progress", progArr)
        root.put("views", viewArr)
        root.put("playlistCustomization", Store.exportPlaylistCustomization())
        root.put("settings", JSONObject()
            .put("activeSrc", activeSrc)
            .put("refreshH", refreshHours)
            .put("sort", sort)
            .put("itemSort", itemSort)
            .put("resume", resumeOn)
            .put("pin", pin)
            .put("accent", accentIdx)
            .put("uiTheme", themeIdx)
            .put("castOn", castOn)
            .put("autoNext", autoNext)
            .put("keepOn", keepOn)
            .put("grid", gridSize)
            .put("backgroundDimming", backgroundDimming)
            .put("wifiOnly", wifiOnly)
            .put("smartDecoderOn", smartDecoderOn)
            .put("playlistEditorOn", playlistEditorOn)
            .put("mergeFavoritesOn", mergeFavoritesOn)
            .put("aspect", aspectMode)
            .put("speed", speed.toDouble()))
        return root.toString(2)
    }

    /** Replaces the current data with a previously exported backup. Returns the number of sources. */
    fun restoreBackup(text: String): Int {
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw IOException("The selected file is not valid JSON")
        }
        if (root.optString("app") != "lumora") throw IOException("This is not a Lumora backup file")
        val arr = root.optJSONArray("sources") ?: throw IOException("The backup contains no sources")
        val restored = ArrayList<Source>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val s = try {
                Source.from(o)
            } catch (_: Exception) {
                null
            } ?: continue
            if (s.id.isNotBlank() && restored.none { it.id == s.id }) restored.add(s)
        }
        if (restored.isEmpty()) throw IOException("The backup contains no valid sources")

        root.optJSONObject("settings")?.let { st ->
            val h = st.optInt("refreshH", refreshHours)
            changeRefresh(if (h in listOf(0, 3, 6, 12, 24)) h else 6)
            changeSort(if (st.optString("sort") == "az") "az" else "count")
            val srt = st.optString("itemSort")
            changeItemSort(if (srt in setOf("latest", "oldest", "rating", "name")) srt else "latest")
            setResume(st.optBoolean("resume", resumeOn))
            val p = st.optString("pin")
            if (Pin.isValidStored(p)) changePin(if (Pin.isHashed(p)) p else p.filter { it.isDigit() })
            changeAccent(st.optInt("accent", accentIdx))
            changeTheme(st.optInt("uiTheme", themeIdx))
            changeCastOn(st.optBoolean("castOn", castOn))
            changeAutoNext(st.optBoolean("autoNext", autoNext))
            changeKeepOn(st.optBoolean("keepOn", keepOn))
            changeGridSize(st.optInt("grid", gridSize))
            changeBackgroundDimming(st.optInt("backgroundDimming", backgroundDimming))
            changeWifiOnly(st.optBoolean("wifiOnly", wifiOnly))
            setSmartDecoder(st.optBoolean("smartDecoderOn", smartDecoderOn))
            setPlaylistEditor(st.optBoolean("playlistEditorOn", playlistEditorOn))
            setMergeFavorites(st.optBoolean("mergeFavoritesOn", mergeFavoritesOn))
            changeSpeed(st.optDouble("speed", speed.toDouble()).toFloat())
            changeAspect(st.optString("aspect", aspectMode))
        }

        sources.clear()
        sources.addAll(restored)
        Store.saveSources(sources)

        val ids = restored.map { it.id }.toSet()
        val favMap = HashMap<String, MutableList<Item>>()
        val progMap = HashMap<String, MutableList<Progress>>()
        val viewMap = HashMap<String, MutableList<Viewed>>()
        val fa = root.optJSONArray("favorites") ?: JSONArray()
        for (i in 0 until fa.length()) {
            val it = try {
                Item.from(fa.optJSONObject(i) ?: JSONObject())
            } catch (_: Exception) {
                null
            } ?: continue
            if (it.srcId !in ids) continue
            favMap.getOrPut(it.srcId) { mutableListOf() }.add(it)
        }
        val pa = root.optJSONArray("progress") ?: JSONArray()
        for (i in 0 until pa.length()) {
            val o = pa.optJSONObject(i) ?: continue
            val it = try {
                Item.from(o.optJSONObject("item") ?: JSONObject())
            } catch (_: Exception) {
                null
            } ?: continue
            if (it.srcId !in ids) continue
            progMap.getOrPut(it.srcId) { mutableListOf() }
                .add(Progress(it, o.optLong("pos", 0L), o.optLong("dur", 0L), o.optLong("ts", 0L)))
        }
        val va = root.optJSONArray("views") ?: JSONArray()
        for (i in 0 until va.length()) {
            val o = va.optJSONObject(i) ?: continue
            val it = try {
                Item.from(o.optJSONObject("item") ?: JSONObject())
            } catch (_: Exception) {
                null
            } ?: continue
            if (it.srcId !in ids) continue
            viewMap.getOrPut(it.srcId) { mutableListOf() }.add(Viewed(it, o.optInt("count", 1)))
        }
        for (s in restored) {
            Store.saveFavsFor(s.id, favMap[s.id].orEmpty())
            Store.saveProgressFor(s.id, progMap[s.id].orEmpty())
            Store.saveViewsFor(s.id, viewMap[s.id].orEmpty())
        }
        // Optional for backward compatibility with backups created before playlist customization.
        root.optJSONObject("playlistCustomization")?.let {
            Store.restorePlaylistCustomization(it)
            customizationVersion++
        }
        val want = root.optJSONObject("settings")?.optString("activeSrc").orEmpty()
        selectSource(if (want in ids) want else restored.first().id)
        message = text(R.string.message_backup_restored, sourceCount(restored.size))
        return restored.size
    }

    /** Password for the next export (empty = plain JSON). Cleared as soon as the file is written. */
    var backupPassword = ""

    /** An encrypted backup waiting for its password (shown as a dialog). */
    var pendingEncryptedBackup by mutableStateOf<String?>(null)

    fun backupTo(uri: Uri) {
        val pw = backupPassword
        backupPassword = ""
        viewModelScope.launch {
            try {
                val plain = exportBackup()
                val txt = if (pw.isEmpty()) plain else withContext(Dispatchers.Default) { BackupCrypto.encrypt(plain, pw) }
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IOException(text(R.string.error_file_open))
                    out.use {
                        it.write(txt.toByteArray(Charsets.UTF_8))
                        it.flush()
                    }
                }
                message = text(R.string.message_backup_saved, sourceCount(sources.size))
            } catch (e: Exception) {
                message = text(R.string.error_backup_save, e.message ?: text(R.string.error_unknown))
            }
        }
    }

    fun restoreFrom(uri: Uri) {
        viewModelScope.launch {
            try {
                val txt = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() }
                        ?: throw IOException(text(R.string.error_file_open))
                }
                if (BackupCrypto.isEncrypted(txt)) pendingEncryptedBackup = txt else restoreBackup(txt)
            } catch (e: Exception) {
                message = text(R.string.error_backup_restore, e.message ?: text(R.string.error_unknown))
            }
        }
    }

    /** Decrypts the pending backup with [password] and restores it; a wrong password keeps the dialog open. */
    fun restoreEncrypted(password: String) {
        val enc = pendingEncryptedBackup ?: return
        viewModelScope.launch {
            try {
                val plain = withContext(Dispatchers.Default) { BackupCrypto.decrypt(enc, password) }
                pendingEncryptedBackup = null
                restoreBackup(plain)
            } catch (e: Exception) {
                message = text(R.string.error_backup_restore, e.message ?: text(R.string.error_unknown))
            }
        }
    }

    // ---------- startup and background work ----------
    init {
        restoreDownloads()
        viewModelScope.launch {
            var n = 0
            while (true) {
                delay(1000L)
                n++
                if (n % 5 == 0 && isPlaying) saveCurrentProgress()
                DownloadService.sync(getApplication(), dlJobs.values.count { it.isActive })
            }
        }
    }

    override fun onCleared() {
        // The ViewModel can outlive the Activity, but when it really goes away, stop network work.
        try {
            saveCurrentProgress()
        } catch (_: Exception) {
        }
        dlCalls.values.forEach { runCatching { it.cancel() } }
        dlJobs.values.forEach { it.cancel() }
        PlaybackService.session = null
        runCatching { mediaSession?.release() }
        mediaSession = null
        try {
            exo?.release()
        } catch (_: Exception) {
        }
        exo = null
        PlaybackService.stop(getApplication())
        DownloadService.sync(getApplication(), 0)
        super.onCleared()
    }
}
