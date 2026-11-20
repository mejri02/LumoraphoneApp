package com.lumora.player

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import javax.inject.Inject
import javax.inject.Singleton

data class DlInfo(
    val status: String,
    val percent: Int,
    val done: Long,
    val total: Long,
    val ready: Boolean,
    val failed: Boolean,
    val paused: Boolean = false
)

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
    private val _info = MutableStateFlow<Map<String, DlInfo>>(emptyMap())
    val info: StateFlow<Map<String, DlInfo>> = _info.asStateFlow()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()
    private val paused = ConcurrentHashMap.newKeySet<String>()
    private val stateLock = Any()

    fun load(): MutableList<Download> = storage.downloads()

    fun save(downloads: List<Download>) {
        synchronized(stateLock) {
            val snapshot = downloads.toList()
            storage.saveDownloads(snapshot)
            _downloads.value = snapshot
        }
    }

    fun directory(): File =
        (application.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(application.filesDir, "movies")).apply { mkdirs() }

    fun isActive(key: String): Boolean = jobs[key]?.isActive == true

    fun activeCount(): Int = jobs.values.count { it.isActive }

    fun isOnWifi(): Boolean {
        return try {
            val cm = application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            // Wi-Fi-only is a user data-saving choice: if network type cannot be verified, fail closed.
            false
        }
    }

    fun start(download: Download, source: Source, scope: CoroutineScope, wifiOnly: Boolean) {
        val key = download.item.key
        paused.remove(key)
        // Cancel both the HTTP call and coroutine before replacing a download with the same key.
        calls.remove(key)?.cancel()
        jobs.remove(key)?.cancel()
        val file = File(download.path)
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                val url = try {
                    if (source.type == "stalker") Stalker.resolve(source, download.item)
                    else Xtream.resolve(source, download.item)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    publish(key, DlInfo("Failed (${e.message ?: "error"}) · tap to retry", 0, 0L, download.total, false, true))
                    return@launch
                }
                runDownload(download, url, file, wifiOnly)
            } finally {
                // An older job must never remove the newer job registered for this same item.
                coroutineContext[Job]?.let { jobs.remove(key, it) }
            }
        }
        jobs[key] = job
        job.start()
    }

    fun pause(download: Download) {
        val key = download.item.key
        paused.add(key)
        calls.remove(key)?.cancel()
        jobs.remove(key)?.cancel()
        val file = File(download.path)
        val size = if (file.exists()) file.length() else 0L
        val total = _info.value[key]?.total?.takeIf { it > 0L } ?: download.total
        publish(key, progressInfo(size, total).copy(status = "Paused · tap to resume", paused = true))
    }

    fun remove(key: String) {
        calls.remove(key)?.cancel()
        jobs.remove(key)?.cancel()
        paused.remove(key)
        _downloads.value.firstOrNull { it.item.key == key }?.let { runCatching { File(it.path).delete() } }
        synchronized(stateLock) {
            val next = _downloads.value.filterNot { it.item.key == key }
            storage.saveDownloads(next)
            _downloads.value = next
            _info.update { it - key }
        }
    }

    fun cancelAll() {
        calls.values.forEach { runCatching { it.cancel() } }
        jobs.values.forEach { it.cancel() }
        calls.clear()
        jobs.clear()
        paused.clear()
    }

    private suspend fun runDownload(download: Download, url: String, file: File, wifiOnly: Boolean) {
        val key = download.item.key
        var attempt = 0
        while (true) {
            if (wifiOnly && !isOnWifi()) {
                val size = if (file.exists()) file.length() else 0L
                paused.add(key)
                publish(key, DlInfo("Waiting for Wi-Fi · tap to resume", 0, size, download.total, false, false, true))
                return
            }
            try {
                downloadOnce(download, url, file, key, wifiOnly)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (paused.contains(key)) return
                attempt++
                val size = if (file.exists()) file.length() else 0L
                if (attempt >= 8 || !isRetryable(e)) {
                    publish(
                        key,
                        DlInfo("Failed (${e.message ?: "error"}) · tap to retry", 0, size, download.total, false, true)
                    )
                    return
                }
                publish(key, progressInfo(size, download.total).copy(status = "Connection lost, retrying ($attempt)…"))
                delay(2000L * attempt)
            }
        }
    }

    private fun isRetryable(error: Exception): Boolean {
        val message = error.message.orEmpty()
        if (message.startsWith("Access denied") || message == "HTTP 404" ||
            message == "HTTP 410" || message == "HTTP 400" ||
            message == "Invalid URL" || message.contains("unsupported scheme", ignoreCase = true)
        ) {
            return false
        }
        return !message.contains("No space left", ignoreCase = true)
    }

    private suspend fun downloadOnce(download: Download, url: String, file: File, key: String, wifiOnly: Boolean) {
        val have = if (file.exists()) file.length() else 0L
        publish(key, progressInfo(have, download.total).copy(status = "Connecting…"))
        val target = splitStreamHeaders(url)
        val request = Request.Builder().url(target.url).header("User-Agent", Net.UA).apply {
            target.headers.forEach { (header, value) -> header(header, value) }
            if (have > 0L) header("Range", "bytes=$have-")
        }.build()
        val call = Net.client.newCall(request)
        calls.put(key, call)?.cancel()
        try {
            call.execute().use { response ->
            if (response.code == 416 && have > 0L) {
                val range = response.header("Content-Range").orEmpty()
                val match = Regex("""bytes \*/(\d+)""").find(range)
                val serverTotal = match?.groupValues?.get(1)?.toLongOrNull()
                if (serverTotal != null && have == serverTotal) {
                    finish(download, have)
                    return
                }
                runCatching { file.delete() }
                throw IOException("Restarting download")
            }
            if (!response.isSuccessful) {
                throw IOException(if (response.code == 401 || response.code == 403) "Access denied" else "HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty response")
            val resumed = response.code == 206 && have > 0L
            val start = if (resumed) have else 0L
            val expected = body.contentLength()
            val total = if (expected > 0L) expected + start else 0L
            var done = start
            var last = 0L
            FileOutputStream(file, resumed).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        if (wifiOnly && !isOnWifi()) {
                            paused.add(key)
                            publish(
                                key,
                                DlInfo("Waiting for Wi-Fi · tap to resume", 0, done, total, false, false, true)
                            )
                            call.cancel()
                            throw CancellationException("Wi-Fi connection lost")
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - last > 500L) {
                            last = now
                            publish(key, progressInfo(done, total))
                        }
                    }
                }
            }
            if (total > 0L && done < total) throw IOException("Connection lost")
            finish(download, done)
            }
        } finally {
            // Do not remove a replacement call if this request was cancelled and restarted.
            calls.remove(key, call)
        }
    }

    private fun progressInfo(done: Long, total: Long): DlInfo {
        val percent = if (total > 0L) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val status = if (total > 0L) "Downloading $percent%" else "Downloading…"
        return DlInfo(status, percent, done, total, false, false)
    }

    private fun publish(key: String, value: DlInfo) {
        if (paused.contains(key) && !value.paused) return
        synchronized(stateLock) {
            if (_downloads.value.any { it.item.key == key }) {
                _info.update { current -> current + (key to value) }
            }
        }
    }

    private fun finish(download: Download, size: Long) {
        val key = download.item.key
        paused.remove(key)
        synchronized(stateLock) {
            val next = _downloads.value.map { item ->
                if (item.item.key == key) item.copy(total = size, done = true) else item
            }
            storage.saveDownloads(next)
            _downloads.value = next
            _info.update { current ->
                current + (key to DlInfo("Ready offline", 100, size, size, true, false))
            }
        }
    }
}
