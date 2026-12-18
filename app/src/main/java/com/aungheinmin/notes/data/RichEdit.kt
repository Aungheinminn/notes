package com.aungheinmin.notes.data

import kotlin.math.max
import kotlin.math.min

/** A doc with a selection in [RichDoc.text] offsets. */
data class RichValue(val doc: RichDoc, val selectionStart: Int = 0, val selectionEnd: Int = selectionStart) {
    val selectionMin: Int get() = min(selectionStart, selectionEnd)
    val selectionMax: Int get() = max(selectionStart, selectionEnd)
    val collapsed: Boolean get() = selectionStart == selectionEnd

    fun withSelection(start: Int, end: Int = start): RichValue {
        val n = doc.text.length
        return copy(selectionStart = start.coerceIn(0, n), selectionEnd = end.coerceIn(0, n))
    }
}

/** [Typing] runs coalesce into one undo step; every [Other] edit is a step of its own. */
enum class EditKind { Typing, Other }

/** [lines] are the lines to highlight briefly, or null when the change needs no highlight. */
data class RichChange(val value: RichValue, val kind: EditKind, val lines: IntRange? = null)

private val LITERAL_BULLET = Regex("^(- |• )")

private fun RichDoc.replaceLines(from: Int, to: Int, with: List<RichLine>): RichDoc =
    RichDoc(lines.subList(0, from) + with + lines.subList(to + 1, lines.size))

private fun RichDoc.replaceLine(i: Int, line: RichLine): RichDoc = replaceLines(i, i, listOf(line))

/**
 * Replaces [from] until [to] in the doc's text with [inserted], so the result's text is exactly the edited text.
 * The first line keeps its formatting, lines the insert starts are plain, and new characters take the marks of
 * the character before them. Returns the new doc and the offset just after the insert.
 */
fun replaceText(doc: RichDoc, from: Int, to: Int, inserted: String): Pair<RichDoc, Int> {
    val a = doc.lineAt(from)
    val b = doc.lineAt(to)
    val first = doc.lines[a].copy(embed = null)
    val last = doc.lines[b]
    val ca = from - doc.lineStart(a)
    val cb = to - doc.lineStart(b)
    val headMarks = first.marks.subList(0, ca)
    val tailMarks = last.marks.subList(cb, last.marks.size)
    val inherit = headMarks.lastOrNull() ?: tailMarks.firstOrNull() ?: 0

    val out = inserted.split('\n').mapIndexed { i, piece ->
        val marks = List(piece.length) { inherit }
        if (i == 0) first.withText(first.text.substring(0, ca) + piece, headMarks + marks) else RichLine(piece, marks)
    }.toMutableList()
    val end = out.last()
    out[out.lastIndex] = end.withText(end.text + last.text.substring(cb), end.marks + tailMarks)
    val result = doc.replaceLines(a, b, out)
    return result to from + inserted.length
}

/**
 * Turns the text field's new text into a doc edit. Enter and Backspace at the start of a line are handled as
 * list commands, and any other change keeps the formatting around it. Returns null when only the selection moved.
 */
