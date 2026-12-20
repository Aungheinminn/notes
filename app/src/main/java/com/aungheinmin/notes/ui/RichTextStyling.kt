package com.aungheinmin.notes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.Marks
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.data.findLinks
import com.aungheinmin.notes.ui.theme.LocalDarkTheme

private val LightTextColors = listOf(Color(0xFF205EA6), Color(0xFF24837B), Color(0xFFBC5215), Color(0xFFA02F6F), Color(0xFF5E409D))
private val DarkTextColors = listOf(Color(0xFF66A0C8), Color(0xFF3AA99F), Color(0xFFDA702C), Color(0xFFCE5D97), Color(0xFF8B7EC8))

/** Text color [index] from the format panel; 0 is the normal text color. */
val textColors: List<Color>
    @Composable @ReadOnlyComposable
    get() = listOf(MaterialTheme.colorScheme.onSurface) + if (LocalDarkTheme.current) DarkTextColors else LightTextColors

class LineLook(val size: TextUnit, val lineHeight: TextUnit, val weight: FontWeight, val family: FontFamily? = null)

fun lineLook(style: LineStyle): LineLook = when (style) {
    LineStyle.TITLE -> LineLook(24.sp, 34.sp, FontWeight.Bold)
    LineStyle.HEADING -> LineLook(20.sp, 29.sp, FontWeight.Bold)
    LineStyle.SUBHEADING -> LineLook(17.sp, 27.sp, FontWeight.Medium)
    LineStyle.BODY -> LineLook(16.sp, 28.sp, FontWeight.Normal)
    LineStyle.MONOSPACED -> LineLook(14.sp, 25.sp, FontWeight.Normal, FontFamily.Monospace)
}

private val IndentStep = 20.dp
private val EmbedFallbackHeight = 120.dp
private val EmbedLineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.None)

// The default puts most of a line's extra height above the text, so with ruled lines the text sat close to the rule
// under it. Centring, with no trimming at paragraph edges, gives every line the same room above and below.
private val TextLineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val CheckboxSize = 18.dp

/** Where a line's quote bar, box or list marker and text start, from the left of the text. */
private class LineGeometry(val quoteX: Dp?, val markerX: Dp, val textX: Dp)

private fun geometry(line: RichLine): LineGeometry {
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

@Immutable
data class RichColors(
    val text: List<Color>,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
)

/**
 * Shows the doc's styles over the plain text the field edits. Offsets map one to one; the only addition is a
 * zero-width space at the end so an empty last line can still carry its paragraph style, which places the caret
 * after its box or marker. Every line is its own paragraph, and a paragraph style already starts a new line, so
 * line breaks are shown as zero-width spaces: a paragraph ending in a real line break gets a second, empty layout
 * line that the caret can't reach but that still takes up a line's height. A table or drawing line is an invisible character on a line [embedHeights] pixels tall
 * (by embed ordinal), leaving room for the block the editor lays over it.
 */
class RichTransformation(
    private val doc: RichDoc,
    private val colors: RichColors,
    private val density: Density,
    private val embedHeights: List<Int> = emptyList(),
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (text.text != doc.text) return TransformedText(text, OffsetMapping.Identity)
        val length = text.length
        val styled = buildAnnotatedString {
            append(text.text.replace('\n', '\u200B'))
            append('\u200B')
            var embeds = 0
            doc.lines.forEachIndexed { i, line ->
                val start = doc.lineStart(i)
                val end = doc.lineEnd(i)
                if (line.embed != null) {
                    val height = with(density) { (embedHeights.getOrNull(embeds++) ?: EmbedFallbackHeight.roundToPx()).toSp() }
                    addStyle(ParagraphStyle(lineHeight = height, lineHeightStyle = EmbedLineHeightStyle), start, end + 1)
                    addStyle(SpanStyle(color = Color.Transparent, fontSize = 16.sp), start, end + 1)
                    return@forEachIndexed
                }
                val look = lineLook(doc.effectiveStyle(i))
                val indent = with(density) { geometry(line).textX.toSp() }
                addStyle(ParagraphStyle(lineHeight = look.lineHeight, lineHeightStyle = TextLineHeightStyle, textIndent = TextIndent(indent, indent)), start, end + 1)
                addStyle(SpanStyle(fontSize = look.size, fontWeight = look.weight, fontFamily = look.family), start, end + 1)
                addMarks(line, start)
                for (link in findLinks(line.text)) addStyle(linkStyle(line.check == true), start + link.first, start + link.last + 1)
            }
            addMyanmarFont(text.text)
        }
        return TransformedText(styled, object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset
            override fun transformedToOriginal(offset: Int): Int = minOf(offset, length)
        })
    }

    private fun AnnotatedString.Builder.addMarks(line: RichLine, start: Int) {
        val checked = line.check == true
        var i = 0
        while (i < line.marks.size) {
            val code = line.marks[i]
            var j = i + 1
            while (j < line.marks.size && line.marks[j] == code) j++
            if (code != 0 || checked) addStyle(markStyle(code, checked), start + i, start + j)
            i = j
        }
    }

    private fun markStyle(code: Int, checked: Boolean): SpanStyle {
        val decorations = listOfNotNull(
            TextDecoration.Underline.takeIf { code and Marks.UNDERLINE != 0 },
            TextDecoration.LineThrough.takeIf { code and Marks.STRIKE != 0 || checked },
        )
        val color = Marks.color(code)
        return SpanStyle(
            color = when {
                color != 0 -> colors.text.getOrElse(color) { Color.Unspecified }
                checked -> colors.muted
                else -> Color.Unspecified
            },
            fontWeight = if (code and Marks.BOLD != 0) FontWeight.Bold else null,
            fontStyle = if (code and Marks.ITALIC != 0) FontStyle.Italic else null,
            textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
        )
    }

    private fun linkStyle(checked: Boolean): SpanStyle = SpanStyle(
        color = if (checked) colors.muted else colors.accent,
        textDecoration = if (checked) TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)) else TextDecoration.Underline,
    )

    override fun equals(other: Any?): Boolean =
        other is RichTransformation && other.doc == doc && other.colors == colors && other.density == density &&
            other.embedHeights == embedHeights

    override fun hashCode(): Int = doc.hashCode()
}

