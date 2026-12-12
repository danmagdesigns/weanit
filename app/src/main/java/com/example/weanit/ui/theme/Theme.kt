package com.example.weanit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.example.weanit.AccentTheme
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.example.weanit.R
import com.example.weanit.DyslexiaFont
import com.example.weanit.LetterSpacing
import com.example.weanit.ReadingPreferences
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em

// Dyslexia Mode fonts are bundled (SIL Open Font License, licences in assets) so they look the same on every phone.
private val ComicNeue = FontFamily(
    Font(R.font.comic_neue_regular, FontWeight.Normal),
    Font(R.font.comic_neue_bold, FontWeight.Bold)
)
private val Andika = FontFamily(
    Font(R.font.andika_regular, FontWeight.Normal),
    Font(R.font.andika_bold, FontWeight.Bold)
)
@OptIn(ExperimentalTextApi::class)
private val Lexend = if (android.os.Build.VERSION.SDK_INT >= 26) {
    FontFamily(*listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold, FontWeight.ExtraBold)
        .map { weight ->
            Font(R.font.lexend, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
        }.toTypedArray())
} else {
    FontFamily(Font(R.font.lexend))
}

internal fun dyslexiaFontFamily(font: DyslexiaFont): FontFamily = when (font) {
    DyslexiaFont.COMIC_NEUE -> ComicNeue
    DyslexiaFont.LEXEND -> Lexend
    DyslexiaFont.ANDIKA -> Andika
}

/** Adds the chosen letter and line spacing to every text style. Standard returns the styles unchanged. */
private fun Typography.withSpacing(spacing: LetterSpacing): Typography {
    if (spacing == LetterSpacing.STANDARD) return this
    fun TextStyle.spaced() = copy(
        letterSpacing = spacing.letterEm.em,
        lineHeight = spacing.lineHeightEm?.em ?: lineHeight
    )
    return copy(
        displayLarge = displayLarge.spaced(), displayMedium = displayMedium.spaced(), displaySmall = displaySmall.spaced(),
        headlineLarge = headlineLarge.spaced(), headlineMedium = headlineMedium.spaced(), headlineSmall = headlineSmall.spaced(),
        titleLarge = titleLarge.spaced(), titleMedium = titleMedium.spaced(), titleSmall = titleSmall.spaced(),
        bodyLarge = bodyLarge.spaced(), bodyMedium = bodyMedium.spaced(), bodySmall = bodySmall.spaced(),
        labelLarge = labelLarge.spaced(), labelMedium = labelMedium.spaced(), labelSmall = labelSmall.spaced()
    )
}

/**
 * Text styles with and without the Letter spacing setting. Games use [plain] so their text never changes.
 * [widthFactor] is how much wider text gets, so layouts can reflow as they do for large text.
 */
internal class ReadingStyles(val plain: Typography, val spaced: Typography, val widthFactor: Float)

internal val LocalReadingStyles = staticCompositionLocalOf<ReadingStyles?> { null }

private val Navy = Color(0xFF0C1422)
private val Mint = Color(0xFF65DFC2)
private val Gold = Color(0xFFE4B85E)
private val Ivory = Color(0xFFF6F2E9)
@OptIn(ExperimentalTextApi::class)
private val Manrope = if (android.os.Build.VERSION.SDK_INT >= 26) {
    FontFamily(*listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold, FontWeight.ExtraBold)
        .map { weight ->
            Font(R.font.manrope, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
        }.toTypedArray())
} else {
    FontFamily(Font(R.font.manrope))
}

private val LightColors = lightColorScheme(
    primary = Mint, onPrimary = Navy, primaryContainer = Color(0xFFDDF7EF),
    onPrimaryContainer = Navy, secondary = Color(0xFF46566B), tertiary = Gold, onTertiary = Navy,
    background = Color(0xFFF8F6F0), onBackground = Navy, surface = Color.White,
    onSurface = Navy, onSurfaceVariant = Color(0xFF46566B), outline = Color(0xFF67778B)
)
private val DarkColors = darkColorScheme(
    primary = Mint, onPrimary = Navy, primaryContainer = Color(0xFF23473F),
    onPrimaryContainer = Ivory, secondary = Color(0xFFAAB8CB), tertiary = Gold, onTertiary = Navy,
    background = Navy, onBackground = Ivory, surface = Color(0xFF182537),
    onSurface = Ivory, onSurfaceVariant = Color(0xFFAAB8CB), outline = Color(0xFF8E9EB4)
)

