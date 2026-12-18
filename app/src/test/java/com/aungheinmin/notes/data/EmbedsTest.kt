package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbedsTest {
    private val o = EMBED_CHAR.toString()
    private val table = TableBlock(listOf(listOf("Item", "Cost"), listOf("Gas", "$62")))
    private val stroke = Stroke(StrokeTool.PEN, InkColor.INK, 0.01f, listOf(0.1f, 0.1f, 0.5f, 0.1f))

    private fun doc(vararg lines: RichLine) = RichDoc(lines.toList())

    @Test
    fun rowsAndColumnsGoAfterTheGivenOne() {
        val t = TableBlock(listOf(listOf("a", "b"), listOf("c", "d")))
        assertEquals(listOf(listOf("a", "b"), listOf("", ""), listOf("c", "d")), t.insertRow(0).rows)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("", "")), t.insertRow(1).rows)
        assertEquals(listOf(listOf("a", "", "b"), listOf("c", "", "d")), t.insertColumn(0).rows)
        assertEquals(listOf(listOf("a", "b", ""), listOf("c", "d", "")), t.insertColumn(1).rows)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "x")), t.withCell(1, 1, "x").rows)
        assertEquals(TableBlock(listOf(listOf("", ""), listOf("", ""))), TableBlock.empty())
    }

    @Test
    fun theBodyShowsTableRowsAndALineForEachDrawing() {
        val d = doc(
            RichLine("Trip"),
            RichLine.of(TableBlock(listOf(listOf(" Item ", "Cost"), listOf("", ""), listOf("Gas", "")))),
            RichLine.of(DrawingBlock(listOf(stroke))),
            RichLine.of(DrawingBlock()),
            RichLine("End"),
        )
        assertEquals("Trip\nItem | Cost\nGas\nDrawing\nEnd", d.body)
        assertEquals("Trip\nItem | Cost\nGas\nDibujo\nEnd", d.plainText("Dibujo"))
        assertEquals("Item | Cost · Gas · Dibujo · End", cardPreview(d.plainText("Dibujo")))
    }

    @Test
    fun atTheEndATableReusesAnEmptyLastLineButNeverTheTitle() {
        val reused = insertEmbed(RichDoc.fromBody("Trip\n"), table, null)
        assertEquals(listOf(null, table, null), reused.value.doc.lines.map { it.embed })
        assertEquals(1..1, reused.lines)
        assertEquals(reused.value.doc.lineStart(2), reused.value.selectionStart)

        val afterTitle = insertEmbed(RichDoc.EMPTY, table, null)
        assertEquals(listOf("", o, ""), afterTitle.value.doc.lines.map { it.text })
    }

    @Test
    fun atTheCaretATableGoesAfterAnyLineWithText() {
        val d = RichDoc.fromBody("Trip\nPack\nGo")
        val change = insertEmbed(d, table, 1)
        assertEquals(listOf("Trip", "Pack", o, "Go"), change.value.doc.lines.map { it.text })
        val beforeAnother = insertEmbed(change.value.doc, DrawingBlock(), 2)
        assertEquals(listOf("Trip", "Pack", o, o, "Go"), beforeAnother.value.doc.lines.map { it.text })
    }

    @Test
    fun removingABlockPutsTheCaretOnTheNextLine() {
        val d = doc(RichLine("A"), RichLine.of(table), RichLine("B"))
        val change = removeEmbed(RichValue(d), 1)
        assertEquals("A\nB", change.value.doc.body)
        assertEquals(2, change.value.selectionStart)
        assertEquals(EditKind.Other, change.kind)
    }

    @Test
    fun leavingATableAddsALineWhenNoneFollows() {
        val d = doc(RichLine("A"), RichLine.of(table))
        val change = lineAfterEmbed(RichValue(d), 1)
        assertEquals(listOf("A", o, ""), change.value.doc.lines.map { it.text })
        assertEquals(4, change.value.selectionStart)
        val followed = doc(RichLine("A"), RichLine.of(table), RichLine("B"))
        assertEquals(followed, lineAfterEmbed(RichValue(followed), 1).value.doc)
    }

    @Test
    fun typingBesideABlockStartsALineOfItsOwn() {
        val value = RichValue(doc(RichLine("A"), RichLine.of(table), RichLine("B")), 3)
        val after = applyTextInput(value, "A\n${o}x\nB", 4, 4)!!
        assertEquals(listOf("A", o, "x", "B"), after.value.doc.lines.map { it.text })
        assertEquals(table, after.value.doc.lines[1].embed)
        assertEquals(5, after.value.selectionStart)

        val before = applyTextInput(RichValue(value.doc, 2), "A\ny$o\nB", 3, 3)!!
        assertEquals(listOf("A", "y", o, "B"), before.value.doc.lines.map { it.text })
        assertEquals(table, before.value.doc.lines[2].embed)
        assertEquals(3, before.value.selectionStart)
    }

    @Test
    fun deletingTheBlockCharacterDropsTheBlock() {
        val value = RichValue(doc(RichLine("A"), RichLine.of(table), RichLine("B")), 3)
        val change = applyTextInput(value, "A\n\nB", 2, 2)!!
        assertEquals(listOf(null, null, null), change.value.doc.lines.map { it.embed })
        assertEquals("A\n\nB", change.value.doc.body)
    }

    @Test
    fun aSelectionAcrossABlockKeepsTheBlocksOutsideIt() {
        val d = doc(RichLine("A"), RichLine.of(table), RichLine("B"), RichLine.of(DrawingBlock(listOf(stroke))), RichLine("C"))
        val change = applyTextInput(RichValue(d, 0, 4), "B\n$o\nC", 0, 0)!!
        assertEquals(listOf("B", o, "C"), change.value.doc.lines.map { it.text })
        assertTrue(change.value.doc.lines[1].embed is DrawingBlock)
    }

    @Test
    fun aPastedBlockCharacterIsDropped() {
        val change = applyTextInput(RichValue(RichDoc.fromBody("A"), 1), "A${o}b", 3, 3)!!
        assertEquals("Ab", change.value.doc.text)
        assertEquals(2, change.value.selectionStart)
        assertEquals(RichDoc.fromBody("x"), RichDoc.fromBody("x$o"))
    }

    @Test
    fun backspaceNeverJoinsTextOntoABlock() {
        val d = doc(RichLine("A"), RichLine.of(table), RichLine("B"))
        val kept = applyTextInput(RichValue(d, 4), "A\n${o}B", 3, 3)!!
        assertEquals(d, kept.value.doc)
        assertEquals(4, kept.value.selectionStart)

        val empty = doc(RichLine("A"), RichLine.of(table), RichLine(""), RichLine("B"))
        val removed = applyTextInput(RichValue(empty, 4), "A\n$o\nB", 3, 3)!!
        assertEquals(d, removed.value.doc)
        assertEquals(4, removed.value.selectionStart)
    }

    @Test
    fun enterBeforeABlockAddsALineAboveIt() {
        val d = doc(RichLine("A"), RichLine.of(table))
        val change = applyTextInput(RichValue(d, 2), "A\n\n$o", 3, 3)!!
        assertEquals(listOf("A", "", o), change.value.doc.lines.map { it.text })
        assertEquals(table, change.value.doc.lines[2].embed)
    }

    @Test
    fun formattingSkipsBlockLines() {
        val d = doc(RichLine("A"), RichLine.of(table), RichLine("B"))
        val all = RichValue(d, 0, d.text.length)
        val checked = toggleChecklist(all).value.doc
        assertNull(checked.lines[1].check)
        assertEquals(false, checked.lines[2].check)
        assertEquals(table, toggleList(all, ListKind.BULLET).value.doc.lines[1].embed)
        assertNull(applyLineStyle(all, LineStyle.HEADING).value.doc.lines[1].style)
    }

    @Test
    fun theEraserTouchesStrokesWithinItsReach() {
        assertTrue(strokeHit(stroke, 0.3f, 0.12f, 0.02f))
        assertFalse(strokeHit(stroke, 0.3f, 0.2f, 0.02f))
        assertTrue(strokeHit(stroke.copy(points = listOf(0.5f, 0.5f)), 0.51f, 0.5f, 0.01f))
    }

    @Test
    fun strokesFromTheCanvasAreFractionsOfItsWidth() {
        val s = strokeFromPixels(StrokeTool.MARKER, InkColor.GREEN, 0.045f, listOf(50f, 100f, 200f, 25f), 400f)
        assertEquals(listOf(0.125f, 0.25f, 0.5f, 0.0625f), s.points)
        assertEquals(0.1235f, quantize(0.12345678f))
    }
}
