package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedTextTest {
    @Test
    fun aPagesTitleGoesAboveItsAddress() {
        assertEquals("Easy noodle soup\nhttps://example.com/soup", sharedNoteBody("Easy noodle soup", "https://example.com/soup"))
    }

    @Test
    fun aTitleTheTextAlreadyStartsWithIsNotRepeated() {
        assertEquals("Groceries\nEggs", sharedNoteBody("Groceries", "Groceries\nEggs"))
        assertEquals("“Easy noodle soup” https://example.com", sharedNoteBody("Easy noodle soup", "“Easy noodle soup” https://example.com"))
    }

    @Test
    fun textAloneIsKeptAsItIs() {
        assertEquals("See you at 6\nBring the cake", sharedNoteBody(null, "  See you at 6\r\nBring the cake\n"))
        assertEquals("Only a title", sharedNoteBody("Only a\ntitle", ""))
    }

    @Test
    fun nothingSharedMakesNoNote() {
        assertNull(sharedNoteBody(null, null))
        assertNull(sharedNoteBody(" ", "\n"))
    }
}
