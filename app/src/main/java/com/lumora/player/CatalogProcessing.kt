package com.lumora.player

import java.util.PriorityQueue

/**
 * Pure catalog ordering helpers. Keeping this work independent of Compose lets large lists be
 * sorted on Dispatchers.Default without touching ViewModel state from a worker thread.
 */
private fun catalogComparator(list: List<Item>, sort: String): Comparator<Item> {
    if (list.isNotEmpty() && list.all { it.kind == "live" }) {
        return compareBy { it.name.lowercase() }
    }
    return when (sort) {
        "oldest" -> compareBy<Item> { it.added }.thenBy { it.id.toLongOrNull() ?: 0L }
        "rating" -> compareByDescending<Item> { it.rating }.thenBy { it.name.lowercase() }
        "name" -> compareBy { it.name.lowercase() }
        else -> compareByDescending<Item> { it.added }.thenByDescending { it.id.toLongOrNull() ?: 0L }
    }
}

internal fun sortCatalogItems(list: List<Item>, sort: String): List<Item> =
    list.sortedWith(catalogComparator(list, sort))

internal fun gridCatalogItems(
    list: List<Item>,
    sort: String,
    preserveOrder: Boolean = false,
    limit: Int = 3000
): List<Item> {
    if (limit <= 0) return emptyList()
    if (preserveOrder) return list.asSequence().distinctBy { it.key }.take(limit).toList()
    if (list.isEmpty()) return emptyList()

    data class RankedItem(val item: Item, val index: Int)

    val itemOrder = catalogComparator(list, sort)
    val order = Comparator<RankedItem> { left, right ->
        val byItem = itemOrder.compare(left.item, right.item)
        if (byItem != 0) byItem else left.index.compareTo(right.index)
    }
    // The queue keeps only the best `limit` distinct items. This avoids sorting and allocating a
    // second full-sized catalog just to display the first few thousand grid cards.
    val worstFirst = PriorityQueue<RankedItem>(minOf(limit, list.size), order.reversed())
    val selected = HashMap<String, RankedItem>(minOf(limit, list.size))
    list.forEachIndexed { index, item ->
        val candidate = RankedItem(item, index)
        val existing = selected[item.key]
        if (existing != null) {
            if (order.compare(candidate, existing) >= 0) return@forEachIndexed
            worstFirst.remove(existing)
            selected.remove(item.key)
        }
        if (worstFirst.size == limit) {
            val worst = worstFirst.peek() ?: return@forEachIndexed
            if (order.compare(candidate, worst) >= 0) return@forEachIndexed
            worstFirst.remove()
            selected.remove(worst.item.key)
        }
        worstFirst.add(candidate)
        selected[item.key] = candidate
    }
    return worstFirst.toList().sortedWith(order).map { it.item }
}
