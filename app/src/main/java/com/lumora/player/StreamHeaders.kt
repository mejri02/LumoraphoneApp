package com.lumora.player

/** A stream address plus the HTTP headers a playlist asked for (`url|User-Agent=...&Referer=...`). */
data class StreamTarget(val url: String, val headers: Map<String, String>)

private val KNOWN_HEADERS = setOf(
    "user-agent", "referer", "referrer", "origin", "cookie", "authorization",
    "accept", "accept-language", "x-requested-with"
)

private fun canonicalHeader(name: String): String {
    val n = name.lowercase()
    if (n == "referrer") return "Referer"
    return n.split('-').joinToString("-") { part -> part.replaceFirstChar { it.uppercase() } }
}

/**
 * Splits the Kodi/VLC style `url|Header=value&Header2=value` suffix. Only well-known header names
 * count, so a `|` that is a normal part of an address is left alone. Values that OkHttp would
 * reject (control or non-ASCII characters) are dropped instead of crashing the request.
 */
fun splitStreamHeaders(raw: String): StreamTarget {
    val bar = raw.indexOf('|')
    if (bar < 0) return StreamTarget(raw, emptyMap())
    val url = raw.substring(0, bar)
    val headers = LinkedHashMap<String, String>()
    for (part in raw.substring(bar + 1).split('|', '&')) {
        val eq = part.indexOf('=')
        if (eq <= 0) continue
        val name = part.substring(0, eq).trim()
        if (name.lowercase() !in KNOWN_HEADERS) continue
        var value = part.substring(eq + 1).trim()
        value = try {
            java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            value
        }
        if (value.isEmpty() || value.any { it != '\t' && (it < ' ' || it > '~') }) continue
        headers[canonicalHeader(name)] = value
    }
    // Nothing usable: keep the address exactly as it was.
    return if (headers.isEmpty()) StreamTarget(raw, emptyMap()) else StreamTarget(url, headers)
}
