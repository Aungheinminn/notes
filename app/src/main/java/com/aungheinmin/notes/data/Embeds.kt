package com.aungheinmin.notes.data

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Stands for a table or drawing in [RichDoc.text]. The text field edits it like any character, and the editor lays
 * the block itself over the line.
 */
const val EMBED_CHAR = '￼'

const val DEFAULT_DRAWING_LABEL = "Drawing"

sealed interface Embed

/** A grid of plain-text cells; always at least one row and one column, every row the same length. */
data class TableBlock(val rows: List<List<String>>) : Embed {
    init {
        require(rows.isNotEmpty() && rows[0].isNotEmpty() && rows.all { it.size == rows[0].size })
    }

    val rowCount: Int get() = rows.size
    val columnCount: Int get() = rows[0].size

    fun cell(row: Int, column: Int): String = rows[row][column]

    fun withCell(row: Int, column: Int, text: String): TableBlock =
        TableBlock(rows.mapIndexed { r, cells -> if (r != row) cells else cells.mapIndexed { c, t -> if (c == column) text else t } })

    fun insertRow(after: Int): TableBlock =
        TableBlock(rows.toMutableList().apply { add((after + 1).coerceIn(0, size), List(columnCount) { "" }) })

    fun insertColumn(after: Int): TableBlock =
        TableBlock(rows.map { it.toMutableList().apply { add((after + 1).coerceIn(0, size), "") } })

    /** A line per row that has any text, its cells joined with " | ". */
    val plainLines: List<String>
        get() = rows.map { cells -> cells.map(String::trim).filter(String::isNotEmpty).joinToString(" | ") }
            .filter(String::isNotEmpty)

    companion object {
        fun empty(rows: Int = 2, columns: Int = 2): TableBlock = TableBlock(List(rows) { List(columns) { "" } })
    }
}

enum class StrokeTool(val key: String) {
    PEN("pen"),
    MARKER("marker"),
}

/** Ink is black in the light theme and white in the dark one; the others follow the theme's shades too. */
enum class InkColor(val key: String) {
    ACCENT("accent"),
    INK("ink"),
    RED("red"),
    GREEN("green"),
}

/**
 * [points] are x, y pairs and [width] the line width, all as fractions of the canvas width, so a drawing scales with
 * the screen it's shown on.
 */
data class Stroke(val tool: StrokeTool, val color: InkColor, val width: Float, val points: List<Float>) {
    init {
        require(points.size % 2 == 0)
    }
}

/** [aspect] is the canvas height over its width, fixed when the drawing is made. */
data class DrawingBlock(val strokes: List<Stroke> = emptyList(), val aspect: Float = DEFAULT_ASPECT) : Embed {
    companion object {
        const val DEFAULT_ASPECT = 0.6f
    }
}

/** Points are kept to four decimals so the stored JSON stays small. */
fun quantize(v: Float): Float = (v * 10_000f).roundToInt() / 10_000f

/** Whether an eraser of [radius] at ([x], [y]) touches [stroke]; all in canvas-width fractions. */
fun strokeHit(stroke: Stroke, x: Float, y: Float, radius: Float): Boolean {
    val reach = radius + stroke.width / 2
    val p = stroke.points
    if (p.size == 2) return distance(x, y, p[0], p[1], p[0], p[1]) <= reach
    var i = 0
    while (i + 3 < p.size) {
        if (distance(x, y, p[i], p[i + 1], p[i + 2], p[i + 3]) <= reach) return true
        i += 2
    }
    return false
}

private fun distance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val len = dx * dx + dy * dy
    val t = if (len == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len).coerceIn(0f, 1f)
    val cx = ax + t * dx - px
    val cy = ay + t * dy - py
    return sqrt(cx * cx + cy * cy)
}

/** The embeds whose characters are outside [from] until [to], in order. */
internal fun RichDoc.embedsOutside(from: Int, to: Int): List<Embed> =
    embedLines.filter { lineStart(it) !in from until to }.mapNotNull { lines[it].embed }

/**
 * Gives every [EMBED_CHAR] a line of its own holding the next of [embeds], splitting off any text typed beside it;
 * a line that lost its character loses its embed. Returns the doc and how offsets in the old text move.
 */
