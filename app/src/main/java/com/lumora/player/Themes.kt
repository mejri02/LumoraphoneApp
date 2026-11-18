package com.lumora.player

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The layout family of a theme. Most themes keep the classic Lumore layout; the newer themes
 * change the way the home screen and navigation are arranged, not just their colours.
 */
enum class UiLayout { CLASSIC, CINEMA, GLASS, NEON }

/**
 * A full UI theme. Image themes (img != null) paint a picture behind the screens; gradient themes
 * paint a soft gradient instead. [layout] selects a completely different home/navigation style.
 */
class ThemeSpec(
    val name: String,
    val scheme: ColorScheme,
    val img: Int? = null,
    val focusX: Float = 0.5f,
    val scrim: Color = Color(0x99000000),
    val layout: UiLayout = UiLayout.CLASSIC,
    val gradient: List<Color>? = null,
    val tagline: String = ""
) {
    val isLight: Boolean get() = scheme.background.luminance() > 0.5f

    /** Corner radius used by cards of this theme. */
    val corner: Dp
        get() = when (layout) {
            UiLayout.CINEMA -> 10.dp
            UiLayout.GLASS -> 24.dp
            UiLayout.NEON -> 6.dp
            UiLayout.CLASSIC -> 16.dp
        }

    /** True when the theme has a picture or gradient behind the content. */
    val painted: Boolean get() = img != null || gradient != null

    /** Material shapes follow the theme's corner radius so dialogs, chips and fields match the cards. */
    val shapes: Shapes
        get() = Shapes(
            extraSmall = RoundedCornerShape(corner * 0.4f),
            small = RoundedCornerShape(corner * 0.6f),
            medium = RoundedCornerShape(corner * 0.8f),
            large = RoundedCornerShape(corner),
            extraLarge = RoundedCornerShape(corner * 1.4f)
        )

    /** Short label of the layout family, shown in the theme picker. */
    val layoutLabel: String
        get() = when (layout) {
            UiLayout.CLASSIC -> "Classic layout"
            UiLayout.CINEMA -> "Cinema layout"
            UiLayout.GLASS -> "Glass layout"
            UiLayout.NEON -> "Neon layout"
        }
}

private val VIOLET = Color(0xFF8B5CF6)

val LocalThemeSpec = compositionLocalOf<ThemeSpec?> { null }
val LocalWallpaperDimming = compositionLocalOf { 0.4f }
val LocalIsTelevision = compositionLocalOf { false }

val LumoraTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
)

