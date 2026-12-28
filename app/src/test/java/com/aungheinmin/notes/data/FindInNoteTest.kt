package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FindInNoteTest {
    private fun RichDoc.found(query: String): List<String> = find(query).map {
        when (it) {
            is FindHit.Text -> text.substring(it.range)
            is FindHit.Cell -> "${it.embed}:${it.row},${it.column}"
        }
    }

    @Test
    fun findsEveryMatchIgnoringCase() {
        val doc = RichDoc.fromBody("Easy noodle soup\n☐ Egg noodles\nNoodles go last, noodle by noodle")
        assertEquals(listOf("noodle", "noodle", "Noodle", "noodle", "noodle"), doc.found("NOODLE"))
        assertEquals(emptyList<String>(), doc.found("rice"))
        assertEquals(emptyList<String>(), doc.found("  "))
    }

    @Test
    fun goesDownTheNoteThroughItsTables() {
        val table = TableBlock(listOf(listOf("Gas", "Sam"), listOf("Food", "gas station")))
        val doc = RichDoc(listOf(RichLine("Gas money"), RichLine.of(DrawingBlock()), RichLine.of(table), RichLine("more gas")))
        assertEquals(listOf("Gas", "1:0,0", "1:1,1", "gas"), doc.found("gas"))
    }

    @Test
    fun findsBurmese() {
        assertEquals(listOf("ကော်ဖီ"), RichDoc.fromBody("မနက်စာ\nကော်ဖီ နှစ်ခွက်").found("ကော်ဖီ"))
    }
}
