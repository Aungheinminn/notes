package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    private fun result(line: String) = calcResult(line, line.length)

    @Test
    fun aSumBeforeEqualsHasAnAnswer() {
        assertEquals("7", result("3+4="))
        assertEquals("6", result("10-4="))
        assertEquals("36", result("12 × 3 ="))
        assertEquals("2.5", result("5/2="))
        assertEquals("1", result("7%3="))
    }

    @Test
    fun multiplicationAndBracketsComeFirst() {
        assertEquals("14", result("2+3*4="))
        assertEquals("20", result("(2+3)*4="))
        assertEquals("-1", result("-3+2="))
    }

    @Test
    fun percentAfterANumberIsAHundredth() {
        assertEquals("20", result("200*10%="))
        assertEquals("0.5", result("50%="))
    }

    @Test
    fun decimalsDontShowFloatingPointNoise() {
        assertEquals("0.3", result("0.1+0.2="))
    }

    @Test
    fun aSumAfterWordsAndASpaceCounts() {
        assertEquals("7", result("Total 3+4="))
        assertEquals("5", result("x 2 + 3="))
        assertEquals("7", result("1+1=2 3+4="))
    }

    @Test
    fun aSumGluedToTextIsNotOne() {
        assertNull(result("abd3+4="))
        assertNull(result("ab3 + 4="))
    }

    @Test
    fun nothingWithoutAnOperatorOrAValidSum() {
        assertNull(result("5="))
        assertNull(result("-5="))
        assertNull(result("3+="))
        assertNull(result("4/0="))
        assertNull(result("3+4"))
        assertNull(result("="))
    }

    @Test
    fun theCaretMustBeRightAfterTheEqualsWithNothingGluedOn() {
        assertNull(calcResult("3+4=x", 4))
        assertEquals("7", calcResult("3+4= more", 4))
    }

    @Test
    fun aSpaceTakesTheAnswerMatchingTheSumsSpacing() {
        assertEquals("7", calcCompletion("3+4=", 4, " "))
        assertEquals(" 7", calcCompletion("3 + 4 =", 7, " "))
        assertNull(calcCompletion("3+4=", 4, "x"))
    }
}
