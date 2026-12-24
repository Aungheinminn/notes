package com.aungheinmin.notes.data

/**
 * Checklist items keep their box in the note's plain text, so a shared or searched note still reads as a
 * checklist.
 */
const val UNCHECKED_PREFIX = "☐ "
const val CHECKED_PREFIX = "☑ "

enum class LineStyle(val key: String) {
    TITLE("title"),
    HEADING("heading"),
    SUBHEADING("subheading"),
    BODY("body"),
    MONOSPACED("mono"),
}

/** The first line is still the note's title in lists; it just isn't drawn at the largest size unless asked. */
fun defaultStyle(line: Int): LineStyle = if (line == 0) LineStyle.SUBHEADING else LineStyle.BODY

enum class ListKind(val key: String, val marker: String) {
    BULLET("bullet", "•"),
    DASH("dash", "–"),
    NUMBER("number", ""),
}

/**
 * Each character carries one packed code: the low four bits are [BOLD], [ITALIC], [UNDERLINE] and [STRIKE], the
 * bits above them the text color: 0 is the default color, 1 to [TEXT_COLORS] - 1 a palette color, and a value with
 * [CUSTOM_COLOR] set a picked RGB color in its low 24 bits. Packing them means splitting, joining and typing carry a
 * color the same way they carry bold.
 */
object Marks {
    const val BOLD = 1
    const val ITALIC = 2
    const val UNDERLINE = 4
    const val STRIKE = 8
    const val STYLE_BITS = 0xF
    const val COLOR_SHIFT = 4

    /** Default, blue, mint, orange, pink and purple. Purple left the format panel, but older notes still use it. */
    const val TEXT_COLORS = 6
    const val CUSTOM_COLOR = 1 shl 24

    fun customColor(rgb: Int): Int = CUSTOM_COLOR or (rgb and 0xFFFFFF)
    fun isCustom(color: Int): Boolean = color and CUSTOM_COLOR != 0

    /** A color read from a doc: a custom color keeps its RGB, a palette index is clamped to the palette. */
    fun validColor(color: Int): Int = if (color > 0 && isCustom(color)) customColor(color) else color.coerceIn(0, TEXT_COLORS - 1)

    fun color(code: Int): Int = code ushr COLOR_SHIFT
    fun withColor(code: Int, color: Int): Int = (code and STYLE_BITS) or (color shl COLOR_SHIFT)
}

const val MAX_INDENT = 4

/**
 * One line of a note. [style] null means the default for its position: Subheading for the first line, Body after
 * it.
 * [check] null means the line is not a checklist item; a line is never both a checklist item and in a list.
 * A line with an [embed] holds a table or drawing; its text is just [EMBED_CHAR] and it has no other formatting.
 */
data class RichLine(
    val text: String = "",
    val marks: List<Int> = List(text.length) { 0 },
    val style: LineStyle? = null,
    val list: ListKind? = null,
    val check: Boolean? = null,
    val quote: Boolean = false,
    val indent: Int = 0,
    val embed: Embed? = null,
) {
    init {
        require(marks.size == text.length) { "marks must cover the text" }
        require('\n' !in text)
    }

    /** Everything the plain body can't hold. Checklist state isn't here because the body keeps it. */
    val hasFormatting: Boolean
        get() = embed != null || style != null || list != null || quote || indent > 0 || marks.any { it != 0 }

    fun withText(text: String, marks: List<Int>): RichLine = copy(text = text, marks = marks)

    companion object {
        fun of(embed: Embed): RichLine = RichLine(EMBED_CHAR.toString(), embed = embed)
    }
}

data class RichDoc(val lines: List<RichLine>) {
    init {
        require(lines.isNotEmpty())
    }

    /** What the text field edits: every line's text, without list markers or boxes. */
    val text: String = lines.joinToString("\n") { it.text }

    private val starts: IntArray = IntArray(lines.size).also {
        var at = 0
        lines.forEachIndexed { i, line ->
            it[i] = at
            at += line.text.length + 1
        }
    }

    fun lineStart(line: Int): Int = starts[line]
    fun lineEnd(line: Int): Int = starts[line] + lines[line].text.length

    /** The line holding [offset] in [text]; an offset on a line break belongs to the line it ends. */
    fun lineAt(offset: Int): Int {
        val i = starts.binarySearch(offset)
        return if (i >= 0) i else -i - 2
    }

    fun effectiveStyle(line: Int): LineStyle =
        lines[line].style ?: defaultStyle(line)

    /** The number shown before each numbered item, or 0. Any other line restarts the count. */
    fun listNumbers(): IntArray {
        var n = 0
        return IntArray(lines.size) { i ->
            if (lines[i].list == ListKind.NUMBER) ++n else { n = 0; 0 }
        }
    }

    fun marker(line: Int, numbers: IntArray = listNumbers()): String? = when (val kind = lines[line].list) {
        null -> null
        ListKind.NUMBER -> "${numbers[line]}."
        else -> kind.marker
    }

    /**
     * The plain text stored in the body column, with boxes and list markers, for search, titles and sharing. A table
     * gives a line per row with its cells, and a drawing a line of [drawingLabel].
     */
    fun plainText(drawingLabel: String): String {
        val numbers = listNumbers()
        return lines.indices.flatMap { i ->
            val line = lines[i]
            when (val embed = line.embed) {
                is TableBlock -> embed.plainLines
                is DrawingBlock -> if (embed.strokes.isEmpty()) emptyList() else listOf(drawingLabel)
                null -> {
                    val box = when (line.check) {
                        true -> CHECKED_PREFIX
                        false -> UNCHECKED_PREFIX
                        null -> ""
                    }
                    val marker = marker(i, numbers)?.let { "$it " }.orEmpty()
                    listOf(box + marker + line.text)
                }
            }
        }.joinToString("\n")
    }

    /** [plainText] with the English label, for tests and code without resources. */
    val body: String get() = plainText(DEFAULT_DRAWING_LABEL)

    /** The lines holding a table or drawing, in order; an embed's position in this list is its ordinal. */
    val embedLines: List<Int> get() = lines.indices.filter { lines[it].embed != null }

    /** Whether anything needs the doc column; a note of plain lines and checklists is stored as body alone. */
    val isRich: Boolean get() = lines.any { it.hasFormatting }

    companion object {
        val EMPTY = RichDoc(listOf(RichLine()))

        /** Reads a plain note: boxes at the start of a line become checklist items and the rest stays text. */
        fun fromBody(body: String): RichDoc =
            RichDoc(body.replace(EMBED_CHAR.toString(), "").split('\n').map(::lineFromPlain))

        internal fun lineFromPlain(text: String): RichLine = when {
            text.startsWith(UNCHECKED_PREFIX) -> RichLine(text.substring(UNCHECKED_PREFIX.length), check = false)
            text.startsWith(CHECKED_PREFIX) -> RichLine(text.substring(CHECKED_PREFIX.length), check = true)
            else -> RichLine(text)
        }
    }
}