fun contrastRatio(foreground: Color, background: Color): Double {
    fun luminance(color: Color): Double {
        fun linear(component: Float): Double {
            val value = component.toDouble()
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }
    val first = luminance(foreground)
    val second = luminance(background)
    return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
}

private fun readableOn(color: Color): Color =
    if (contrastRatio(Color.White, color) >= contrastRatio(Color.Black, color)) Color.White else Color.Black

/** The active layout family. Classic when no theme is active. */
@Composable
fun currentLayout(): UiLayout = LocalThemeSpec.current?.layout ?: UiLayout.CLASSIC

private fun imageTheme(
    name: String, img: Int, focusX: Float, accent: Long, bg: Long, surface: Long, variant: Long, scrimAlpha: Int = 0xA6,
    tagline: String = ""
) = ThemeSpec(
    name = name,
    tagline = tagline,
    img = img,
    focusX = focusX,
    scrim = Color((scrimAlpha shl 24) or (bg and 0xFFFFFF).toInt()),
    scheme = darkColorScheme(
        primary = Color(accent), onPrimary = readableOn(Color(accent)),
        secondary = Color(accent), onSecondary = readableOn(Color(accent)),
        tertiary = lerp(Color(accent), VIOLET, 0.55f),
        background = Color(bg), surface = Color(surface),
        onSurface = Color(0xFFF1F3FA), onBackground = Color(0xFFF1F3FA),
        surfaceVariant = Color(variant), onSurfaceVariant = Color(0xFFC4CAD8)
    )
)

/** The three original, always-present themes. Kept byte-for-byte compatible with older installs. */
fun baseTheme(index: Int, accent: Color): ThemeSpec = when (index) {
    1 -> ThemeSpec(
        name = "Midnight Blue",
        tagline = "Deep blue, calm and focused",
        scheme = darkColorScheme(
            primary = accent, onPrimary = readableOn(accent),
            secondary = Color(0xFF64B5F6), onSecondary = readableOn(Color(0xFF64B5F6)),
            tertiary = lerp(accent, VIOLET, 0.55f),
            background = Color(0xFF06111F), surface = Color(0xFF0B1B2D),
            onSurface = Color(0xFFE8F2FF), onBackground = Color(0xFFE8F2FF),
            surfaceVariant = Color(0xFF152B43), onSurfaceVariant = Color(0xFFB7CBE0)
        )
    )
    2 -> ThemeSpec(
        name = "Light Premium",
        tagline = "A bright, airy living room",
        scheme = lightColorScheme(
            primary = accent, onPrimary = readableOn(accent),
            secondary = Color(0xFF52627A), onSecondary = readableOn(Color(0xFF52627A)),
            tertiary = lerp(accent, VIOLET, 0.55f),
            background = Color(0xFFF7F8FC), surface = Color.White,
            onSurface = Color(0xFF202432), onBackground = Color(0xFF202432),
            surfaceVariant = Color(0xFFE9ECF4), onSurfaceVariant = Color(0xFF50586B)
        )
    )
    else -> ThemeSpec(
        name = "Cinema Dark",
        tagline = "The original Lumore look",
        scheme = darkColorScheme(
            primary = accent, onPrimary = readableOn(accent), secondary = accent,
            onSecondary = readableOn(accent),
            tertiary = lerp(accent, VIOLET, 0.55f),
            background = Color(0xFF09090E), surface = Color(0xFF13131A),
            onSurface = Color(0xFFEDEFF5), onBackground = Color(0xFFEDEFF5),
            surfaceVariant = Color(0xFF1D1D27), onSurfaceVariant = Color(0xFFB8BBC7)
        )
    )
}

/** Index 3.. are the original picture themes; their order and names are unchanged. */
val IMAGE_THEMES: List<ThemeSpec> = listOf(
    imageTheme("Blue Sky", R.drawable.theme_bg_1, 0.5f, 0xFF3B9CFF, 0xFF08182E, 0xFF0E2744, 0xFF16365C, 0x99, tagline = "Open sky, clean and calm"),
    imageTheme("Upside-Down Sky", R.drawable.theme_bg_2, 0.5f, 0xFFFFA45C, 0xFF0A1030, 0xFF141C45, 0xFF1E2A5E, 0x99, tagline = "A warm glow in a deep night sky"),
    imageTheme("Violet Street", R.drawable.theme_bg_3, 0.5f, 0xFFA569FF, 0xFF14121F, 0xFF1F1B30, 0xFF2B2542, tagline = "Violet lights on a quiet street"),
    imageTheme("Neon City", R.drawable.theme_bg_4, 0.5f, 0xFFFF3DA8, 0xFF0B0617, 0xFF170C2B, 0xFF251442, tagline = "Pink neon after midnight"),
    imageTheme("Dusk Rooftop", R.drawable.theme_bg_5, 0.5f, 0xFFFF9F8A, 0xFF0A1236, 0xFF121C4A, 0xFF1C2A63, 0x99, tagline = "Rooftop views at dusk"),
    imageTheme("Naruto · Sage Gold", R.drawable.theme_bg_6, 0.5f, 0xFFFFB300, 0xFF0F0A06, 0xFF1D140A, 0xFF2C1E0F, tagline = "Sage gold, warm and bold"),
    imageTheme("Naruto · Rasengan", R.drawable.theme_bg_7, 0.5f, 0xFFFF8A00, 0xFF0E1A22, 0xFF18262F, 0xFF22343F, 0xB3, tagline = "Orange energy on slate")
)

/**
 * Brand-new themes. Each one ships a different layout family so switching theme changes the
 * whole interface, not only its colours.
 */
val NEW_THEMES: List<ThemeSpec> = listOf(
    // 1. A light, glassy interface with a list-first home screen.
    ThemeSpec(
        name = "Lumore Aurora",
        tagline = "Glass, daylight and soft gradients",
        layout = UiLayout.GLASS,
        gradient = listOf(Color(0xFFE9FBF6), Color(0xFFF2ECFF), Color(0xFFF9FBFF)),
        scheme = lightColorScheme(
            primary = Color(0xFF0E9F8E), onPrimary = Color(0xFF00221D),
            secondary = Color(0xFF7C5CFC), onSecondary = readableOn(Color(0xFF7C5CFC)),
            tertiary = Color(0xFF7C5CFC),
            background = Color(0xFFF3FBF9), surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF102220), onBackground = Color(0xFF102220),
            surfaceVariant = Color(0xFFE3F2EF), onSurfaceVariant = Color(0xFF48625E)
        )
    ),
    // 2. A warm, widescreen cinema interface with top navigation and a big hero.
    ThemeSpec(
        name = "Lumore Cinema",
        tagline = "A widescreen theatre in your pocket",
        layout = UiLayout.CINEMA,
        gradient = listOf(Color(0xFF1C130A), Color(0xFF0C0805), Color(0xFF050403)),
        scheme = darkColorScheme(
            primary = Color(0xFFF0C060), onPrimary = Color(0xFF201607),
            secondary = Color(0xFFE0894A), onSecondary = Color(0xFF1A0E05),
            tertiary = Color(0xFFE0894A),
            background = Color(0xFF070604), surface = Color(0xFF15100A),
            onSurface = Color(0xFFF6EEDF), onBackground = Color(0xFFF6EEDF),
            surfaceVariant = Color(0xFF231A10), onSurfaceVariant = Color(0xFFCDBBA2)
        )
    ),
    // 3. A dark neon dashboard with glowing tiles and bottom pill navigation.
    ThemeSpec(
        name = "Lumore Neon",
        tagline = "Late-night arcade energy",
        layout = UiLayout.NEON,
        gradient = listOf(Color(0xFF160726), Color(0xFF0A0614), Color(0xFF040309)),
        scheme = darkColorScheme(
            primary = Color(0xFFFF2E88), onPrimary = Color(0xFF1A0610),
            secondary = Color(0xFF22D3EE), onSecondary = Color(0xFF04212A),
            tertiary = Color(0xFF22D3EE),
            background = Color(0xFF05050A), surface = Color(0xFF0E0E1C),
            onSurface = Color(0xFFE9EDFF), onBackground = Color(0xFFE9EDFF),
            surfaceVariant = Color(0xFF191A2E), onSurfaceVariant = Color(0xFFA9AED0)
        )
    ),
    // 4. Pure black for OLED screens: saves battery and makes posters pop.
    ThemeSpec(
        name = "Lumore AMOLED",
        tagline = "True black, posters first",
        layout = UiLayout.CLASSIC,
        scheme = darkColorScheme(
            primary = Color(0xFF7AA2FF), onPrimary = Color(0xFF06122E),
            secondary = Color(0xFF9BB8FF), onSecondary = Color(0xFF06122E),
            tertiary = Color(0xFFB794FF),
            background = Color(0xFF000000), surface = Color(0xFF0B0B0E),
            onSurface = Color(0xFFF2F4FA), onBackground = Color(0xFFF2F4FA),
            surfaceVariant = Color(0xFF16171C), onSurfaceVariant = Color(0xFFB4B8C6)
        )
    ),
    // 5. Deep teal glass with a cool gradient.
    ThemeSpec(
        name = "Lumore Ocean",
        tagline = "Deep teal glass, cool and quiet",
        layout = UiLayout.GLASS,
        gradient = listOf(Color(0xFF062B33), Color(0xFF08141F), Color(0xFF050B14)),
        scheme = darkColorScheme(
            primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF032622),
            secondary = Color(0xFF38BDF8), onSecondary = Color(0xFF031B2B),
            tertiary = Color(0xFF38BDF8),
            background = Color(0xFF05101A), surface = Color(0xFF0B1F2B),
            onSurface = Color(0xFFE6F6F8), onBackground = Color(0xFFE6F6F8),
            surfaceVariant = Color(0xFF12303F), onSurfaceVariant = Color(0xFFA9C8CF)
        )
    ),
    // 6. Warm sunset tones with the widescreen layout.
    ThemeSpec(
        name = "Lumore Sunset",
        tagline = "Amber and rose, golden hour",
        layout = UiLayout.CINEMA,
        gradient = listOf(Color(0xFF2B0F1A), Color(0xFF180A14), Color(0xFF0A0509)),
        scheme = darkColorScheme(
            primary = Color(0xFFFF8A5B), onPrimary = Color(0xFF2A0D03),
            secondary = Color(0xFFFF5D8F), onSecondary = Color(0xFF2B0612),
            tertiary = Color(0xFFFF5D8F),
            background = Color(0xFF0B0609), surface = Color(0xFF1A0E14),
            onSurface = Color(0xFFFBEEF0), onBackground = Color(0xFFFBEEF0),
            surfaceVariant = Color(0xFF2A171F), onSurfaceVariant = Color(0xFFD7B9C0)
        )
    ),
    // 7. A light rose theme: soft glass cards on a blush gradient.
    ThemeSpec(
        name = "Lumore Rose",
        tagline = "Blush light, soft and friendly",
        layout = UiLayout.GLASS,
        gradient = listOf(Color(0xFFFFF1F5), Color(0xFFFCEBFF), Color(0xFFFFF8FA)),
        scheme = lightColorScheme(
            primary = Color(0xFFD9266B), onPrimary = Color.White,
            secondary = Color(0xFF8E4DFF), onSecondary = readableOn(Color(0xFF8E4DFF)),
            tertiary = Color(0xFF8E4DFF),
            background = Color(0xFFFFF6F9), surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF2A1520), onBackground = Color(0xFF2A1520),
            surfaceVariant = Color(0xFFFBE4EC), onSurfaceVariant = Color(0xFF6B4A57)
        )
    )
)

