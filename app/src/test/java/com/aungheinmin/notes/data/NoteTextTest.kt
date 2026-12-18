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

    @Test
    fun cardPreviewJoinsTheLinesAfterTheTitleWithoutChecklistBoxes() {
        assertEquals("Milk · Eggs · Bread", cardPreview("Groceries\n\n☐ Milk\n☑ Eggs\n  Bread  "))
        assertNull(cardPreview("Groceries\n \n"))
        assertNull(cardPreview(""))
    }

    @Test
    fun cardPreviewStartsAtTheMatchingLineWhenTheMatchIsFurtherDown() {
        val body = "Travel plan\nFlights done\nPack bags\nBook the beach day"
        assertEquals("Book the beach day", cardPreview(body, "BEACH"))
        assertEquals("Flights done · Pack bags · Book the beach day", cardPreview(body, "travel"))
        assertEquals("Flights done · Pack bags · Book the beach day", cardPreview(body, "flights"))
        assertEquals("Flights done · Pack bags · Book the beach day", cardPreview(body, "missing"))
    }

    @Test
    fun matchRangesFindsEveryMatchIgnoringCase() {
        assertEquals(listOf(0..3, 7..10), matchRanges("Book a booking", " book "))
        assertEquals(emptyList<IntRange>(), matchRanges("Book", "  "))
        assertEquals(listOf(0..1, 2..3), matchRanges("aaaa", "aa"))
    }
}
