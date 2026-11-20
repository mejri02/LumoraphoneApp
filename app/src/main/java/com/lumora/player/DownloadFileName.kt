package com.lumora.player

import java.security.MessageDigest
import java.util.Locale

/** Builds a safe, source-specific download filename from provider-controlled metadata. */
internal fun downloadFileName(item: Item): String {
    fun safePart(value: String, maxLength: Int): String =
        value.replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('.', '_')
            .take(maxLength)
            .trim('.', '_')
            .ifBlank { "item" }

    val title = safePart(item.name, 60)
    val kind = safePart(item.kind, 12)
    val id = safePart(item.id, 40)
    val extension = item.ext.trim().removePrefix(".")
        .takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
        ?.lowercase(Locale.ROOT)
        ?: "mp4"
    val sourceHash = MessageDigest.getInstance("SHA-256")
        // Hash the item id too: M3U ids are whole URLs, so the 40-character prefix alone is often
        // identical for different titles of the same server and two downloads overwrote each other.
        .digest("${item.srcId}|${item.id}".toByteArray(Charsets.UTF_8))
        .take(6)
        .joinToString("") { "%02x".format(it) }

    return "${title}_${kind}_${id}_$sourceHash.$extension"
}


/** Safe, stable filename for a source's imported local playlist. */
internal fun playlistFileName(sourceId: String): String {
    val safeId = sourceId.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,128}")) }
        ?: MessageDigest.getInstance("SHA-256")
            .digest(sourceId.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
    return "$safeId.m3u"
}
