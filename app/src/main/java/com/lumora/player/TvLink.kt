package com.lumora.player

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Phone <-> TV link over the local network (same Wi-Fi).
 * The phone runs a tiny HTTP server (port 8765). The TV app finds it on the subnet and long-polls it:
 *   GET  /lumora/ping?tv=<id>            -> {lumora,phone,known}
 *   POST /lumora/sync?tv=<id>&ack=&ep=   -> long-poll, returns queued messages for the TV (body = TV status)
 *   POST /lumora/status?tv=<id>          -> TV status / hello_ack
 */
object TvLink {
    data class Tv(val id: String, val name: String, val secret: String = "")
    data class TvView(val id: String, val label: String, val name: String, val online: Boolean, val active: Boolean, val status: JSONObject?)
    private class Q(val seq: Long, val msg: JSONObject, val at: Long)

    const val PORT = 8765
    private const val ONLINE_MS = 45000L

    val version = mutableIntStateOf(0)

    private val tvs = java.util.concurrent.CopyOnWriteArrayList<Tv>()
    @Volatile private var active = ""
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val status = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
    private val queues = HashMap<String, MutableList<Q>>()
    private val seq = java.util.concurrent.atomic.AtomicInteger()
    private var qseq = 0L
    private val epoch = System.currentTimeMillis().toString(36)
    private val lock = ReentrantLock()
    private val cond = lock.newCondition()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val loaded = AtomicBoolean(false)
    private val serving = AtomicBoolean(false)
    @Volatile private var wantServer = false
    @Volatile private var listener: ServerSocket? = null
    private val conns = java.util.concurrent.atomic.AtomicInteger()
    private const val MAX_CONNS = 24
    private const val REQUEST_MS = 10_000L
    private val ticking = AtomicBoolean(false)

    /** Safe to call many times (activity recreation, process restore, resume). */
    fun init() {
        if (loaded.compareAndSet(false, true)) load()
        if (tvs.isNotEmpty()) startServer()
        if (ticking.compareAndSet(false, true)) {
            scope.launch {
                while (isActive) {
                    delay(5000)
                    emit()
                }
            }
        }
        ping(null)
    }

    /** Called every time the app comes to the foreground. */
    fun resume() {
        init()
        emit()
    }

    private fun load() {
        try {
            val o = JSONObject(Store.getString("pair", "{}"))
            val a = o.optJSONArray("tvs") ?: JSONArray()
            lock.withLock {
                tvs.clear()
                for (i in 0 until a.length()) {
                    val t = a.optJSONObject(i) ?: continue
                    val id = t.optString("id")
                    if (id.isNotEmpty() && tvs.none { it.id == id }) tvs.add(Tv(id, t.optString("name", "TV"), t.optString("secret", "")))
                }
                val want = o.optString("active")
                active = if (tvs.any { it.id == want }) want else tvs.firstOrNull()?.id ?: ""
            }
        } catch (_: Exception) {
        }
    }