fun applyTextInput(old: RichValue, newText: String, selectionStart: Int, selectionEnd: Int): RichChange? {
    val oldText = old.doc.text
    if (newText == oldText) return null

    var p = 0
    val most = min(oldText.length, newText.length)
    while (p < most && oldText[p] == newText[p]) p++
    // Typing a letter next to the same letter matches either way; the selections say which side it went.
    p = min(p, min(old.selectionMin, min(selectionStart, selectionEnd)))
    var s = 0
    while (s < oldText.length - p && s < newText.length - p &&
        oldText[oldText.length - 1 - s] == newText[newText.length - 1 - s]
    ) s++
    val removedEnd = oldText.length - s
    val typed = newText.substring(p, newText.length - s)
    // Only the editor makes tables and drawings; a pasted placeholder character is dropped.
    val inserted = typed.filter { it != EMBED_CHAR }
    val cut = typed.length - inserted.length
    fun keep(offset: Int) = if (offset <= p) offset else max(p, offset - cut)
    val embeds = old.doc.embedsOutside(p, removedEnd)

    if (removedEnd == p && old.collapsed && old.selectionStart == p) {
        val i = old.doc.lineAt(p)
        val line = old.doc.lines[i]
        val answer = if (line.embed == null) calcCompletion(line.text, p - old.doc.lineStart(i), inserted) else null
        if (answer != null) {
            val (doc, at) = replaceText(old.doc, p, p, answer)
            return RichChange(RichValue(doc, at), EditKind.Other).placing(embeds)
        }
    }

    if (inserted == "\n") {
        val (doc, at) = replaceText(old.doc, p, removedEnd, "")
        return enter(doc, at).placing(embeds)
    }
    if (inserted.isEmpty() && removedEnd == p + 1 && oldText[p] == '\n' &&
        old.collapsed && old.selectionStart == p + 1
    ) {
        return backspaceAtLineStart(old.doc, old.doc.lineAt(p + 1)).placing(embeds)
    }

    val (doc, _) = replaceText(old.doc, p, removedEnd, inserted)
    val kind = if ('\n' in inserted) EditKind.Other else EditKind.Typing
    return convertTypedBoxes(RichValue(doc).withSelection(keep(selectionStart), keep(selectionEnd)), kind).placing(embeds)
}

/** Maps an offset across an edit that only took [removed] characters off the start of each line. */
private fun mapOffset(old: RichDoc, new: RichDoc, removed: IntArray, offset: Int): Int {
    val i = old.lineAt(offset)
    return new.lineStart(i) + max(0, offset - old.lineStart(i) - removed[i])
}

private fun RichValue.stripped(lines: List<RichLine>, removed: IntArray): RichValue {
    val next = RichDoc(lines)
    return RichValue(next, mapOffset(doc, next, removed, selectionStart), mapOffset(doc, next, removed, selectionEnd))
}

/** A box typed or pasted at the start of a plain line makes it a checklist item. */
private fun convertTypedBoxes(value: RichValue, kind: EditKind): RichChange {
    val removed = IntArray(value.doc.lines.size)
    val lines = value.doc.lines.mapIndexed { i, line ->
        val plain = RichDoc.lineFromPlain(line.text)
        if (line.check != null || line.list != null || plain.check == null) return@mapIndexed line
        removed[i] = line.text.length - plain.text.length
        line.copy(text = plain.text, marks = line.marks.drop(removed[i]), check = plain.check)
    }
    if (removed.all { it == 0 }) return RichChange(value, kind)
    return RichChange(value.stripped(lines, removed), EditKind.Other)
}

/**
 * Enter at [at]: splits the line, continuing a checklist, list, quote or indent on the new line. Enter at the
 * start of a list or checklist item ends the list there instead.
 */
fun enter(doc: RichDoc, at: Int): RichChange {
    val i = doc.lineAt(at)
    val line = doc.lines[i]
    val col = at - doc.lineStart(i)
    val before = line.text.substring(0, col)
    val after = line.text.substring(col)
    val beforeMarks = line.marks.subList(0, col)
    val afterMarks = line.marks.subList(col, line.marks.size)
    var next = RichLine(
        text = after,
        marks = afterMarks,
        style = if (line.style == LineStyle.MONOSPACED) LineStyle.MONOSPACED else null,
        quote = line.quote,
        indent = line.indent,
    )

    if (line.check != null || line.list != null) {
        if (before.isEmpty()) {
            val ended = doc.replaceLine(i, line.copy(check = null, list = null))
            return RichChange(RichValue(ended, at), EditKind.Other)
        }
        next = next.copy(check = line.check?.let { false }, list = line.list)
        val split = doc.replaceLines(i, i, listOf(line.withText(before, beforeMarks), next))
        return RichChange(RichValue(split, split.lineStart(i + 1)), EditKind.Other)
    }

    val bullet = LITERAL_BULLET.find(line.text)?.value?.takeIf { line.embed == null }
    if (bullet != null && col >= bullet.length) {
        if (before == bullet) {
            val ended = doc.replaceLine(i, line.withText(after, afterMarks))
            return RichChange(RichValue(ended, doc.lineStart(i)), EditKind.Other)
        }
        next = next.withText(bullet + after, List(bullet.length) { 0 } + afterMarks)
        val split = doc.replaceLines(i, i, listOf(line.withText(before, beforeMarks), next))
        return RichChange(RichValue(split, split.lineStart(i + 1) + bullet.length), EditKind.Other)
    }

    val split = doc.replaceLines(i, i, listOf(line.withText(before, beforeMarks), next))
    return RichChange(RichValue(split, split.lineStart(i + 1)), EditKind.Other)
}

