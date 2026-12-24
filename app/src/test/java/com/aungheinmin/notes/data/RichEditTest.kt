package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RichEditTest {
    private fun plain(body: String, start: Int, end: Int = start) = RichValue(RichDoc.fromBody(body), start, end)

    private fun type(value: RichValue, newText: String, caret: Int) = applyTextInput(value, newText, caret, caret)!!

    private val RichChange.body get() = value.doc.body
    private val RichChange.caret get() = value.selectionStart

    @Test
    fun togglingAPlainLineAddsABoxAndKeepsTheCursorOnTheText() {
        val change = toggleChecklist(plain("Trip\nPack", 9))
        assertEquals("Trip\n☐ Pack", change.body)
        assertEquals(9, change.caret)
        assertEquals(1..1, change.lines)
    }

    @Test
    fun togglingAnEmptyNoteStartsAChecklist() {
        assertEquals("☐ ", toggleChecklist(RichValue(RichDoc.EMPTY)).body)
    }

    @Test
    fun togglingASelectionConvertsEveryLineItTouchesAndDropsTypedBullets() {
        val change = toggleChecklist(plain("Trip\nPack\n☑ Book\n- Fuel", 6, 21))
        assertEquals("Trip\n☐ Pack\n☑ Book\n☐ Fuel", change.body)
        assertEquals(6, change.value.selectionStart)
        assertEquals(19, change.value.selectionEnd)
    }

    @Test
    fun togglingAllChecklistLinesTurnsThemBackIntoText() {
        assertEquals("Pack\nBook", toggleChecklist(plain("☐ Pack\n☑ Book", 1, 9)).body)
    }

    @Test
    fun checklistReplacesAList() {
        val value = RichValue(RichDoc(listOf(RichLine("a", list = ListKind.BULLET))))
        assertEquals(listOf(RichLine("a", check = false)), toggleChecklist(value).value.doc.lines)
    }

    @Test
    fun checkingFlipsOnlyTheBox() {
        assertEquals("Trip\n☑ Pack", toggleCheck(RichDoc.fromBody("Trip\n☐ Pack"), 1).body)
        assertEquals("Trip\n☐ Pack", toggleCheck(RichDoc.fromBody("Trip\n☑ Pack"), 1).body)
        assertEquals("Trip", toggleCheck(RichDoc.fromBody("Trip"), 0).body)
    }

    @Test
    fun enterAfterAnItemStartsAnUncheckedOne() {
        val change = type(plain("☑ Book", 4), "Book\n", 5)
        assertEquals("☑ Book\n☐ ", change.body)
        assertEquals(5, change.caret)
        assertEquals(EditKind.Other, change.kind)

        val bullet = type(plain("- a", 3), "- a\n", 4)
        assertEquals("- a\n- ", bullet.body)
        assertEquals(6, bullet.caret)
    }

    @Test
    fun enterInsideAnItemSplitsItIntoTwoItems() {
        val change = type(plain("☐ Pack", 2), "Pa\nck", 3)
        assertEquals("☐ Pa\n☐ ck", change.body)
        assertEquals(3, change.caret)
    }

    @Test
    fun enterOnAnEmptyItemEndsTheList() {
        val change = type(plain("☐ a\n☐ ", 2), "a\n\n", 3)
        assertEquals("☐ a\n", change.body)
        assertEquals(2, change.caret)

        val numbered = RichValue(RichDoc(listOf(RichLine("x"), RichLine("", list = ListKind.NUMBER))), 2)
        assertEquals("x\n", type(numbered, "x\n\n", 3).body)
    }

    @Test
    fun enterContinuesListsQuotesAndIndentsAndOnlyMonospacedStyle() {
        val doc = RichDoc(
            listOf(
                RichLine("One", list = ListKind.NUMBER, quote = true, indent = 1, style = LineStyle.HEADING),
            ),
        )
        val next = type(RichValue(doc, 3), "One\n", 4).value.doc.lines[1]
        assertEquals(RichLine("", list = ListKind.NUMBER, quote = true, indent = 1), next)
        assertEquals("1. One\n2. ", type(RichValue(doc, 3), "One\n", 4).body)

        val mono = RichDoc(listOf(RichLine("a"), RichLine("code", style = LineStyle.MONOSPACED)))
        assertEquals(LineStyle.MONOSPACED, type(RichValue(mono, 6), "a\ncode\n", 7).value.doc.lines[2].style)
    }

    @Test
    fun enterOnAPlainLineJustSplitsIt() {
        val change = type(plain("Trip", 4), "Trip\n", 5)
        assertEquals("Trip\n", change.body)
        assertEquals(5, change.caret)
    }

    @Test
    fun newTextTakesTheMarksOfTheCharacterBeforeIt() {
        val doc = RichDoc(listOf(RichLine("ab", marks = listOf(Marks.BOLD, 0))))
        assertEquals(listOf(Marks.BOLD, Marks.BOLD, 0), type(RichValue(doc, 1), "axb", 2).value.doc.lines[0].marks)

        val atStart = RichDoc(listOf(RichLine("ab", marks = listOf(Marks.ITALIC, Marks.ITALIC))))
        assertEquals(List(3) { Marks.ITALIC }, type(RichValue(atStart, 0), "xab", 1).value.doc.lines[0].marks)
    }

    @Test
    fun typingNextToTheSameLetterUsesTheCaretToPlaceIt() {
        val doc = RichDoc(listOf(RichLine("aa", marks = listOf(Marks.BOLD, 0))))
        val change = type(RichValue(doc, 1), "aaa", 2)
        assertEquals(listOf(Marks.BOLD, Marks.BOLD, 0), change.value.doc.lines[0].marks)
        assertEquals(EditKind.Typing, change.kind)
    }

    @Test
    fun deletingAcrossLinesKeepsTheFirstLinesFormatting() {
        val doc = RichDoc(listOf(RichLine("ab", style = LineStyle.HEADING), RichLine("cd", list = ListKind.BULLET)))
        val change = applyTextInput(RichValue(doc, 1, 4), "ad", 1, 1)!!
        assertEquals(listOf(RichLine("ad", style = LineStyle.HEADING)), change.value.doc.lines)
    }

    @Test
    fun backspaceAtTheStartOfALineTakesOffItsFormattingFirst() {
        val doc = RichDoc(listOf(RichLine("Trip"), RichLine("Pack", list = ListKind.BULLET, indent = 1, quote = true)))
        var value = RichValue(doc, 5)
        val expected = listOf(
            RichLine("Pack", indent = 1, quote = true),
            RichLine("Pack", quote = true),
            RichLine("Pack"),
        )
        for (line in expected) {
            val change = type(value, "TripPack", 4)
            assertEquals(line, change.value.doc.lines[1])
            assertEquals(5, change.caret)
            value = change.value
        }
        val joined = type(value, "TripPack", 4)
        assertEquals("TripPack", joined.body)
        assertEquals(4, joined.caret)
    }

    @Test
    fun backspaceOnAChecklistItemRemovesTheBox() {
        val change = type(plain("Trip\n☐ Pack", 5), "TripPack", 4)
        assertEquals("Trip\nPack", change.body)
        assertEquals(5, change.caret)
    }

    @Test
    fun forwardDeleteAtALineEndJoinsTheLines() {
        val change = applyTextInput(plain("Trip\n☐ Pack", 4), "TripPack", 4, 4)!!
        assertEquals("TripPack", change.body)
    }

    @Test
    fun pastedBoxesBecomeChecklistItems() {
        val change = type(plain("Trip", 4), "Trip\n☐ a\n☑ b", 12)
        assertEquals("Trip\n☐ a\n☑ b", change.body)
        assertEquals("Trip\na\nb", change.value.doc.text)
        assertEquals(8, change.caret)
    }

    @Test
    fun onlyAMovedSelectionIsNoEdit() {
        assertNull(applyTextInput(plain("Trip", 4), "Trip", 1, 1))
    }

    @Test
    fun marksApplyToTheSelectionOrTheWholeLine() {
        val doc = RichDoc.fromBody("Trip\nPack it")
        val selected = toggleMark(RichValue(doc, 5, 9), Marks.BOLD).value.doc.lines[1].marks
        assertEquals(listOf(1, 1, 1, 1, 0, 0, 0), selected)

        val whole = toggleMark(RichValue(doc, 6), Marks.UNDERLINE)
        assertEquals(List(7) { Marks.UNDERLINE }, whole.value.doc.lines[1].marks)
        assertEquals(1..1, whole.lines)
        assertEquals(List(7) { 0 }, toggleMark(whole.value, Marks.UNDERLINE).value.doc.lines[1].marks)
    }

    @Test
    fun aMarkOnlyPartlySetIsTurnedOnForAll() {
        val doc = RichDoc(listOf(RichLine("ab", marks = listOf(Marks.BOLD, 0))))
        assertEquals(0, formatState(RichValue(doc, 0)).marks and Marks.BOLD)
        assertEquals(listOf(Marks.BOLD, Marks.BOLD), toggleMark(RichValue(doc, 0), Marks.BOLD).value.doc.lines[0].marks)
    }

    @Test
    fun choosingTheShownColorAgainClearsIt() {
        val doc = RichDoc(listOf(RichLine("ab", marks = listOf(Marks.BOLD, 0))))
        val blue = applyTextColor(RichValue(doc, 0), 1).value
        assertEquals(listOf(0x11, 0x10), blue.doc.lines[0].marks)
        assertEquals(1, formatState(blue).color)
        assertEquals(listOf(1, 0), applyTextColor(blue, 1).value.doc.lines[0].marks)
        assertEquals(listOf(0x41, 0x40), applyTextColor(blue, 4).value.doc.lines[0].marks)
        assertEquals(listOf(1, 0), applyTextColor(blue, 0).value.doc.lines[0].marks)
    }

    @Test
    fun formatStateReportsMixedValuesAsNull() {
        val doc = RichDoc(
            listOf(
                RichLine("a", marks = listOf(0x10), list = ListKind.BULLET, quote = true),
                RichLine("b", marks = listOf(0x20), style = LineStyle.HEADING, quote = true),
            ),
        )
        val state = formatState(RichValue(doc, 0, 3))
        assertEquals(FormatState(style = null, marks = 0, color = null, list = null, quote = true), state)
        assertEquals(LineStyle.SUBHEADING, formatState(RichValue(doc, 0)).style)
    }

    @Test
    fun lineStylesStoreOnlyWhatDiffersFromTheDefault() {
        val doc = RichDoc.fromBody("Trip\nPack")
        assertEquals(LineStyle.BODY, applyLineStyle(RichValue(doc, 0), LineStyle.BODY).value.doc.lines[0].style)
        assertNull(applyLineStyle(RichValue(doc, 0), LineStyle.SUBHEADING).value.doc.lines[0].style)
        assertEquals(LineStyle.TITLE, applyLineStyle(RichValue(doc, 0), LineStyle.TITLE).value.doc.lines[0].style)
        assertNull(applyLineStyle(RichValue(doc, 6), LineStyle.BODY).value.doc.lines[1].style)
        assertEquals(LineStyle.TITLE, applyLineStyle(RichValue(doc, 6), LineStyle.TITLE).value.doc.lines[1].style)
    }

    @Test
    fun listsReplaceBoxesAndTheSameKindTurnsThemOff() {
        val doc = RichDoc.fromBody("☐ a\nb")
        val numbered = toggleList(RichValue(doc, 0, 3), ListKind.NUMBER).value
        assertEquals("1. a\n2. b", numbered.doc.body)
        assertEquals("• a\n• b", toggleList(numbered, ListKind.BULLET).value.doc.body)
        assertEquals("a\nb", toggleList(numbered, ListKind.NUMBER).value.doc.body)
    }

    @Test
    fun quoteAndIndentToggleAndClamp() {
        val doc = RichDoc.fromBody("a")
        val quoted = toggleQuote(RichValue(doc, 0)).value
        assertEquals(true, quoted.doc.lines[0].quote)
        assertEquals(false, toggleQuote(quoted).value.doc.lines[0].quote)
        var value = RichValue(doc, 0)
        repeat(6) { value = changeIndent(value, 1).value }
        assertEquals(MAX_INDENT, value.doc.lines[0].indent)
        assertEquals(0, changeIndent(RichValue(doc, 0), -1).value.doc.lines[0].indent)
    }

    @Test
    fun appendingReusesAnEmptyLastLineButNeverTheTitle() {
        val reused = appendLine(RichDoc.fromBody("Trip\n"), checklist = true)
        assertEquals("Trip\n☐ ", reused.body)
        assertEquals(5, reused.caret)
        assertEquals(1..1, reused.lines)

        assertEquals("Trip\n☐ a\n☐ ", appendLine(RichDoc.fromBody("Trip\n☐ a"), checklist = true).body)
        assertEquals("\n", appendLine(RichDoc.EMPTY, checklist = false).body)
        assertEquals("Trip\n", appendLine(RichDoc.fromBody("Trip"), checklist = false).body)
    }

    @Test
    fun aSpaceAfterASumTypesItsAnswer() {
        val change = type(plain("Cost 3+4=", 9), "Cost 3+4= ", 10)
        assertEquals("Cost 3+4=7", change.body)
        assertEquals(10, change.caret)
    }

    @Test
    fun aSpaceAfterASumGluedToTextIsJustASpace() {
        assertEquals("abd3+4= ", type(plain("abd3+4=", 7), "abd3+4= ", 8).body)
    }
}
