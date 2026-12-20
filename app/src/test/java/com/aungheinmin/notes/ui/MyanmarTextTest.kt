package com.aungheinmin.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.ui.theme.NotoSansMyanmar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class MyanmarTextTest {
    private fun myanmarRanges(text: AnnotatedString) =
        text.spanStyles.filter { it.item.fontFamily == NotoSansMyanmar }.map { it.start until it.end }

    @Test
    fun onlyMyanmarRunsGetTheBundledFont() {
        val text = myanmarText("Buy မုန့် and ကော်ဖီ")
        assertEquals(listOf(4 until 9, 14 until 20), myanmarRanges(text))
    }

    @Test
    fun latinTextIsLeftAlone() {
        val text = AnnotatedString("Groceries")
        assertSame(text, text.withMyanmarFont())
    }

    @Test
    fun theEditorShowsLineBreaksAsZeroWidthSpaces() {
        val doc = RichDoc(listOf(RichLine("jdj"), RichLine("hddd"), RichLine("ကော်ဖီ")))
        val colors = RichColors(listOf(Color.Black), Color.Gray, Color.Blue, Color.White)
        val shown = RichTransformation(doc, colors, Density(1f)).filter(AnnotatedString(doc.text)).text

        assertFalse('\n' in shown.text)
        assertEquals(doc.text.length + 1, shown.length)
        assertEquals(listOf(9 until 15), myanmarRanges(shown))
    }
}
