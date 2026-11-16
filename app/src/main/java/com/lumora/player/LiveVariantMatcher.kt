package com.lumora.player

/** Normalizes common quality labels so "News [4K]" and "News HD" match as stream variants. */
internal fun liveVariantTitle(name: String): String {
    return name
        .replace(
            Regex(
                "(?i)(?<![\\p{L}\\p{N}])(?:8\\s?k|4\\s?k|uhd|fhd|full\\s?hd|hd|sd|" +
                    "2160\\s?p?|1440\\s?p?|1080\\s?p?|720\\s?p?|576\\s?p?|480\\s?p?|" +
                    "hevc|h\\.?265|x265|avc|h\\.?264|x264|hdr10?|dolby\\s?vision|" +
                    "backup|alt(?:ernate)?)(?![\\p{L}\\p{N}])"
            ),
            " "
        )
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
}

/** Approximate quality rank, used only to move down to a lower-resolution sibling on failure. */
internal fun liveVariantQuality(name: String): Int {
    val n = name.lowercase()
    return when {
        Regex("(?<![\\p{L}\\p{N}])(?:8\\s?k|4320\\s?p?)(?![\\p{L}\\p{N}])").containsMatchIn(n) -> 5
        Regex("(?<![\\p{L}\\p{N}])(?:4\\s?k|uhd|2160\\s?p?)(?![\\p{L}\\p{N}])").containsMatchIn(n) -> 4
        Regex("(?<![\\p{L}\\p{N}])(?:fhd|full\\s?hd|1080\\s?p?)(?![\\p{L}\\p{N}])").containsMatchIn(n) -> 3
        Regex("(?<![\\p{L}\\p{N}])(?:hd|720\\s?p?)(?![\\p{L}\\p{N}])").containsMatchIn(n) -> 2
        Regex("(?<![\\p{L}\\p{N}])(?:sd|576\\s?p?|480\\s?p?)(?![\\p{L}\\p{N}])").containsMatchIn(n) -> 1
        else -> 0
    }
}

internal fun liveVariantCandidates(current: Item, all: List<Item>): List<Item> {
    if (current.kind != "live") return emptyList()
    val title = liveVariantTitle(current.name)
    if (title.length < 3) return emptyList()

    val candidates = all.asSequence()
        .filter { it.kind == "live" && it.srcId == current.srcId && it.group == current.group && it.key != current.key }
        .filter { liveVariantTitle(it.name) == title }
        .distinctBy { it.key }
        .toList()
    val currentQuality = liveVariantQuality(current.name)
    return if (currentQuality > 0) {
        candidates.filter {
            val quality = liveVariantQuality(it.name)
            quality == 0 || quality in 1 until currentQuality
        }
            .sortedByDescending { liveVariantQuality(it.name) }
    } else {
        candidates.sortedBy { liveVariantQuality(it.name) }
    }
}
