package com.lumora.player

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Stalker/MAG portal client. Requests go through a small relay that forwards the portal's
 * Cookie header, which Android network stacks cannot reliably send through some reverse
 * proxies. The relay receives the target URL (u), Cookie (c), and token (a).
 */
object Stalker {
    const val DEFAULT_PROXY = "https://lumora-proxy.soso1236u.workers.dev/"
    private val tokens = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
    private fun endpoint(s: Source): String {
        val u = s.url.trim().trimEnd('/')
        return if (u.endsWith(".php", true)) u else "$u/portal.php"
    }
    private fun proxy(s: Source) = s.proxy.trim().ifBlank { DEFAULT_PROXY }.let { if (it.endsWith("/")) it else "$it/" }

    /** Accepts 00-1a-79-.., 001A79.. or 00:1A:79:.. and returns the upper-case colon form. */
    fun normalizeMac(raw: String): String = raw.trim().uppercase().replace('-', ':').let { value ->
        if (Regex("^[0-9A-F]{12}$").matches(value)) value.chunked(2).joinToString(":") else value
    }

    /** Random MAC in the 00:1A:79 range used by MAG boxes, to prefill new Stalker sources. */
    fun randomMac(): String {
        val r = java.util.Random()
        return "00:1A:79:" + (1..3).joinToString(":") { "%02X".format(r.nextInt(256)) }
    }

    /** A session belongs to one portal + MAC, so editing either never reuses an old token. */
    private fun tokenKey(s: Source) = "${s.id}|${s.url.trim().trimEnd('/')}|${normalizeMac(s.mac)}"

    private suspend fun call(s: Source, params: Map<String, String>, token: String = ""): JSONObject {
        val query = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
        val target = endpoint(s) + "?" + query + "&JsHttpRequest=1-xml"
        // Use the normalised MAC for every call (not only the handshake), otherwise a MAC typed
        // in lower case or with dashes logs in fine and then fails every later request.
        val cookie = "mac=${normalizeMac(s.mac)}; stb_lang=en; timezone=Europe/Paris"
        val proxied = proxy(s) + "?u=" + enc(target) + "&c=" + enc(cookie) + "&a=" + enc(token)
        val raw = Net.text(proxied, 60, strictTls = true)
        val root = try { JSONObject(raw) } catch (_: Exception) { throw IOException("Stalker portal returned an invalid response") }
        // Portals disagree on the shape of "js": an object ({"total_items":..,"data":[..]}) for
        // lists and handshakes, but a bare array for get_genres / get_categories. Wrap arrays so
        // callers always see an object; dropping them made every channel "Uncategorized".
        return when (val js = root.opt("js")) {
            is JSONObject -> js
            is JSONArray -> JSONObject().put("data", js)
            else -> throw IOException(root.optString("error").ifBlank { "Stalker portal returned no data" })
        }
    }

    suspend fun login(s: Source) {
        if (s.url.isBlank()) throw IOException("Enter the Stalker portal URL")
        val mac = normalizeMac(s.mac)
        if (!Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(mac)) {
            throw IOException("MAC must look like 00:1A:79:XX:XX:XX")
        }
        val key = tokenKey(s)
        if (tokens.containsKey(key)) return
        val handshake = call(s, mapOf("type" to "stb", "action" to "handshake", "token" to ""))
        val token = handshake.optString("token")
        if (token.isBlank()) throw IOException("Stalker handshake failed. Check portal URL and MAC address.")
        call(s, mapOf("type" to "stb", "action" to "get_profile", "hd" to "1", "stb_lang" to "en", "timezone" to "Europe/Paris"), token)
        tokens[key] = token
    }

