package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {
    private var now = 0L
    private fun value(text: String, caret: Int = text.length) = RichValue(RichDoc.fromBody(text), caret)

    private fun EditHistory.type(before: RichValue, after: RichValue, kind: EditKind = EditKind.Typing): RichValue {
        record(before, after, kind)
        return after
    }

    @Test
    fun aRunOfTypingIsOneStep() {
        val history = EditHistory(value(""), { now })
        var v = value("")
        for (text in listOf("a", "ab", "abc")) {
            now += 500
            v = history.type(v, value(text))
        }
        assertEquals(value("", 0), history.undo())
        assertFalse(history.canUndo)
        assertEquals(value("abc"), history.redo())
    }

    @Test
    fun aPauseStartsANewStep() {
        val history = EditHistory(value(""), { now })
        var v = history.type(value(""), value("a"))
        now += 2_000
        v = history.type(v, value("ab"))
        assertEquals("a", history.undo()!!.doc.text)
        assertEquals("", history.undo()!!.doc.text)
    }

    @Test
    fun enterAndFormattingAreAlwaysTheirOwnSteps() {
        val history = EditHistory(value(""), { now })
        var v = history.type(value(""), value("a"))
        v = history.type(v, value("a\n"), EditKind.Other)
        v = history.type(v, value("a\nb"))
        assertEquals("a\n", history.undo()!!.doc.text)
        assertEquals("a", history.undo()!!.doc.text)
        assertEquals("", history.undo()!!.doc.text)
        assertNull(history.undo())
    }

    @Test
    fun undoRestoresTheSelectionFromBeforeTheChange() {
        val history = EditHistory(value("abc", 1), { now })
        val bolded = RichValue(RichDoc(listOf(RichLine("abc", marks = listOf(1, 1, 1)))), 3)
        history.record(RichValue(RichDoc.fromBody("abc"), 0, 2), bolded, EditKind.Other)
        val undone = history.undo()!!
        assertEquals(0, undone.selectionStart)
        assertEquals(2, undone.selectionEnd)
        assertEquals(bolded, history.redo())
    }

    @Test
    fun typingAfterAnUndoStartsANewStepAndDropsRedo() {
        val history = EditHistory(value(""), { now })
        var v = history.type(value(""), value("a"))
        v = history.type(v, value("ab"), EditKind.Other)
        v = history.undo()!!
        history.type(v, value("ax"))
        assertFalse(history.canRedo)
        assertEquals("a", history.undo()!!.doc.text)
        assertTrue(history.canUndo)
    }

    @Test
    fun historyIsCapped() {
        val history = EditHistory(value(""), { now }, limit = 3)
        var v = value("")
        for (text in listOf("a", "ab", "abc", "abcd")) v = history.type(v, value(text), EditKind.Other)
        assertEquals("abc", history.undo()!!.doc.text)
        assertEquals("ab", history.undo()!!.doc.text)
        assertNull(history.undo())
    }
}
