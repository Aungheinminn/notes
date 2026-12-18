package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LinksTest {
    private fun links(text: String) = findLinks(text).map { text.substring(it.first, it.last + 1) }

    @Test
    fun findsAddressesWithAndWithoutAScheme() {
        assertEquals(listOf("https://example.com/a?b=1"), links("see https://example.com/a?b=1 now"))
        assertEquals(listOf("www.example.org"), links("www.example.org"))
        assertEquals(listOf("github.com/user/repo"), links("on github.com/user/repo"))
    }

    @Test
    fun leavesOutClosingPunctuation() {
        assertEquals(listOf("example.com"), links("Go to example.com."))
        assertEquals(listOf("example.com/x"), links("(example.com/x)"))
        assertEquals(listOf("en.wikipedia.org/wiki/A_(b)"), links("en.wikipedia.org/wiki/A_(b)"))
    }

    @Test
    fun ignoresWordsAndEmails() {
        assertEquals(emptyList<String>(), links("e.g. this, file.txt and me@example.com"))
    }

    @Test
    fun bareDomainsGetHttps() {
        assertEquals("https://example.com", linkUrl("example.com"))
        assertEquals("http://example.com", linkUrl("http://example.com"))
    }
}
