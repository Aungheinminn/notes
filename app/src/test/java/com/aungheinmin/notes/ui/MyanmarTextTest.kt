package com.aungheinmin.notes.ui

import androidx.compose.ui.text.AnnotatedString
import com.aungheinmin.notes.ui.theme.NotoSansMyanmar
import org.junit.Assert.assertEquals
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
}
