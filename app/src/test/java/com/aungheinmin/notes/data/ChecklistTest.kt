package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChecklistTest {
    @Test
    fun togglingAPlainLineAddsABoxAndKeepsTheCursorOnTheText() {
        assertEquals(TextEdit("Trip\n☐ Pack", 11), toggleChecklist(TextEdit("Trip\nPack", 9)))
    }

    @Test
    fun togglingAnEmptyNoteStartsAChecklist() {
        assertEquals(TextEdit("☐ ", 2), toggleChecklist(TextEdit("", 0)))
    }

    @Test
    fun togglingASelectionConvertsEveryLineItTouches() {
        val result = toggleChecklist(TextEdit("Trip\nPack\n☑ Book\n- Fuel", 6, 20))
        assertEquals("Trip\n☐ Pack\n☑ Book\n☐ Fuel", result.text)
        assertEquals(8, result.selectionStart)
        assertEquals(22, result.selectionEnd)
    }

    @Test
    fun togglingAllChecklistLinesTurnsThemBackIntoText() {
        assertEquals(TextEdit("Pack\nBook", 0, 9), toggleChecklist(TextEdit("☐ Pack\n☑ Book", 1, 13)))
    }

    @Test
    fun checkingFlipsOnlyTheBox() {
        assertEquals("Trip\n☑ Pack", toggleCheckAt("Trip\n☐ Pack", 5))
        assertEquals("Trip\n☐ Pack", toggleCheckAt("Trip\n☑ Pack", 5))
        assertEquals("Trip", toggleCheckAt("Trip", 0))
    }

    @Test
    fun enterAfterAnItemStartsAnUncheckedOne() {
        assertEquals(TextEdit("☑ Book\n☐ ", 9), continueList("☑ Book", TextEdit("☑ Book\n", 7)))
        assertEquals(TextEdit("- a\n- ", 6), continueList("- a", TextEdit("- a\n", 4)))
    }

    @Test
    fun enterInsideAnItemSplitsItIntoTwoItems() {
        assertEquals(TextEdit("☐ Pa\n☐ ck", 7), continueList("☐ Pack", TextEdit("☐ Pa\nck", 5)))
    }

    @Test
    fun enterOnAnEmptyItemEndsTheList() {
        assertEquals(TextEdit("☐ a\n", 4), continueList("☐ a\n☐ ", TextEdit("☐ a\n☐ \n", 7)))
    }

    @Test
    fun otherEditsAreLeftAlone() {
        assertNull(continueList("Trip", TextEdit("Trip\n", 5)))
        assertNull(continueList("☐ a", TextEdit("☐ ab", 4)))
        assertNull(continueList("☐ a", TextEdit("☐ a\n\n", 5)))
    }
}
