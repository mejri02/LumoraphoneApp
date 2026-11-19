package com.lumora.player

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun allThemesMeetAaForPrimaryAndSurfaceText() {
        val accents = listOf(
            Color(0xFFE5173F),
            Color(0xFF8B5CF6),
            Color(0xFF3B82F6),
            Color(0xFF10B981)
        )
        val failures = buildList {
            accents.forEach { accent ->
                for (index in 0 until THEME_COUNT) {
                    val theme = themeAt(index, accent)
                    val scheme = theme.scheme
                    listOf(
                        "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
                        "onSurface/surface" to (scheme.onSurface to scheme.surface),
                        "onBackground/background" to (scheme.onBackground to scheme.background),
                        "onSurfaceVariant/surfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant),
                        "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary)
                    ).forEach { (role, colors) ->
                        val ratio = contrastRatio(colors.first, colors.second)
                        if (ratio < 4.5) add("${theme.name} (${accent.value}): $role = ${"%.2f".format(ratio)}:1")
                    }
                }
            }
        }
        assertTrue(
            "Theme contrast below WCAG AA:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }
}