private fun TextLayoutResult.lineSpan(doc: RichDoc, i: Int): IntRange =
    getLineForOffset(doc.lineStart(i))..getLineForOffset(doc.lineEnd(i))

/**
 * Ruled lines under every text line in [color], skipping tables and drawings, carried on down to the bottom of the
 * area at body line spacing so an empty page is ruled too. They run [bleed] px past both sides, out to the screen
 * edges when that is the text's side padding.
 */
fun DrawScope.drawRuledLines(doc: RichDoc, layout: TextLayoutResult, color: Color, bleed: Float = 0f) {
    if (layout.layoutInput.text.length != doc.text.length + 1) return
    val stroke = 1.dp.toPx()
    var bottom = 0f
    for (l in 0 until layout.lineCount) {
        bottom = layout.getLineBottom(l)
        val i = doc.lineAt(layout.getLineStart(l).coerceAtMost(doc.text.length))
        if (doc.lines[i].embed != null) continue
        drawLine(color, Offset(-bleed, bottom - stroke / 2), Offset(size.width + bleed, bottom - stroke / 2), stroke)
    }
    // Text keeps its line height in proportion to the font size, so under Android 14's nonlinear font scaling a body
    // line is taller than 24.sp.toPx(). Scaling the same way keeps the empty page ruled at the spacing the text uses.
    val body = lineLook(LineStyle.BODY)
    val step = body.size.toPx() * (body.lineHeight.value / body.size.value)
    var y = bottom + step
    while (y <= size.height) {
        drawLine(color, Offset(-bleed, y - stroke / 2), Offset(size.width + bleed, y - stroke / 2), stroke)
        y += step
    }
}

/** The answer to a sum, drawn faintly after the caret at [caret] until a space takes it into the text. */
fun DrawScope.drawCalcHint(doc: RichDoc, layout: TextLayoutResult, caret: Int, answer: String, color: Color, measurer: TextMeasurer) {
    if (layout.layoutInput.text.length != doc.text.length + 1) return
    val look = lineLook(doc.effectiveStyle(doc.lineAt(caret)))
    val result = measurer.measure(answer, TextStyle(color = color, fontSize = look.size, fontWeight = look.weight, fontFamily = look.family))
    val cursor = layout.getCursorRect(caret)
    val baseline = layout.getLineBaseline(layout.getLineForOffset(caret))
    drawText(result, topLeft = Offset(cursor.left + 2.dp.toPx(), baseline - result.firstBaseline))
}

/** [hint] faintly in the first line while it is empty, where the note's title goes. */
fun DrawScope.drawTitleHint(doc: RichDoc, layout: TextLayoutResult, hint: AnnotatedString, color: Color, measurer: TextMeasurer) {
    if (layout.layoutInput.text.length != doc.text.length + 1) return
    val first = doc.lines.first()
    if (first.text.isNotEmpty() || first.embed != null) return
    val look = lineLook(doc.effectiveStyle(0))
    val result = measurer.measure(hint, TextStyle(color = color, fontSize = look.size, fontWeight = look.weight, fontFamily = look.family))
    drawText(result, topLeft = Offset(geometry(first).textX.toPx(), layout.getLineBaseline(0) - result.firstBaseline))
}