    private suspend fun <T> session(s: Source, block: suspend (String) -> T): T {
        login(s)
        val token = tokens[tokenKey(s)] ?: throw IOException("Stalker session expired")
        return try {
            block(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tokens.remove(tokenKey(s))
            throw e
        }
    }

    private fun list(v: Any?): List<JSONObject> {
        val a = when (v) {
            is JSONArray -> v
            is JSONObject -> JSONArray().also { out -> v.keys().forEach { out.put(v.opt(it)) } }
            else -> JSONArray()
        }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun logo(s: Source, value: String): String {
        if (value.isBlank()) return ""
        if (value.startsWith("http", true)) return value
        val origin = Regex("^(https?://[^/]+)", RegexOption.IGNORE_CASE).find(s.url)?.groupValues?.get(1).orEmpty()
        return "$origin/stalker_portal/misc/logos/320/$value"
    }

    private fun field(o: JSONObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            o.opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

    /**
     * Stalker middleware implementations do not all return the same envelope.
     * Common variants include data as an array, data as an object keyed by row ID,
     * and an extra data/js wrapper around either form. Unwrap those envelopes before
     * treating object values as channel or genre rows.
     */
    private fun rows(response: JSONObject): List<JSONObject> {
        fun extract(value: Any?): List<JSONObject> = when (value) {
            is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it) }
            is JSONObject -> {
                val wrappers = arrayOf("data", "js", "genres", "categories", "channels", "items", "results")
                val nested = wrappers.firstNotNullOfOrNull { key ->
                    value.opt(key)?.let(::extract)?.takeIf { it.isNotEmpty() }
                }
                nested ?: value.keys().asSequence()
                    .mapNotNull { value.optJSONObject(it) }
                    .toList()
            }
            else -> emptyList()
        }
        return extract(response)
    }

    private fun channelKey(channel: JSONObject): String =
        field(channel, "id", "ch_id", "cmd", "name").ifBlank { channel.toString() }

    private fun genreId(genre: JSONObject): String = field(genre, "id", "genre_id", "category_id")
    private fun genreTitle(genre: JSONObject): String = field(genre, "title", "name", "genre_name")
    private fun channelGenreId(channel: JSONObject): String =
        field(channel, "tv_genre_id", "genre_id", "category_id", "genre", "category")

    suspend fun catalog(s: Source, kind: String): List<Item> = session(s) { token ->
        if (kind == "live") {
            // Stalker portals are inconsistent: channel genre IDs may be exposed under
            // different keys, and some omit them from get_all_channels entirely.
            val genreResponse = try {
                call(s, mapOf("type" to "itv", "action" to "get_genres"), token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            var genres = genreResponse?.let { rows(it) }.orEmpty()
            if (genres.isEmpty()) {
                // A few Stalker clones expose live groups through get_categories instead.
                val fallbackGenres = try {
                    call(s, mapOf("type" to "itv", "action" to "get_categories"), token)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                genres = fallbackGenres?.let { rows(it) }.orEmpty()
            }
            val names = LinkedHashMap<String, String>()
            genres.forEach { genre ->
                val id = genreId(genre)
                val title = genreTitle(genre)
                if (id.isNotBlank() && title.isNotBlank()) names[id] = title
            }

            val channelsByKey = LinkedHashMap<String, JSONObject>()
            val assignedGenres = HashMap<String, String>()
            val allResponse = try {
                call(s, mapOf("type" to "itv", "action" to "get_all_channels"), token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            var listingSucceeded = allResponse != null
            allResponse?.let { response ->
                rows(response).forEach { channel ->
                    channelsByKey[channelKey(channel)] = channel
                }
            }

            fun resolvedGenre(channel: JSONObject): String {
                val raw = channelGenreId(channel)
                val mapped = if (raw.isBlank() || raw == "0" || raw == "-1") {
                    ""
                } else {
                    names[raw] ?: raw.takeIf { !it.all(Char::isDigit) }.orEmpty()
                }
                return mapped.ifBlank {
                    field(channel, "tv_genre_name", "genre_name", "genre_title", "category_name", "category_title")
                }
            }

            // Recover category membership from get_ordered_list. Stalker portals
            // paginate this endpoint, so fetch every page rather than silently losing
            // channels after the first 14-50 rows.
            suspend fun fetchGenrePages(id: String): List<JSONObject> {
                val recovered = LinkedHashMap<String, JSONObject>()
                var page = 1
                var pageLimit = 1
                val seenPages = HashSet<String>()
                while (page <= pageLimit && page <= 400) {
                    val response = try {
                        call(s, mapOf(
                            "type" to "itv",
                            "action" to "get_ordered_list",
                            "genre" to id,
                            "p" to page.toString()
                        ), token)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        break
                    }
                    listingSucceeded = true
                    val pageRows = rows(response)
                    if (page == 1) {
                        val total = response.optInt("total_items", 0)
                        pageLimit = if (total > 0 && pageRows.isNotEmpty()) {
                            ((total + pageRows.size - 1) / pageRows.size).coerceAtMost(400)
                        } else if (pageRows.isNotEmpty()) 400 else 1
                    }
                    if (pageRows.isEmpty()) break
                    val pageSignature = pageRows.joinToString("\\u001f") { channelKey(it) }
                    // Some portals ignore "p" and repeat page 1; compare page contents, not
                    // newly-added IDs, because channels may legitimately appear in several genres.
                    if (!seenPages.add(pageSignature)) break
                    pageRows.forEach { recovered.putIfAbsent(channelKey(it), it) }
                    page++
                }
                return recovered.values.toList()
            }

            val needsGenreRecovery = channelsByKey.isEmpty() ||
                channelsByKey.values.any { resolvedGenre(it).isBlank() }
            if (needsGenreRecovery && genres.isNotEmpty()) {
                genres.forEach { genre ->
                    val id = genreId(genre).trim()
                    val title = genreTitle(genre).trim()
                    // '*' is the portal's synthetic "All" bucket, not a real category.
                    if (id.isBlank() || id == "*" || title.isBlank() || title.equals("All", true)) return@forEach
                    fetchGenrePages(id).forEach { channel ->
                        val key = channelKey(channel)
                        channelsByKey.putIfAbsent(key, channel)
                        if (resolvedGenre(channel).isBlank()) assignedGenres.putIfAbsent(key, title)
                    }
                }
            }

            // If get_genres is unavailable (or the global channel list is empty),
            // sweep the all-channel listing as a fallback. Some portals include a
            // readable genre/category title directly on each channel row.
            if (genres.isEmpty() || channelsByKey.isEmpty()) {
                fetchGenrePages("*").forEach { channel ->
                    val key = channelKey(channel)
                    channelsByKey.putIfAbsent(key, channel)
                    val directTitle = field(channel, "tv_genre_name", "genre_name", "genre_title", "category_name", "category_title")
                    if (directTitle.isNotBlank()) assignedGenres.putIfAbsent(key, directTitle)
                }
            }

            if (!listingSucceeded) {
                throw IOException("Could not load Stalker channels. Check the portal URL and MAC address.")
            }

            channelsByKey.map { (key, channel) ->
                val category = resolvedGenre(channel)
                    .takeIf { it.isNotBlank() }
                    ?: assignedGenres[key]
                    ?: "Uncategorized"
                Item(
                    field(channel, "id", "ch_id").ifBlank { key },
                    field(channel, "name", "title").ifBlank { "Unknown" },
                    category,
                    logo(s, field(channel, "logo", "logo_url")),
                    "live",
                    srcId = s.id,
                    cmd = field(channel, "cmd", "url")
                )
            }
        } else {
            val type = if (kind == "vod") "vod" else "series"
            val cats = try {
                rows(call(s, mapOf("type" to type, "action" to "get_categories"), token))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val names = cats.associate { genreId(it) to genreTitle(it) }
            val out = LinkedHashMap<String, Item>()
            var page = 1
            var pageLimit = 400
            val seenPages = HashSet<String>()
            while (page <= pageLimit) {
                val response = call(
                    s,
                    mapOf("type" to type, "action" to "get_ordered_list", "genre" to "*", "p" to page.toString(), "sortby" to "added"),
                    token
                )
                val pageRows = rows(response)
                if (page == 1) {
                    val total = response.optInt("total_items", 0)
                    if (total > 0 && pageRows.isNotEmpty()) {
                        pageLimit = ((total + pageRows.size - 1) / pageRows.size).coerceAtMost(400)
                    }
                }
                if (pageRows.isEmpty()) break
                val pageSignature = pageRows.joinToString("\u001f") {
                    field(it, "id", "movie_id", "series_id")
                }
                if (!seenPages.add(pageSignature)) break
                pageRows.forEach { c ->
                    val id = field(c, "id", "movie_id", "series_id")
                    if (id.isBlank()) return@forEach
                    val title = field(c, "name", "title").ifBlank { "Unknown" }
                    val categoryId = field(c, "category_id", "genre_id", "tv_genre_id", "genre")
                    val categoryName = names[categoryId].orEmpty().ifBlank {
                        field(c, "category_name", "genre_name", "category_title")
                    }
                    out.putIfAbsent(id, Item(id, title, categoryName.ifBlank { "Uncategorized" },
                        logo(s, field(c, "screenshot_uri", "logo", "logo_url")),
                        if (kind == "vod") "vod" else "series", srcId = s.id,
                        rating = normalizedRating(field(c, "rating_imdb", "rating").toDoubleOrNull() ?: 0.0),
                        plot = field(c, "description", "plot"), cmd = field(c, "cmd", "url")))
                }
                page++
            }
            out.values.toList()
        }
    }

    suspend fun series(s: Source, serie: Item): Pair<Meta, List<Item>> = session(s) { token ->
        val r = call(s, mapOf("type" to "series", "action" to "get_ordered_list", "movie_id" to serie.id,
            "season_id" to "0", "episode_id" to "0", "p" to "1"), token)
        val eps = list(r.opt("data")).mapIndexed { i, e ->
            val season = e.optString("season_num").toIntOrNull() ?: e.optString("season").toIntOrNull() ?: 1
            val num = e.optString("episode_num").toIntOrNull() ?: i + 1
            Item(e.optString("id"), e.optString("name").ifBlank { "Episode ${i + 1}" }, "Season $season",
                logo(s, e.optString("screenshot_uri")).ifBlank { serie.logo }, "ep",
                srcId = s.id, season = season, num = num, plot = e.optString("description"),
                parent = serie.id, cmd = e.optString("cmd").ifBlank { serie.cmd })
        }.sortedWith(compareBy({ it.season }, { it.num }))
        Pair(Meta(plot = serie.plot, poster = serie.logo), eps)
    }

    suspend fun resolve(s: Source, item: Item): String = session(s) { token ->
        val type = if (item.kind == "live") "itv" else "vod"
        val r = call(s, mapOf("type" to type, "action" to "create_link", "cmd" to item.cmd,
            "series" to if (item.kind == "ep") item.num.toString() else "",
            "forced_storage" to "undefined", "disable_ad" to "0", "download" to "0"), token)
        val cmd = r.optString("cmd").replace(Regex("^(ffmpeg|ffrt\\d*|auto)\\s+", RegexOption.IGNORE_CASE), "").trim()
        if (cmd.isBlank()) throw IOException("Stalker portal did not return a stream link")
        cmd
    }
}
