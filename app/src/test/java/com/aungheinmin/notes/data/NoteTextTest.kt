package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteTextTest {
    @Test
    fun titleIsTheFirstNonBlankLine() {
        assertEquals("Groceries", noteTitle("\n  Groceries  \nMilk"))
        assertNull(noteTitle(" \n\t\n"))
    }

    @Test
    fun previewSkipsBlankLinesAfterTheTitle() {
        assertEquals("Milk", notePreview("Groceries\n\n  Milk\nEggs"))
        assertNull(notePreview("Groceries\n \n"))
    }

    @Test
    fun likePatternEscapesWildcards() {
        assertEquals("50\\%", likePattern(" 50% "))
        assertEquals("a\\_b", likePattern("a_b"))
        assertEquals("c:\\\\x", likePattern("c:\\x"))
    }
}