/** The web address under [position] in the text layout, or null. */
fun linkAt(doc: RichDoc, layout: TextLayoutResult, position: Offset): String? {
    if (layout.layoutInput.text.length != doc.text.length + 1 || doc.text.isEmpty()) return null
    val nearest = layout.getOffsetForPosition(position).coerceAtMost(doc.text.length)
    // The nearest caret position can be just past the character under the finger.
    val offset = listOf(nearest - 1, nearest).firstOrNull { o ->
        o in 0 until doc.text.length && layout.getBoundingBox(o).contains(position)
    } ?: return null
    val i = doc.lineAt(offset)
    val line = doc.lines[i]
    if (line.embed != null) return null
    val col = offset - doc.lineStart(i)
    return findLinks(line.text).firstOrNull { col in it }?.let { line.text.substring(it.first, it.last + 1) }
}

/**
 * Draws what the text itself doesn't hold: checkboxes, list markers and quote bars, plus the brief wash over
 * [flashLines] at [flashAlpha]. Coordinates are the text layout's.
 */
fun DrawScope.drawLineDecorations(
    doc: RichDoc,
    layout: TextLayoutResult,
    colors: RichColors,
    measurer: TextMeasurer,
    flashLines: IntRange?,
    flashAlpha: Float,
) {
    if (layout.layoutInput.text.length != doc.text.length + 1) return
    if (flashLines != null && flashAlpha > 0f && flashLines.first <= doc.lines.lastIndex) {
        val top = layout.getLineTop(layout.getLineForOffset(doc.lineStart(flashLines.first)))
        val last = flashLines.last.coerceAtMost(doc.lines.lastIndex)
        val bottom = layout.getLineBottom(layout.getLineForOffset(doc.lineEnd(last)))
        val pad = 6.dp.toPx()
        drawRoundRect(
            colors.accent.copy(alpha = 0.24f * flashAlpha),
            topLeft = Offset(-pad, top),
            size = Size(size.width + 2 * pad, bottom - top),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
    }
    val numbers = doc.listNumbers()
    doc.lines.forEachIndexed { i, line ->
        if (line.check == null && line.list == null && !line.quote) return@forEachIndexed
        val span = layout.lineSpan(doc, i)
        val top = layout.getLineTop(span.first)
        val firstBottom = layout.getLineBottom(span.first)
        val g = geometry(line)
        g.quoteX?.let {
            drawRect(
                colors.muted.copy(alpha = 0.7f),
                topLeft = Offset(it.toPx(), top),
                size = Size(3.dp.toPx(), layout.getLineBottom(span.last) - top),
            )
        }
        when {
            line.check != null -> drawCheckbox(line.check, Offset(g.markerX.toPx(), (top + firstBottom) / 2), colors)
            line.list != null -> {
                val look = lineLook(doc.effectiveStyle(i))
                val marker = doc.marker(i, numbers) ?: return@forEachIndexed
                val result = measurer.measure(marker, TextStyle(color = colors.text[0], fontSize = look.size))
                val x = g.markerX + if (line.list == ListKind.BULLET) 6.dp else 4.dp
                drawText(result, topLeft = Offset(x.toPx(), layout.getLineBaseline(span.first) - result.firstBaseline))
            }
        }
    }
}

private fun DrawScope.drawCheckbox(checked: Boolean, leftCenter: Offset, colors: RichColors) {
    val side = CheckboxSize.toPx()
    val topLeft = Offset(leftCenter.x, leftCenter.y - side / 2)
    val radius = CornerRadius(5.dp.toPx())
    if (checked) {
        drawRoundRect(colors.accent, topLeft, Size(side, side), radius)
        val k = side / 24f
        val tick = Path().apply {
            moveTo(topLeft.x + 5f * k, topLeft.y + 12.5f * k)
            lineTo(topLeft.x + 9.5f * k, topLeft.y + 17f * k)
            lineTo(topLeft.x + 19f * k, topLeft.y + 7.5f * k)
        }
        drawPath(tick, colors.onAccent, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    } else {
        val stroke = 2.dp.toPx()
        drawRoundRect(
            colors.accent,
            Offset(topLeft.x + stroke / 2, topLeft.y + stroke / 2),
            Size(side - stroke, side - stroke),
            radius,
            style = Stroke(stroke),
        )
    }
}

/** The checklist line whose box is at [position] in the text layout, or null. */
fun checkboxAt(doc: RichDoc, layout: TextLayoutResult, position: Offset, density: Density): Int? {
    if (layout.layoutInput.text.length != doc.text.length + 1) return null
    val offset = layout.getOffsetForPosition(position).coerceAtMost(doc.text.length)
    val i = doc.lineAt(offset)
    val line = doc.lines[i]
    if (line.check == null) return null
    val span = layout.lineSpan(doc, i)
    if (position.y < layout.getLineTop(span.first) || position.y > layout.getLineBottom(span.last)) return null
    return with(density) {
        val slop = 8.dp.toPx()
        val x = geometry(line).markerX.toPx()
        i.takeIf { position.x >= x - slop && position.x <= x + CheckboxSize.toPx() + slop }
    }
}
