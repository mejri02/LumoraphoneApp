package com.lumora.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Programme(
    val title: String,
    val desc: String,
    val start: Long,
    val stop: Long,
    val startText: String,
    val archive: Boolean
)

object Epg {
    suspend fun load(s: Source, item: Item): List<Programme> {
        val full = parse(fetch(Xtream.api(s, "get_simple_data_table", "stream_id=" + item.id)))
        if (full.isNotEmpty()) return full
        return parse(fetch(Xtream.api(s, "get_short_epg", "stream_id=" + item.id + "&limit=12")))
    }

    private suspend fun fetch(url: String): String = try {
        Net.text(url, 30)
    } catch (e: java.io.IOException) {
        ""
    }

    fun decode(v: String): String {
        if (v.isBlank()) return ""
        return try {
            String(android.util.Base64.decode(v, android.util.Base64.DEFAULT), Charsets.UTF_8).trim()
        } catch (e: IllegalArgumentException) {
            v.trim()
        }
    }

    private suspend fun parse(raw: String): List<Programme> = withContext(Dispatchers.Default) {
        val arr: JSONArray? = try {
            JSONObject(raw).optJSONArray("epg_listings")
        } catch (e: Exception) {
            null
        }
        if (arr == null) return@withContext emptyList<Programme>()
        val out = ArrayList<Programme>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val st = o.str("start_timestamp").toLongOrNull() ?: continue
            val en = o.str("stop_timestamp").toLongOrNull() ?: continue
            out.add(Programme(decode(o.str("title")), decode(o.str("description")), st, en, o.str("start"), o.str("has_archive") == "1"))
        }
        out.sortedBy { it.start }
    }
}