internal fun placeEmbeds(doc: RichDoc, embeds: List<Embed>): Pair<RichDoc, (Int) -> Int> {
    val out = ArrayList<RichLine>(doc.lines.size)
    val breaks = ArrayList<Int>()
    val drops = ArrayList<Int>()
    var k = 0
    doc.lines.forEachIndexed { i, line ->
        if (EMBED_CHAR !in line.text) {
            out += if (line.embed == null) line else line.copy(embed = null)
            return@forEachIndexed
        }
        val start = doc.lineStart(i)
        var attrs: RichLine? = line.copy(text = "", marks = emptyList(), embed = null)
        val text = StringBuilder()
        val marks = ArrayList<Int>()
        var pieceStart = start
        var items = 0
        fun flush() {
            if (text.isEmpty()) return
            if (items++ > 0) breaks += pieceStart
            out += (attrs ?: RichLine()).withText(text.toString(), marks.toList())
            attrs = null
            text.clear()
            marks.clear()
        }
        line.text.forEachIndexed { c, ch ->
            val at = start + c
            if (ch != EMBED_CHAR) {
                if (text.isEmpty()) pieceStart = at
                text.append(ch)
                marks += line.marks[c]
                return@forEachIndexed
            }
            val embed = embeds.getOrNull(k)
            if (embed == null) {
                drops += at
                return@forEachIndexed
            }
            k++
            flush()
            if (items++ > 0) breaks += at
            out += RichLine.of(embed)
            attrs = null
        }
        flush()
        if (items == 0) out += attrs ?: RichLine()
    }
    val next = RichDoc(out.ifEmpty { listOf(RichLine()) })
    return next to { o -> o + breaks.count { it < o } - drops.count { it < o } }
}

/** Keeps every table and drawing on a line of its own after an edit that kept [embeds]. */
internal fun RichChange.placing(embeds: List<Embed>): RichChange {
    val (doc, move) = placeEmbeds(value.doc, embeds)
    if (doc == value.doc) return this
    val moved = RichValue(doc).withSelection(move(value.selectionStart), move(value.selectionEnd))
    val split = doc.lines.size != value.doc.lines.size
    return copy(value = moved, kind = if (split) EditKind.Other else kind)
}

/**
 * Puts [embed] at line [at], or at the end of the note when null: an empty line other than the title becomes the
 * block, any other line gets the block after it. A text line always follows the block so typing can go on, and the
 * caret goes there.
 */
fun insertEmbed(doc: RichDoc, embed: Embed, at: Int?): RichChange {
    val i = (at ?: doc.lines.lastIndex).coerceIn(0, doc.lines.lastIndex)
    val l = doc.lines[i]
    val lines = doc.lines.toMutableList()
    val reuse = i > 0 && l.embed == null && l.text.isEmpty() && l.check == null && l.list == null
    val line = if (reuse) i else i + 1
    if (reuse) lines[i] = RichLine.of(embed) else lines.add(line, RichLine.of(embed))
    if (line + 1 > lines.lastIndex || lines[line + 1].embed != null) lines.add(line + 1, RichLine())
    val next = RichDoc(lines)
    return RichChange(RichValue(next, next.lineStart(line + 1)), EditKind.Other, line..line)
}

fun replaceEmbed(value: RichValue, line: Int, embed: Embed, kind: EditKind): RichChange {
    val lines = value.doc.lines.toMutableList()
    lines[line] = RichLine.of(embed)
    return RichChange(value.copy(doc = RichDoc(lines)), kind)
}

/** Takes out the block on [line]; the caret goes to the line that takes its place. */
fun removeEmbed(value: RichValue, line: Int): RichChange {
    val lines = value.doc.lines.toMutableList()
    lines.removeAt(line)
    val next = RichDoc(lines.ifEmpty { listOf(RichLine()) })
    return RichChange(RichValue(next, next.lineStart(line.coerceAtMost(next.lines.lastIndex))), EditKind.Other)
}

/** The caret at the start of the text line after the block on [line], adding that line when there is none. */
fun lineAfterEmbed(value: RichValue, line: Int): RichChange {
    val lines = value.doc.lines
    val doc = if (line + 1 > lines.lastIndex || lines[line + 1].embed != null) {
        RichDoc(lines.toMutableList().apply { add(line + 1, RichLine()) })
    } else {
        value.doc
    }
    return RichChange(RichValue(doc, doc.lineStart(line + 1)), EditKind.Other)
}

/** A finished pen or marker stroke from canvas pixels, kept as width fractions. */
fun strokeFromPixels(tool: StrokeTool, color: InkColor, width: Float, points: List<Float>, canvasWidth: Float): Stroke {
    val w = max(canvasWidth, 1f)
    return Stroke(tool, color, quantize(width), points.map { quantize(it / w) })
}