private fun contrastText(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black else Color.White

internal fun accentColorScheme(dark: Boolean, theme: AccentTheme): ColorScheme {
    val base = if (dark) DarkColors else LightColors
    if (theme == AccentTheme.DEFAULT) return base

    val accent = theme.color
    val tint = if (dark) lerp(base.surface, accent, 0.26f) else lerp(Color.White, accent, 0.24f)
    val track = if (dark) lerp(base.surface, accent, 0.4f) else lerp(Color.White, accent, 0.38f)
    val ink = contrastText(accent)
    return base.copy(
        primary = accent,
        onPrimary = ink,
        primaryContainer = tint,
        onPrimaryContainer = contrastText(tint),
        secondaryContainer = track,
        onSecondaryContainer = contrastText(track),
        surfaceVariant = tint,
        surfaceTint = accent,
        inversePrimary = accent
    )
}

private fun readingColorScheme(theme: AccentTheme, reading: ReadingPreferences): ColorScheme {
    val paper = reading.background.color
    val ink = reading.ink.color
    val button = lerp(paper, theme.color, 0.30f)
    // Visual Aid Mode: panels use the chosen pale colour itself, never white. Panel adds a thin outline
    // in this mode so cards stay easy to tell apart from the background.
    val panel = paper
    val container = lerp(paper, theme.color, 0.15f)
    return lightColorScheme(
        primary = ink, onPrimary = paper,
        primaryContainer = button, onPrimaryContainer = ink,
        secondary = ink, onSecondary = paper,
        secondaryContainer = button, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = paper,
        tertiaryContainer = container, onTertiaryContainer = ink,
        background = paper, onBackground = ink,
        surface = panel, onSurface = ink,
        surfaceVariant = container, onSurfaceVariant = ink,
        surfaceTint = Color.Transparent,
        surfaceDim = container, surfaceBright = panel,
        surfaceContainerLowest = panel, surfaceContainerLow = panel,
        surfaceContainer = paper, surfaceContainerHigh = container,
        surfaceContainerHighest = button,
        outline = ink, outlineVariant = lerp(paper, ink, 0.45f),
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper
    )
}

/**
 * The phone's own text size (system) and the size after Wean It's Text size setting (app).
 * Null outside WeanItTheme. Games use [system] so their play areas never change size.
 */
internal class TextDensities(val system: Density?, val app: Density?)

internal val LocalTextDensities = staticCompositionLocalOf { TextDensities(null, null) }

/** Largest combined text size, so the phone setting plus the app setting never becomes unusable. */
private const val MAX_FONT_SCALE = 2f

@Composable
internal fun WeanItTheme(
    darkTheme: Boolean,
    theme: AccentTheme,
    reading: ReadingPreferences = ReadingPreferences(),
    content: @Composable () -> Unit
) {
    val base = Typography()
    val font = if (reading.dyslexiaMode) dyslexiaFontFamily(reading.dyslexiaFont) else Manrope
    val plain = base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = font),
        displayMedium = base.displayMedium.copy(fontFamily = font),
        displaySmall = base.displaySmall.copy(fontFamily = font),
        headlineMedium = base.headlineMedium.copy(fontFamily = font),
        headlineLarge = base.headlineLarge.copy(fontFamily = font, fontWeight = FontWeight.ExtraBold),
        headlineSmall = base.headlineSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        titleSmall = base.titleSmall.copy(fontFamily = font),
        bodyLarge = base.bodyLarge.copy(fontFamily = font),
        bodyMedium = base.bodyMedium.copy(fontFamily = font),
        bodySmall = base.bodySmall.copy(fontFamily = font),
        labelSmall = base.labelSmall.copy(fontFamily = font),
        labelLarge = base.labelLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold),
        labelMedium = base.labelMedium.copy(fontFamily = font)
    )
    val typography = plain.withSpacing(reading.letterSpacing)
    val styles = ReadingStyles(plain, typography, 1f + reading.letterSpacing.letterEm * 2f)
    val colors = if (reading.visualAidMode) readingColorScheme(theme, reading)
        else accentColorScheme(darkTheme, theme)
    // Nested themes (e.g. the Reading settings preview) must start from the phone's own size, not an enlarged one.
    val system = LocalTextDensities.current.system ?: LocalDensity.current
    val scale = reading.textSize.scale
    val app = if (scale == 1f) system else Density(
        system.density,
        maxOf(system.fontScale, minOf(system.fontScale * scale, MAX_FONT_SCALE))
    )
    CompositionLocalProvider(
        LocalDensity provides app,
        LocalTextDensities provides TextDensities(system, app),
        LocalReadingStyles provides styles
    ) {
        MaterialTheme(colorScheme = colors, typography = typography, content = content)
    }
}
