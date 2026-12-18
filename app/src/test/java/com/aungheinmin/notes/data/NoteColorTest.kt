package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteColorTest {
    private fun note(color: NoteColor) = Note(body = "x", createdAt = 0, updatedAt = 0, color = color.ordinal)

    @Test
    fun chipsAreTheUsedColorsInPaletteOrderWithoutDefault() {
        val notes = listOf(note(NoteColor.PINK), note(NoteColor.DEFAULT), note(NoteColor.ORANGE), note(NoteColor.PINK))
        assertEquals(listOf(NoteColor.ORANGE, NoteColor.PINK), filterChipColors(notes, null))
    }

    @Test
    fun theSelectedChipStaysAfterItsLastNoteChangesColor() {
        val notes = listOf(note(NoteColor.ORANGE))
        assertEquals(listOf(NoteColor.ORANGE, NoteColor.BLUE), filterChipColors(notes, NoteColor.BLUE))
        assertEquals(listOf(NoteColor.BLUE), filterChipColors(emptyList(), NoteColor.BLUE))
    }

    @Test
    fun anUnknownStoredColorReadsAsDefault() {
        assertEquals(NoteColor.DEFAULT, Note(body = "", createdAt = 0, updatedAt = 0, color = 99).noteColor)
    }
}