/**
 * Backspace with the caret at the start of line [i]: it takes off the box, then the list, one indent, the
 * quote, and only then joins the line onto the one before.
 */
fun backspaceAtLineStart(doc: RichDoc, i: Int): RichChange {
    val line = doc.lines[i]
    val start = doc.lineStart(i)
    val stripped = when {
        line.check != null -> line.copy(check = null)
        line.list != null -> line.copy(list = null)
        line.indent > 0 -> line.copy(indent = line.indent - 1)
        line.quote -> line.copy(quote = false)
        else -> null
    }
    if (stripped != null) return RichChange(RichValue(doc.replaceLine(i, stripped), start), EditKind.Other)
    if (i == 0) return RichChange(RichValue(doc, 0), EditKind.Other)
    val prev = doc.lines[i - 1]
    // Text never joins a table or drawing. Backspace only takes away an empty line beside one.
    if (line.embed != null) {
        if (i - 1 == 0 || prev.embed != null || prev.text.isNotEmpty()) return RichChange(RichValue(doc, start), EditKind.Other)
        val result = doc.replaceLines(i - 1, i, listOf(line))
        return RichChange(RichValue(result, result.lineStart(i - 1)), EditKind.Other)
    }
    if (prev.embed != null) {
        if (line.text.isNotEmpty() || i == doc.lines.lastIndex) return RichChange(RichValue(doc, start), EditKind.Other)
        val result = doc.replaceLines(i, i, emptyList())
        return RichChange(RichValue(result, start), EditKind.Other)
    }
    val joined = prev.withText(prev.text + line.text, prev.marks + line.marks)
    val result = doc.replaceLines(i - 1, i, listOf(joined))
    return RichChange(RichValue(result, start - 1), EditKind.Other)
}

/** The lines a selection touches, each with the columns it covers: the whole line when nothing is selected. */
data class LineRange(val line: Int, val from: Int, val to: Int)

fun selectedRanges(value: RichValue): List<LineRange> {
    val doc = value.doc
    val a = doc.lineAt(value.selectionMin)
    val b = doc.lineAt(value.selectionMax)
    return (a..b).map { i ->
        val len = doc.lines[i].text.length
        if (value.collapsed) {
            LineRange(i, 0, len)
        } else {
            LineRange(
                i,
                if (i == a) value.selectionMin - doc.lineStart(i) else 0,
                if (i == b) value.selectionMax - doc.lineStart(i) else len,
            )
        }
    }
}

private fun RichValue.mapLines(ranges: List<LineRange>, change: (Int, RichLine, LineRange) -> RichLine): RichChange {
    val lines = doc.lines.toMutableList()
    for (r in ranges) if (lines[r.line].embed == null) lines[r.line] = change(r.line, lines[r.line], r)
    val next = copy(doc = RichDoc(lines))
    return RichChange(next, EditKind.Other, ranges.first().line..ranges.last().line)
}

/**
 * Makes every selected line a checklist item, or plain again when they all already are. A typed bullet becomes
 * the box rather than staying after it.
 */
fun toggleChecklist(value: RichValue): RichChange {
    val ranges = selectedRanges(value)
    val doc = value.doc
    val removing = ranges.all { doc.lines[it.line].check != null || doc.lines[it.line].embed != null }
    val removed = IntArray(doc.lines.size)
    val lines = doc.lines.toMutableList()
    for (r in ranges) {
        val line = lines[r.line]
        lines[r.line] = when {
            line.embed != null -> line
            removing -> line.copy(check = null)
            line.check != null -> line
            else -> {
                removed[r.line] = LITERAL_BULLET.find(line.text)?.value?.length ?: 0
                line.copy(
                    text = line.text.substring(removed[r.line]),
                    marks = line.marks.drop(removed[r.line]),
                    check = false,
                    list = null,
                )
            }
        }
    }
    return RichChange(value.stripped(lines, removed), EditKind.Other, ranges.first().line..ranges.last().line)
}

