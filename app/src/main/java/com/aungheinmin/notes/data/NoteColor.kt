package com.aungheinmin.notes.data

/** Stored by ordinal, so only ever add to the end. */
enum class NoteColor { DEFAULT, RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK, GRAY }

val Note.noteColor: NoteColor
    get() = NoteColor.entries.getOrElse(color) { NoteColor.DEFAULT }

/** The colors offered as filter chips after "All colors": every color but Default, in palette order. */
val filterChipColors: List<NoteColor> = NoteColor.entries.filter { it != NoteColor.DEFAULT }

data class ColorCount(val color: Int, val count: Int)
