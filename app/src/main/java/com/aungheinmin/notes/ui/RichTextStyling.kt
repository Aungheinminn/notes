package com.aungheinmin.notes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.Marks
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.ui.theme.LocalDarkTheme

private val LightTextColors = listOf(Color(0xFF205EA6), Color(0xFF24837B), Color(0xFFBC5215), Color(0xFFA02F6F), Color(0xFF5E409D))
private val DarkTextColors = listOf(Color(0xFF66A0C8), Color(0xFF3AA99F), Color(0xFFDA702C), Color(0xFFCE5D97), Color(0xFF8B7EC8))

/** Text color [index] from the format panel; 0 is the normal text color. */
val textColors: List<Color>
    @Composable @ReadOnlyComposable
    get() = listOf(MaterialTheme.colorScheme.onSurface) + if (LocalDarkTheme.current) DarkTextColors else LightTextColors

/** The ARGB to draw text color [color] in, given the theme's [textColors] as [palette]; null for the default. */
fun textColorArgb(color: Int, palette: List<Int>): Int? = when {
    color == 0 -> null
    Marks.isCustom(color) -> (0xFF shl 24) or (color and 0xFFFFFF)
    else -> palette.getOrNull(color)
}

fun textColor(color: Int, palette: List<Color>): Color? = when {
    color == 0 -> null
    Marks.isCustom(color) -> Color(textColorArgb(color, emptyList())!!)
    else -> palette.getOrNull(color)
}

class LineLook(val size: TextUnit, val lineHeight: TextUnit, val weight: FontWeight)

/** The look of [style] with its text size and line height multiplied by [scale]. */
fun lineLook(style: LineStyle, scale: Float): LineLook =
    lineLook(style).let { LineLook(it.size * scale, it.lineHeight * scale, it.weight) }

private fun lineLook(style: LineStyle): LineLook = when (style) {
    LineStyle.TITLE -> LineLook(26.sp, 50.sp, FontWeight.Bold)
    LineStyle.HEADING -> LineLook(22.sp, 46.sp, FontWeight.Bold)
    LineStyle.SUBHEADING -> LineLook(19.sp, 44.sp, FontWeight.Medium)
    LineStyle.BODY -> LineLook(18.sp, 44.sp, FontWeight.Normal)
    LineStyle.MONOSPACED -> LineLook(15.sp, 40.sp, FontWeight.Normal)
}

private val IndentStep = 20.dp
internal val EmbedFallbackHeight = 120.dp
internal val CheckboxSize = 18.dp

/** Where a line's quote bar, box or list marker and text start, from the left of the text. */
internal class LineGeometry(val quoteX: Dp?, val markerX: Dp, val textX: Dp)

internal fun geometry(line: RichLine): LineGeometry {
    val base = IndentStep * line.indent
    val marked = line.check != null || line.list != null
    val markerX = base + if (!line.quote) 0.dp else if (marked) 12.dp else 14.dp
    val textX = markerX + when {
        line.check != null -> 28.dp
        line.list != null -> 24.dp
        else -> 0.dp
    }
    return LineGeometry(if (line.quote) base else null, markerX, textX)
}
