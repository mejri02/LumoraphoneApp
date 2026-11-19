package com.lumora.player

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject

/**
 * The on-disk representation used by [Store].
 *
 * Secrets remain in the same form as the old SharedPreferences JSON: passwords and MAC
 * addresses are stored as Vault ciphertext when possible. This is important because a
 * Keystore failure must not turn an existing password into an empty string.
 */
@Serializable
internal data class StoredSource(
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
    fun toSource(): Source = Source(id, name, type, url, user, pass, format, mac, proxy)

    companion object {
        fun from(source: Source, pass: String, mac: String): StoredSource =
            StoredSource(
                id = source.id,
                name = source.name,
                type = source.type,
                url = source.url,
                user = source.user,
                pass = pass,
                format = source.format,
                mac = mac,
                proxy = source.proxy
            )
    }
}

@Serializable
internal data class StoreDocument(
    val formatVersion: Int = 1,
    val sources: List<StoredSource> = emptyList(),
    val favorites: List<Item> = emptyList(),
    val favoritesBySource: Map<String, List<Item>> = emptyMap(),
    val progress: List<Progress> = emptyList(),
    val progressBySource: Map<String, List<Progress>> = emptyMap(),
    val views: List<Viewed> = emptyList(),
    val viewsBySource: Map<String, List<Viewed>> = emptyMap(),
    val downloads: List<Download> = emptyList(),
    val strings: Map<String, String> = emptyMap(),
    val booleans: Map<String, Boolean> = emptyMap()
) {
    fun isEmpty(): Boolean =
        sources.isEmpty() &&
            favorites.isEmpty() &&
            favoritesBySource.isEmpty() &&
            progress.isEmpty() &&
            progressBySource.isEmpty() &&
            views.isEmpty() &&
            viewsBySource.isEmpty() &&
            downloads.isEmpty() &&
            strings.isEmpty() &&
            booleans.isEmpty()
}

/**
 * Pure legacy reader used by the one-time migration and JVM tests. It deliberately preserves
 * encrypted source fields byte-for-byte; [Store] is responsible for decrypting them only when
 * returning a [Source] to the rest of the app.
 */
internal object LegacyStoreMigration {
    private val structuredKeys = setOf("sources", "favs", "progress", "views", "downloads")

    fun hasData(preferences: SharedPreferences): Boolean = preferences.all.isNotEmpty()

    fun read(preferences: SharedPreferences): StoreDocument {
        val all = preferences.all
        val sources = readSources(all["sources"] as? String)
        val favorites = readItems(all["favs"] as? String)
        val progress = readProgress(all["progress"] as? String)
        val views = readViews(all["views"] as? String)
        val downloads = readDownloads(all["downloads"] as? String)

        val favoritesBySource = linkedMapOf<String, List<Item>>()
        val progressBySource = linkedMapOf<String, List<Progress>>()
        val viewsBySource = linkedMapOf<String, List<Viewed>>()
        all.forEach { (key, value) ->
            val raw = value as? String ?: return@forEach
            when {
                key.startsWith("favs_source_") -> {
                    key.removePrefix("favs_source_").takeIf(String::isNotBlank)?.let {
                        favoritesBySource[it] = readItems(raw)
                    }
                }

                key.startsWith("progress_source_") -> {
                    key.removePrefix("progress_source_").takeIf(String::isNotBlank)?.let {
                        progressBySource[it] = readProgress(raw)
                    }
                }

                key.startsWith("views_source_") -> {
                    key.removePrefix("views_source_").takeIf(String::isNotBlank)?.let {
                        viewsBySource[it] = readViews(raw)
                    }
                }
            }
        }

        val strings = linkedMapOf<String, String>()
        val booleans = linkedMapOf<String, Boolean>()
        all.forEach { (key, value) ->
            if (key in structuredKeys ||
                key.startsWith("favs_source_") ||
                key.startsWith("progress_source_") ||
                key.startsWith("views_source_")
            ) {
                return@forEach
            }
            when (value) {
                is Boolean -> booleans[key] = value
                is String -> strings[key] = value
                is Number -> strings[key] = value.toString()
                is Set<*> -> strings[key] = value.filterNotNull().joinToString("\u0001")
            }
        }

        return StoreDocument(
            sources = sources,
            favorites = favorites,
            favoritesBySource = favoritesBySource,
            progress = progress,
            progressBySource = progressBySource,
            views = views,
            viewsBySource = viewsBySource,
            downloads = downloads,
            strings = strings,
            booleans = booleans
        )
    }

    private fun readSources(raw: String?): List<StoredSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = runCatching { array.getJSONObject(index) }.getOrNull() ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    add(
                        StoredSource(
                            id = id,
                            name = item.optString("name"),
                            type = item.optString("type", "xtream"),
                            url = item.optString("url"),
                            user = item.optString("user"),
                            pass = item.optString("pass"),
                            format = item.optString("format", "auto"),
                            mac = item.optString("mac"),
                            proxy = item.optString("proxy")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readItems(raw: String?): List<Item> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    runCatching { Item.from(array.getJSONObject(index)) }.getOrNull()?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readProgress(raw: String?): List<Progress> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val value = runCatching { array.getJSONObject(index) }.getOrNull() ?: continue
                    val item = runCatching { Item.from(value.getJSONObject("item")) }.getOrNull() ?: continue
                    add(Progress(item, value.optLong("pos"), value.optLong("dur"), value.optLong("ts")))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readViews(raw: String?): List<Viewed> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val value = runCatching { array.getJSONObject(index) }.getOrNull() ?: continue
                    val item = runCatching { Item.from(value.getJSONObject("item")) }.getOrNull() ?: continue
                    add(Viewed(item, value.optInt("count")))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun readDownloads(raw: String?): List<Download> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val value = runCatching { array.getJSONObject(index) }.getOrNull() ?: continue
                    val item = runCatching { Item.from(value.getJSONObject("item")) }.getOrNull() ?: continue
                    add(
                        Download(
                            item = item,
                            id = value.optLong("id"),
                            path = value.optString("path"),
                            total = value.optLong("total"),
                            done = value.optBoolean("done")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
