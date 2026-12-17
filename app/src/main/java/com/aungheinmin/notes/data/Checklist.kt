package com.aungheinmin.notes.data

/**
 * Checklists live in the note's plain text as a box at the start of a line, so they need no schema and still read
 * as a checklist when a note is shared.
 */
const val UNCHECKED_PREFIX = "☐ "
const val CHECKED_PREFIX = "☑ "
private val BULLET_PREFIXES = listOf("- ", "• ")

data class TextEdit(val text: String, val selectionStart: Int, val selectionEnd: Int = selectionStart)

fun lineStartAt(text: String, index: Int): Int = text.lastIndexOf('\n', index - 1) + 1

fun lineEndAt(text: String, index: Int): Int = text.indexOf('\n', index).let { if (it < 0) text.length else it }

fun isChecklistLine(line: CharSequence): Boolean =
    line.startsWith(UNCHECKED_PREFIX) || line.startsWith(CHECKED_PREFIX)

fun isCheckedLine(line: CharSequence): Boolean = line.startsWith(CHECKED_PREFIX)

private fun listPrefix(line: String): String? =
    (listOf(UNCHECKED_PREFIX, CHECKED_PREFIX) + BULLET_PREFIXES).firstOrNull { line.startsWith(it) }

/**
 * Turns every line the selection touches into a checklist item, or back into plain lines when they all already
 * are. Bullets become boxes rather than gaining a box in front of them.
 */
fun toggleChecklist(edit: TextEdit): TextEdit {
    val text = edit.text
    val from = minOf(edit.selectionStart, edit.selectionEnd)
    val to = maxOf(edit.selectionStart, edit.selectionEnd)
    val start = lineStartAt(text, from)
    val end = lineEndAt(text, to)
    val lines = text.substring(start, end).split('\n')
    val removing = lines.all(::isChecklistLine)

    // Each change replaces `oldLength` characters at `at` with `newPrefix`.
    data class Change(val at: Int, val oldLength: Int, val newPrefix: String)

    val changes = mutableListOf<Change>()
    var lineAt = start
    for (line in lines) {
        val change = when {
            removing -> Change(lineAt, UNCHECKED_PREFIX.length, "")
            isChecklistLine(line) -> null
            else -> Change(lineAt, BULLET_PREFIXES.firstOrNull { line.startsWith(it) }?.length ?: 0, UNCHECKED_PREFIX)
        }
        if (change != null) changes += change
        lineAt += line.length + 1
    }

    val result = StringBuilder(text)
    for (change in changes.asReversed()) {
        result.replace(change.at, change.at + change.oldLength, change.newPrefix)
    }

    fun map(position: Int): Int {
        var shift = 0
        for (change in changes) {
            val oldEnd = change.at + change.oldLength
            when {
                position >= oldEnd -> shift += change.newPrefix.length - change.oldLength
                position > change.at -> return change.at + change.newPrefix.length + shift
                else -> break
            }
        }
        return position + shift
    }

    return TextEdit(result.toString(), map(edit.selectionStart), map(edit.selectionEnd))
}

/** Checks or unchecks the checklist item starting at [lineStart]; returns [text] unchanged if there is none. */
fun toggleCheckAt(text: String, lineStart: Int): String = when {
    text.startsWith(UNCHECKED_PREFIX, lineStart) ->
        text.replaceRange(lineStart, lineStart + UNCHECKED_PREFIX.length, CHECKED_PREFIX)
    text.startsWith(CHECKED_PREFIX, lineStart) ->
        text.replaceRange(lineStart, lineStart + CHECKED_PREFIX.length, UNCHECKED_PREFIX)
    else -> text
}

/**
 * Called when the text changes from [old] to [new]. If the change is a newline typed at the end of or inside a
 * list item, starts the next item, or ends the list when the item was empty. Returns null when nothing applies.
 */
fun continueList(old: String, new: TextEdit): TextEdit? {
    val cursor = new.selectionStart
    if (new.selectionEnd != cursor || cursor == 0) return null
    val text = new.text
    if (text.length != old.length + 1 || text[cursor - 1] != '\n') return null
    if (!text.regionMatches(0, old, 0, cursor - 1) || !text.regionMatches(cursor, old, cursor - 1, old.length - cursor + 1)) {
        return null
    }

    val start = lineStartAt(text, cursor - 1)
    val line = text.substring(start, cursor - 1)
    val prefix = listPrefix(line) ?: return null
    return if (line == prefix) {
        TextEdit(text.removeRange(start, cursor), start)
    } else {
        val next = if (prefix == CHECKED_PREFIX) UNCHECKED_PREFIX else prefix
        TextEdit(text.substring(0, cursor) + next + text.substring(cursor), cursor + next.length)
    }
}
