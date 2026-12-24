package com.aungheinmin.notes.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichDocTest {
    @Test
    fun theBodyHoldsBoxesAndListMarkers() {
        val doc = RichDoc(
            listOf(
                RichLine("Trip"),
                RichLine("Pack", check = false),
                RichLine("Book", check = true),
                RichLine("One", list = ListKind.NUMBER),
                RichLine("Two", list = ListKind.NUMBER),
                RichLine("Dot", list = ListKind.BULLET),
                RichLine("Again", list = ListKind.NUMBER),
                RichLine("Dash", list = ListKind.DASH, quote = true),
            ),
        )
        assertEquals("Trip\n☐ Pack\n☑ Book\n1. One\n2. Two\n• Dot\n1. Again\n– Dash", doc.body)
        assertEquals("Trip\nPack\nBook\nOne\nTwo\nDot\nAgain\nDash", doc.text)
        assertArrayEquals(intArrayOf(0, 0, 0, 1, 2, 0, 1, 0), doc.listNumbers())
    }

    @Test
    fun plainBodiesReadBoxesAsChecklistItems() {
        val doc = RichDoc.fromBody("Trip\n☐ Pack\n☑ Book\n- Fuel")
        assertEquals(listOf(null, false, true, null), doc.lines.map { it.check })
        assertEquals("Trip\nPack\nBook\n- Fuel", doc.text)
        assertFalse(doc.isRich)
    }

    @Test
    fun formattingMakesADocRich() {
        assertTrue(RichDoc(listOf(RichLine("a", marks = listOf(Marks.BOLD)))).isRich)
        assertTrue(RichDoc(listOf(RichLine("a", indent = 1))).isRich)
        assertTrue(RichDoc(listOf(RichLine("a", list = ListKind.DASH))).isRich)
        assertFalse(RichDoc(listOf(RichLine("a", check = true))).isRich)
    }

    @Test
    fun offsetsMapToLines() {
        val doc = RichDoc.fromBody("ab\n\ncd")
        assertEquals(listOf(0, 0, 0, 1, 2, 2, 2), (0..6).map(doc::lineAt))
        assertEquals(4, doc.lineStart(2))
        assertEquals(LineStyle.SUBHEADING, doc.effectiveStyle(0))
        assertEquals(LineStyle.BODY, doc.effectiveStyle(1))
    }
}
