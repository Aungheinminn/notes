package com.aungheinmin.notes.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelsMatchTest {
    @Test
    fun matchesAnyLabelIgnoringCase() {
        assertTrue(labelsMatch(listOf("Ideas", "Work"), "work"))
        assertTrue(labelsMatch(listOf("Work"), "WORK"))
        assertTrue(labelsMatch(listOf("Recipes"), " cip "))
    }

    @Test
    fun blankQueryOrNoLabelsMatchNothing() {
        assertFalse(labelsMatch(listOf("Work"), "  "))
        assertFalse(labelsMatch(emptyList(), "work"))
        assertFalse(labelsMatch(listOf("Work"), "home"))
    }
}
