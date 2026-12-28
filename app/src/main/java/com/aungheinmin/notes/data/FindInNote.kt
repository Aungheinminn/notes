package com.aungheinmin.notes.data

/** Somewhere in a note that matches what is being looked for. */
sealed interface FindHit {
    /** Part of the doc's text, as offsets into [RichDoc.text]. */
    data class Text(val range: IntRange) : FindHit

    /** A table cell, counted once however often it matches; [embed] is the table's ordinal among the doc's embeds. */
    data class Cell(val embed: Int, val row: Int, val column: Int) : FindHit
}

/** Every match for [query] from the top of the note down, ignoring case. */
fun RichDoc.find(query: String): List<FindHit> {
    if (query.isBlank()) return emptyList()
    var embed = -1
    return lines.flatMapIndexed { i, line ->
        if (line.embed != null) embed++
        when (val block = line.embed) {
            null -> matchRanges(line.text, query).map { FindHit.Text(lineStart(i) + it.first..lineStart(i) + it.last) }
            is TableBlock -> block.rows.flatMapIndexed { r, row ->
                row.indices.filter { row[it].contains(query.trim(), ignoreCase = true) }.map { FindHit.Cell(embed, r, it) }
            }
            is DrawingBlock -> emptyList()
        }
    }
}
