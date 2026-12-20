package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteColorTest {
    @Test
    fun chipsAreEveryColorButDefaultInPaletteOrder() {
        assertEquals(NoteColor.entries.drop(1), filterChipColors)
    }

    @Test
    fun anUnknownStoredColorReadsAsDefault() {
        assertEquals(NoteColor.DEFAULT, Note(body = "", createdAt = 0, updatedAt = 0, color = 99).noteColor)
    }
}
