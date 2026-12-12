package pro.cslauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Dark monochrome glass (Round 9, simple font and icons since Round 10). Smoky translucent white surfaces over a near-black field, white text in three
 * strengths, and exactly one accent (neon amethyst pink) for Play, primary actions, selection and progress. Danger/warning are
 * used only for real problems. Pixel font (AppFont) everywhere.
 */
@Immutable
data class CsPalette(
    val text: Color = Color(0xFFF4F5F7),
    val textSecondary: Color = Color(0xFFB4B7BF),
    val textMuted: Color = Color(0xFF7D818B),
    /** The single accent. */
    val accent: Color = Color(0xFFC45AAB),
    /** Slightly deeper accent, only for the pressed/edge shade of accent surfaces. */
    val accent2: Color = Color(0xFF8E3F7B),
    /** Text/icons drawn on top of the accent. */
    val onAccent: Color = Color(0xFFFFF4FB),
    val success: Color = Color(0xFF6FE3A5),
    val danger: Color = Color(0xFFFF7A7A),
    val warning: Color = Color(0xFFF2C46D),
    val info: Color = Color(0xFFC9CCD3),
    /** Card fill: smoky translucent frosted glass. */
    val glass: Color = Color(0x33181A22),
    /** Popups (dialogs, download panel, game menu, dock): frosted glass overlay. */
    val glassStrong: Color = Color(0x7512141C),
    /** Recessed fill: text fields, tracks, log views. */
    val inset: Color = Color(0x35000000),
    /** Light rim along glass edges. */
    val stroke: Color = Color(0x33FFFFFF),
    val shadow: Color = Color(0xFF000000),
    val background: Color = Color(0xFF0B0E13),
    val reduceTransparency: Boolean = false,
)

val DarkGlass = CsPalette()
/** Same colours with solid surfaces for people who asked for less transparency. */
val DarkGlassOpaque = CsPalette(glass = Color(0xFF1C222C), glassStrong = Color(0xFF171D27), reduceTransparency = true)

/** Kept for older call sites/tests that referenced the light palette by name. */
val LightGlass = DarkGlass

val LocalPalette = staticCompositionLocalOf { DarkGlass }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Clean system sans-serif (Roboto on most phones). Round 10 replaced the Minecraft-style pixel font with it. */
val AppFont: FontFamily = FontFamily.Default

private fun glassTypography(): Typography {
    val base = Typography()
    fun TextStyle.px(size: Int, weight: FontWeight = FontWeight.Normal) = copy(fontFamily = AppFont, fontSize = size.sp, fontWeight = weight, letterSpacing = 0.sp, lineHeight = (size + 6).sp)
    return base.copy(
        displayLarge = base.displayLarge.px(40, FontWeight.Bold), displayMedium = base.displayMedium.px(32, FontWeight.Bold), displaySmall = base.displaySmall.px(26, FontWeight.Bold),
        headlineLarge = base.headlineLarge.px(26), headlineMedium = base.headlineMedium.px(22), headlineSmall = base.headlineSmall.px(19),
        titleLarge = base.titleLarge.px(18), titleMedium = base.titleMedium.px(15), titleSmall = base.titleSmall.px(13),
        bodyLarge = base.bodyLarge.px(13), bodyMedium = base.bodyMedium.px(12), bodySmall = base.bodySmall.px(11),
        labelLarge = base.labelLarge.px(13), labelMedium = base.labelMedium.px(12), labelSmall = base.labelSmall.px(10),
    )
}

@Composable
fun CsTheme(reduceTransparency: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val p = if (reduceTransparency) DarkGlassOpaque else DarkGlass
    val scheme = darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, secondary = p.accent2, background = p.background, onBackground = p.text,
        surface = Color(0xFF16171B), onSurface = p.text, surfaceVariant = Color(0xFF1F2025), onSurfaceVariant = p.textSecondary,
        outline = Color(0xFF3A3C43), outlineVariant = Color(0xFF2A2B31), error = p.danger,
    )
    // The system font is narrower than the old pixel font the sizes were tuned for; a slightly larger font scale keeps
    // small labels readable on phones without touching every call site.
    val d = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(LocalPalette provides p, LocalReduceMotion provides reduceMotion,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * 1.1f)) {
        MaterialTheme(colorScheme = scheme, typography = glassTypography()) {
            // Material3 Text does not read the typography by default: give every plain Text the pixel font and the text colour.
            CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides TextStyle(fontFamily = AppFont, letterSpacing = 0.sp, color = p.text),
                androidx.compose.material3.LocalContentColor provides p.text, content = content)
        }
    }
}