    private fun save() {
        val a = JSONArray()
        tvs.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("secret", it.secret)) }
        Store.putStringNow("pair", JSONObject().put("tvs", a).put("active", active).toString())
    }

    private fun emit() {
        main.post { version.intValue = version.intValue + 1 }
    }

    fun fmt(id: String): String = id.chunked(4).joinToString("-")

    fun parse(input: String): String {
        var s = input.trim()
        if (s.isEmpty()) return ""
        val m = Regex("[?&#]t=([A-Za-z0-9_-]+)").find(s)
        if (m != null) s = m.groupValues[1] else if (s.contains("://")) return ""
        s = s.replace(Regex("^\\s*lumora[-_ ]?", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[^A-Za-z0-9]"), "").lowercase()
        return if (s.length in 8..40) s else ""
    }

    /** Returns (tvId, secret) — secret is "" when absent (QR carries &s=<32 hex>). */
    fun parseLink(input: String): Pair<String, String> {
        val id = parse(input.trim())
        if (id.isEmpty()) return "" to ""
        val sm = Regex("[?&#]s=([0-9a-fA-F]{32})").find(input)
        return id to (sm?.groupValues?.get(1)?.lowercase() ?: "")
    }

    /* ---------- pairing secret + HMAC-SHA256 (signed link protocol) ----------
       The TV trusts only a phone that proves knowledge of the pairing
       secret shown in its QR code (lumora://pair?t=<id>&s=<secret>).
       The secret itself is never sent — only HMACs of it travel on the
       LAN. Without a stored secret the phone answers unsigned and the
       TV rejects it (fail-closed, intended). */
    fun hmacSha256Hex(secret: String, message: String): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun secretFor(id: String): String = lock.withLock { tvs.firstOrNull { it.id == id }?.secret ?: "" }

    /** Signature for the ping reply: HMAC(secret, "lumora-ping|<tvid>|<challenge>"). "" when no secret. */
    fun pingSig(id: String, challenge: String): String {
        val s = secretFor(id)
        return if (s.isEmpty()) "" else hmacSha256Hex(s, "lumora-ping|$id|$challenge")
    }

    /** Signature for the sync reply: HMAC(secret, "lumora-sync|<tvid>|<epoch>|<msgsJson>"). "" when no secret. */
    fun syncSig(id: String, epoch: String, msgsJson: String): String {
        val s = secretFor(id)
        return if (s.isEmpty()) "" else hmacSha256Hex(s, "lumora-sync|$id|$epoch|$msgsJson")
    }

    /* ---------- JS-compatible JSON serialization (must equal JSON.stringify) ----------
       org.json escapes '/' as '\/' while the TV's JSON.stringify does
       not — the TV re-serializes the parsed msgs array and compares the
       signature over ITS text, so any escaping difference breaks the
       sync signature whenever a message contains a link. This serializer
       escapes exactly like JSON.stringify ('/' and non-ASCII left as-is). */
    fun jsJson(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> jsString(v)
        is Boolean -> v.toString()
        is Number -> jsNumber(v)
        is JSONObject -> {
            val sb = StringBuilder("{")
            var first = true
            val k = v.keys()
            while (k.hasNext()) {
                val key = k.next()
                if (!first) sb.append(',')
                first = false
                sb.append(jsString(key)).append(':').append(jsJson(v.opt(key)))
            }
            sb.append('}').toString()
        }
        is JSONArray -> {
            val sb = StringBuilder("[")
            for (i in 0 until v.length()) {
                if (i > 0) sb.append(',')
                sb.append(jsJson(v.opt(i)))
            }
            sb.append(']').toString()
        }
        else -> jsString(v.toString())
    }

    private fun jsString(s: String): String {
        val sb = StringBuilder("\"")
        for (ch in s) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch.code < 0x20) sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
        }
        return sb.append('"').toString()
    }

    private fun jsNumber(n: Number): String = when (n) {
        is Long, is Int, is Short, is Byte -> n.toString()
        is Double -> if (n == kotlin.math.floor(n) && n.isFinite() && kotlin.math.abs(n) < 1e15) n.toLong().toString() else n.toString()
        is Float -> {
            val d = n.toDouble()
            if (d == kotlin.math.floor(d) && d.isFinite() && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()
        }
        else -> n.toString()
    }

    private fun isOnline(id: String) = System.currentTimeMillis() - (seen[id] ?: 0L) < ONLINE_MS

    fun list(): List<TvView> = tvs.map {
        val s = status[it.id]
        TvView(it.id, fmt(it.id), it.name.ifBlank { s?.optString("name") ?: "TV" }, isOnline(it.id), active == it.id, s)
    }

    fun activeTv(): TvView? = list().firstOrNull { it.active }
    fun connected(): Boolean = activeTv()?.online == true
    fun paired(): Boolean = activeTv() != null

    private fun mk(op: String, data: JSONObject? = null): JSONObject {
        val m = JSONObject().put("lumora", 1).put("op", op)
            .put("id", java.lang.Long.toString(System.currentTimeMillis(), 36) + seq.incrementAndGet())
            .put("ts", System.currentTimeMillis())
        data?.keys()?.forEach { k -> m.put(k, data.get(k)) }
        return m
    }

    /** Queues a message for the TV; the TV picks it up on its next long-poll. */
    private fun enqueue(id: String, msg: JSONObject) {
        lock.withLock {
            val now = System.currentTimeMillis()
            val q = queues.getOrPut(id) { mutableListOf() }
            q.removeAll { now - it.at > 90000 }
            q.add(Q(++qseq, msg, now))
            cond.signalAll()
        }
    }

    fun sendTo(id: String, op: String, data: JSONObject? = null, onDone: (Boolean) -> Unit = {}) {
        val ok = lock.withLock { tvs.any { it.id == id } } && (op == "hello" || op == "bye" || isOnline(id))
        enqueue(id, mk(op, data))
        scope.launch { onDone(ok) }
    }

    fun send(op: String, data: JSONObject? = null, onDone: (Boolean) -> Unit = {}) {
        if (active.isEmpty()) {
            onDone(false)
            return
        }
        sendTo(active, op, data, onDone)
    }

    fun ping(id: String?) {
        val ids = if (id != null) listOf(id) else tvs.map { it.id }
        ids.forEach { sendTo(it, "hello", JSONObject().put("device", "phone").put("name", "Lumora Phone")) }
    }

    fun add(input: String, name: String, secret: String = ""): String {
        val (id, qrSecret) = parseLink(input)
        if (id.isEmpty()) return ""
        val typed = secret.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
        val useSecret = (if (qrSecret.isNotEmpty()) qrSecret else typed).takeIf { it.length == 32 } ?: ""
        val nm = name.trim().take(30).ifEmpty { "TV" }
        lock.withLock {
            val i = tvs.indexOfFirst { it.id == id }
            if (i < 0) tvs.add(Tv(id, nm, useSecret))
            else {
                val old = tvs[i]
                tvs[i] = Tv(id, if (name.isNotBlank()) nm else old.name, if (useSecret.isNotEmpty()) useSecret else old.secret)
            }
            active = id
        }
        save()
        startServer()
        ping(id)
        emit()
        return id
    }

    /**
     * Sends hello and waits for the TV to answer on the local network.
     * Returns "ok" when the TV answered, "tv" when it did not answer in time.
     */
    suspend fun verify(id: String, ms: Long = 12000): String {
        if (isOnline(id)) return "ok"
        val t0 = System.currentTimeMillis()
        enqueue(id, mk("hello", JSONObject().put("device", "phone").put("name", "Lumora Phone")))
        while (System.currentTimeMillis() - t0 < ms) {
            if ((seen[id] ?: 0L) >= t0) return "ok"
            delay(200)
        }
        return "tv"
    }

    /**
     * Makes sure the TV is reachable (waiting up to [ms] for it if needed) and then queues [op].
     * Returns false when the TV did not answer, so nothing is queued and the TV will not start unexpectedly later.
     */
    suspend fun sendWhenReachable(op: String, data: JSONObject? = null, ms: Long = 4000): Boolean {
        if (active.isEmpty()) return false
        if (!isOnline(active) && verify(active, ms) != "ok") return false
        sendTo(active, op, data)
        return true
    }

    fun select(id: String) {
        if (tvs.none { it.id == id }) return
        active = id
        save()
        ping(id)
        emit()
    }

    fun remove(id: String) {
        enqueue(id, mk("bye"))
        lock.withLock {
            tvs.removeAll { it.id == id }
            if (active == id) active = ""
            seen.remove(id)
            status.remove(id)
        }
        save()
        // Nobody is paired any more: stop listening on the network.
        if (tvs.isEmpty()) stopServer()
        emit()
    }

    /* ---------- local HTTP server ---------- */

    private fun stopServer() {
        wantServer = false
        try { listener?.close() } catch (_: Exception) { }
    }

    private fun startServer() {
        wantServer = true
        if (!serving.compareAndSet(false, true)) return
        thread(isDaemon = true, name = "lumora-lan") {
            try {
                while (wantServer) {
                    // The socket is closed on every failure; before, each failed bind (port busy) leaked one.
                    val ss = ServerSocket()
                    try {
                        ss.reuseAddress = true
                        ss.bind(InetSocketAddress(PORT))
                        listener = ss
                        while (wantServer) {
                            val s = ss.accept()
                            // A client that opens many sockets must not be able to exhaust threads.
                            if (conns.get() >= MAX_CONNS) {
                                try { s.close() } catch (_: Exception) { }
                                continue
                            }
                            conns.incrementAndGet()
                            thread(isDaemon = true, name = "lumora-lan-conn") {
                                try {
                                    handle(s)
                                } catch (_: Exception) {
                                } finally {
                                    conns.decrementAndGet()
                                    try { s.close() } catch (_: Exception) { }
                                }
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        listener = null
                        try { ss.close() } catch (_: Exception) { }
                    }
                    if (!wantServer) break
                    try {
                        Thread.sleep(2000)
                    } catch (_: InterruptedException) {
                    }
                }
            } finally {
                serving.set(false)
                // start was requested again while this loop was shutting down
                if (wantServer) startServer()
            }
        }
    }

    private fun readLine(inp: InputStream, deadline: Long): String? {
        val sb = StringBuilder()
        while (true) {
            // soTimeout is per read; this total deadline stops a client that trickles one byte at a time.
            if (System.currentTimeMillis() > deadline) return null
            val c = inp.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
        return sb.toString()
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 20000
        sock.tcpNoDelay = true
        val inp = java.io.BufferedInputStream(sock.getInputStream())
        val deadline = System.currentTimeMillis() + REQUEST_MS
        val first = readLine(inp, deadline) ?: return
        val parts = first.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val target = parts[1]
        var len = 0
        var headerCount = 0
        while (true) {
            val h = readLine(inp, deadline) ?: break
            if (h.isEmpty()) break
            if (++headerCount > 64) return
            if (h.startsWith("content-length:", ignoreCase = true)) len = h.substring(15).trim().toIntOrNull() ?: 0
        }
        len = len.coerceIn(0, 65536)
        var body = ""
        if (len > 0) {
            val buf = ByteArray(len)
            var n = 0
            while (n < len) {
                if (System.currentTimeMillis() > deadline) return
                val r = inp.read(buf, n, len - n)
                if (r < 0) break
                n += r
            }
            body = String(buf, 0, n, Charsets.UTF_8)
        }
        val path = target.substringBefore('?')
        val q = HashMap<String, String>()
        target.substringAfter('?', "").split('&').forEach { kv ->
            if (kv.isNotEmpty()) {
                val k = kv.substringBefore('=')
                val v = kv.substringAfter('=', "")
                try { q[k] = URLDecoder.decode(v, "UTF-8") } catch (_: Exception) { q[k] = v }
            }
        }
        val tv = q["tv"] ?: ""
        val known = lock.withLock { tvs.any { it.id == tv } }
        val out: String = when {
            method == "OPTIONS" -> JSONObject().put("ok", true).toString()
            path == "/lumora/ping" -> {
                if (known) { seen[tv] = System.currentTimeMillis(); emit() }
                val r = JSONObject().put("lumora", 1).put("phone", true).put("known", known).put("name", "Lumora Phone")
                if (known) {
                    val sig = pingSig(tv, q["c"] ?: "")
                    if (sig.isNotEmpty()) r.put("sig", sig)
                }
                r.toString()
            }
            path == "/lumora/status" -> {
                if (known) onTvMessage(tv, body)
                JSONObject().put("lumora", 1).put("known", known).toString()
            }
            path == "/lumora/sync" -> sync(tv, known, q["ack"]?.toLongOrNull() ?: 0L, q["ep"] ?: "", body)
            else -> JSONObject().put("lumora", 1).put("error", "not found").toString()
        }
        val bytes = out.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n" +
            "Content-Length: ${bytes.size}\r\n\r\n"
        val os = sock.getOutputStream()
        os.write(head.toByteArray(Charsets.UTF_8))
        os.write(bytes)
        os.flush()
    }

    private fun onTvMessage(id: String, text: String) {
        if (text.isBlank()) {
            seen[id] = System.currentTimeMillis()
            emit()
            return
        }
        try {
            val m = JSONObject(text)
            if (m.optInt("lumora") != 1) return
            seen[id] = System.currentTimeMillis()
            val op = m.optString("op")
            if (op == "status" || op == "hello_ack") {
                m.put("_rx", System.currentTimeMillis())
                status[id] = m
            }
            emit()
        } catch (_: Exception) {
        }
    }

    /* The sync reply is built as RAW text (not via JSONObject): the TV
       re-serializes the parsed msgs array with JSON.stringify and checks
       the signature over ITS text, so msgsJson must be embedded literally
       using the JS-compatible serializer above (org.json would escape '/'
       as '\/' and break the signature on any link). */
    private fun sync(id: String, known: Boolean, ackIn: Long, ep: String, body: String): String {
        if (!known) return JSONObject().put("lumora", 1).put("known", false).put("epoch", epoch)
            .put("name", "Lumora Phone").put("msgs", JSONArray()).toString()
        onTvMessage(id, body)
        val ack = if (ep == epoch) ackIn else 0L
        val deadline = System.currentTimeMillis() + 8000
        val arr = JSONArray()
        lock.withLock {
            val q = queues.getOrPut(id) { mutableListOf() }
            q.removeAll { it.seq <= ack }
            while (q.isEmpty() && System.currentTimeMillis() < deadline) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                cond.await(left, TimeUnit.MILLISECONDS)
                q.removeAll { it.seq <= ack }
                if (!tvs.any { it.id == id }) break
            }
            q.forEach { arr.put(JSONObject().put("seq", it.seq).put("m", it.msg)) }
        }
        seen[id] = System.currentTimeMillis()
        emit()
        val msgsJson = jsJson(arr)
        val sig = syncSig(id, epoch, msgsJson)
        val sb = StringBuilder("{\"lumora\":1,\"known\":true,\"epoch\":").append(jsString(epoch))
            .append(",\"name\":\"Lumora Phone\",\"msgs\":").append(msgsJson)
        if (sig.isNotEmpty()) sb.append(",\"sig\":").append(jsString(sig))
        return sb.append('}').toString()
    }
}
