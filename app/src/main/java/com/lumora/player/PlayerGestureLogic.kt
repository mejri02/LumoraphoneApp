package com.lumora.player

internal enum class GestureAxis {
    NONE,
    HORIZONTAL,
    VERTICAL
}

internal fun classifyGesture(dx: Float, dy: Float, touchSlop: Float): GestureAxis {
    val distance = kotlin.math.sqrt(dx * dx + dy * dy)
    if (distance <= touchSlop) return GestureAxis.NONE
    return if (kotlin.math.abs(dy) > kotlin.math.abs(dx)) GestureAxis.VERTICAL else GestureAxis.HORIZONTAL
}

internal fun verticalGestureProgress(
    startLevel: Float,
    upwardDelta: Float,
    extent: Float
): Float {
    if (extent <= 0f) return startLevel.coerceIn(0f, 1f)
    return (startLevel + upwardDelta / extent).coerceIn(0f, 1f)
}

internal fun steppedIndex(size: Int, currentIndex: Int, delta: Int): Int? {
    val next = currentIndex + delta
    return next.takeIf { size > 0 && currentIndex in 0 until size && it in 0 until size }
}

internal fun canReuseLivePlayer(
    playerExists: Boolean,
    currentKind: String,
    nextKind: String,
    currentSourceId: String?,
    nextSourceId: String?,
    casting: Boolean
): Boolean =
    playerExists &&
        !casting &&
        currentKind == "live" &&
        nextKind == "live" &&
        currentSourceId == nextSourceId
