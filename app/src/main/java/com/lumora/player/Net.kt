package com.lumora.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object Net {
    const val UA = "VLC/3.0.20 LibVLC/3.0.20"
    private const val MAX_TEXT_BYTES = 32L * 1024 * 1024

    private val strict: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Opt-in (Settings > Advanced): many IPTV panels use self-signed or expired certificates. When the
     * setting is on, provider requests accept any certificate. Requests made with `strictTls = true`
     * (the Stalker relay) always keep full certificate checking.
     */
    @Volatile
    var allowInsecureTls = false

    private val insecure: OkHttpClient by lazy {
        val trustAll = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        val ctx = javax.net.ssl.SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<javax.net.ssl.TrustManager>(trustAll), java.security.SecureRandom())
        strict.newBuilder().sslSocketFactory(ctx.socketFactory, trustAll).hostnameVerifier { _, _ -> true }.build()
    }

    /** The shared client for provider traffic (honours the self-signed-certificate setting). */
    val client: OkHttpClient get() = if (allowInsecureTls) insecure else strict

    // Every `newBuilder()` would create a new connection pool and dispatcher thread pool, so the
    // few read-timeout variants are cached instead. Catalog refreshes no longer leak threads.
    private val shortRead = ConcurrentHashMap<Long, OkHttpClient>()

    fun clientFor(readSec: Long, strictTls: Boolean = false): OkHttpClient {
        val useInsecure = allowInsecureTls && !strictTls
        val base = if (useInsecure) insecure else strict
        if (readSec <= 0 || readSec == 60L) return base
        return shortRead.getOrPut(readSec * 2 + (if (useInsecure) 1L else 0L)) {
            base.newBuilder().readTimeout(readSec, TimeUnit.SECONDS).build()
        }
    }

    private fun request(url: String): Request = try {
        Request.Builder().url(url).header("User-Agent", UA).build()
    } catch (_: IllegalArgumentException) {
        throw IOException("Invalid URL")
    }

    suspend fun text(url: String, readSec: Long = 60, strictTls: Boolean = false): String =
        textWithClient(url, clientFor(readSec, strictTls))

    /** Shared HTTP path; internal overload allows deterministic MockWebServer coverage. */
    internal suspend fun textWithClient(url: String, httpClient: OkHttpClient): String = withContext(Dispatchers.IO) {
        try {
            httpClient.executeCancellable(request(url)) { r ->
                if (!r.isSuccessful) throw IOException(httpMsg(r.code))
                val body = r.body ?: return@executeCancellable ""
                val src = body.source()
                src.request(MAX_TEXT_BYTES + 1)
                if (src.buffer.size > MAX_TEXT_BYTES) throw IOException("Response too large")
                body.string()
            }
        } catch (e: IOException) {
            if (isServerMessage(e)) throw e
            throw IOException(friendly(e))
        }
    }

    /** Streams the response body to [block] without loading it all in memory (for huge catalogs). */
    suspend fun <T> stream(
        url: String,
        readSec: Long = 60,
        allowedPlaylistDir: java.io.File? = null,
        block: (java.io.Reader) -> T
    ): T = withContext(Dispatchers.IO) {
        if (url.startsWith("file:")) {
            return@withContext try {
                val f = java.io.File(java.net.URI(url))
                // Only playlists the app itself imported (filesDir/playlists/*.m3u); never other app data.
                if (allowedPlaylistDir == null || !isImportedPlaylist(f, allowedPlaylistDir)) {
                    throw IOException("Cannot read the playlist file")
                }
                f.bufferedReader().use { block(it) }
            } catch (e: java.io.IOException) {
                throw IOException("Cannot read the playlist file")
            } catch (e: IllegalArgumentException) {
                throw IOException("Invalid URL")
            }
        }
        try {
            clientFor(readSec).executeCancellable(request(url)) { r ->
                if (!r.isSuccessful) throw IOException(httpMsg(r.code))
                val body = r.body ?: throw IOException("Invalid response from server")
                block(body.charStream().buffered(64 * 1024))
            }
        } catch (e: IOException) {
            if (isServerMessage(e) || e.message == "Invalid response from server") throw e
            throw IOException(friendly(e))
        }
    }


    /**
     * Uses OkHttp's async dispatcher with a cancellable continuation. Cancelling a catalog load
     * immediately cancels the socket instead of leaving a blocking execute() running until timeout.
     */
    private suspend fun <T> OkHttpClient.executeCancellable(
        request: Request,
        block: (Response) -> T
    ): T = suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        try {
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        // Do not parse large playlists on OkHttp's dispatcher: Coil shares this
                        // client and must remain free to load posters while catalogs are processed.
                        Dispatchers.IO.dispatch(continuation.context, Runnable {
                            if (!continuation.isActive) {
                                response.close()
                                return@Runnable
                            }
                            val result = try {
                                response.use(block)
                            } catch (error: Throwable) {
                                if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                                return@Runnable
                            }
                            if (continuation.isActive) continuation.resumeWith(Result.success(result))
                        })
                    } catch (error: Throwable) {
                        response.close()
                        if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                    }
                }
            })
        } catch (error: Throwable) {
            if (continuation.isActive) continuation.resumeWith(Result.failure(error))
        }
    }

    fun isImportedPlaylist(f: java.io.File, playlistsDir: java.io.File): Boolean {
        val canonicalFile = try { f.canonicalFile } catch (_: IOException) { return false }
        val canonicalDir = try { playlistsDir.canonicalFile } catch (_: IOException) { return false }
        // Comparing the canonical parent prevents path traversal and symlinks to another directory
        // that merely happens to be named "playlists".
        return canonicalFile.parentFile == canonicalDir &&
            canonicalFile.isFile &&
            canonicalFile.name.endsWith(".m3u", ignoreCase = true)
    }

    fun isServerMessage(e: IOException): Boolean {
        val m = e.message ?: return false
        return m.startsWith("HTTP") || m.contains("denied") || m.contains("Not found") ||
            m.contains("Server error") || m.contains("Invalid URL") || m.contains("too large") ||
            m.contains("Invalid response")
    }

    /** Turns low-level socket failures into messages a viewer can understand. */
    fun friendly(e: IOException): String {
        val m = (e.message ?: "").lowercase()
        return when {
            e is java.net.UnknownHostException -> "Cannot find the server. Check the address"
            e is java.net.SocketTimeoutException || "timeout" in m || "timed out" in m ->
                "The server took too long to respond"
            e is java.net.ConnectException -> "Cannot connect to the server"
            e is javax.net.ssl.SSLException -> "The secure connection failed"
            m.isNotBlank() -> e.message ?: "Network error"
            else -> "Network error"
        }
    }

    fun httpMsg(code: Int): String = when {
        code == 401 || code == 403 -> "Access denied (HTTP $code)"
        code == 404 -> "Not found (HTTP $code)"
        code == 429 -> "Too many requests (HTTP 429)"
        code >= 500 -> "Server error (HTTP $code)"
        else -> "HTTP $code"
    }
}
