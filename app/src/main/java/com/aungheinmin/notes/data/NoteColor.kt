package com.aungheinmin.notes.data

/** Stored by ordinal, so only ever add to the end. */
enum class NoteColor { DEFAULT, RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK, GRAY }

val Note.noteColor: NoteColor
    get() = NoteColor.entries.getOrElse(color) { NoteColor.DEFAULT }

/**
 * The colors to offer as filter chips after "All colors": those [notes] use, in palette order. [selected] stays
 * even once no note has it, so the chip the user is on doesn't vanish under them.
 */
fun filterChipColors(notes: List<Note>, selected: NoteColor?): List<NoteColor> {
    val used = notes.mapTo(mutableSetOf()) { it.noteColor }
    return NoteColor.entries.filter { it != NoteColor.DEFAULT && (it == selected || it in used) }
}

data class ColorCount(val color: Int, val count: Int)
