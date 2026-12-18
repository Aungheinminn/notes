package com.aungheinmin.notes.data

/** Stored by ordinal, so only ever add to the end. */
enum class NoteColor { DEFAULT, RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK, GRAY }

val Note.noteColor: NoteColor
    get() = NoteColor.entries.getOrElse(color) { NoteColor.DEFAULT }