fun toggleCheck(doc: RichDoc, line: Int): RichDoc {
    val l = doc.lines[line]
    return if (l.check == null) doc else doc.replaceLine(line, l.copy(check = !l.check))
}

/** What the format panel lights up under the caret or selection; null means the lines differ. */
data class FormatState(
    val style: LineStyle?,
    val marks: Int,
    val color: Int?,
    val list: ListKind?,
    val quote: Boolean,
)

fun formatState(value: RichValue): FormatState {
    val ranges = selectedRanges(value)
    val doc = value.doc
    val codes = ranges.flatMap { doc.lines[it.line].marks.subList(it.from, it.to) }
    val marks = if (codes.isEmpty()) 0 else codes.fold(Marks.STYLE_BITS) { acc, c -> acc and c }
    val colors = codes.map(Marks::color).toSet()
    fun <T> same(f: (Int) -> T): T? = ranges.map { f(it.line) }.distinct().singleOrNull()
    return FormatState(
        style = same(doc::effectiveStyle),
        marks = marks,
        color = when (colors.size) {
            0 -> 0
            1 -> colors.first()
            else -> null
        },
        list = same { doc.lines[it].list },
        quote = ranges.all { doc.lines[it.line].quote },
    )
}

fun applyLineStyle(value: RichValue, style: LineStyle): RichChange =
    value.mapLines(selectedRanges(value)) { i, line, _ ->
        val default = if (i == 0) LineStyle.TITLE else LineStyle.BODY
        line.copy(style = if (style == default) null else style)
    }

fun toggleMark(value: RichValue, bit: Int): RichChange {
    val on = formatState(value).marks and bit == 0
    return value.mapLines(selectedRanges(value)) { _, line, r ->
        line.copy(marks = line.marks.mapIndexed { j, c -> if (j in r.from until r.to) (if (on) c or bit else c and bit.inv()) else c })
    }
}

/** Choosing the color already shown clears it, as does 0. */
fun applyTextColor(value: RichValue, color: Int): RichChange {
    val target = if (color != 0 && formatState(value).color == color) 0 else color
    return value.mapLines(selectedRanges(value)) { _, line, r ->
        line.copy(marks = line.marks.mapIndexed { j, c -> if (j in r.from until r.to) Marks.withColor(c, target) else c })
    }
}

fun toggleList(value: RichValue, kind: ListKind): RichChange {
    val off = formatState(value).list == kind
    return value.mapLines(selectedRanges(value)) { _, line, _ ->
        if (off) line.copy(list = null) else line.copy(list = kind, check = null)
    }
}

fun toggleQuote(value: RichValue): RichChange {
    val off = formatState(value).quote
    return value.mapLines(selectedRanges(value)) { _, line, _ -> line.copy(quote = !off) }
}

fun changeIndent(value: RichValue, delta: Int): RichChange =
    value.mapLines(selectedRanges(value)) { _, line, _ -> line.copy(indent = (line.indent + delta).coerceIn(0, MAX_INDENT)) }

/**
 * For a tool used while not editing: puts the caret on an empty line at the end, reusing an empty last line
 * (never the title), and makes it a checklist item when [checklist].
 */
fun appendLine(doc: RichDoc, checklist: Boolean): RichChange {
    val last = doc.lines.lastIndex
    val l = doc.lines[last]
    val reuse = last > 0 && l.text.isEmpty() && l.check == null && l.list == null
    val lines = doc.lines.toMutableList()
    if (!reuse) lines += RichLine()
    val i = lines.lastIndex
    if (checklist) lines[i] = lines[i].copy(check = false)
    val next = RichDoc(lines)
    val kind = if (next == doc) EditKind.Typing else EditKind.Other
    return RichChange(RichValue(next, next.lineStart(i)), kind, i..i)
}
