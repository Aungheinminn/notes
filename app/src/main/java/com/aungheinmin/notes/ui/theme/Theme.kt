package com.aungheinmin.notes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.ThemeMode

/** The filled buttons on the lists keep the dark theme's blue in light mode too, so they look the same in both. */
val ButtonBlue = Color(0xFF66A0C8)
val OnButtonBlue = Color.Black

private val LightScheme = lightColorScheme(
    primary = Color(0xFF205EA6),
    onPrimary = Color.White,
    // Lists sit on white cards (surfaceContainer) over a gray background.
    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF1C1C1E),
    surface = Color(0xFFF2F2F7),
    onSurface = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8A8A8E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE5E5EA),
    surfaceContainerHighest = Color(0xFFDCDCE0),
    outline = Color(0xFF8A8A8E),
    outlineVariant = Color(0xFFE2E2E6),
)

private val DarkScheme = darkColorScheme(
    // A step lighter than the light-mode blue so it stays readable on the near-black cards.
    primary = ButtonBlue,
    onPrimary = OnButtonBlue,
    background = Color.Black,
    onBackground = Color(0xFFF2F2F7),
    surface = Color.Black,
    onSurface = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF98989F),
    surfaceContainerLowest = Color(0xFF1C1C1E),
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    outline = Color(0xFF98989F),
    outlineVariant = Color(0xFF38383A),
)

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Whether the app is drawing its dark theme, which may differ from the system setting. */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun NotesTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        val burmese = LocalConfiguration.current.locales[0].language == "my"
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = if (burmese) BurmeseTypography else DefaultTypography,
            content = content,
        )
    }
}

/**
 * Bundled so Burmese stays readable on phones whose system Myanmar font is a custom one (such as Yamin) that
 * misplaces Unicode marks. It only has Myanmar glyphs, and its line metrics are far taller than Latin fonts', so
 * outside the Burmese UI it is set only on Myanmar runs (see addMyanmarFont).
 */
val NotoSansMyanmar = FontFamily(
    Font(R.font.noto_sans_myanmar_regular, FontWeight.Normal),
    Font(R.font.noto_sans_myanmar_medium, FontWeight.Medium),
    Font(R.font.noto_sans_myanmar_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_myanmar_bold, FontWeight.Bold),
)

private fun Typography.map(transform: TextStyle.() -> TextStyle) = copy(
    displayLarge = displayLarge.transform(),
    displayMedium = displayMedium.transform(),
    displaySmall = displaySmall.transform(),
    headlineLarge = headlineLarge.transform(),
    headlineMedium = headlineMedium.transform(),
    headlineSmall = headlineSmall.transform(),
    titleLarge = titleLarge.transform(),
    titleMedium = titleMedium.transform(),
    titleSmall = titleSmall.transform(),
    bodyLarge = bodyLarge.transform(),
    bodyMedium = bodyMedium.transform(),
    bodySmall = bodySmall.transform(),
    labelLarge = labelLarge.transform(),
    labelMedium = labelMedium.transform(),
    labelSmall = labelSmall.transform(),
)

private val DefaultTypography = Typography()

/** Material's fixed line heights are sized for Latin text and cut off the stacked marks in Burmese words. */
private val BurmeseTypography = DefaultTypography.map { copy(fontFamily = NotoSansMyanmar, lineHeight = TextUnit.Unspecified) }
