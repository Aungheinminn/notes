package com.aungheinmin.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TextEditTest {
    private fun apply(old: String, new: String): String {
        val (start, end, replacement) = textEdit(old, new)
        return old.substring(0, start) + replacement + old.substring(end)
    }

    @Test
    fun replacesOnlyTheChangedPart() {
        assertEquals(Triple(5, 6, ""), textEdit("milk\n\neggs", "milk\neggs"))
        assertEquals(Triple(3, 3, "\n"), textEdit("abcdef", "abc\ndef"))
    }

    @Test
    fun anyEditRebuildsTheNewText() {
        listOf(
            "" to "a",
            "a" to "",
            "aaa" to "aa",
            "ကော်ဖီ" to "ကော်",
            "2+3=" to "2+3=5",
            "one\ntwo" to "one two",
        ).forEach { (old, new) -> assertEquals(new, apply(old, new)) }
    }

    @Test
    fun sameTextNeedsNothing() {
        assertEquals(Triple(5, 5, ""), textEdit("hello", "hello"))
    }
}