const val BASE_THEMES = 3

val THEME_COUNT = BASE_THEMES + IMAGE_THEMES.size + NEW_THEMES.size

/** Resolves a stored theme index into a full spec. Indices 0..2 depend on the accent colour. */
fun themeAt(index: Int, accent: Color): ThemeSpec {
    val i = index.coerceIn(0, THEME_COUNT - 1)
    return when {
        i < BASE_THEMES -> baseTheme(i, accent)
        i < BASE_THEMES + IMAGE_THEMES.size -> IMAGE_THEMES[i - BASE_THEMES]
        else -> NEW_THEMES[(i - BASE_THEMES - IMAGE_THEMES.size).coerceIn(0, NEW_THEMES.size - 1)]
    }
}

/** Screen background: picture, soft gradient, or the plain background colour of the theme. */
@Composable
fun Modifier.themeBackground(): Modifier {
    val spec = LocalThemeSpec.current
    val dimming = LocalWallpaperDimming.current.coerceIn(0f, 0.8f)
    val gradient = spec?.gradient
    if (gradient != null) {
        return this.background(Brush.linearGradient(gradient))
            .background(Color.Black.copy(alpha = dimming))
    }
    val img = spec?.img
    if (img != null) {
        return this.background(Color.Black)
            .paint(
                painterResource(img), sizeToIntrinsics = false,
                alignment = BiasAlignment(spec.focusX * 2f - 1f, 0f), contentScale = ContentScale.Crop
            )
            .background(Color.Black.copy(alpha = dimming))
    }
    return this.background(MaterialTheme.colorScheme.background)
}
