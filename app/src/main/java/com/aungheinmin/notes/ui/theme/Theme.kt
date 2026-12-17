package com.aungheinmin.notes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.aungheinmin.notes.data.AccentColor
import com.aungheinmin.notes.data.ThemeMode

/**
 * Light values reach at least 4.5:1 on white so accent-colored text stays readable; dark values are brighter
 * for the same reason on the near-black cards.
 */
private val AccentColor.light: Color
    get() = when (this) {
        AccentColor.INDIGO -> Color(0xFF4F46E5)
        AccentColor.TEAL -> Color(0xFF0F766E)
        AccentColor.BLUE -> Color(0xFF0A66D8)
        AccentColor.CORAL -> Color(0xFFC2410C)
        AccentColor.GOLD -> Color(0xFF8A6700)
    }

private val AccentColor.dark: Color
    get() = when (this) {
        AccentColor.INDIGO -> Color(0xFF8B8CFF)
        AccentColor.TEAL -> Color(0xFF2DD4BF)
        AccentColor.BLUE -> Color(0xFF5AA9FF)
        AccentColor.CORAL -> Color(0xFFFF8A65)
        AccentColor.GOLD -> Color(0xFFD4AF37)
    }

fun AccentColor.swatch(dark: Boolean): Color = if (dark) this.dark else light

private fun lightScheme(accent: AccentColor) = lightColorScheme(
    primary = accent.light,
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

private fun darkScheme(accent: AccentColor) = darkColorScheme(
    primary = accent.dark,
    onPrimary = Color.Black,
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

@Composable
fun NotesTheme(dark: Boolean, accent: AccentColor, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) darkScheme(accent) else lightScheme(accent), content = content)
}
