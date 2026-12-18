package com.aungheinmin.notes.data

import java.math.BigDecimal
import java.math.MathContext

private val EXPRESSION_CHARS = "0123456789.+-*/%×÷() "
private val OPERATORS = "+-*/%×÷"

/**
 * The answer to show for a sum the caret sits just after, as in "3+4=" or "12 × 3 =", or null. The sum must start
 * the line or follow a space, so "abc3+4=" isn't one, and it needs at least one operator.
 */
fun calcResult(line: String, caret: Int): String? {
    if (caret < 2 || caret > line.length || line[caret - 1] != '=') return null
    if (caret < line.length && !line[caret].isWhitespace()) return null
    var start = caret - 1
    while (start > 0 && line[start - 1] in EXPRESSION_CHARS) start--
    // Text glued to the front of the sum: step past it to the next space, if there is one inside the sum.
    if (start > 0 && !line[start - 1].isWhitespace()) {
        val space = line.indexOf(' ', start)
        if (space == -1 || space >= caret - 1) return null
        start = space + 1
    }
    val expression = line.substring(start, caret - 1).trim()
    if (expression.isEmpty() || !expression.first().let { it.isDigit() || it == '(' || it == '-' || it == '.' }) return null
    // "-5=" alone is a number, not a sum.
    if (expression.trimStart('-').none { it in OPERATORS }) return null
    return evaluate(expression)?.let(::formatNumber)
}

/**
 * What typing [inserted] at [caret] in [line] should put there instead: a space right after "=" takes the answer,
 * with a space before it when the sum has one before its "=".
 */
fun calcCompletion(line: String, caret: Int, inserted: String): String? {
    if (inserted != " ") return null
    val result = calcResult(line, caret) ?: return null
    val spaced = caret >= 2 && line[caret - 2] == ' '
    return if (spaced) " $result" else result
}

private fun formatNumber(value: Double): String {
    if (value == 0.0) return "0"
    return BigDecimal.valueOf(value).round(MathContext(12)).stripTrailingZeros().toPlainString()
}

/** +, -, ×, ÷ and brackets in the usual order. % after a number is percent, between two numbers the remainder. */
internal fun evaluate(expression: String): Double? {
    val parser = Parser(expression.replace(" ", "").replace('×', '*').replace('÷', '/'))
    val value = runCatching { parser.sum() }.getOrNull() ?: return null
    return value.takeIf { parser.atEnd && it.isFinite() }
}

private class Parser(private val s: String) {
    private var i = 0
    val atEnd: Boolean get() = i == s.length

    private fun peek(): Char? = s.getOrNull(i)

    fun sum(): Double {
        var v = product()
        while (true) {
            when (peek()) {
                '+' -> { i++; v += product() }
                '-' -> { i++; v -= product() }
                else -> return v
            }
        }
    }

    private fun product(): Double {
        var v = unary()
        while (true) {
            when (peek()) {
                '*' -> { i++; v *= unary() }
                '/' -> {
                    i++
                    val d = unary()
                    require(d != 0.0)
                    v /= d
                }
                '%' -> {
                    val next = s.getOrNull(i + 1)
                    if (next != null && (next.isDigit() || next == '.' || next == '(' || next == '-')) {
                        i++
                        val d = unary()
                        require(d != 0.0)
                        v %= d
                    } else {
                        return v
                    }
                }
                else -> return v
            }
        }
    }

    private fun unary(): Double = when (peek()) {
        '-' -> { i++; -unary() }
        '+' -> { i++; unary() }
        else -> percent()
    }

    private fun percent(): Double {
        var v = atom()
        while (peek() == '%') {
            val next = s.getOrNull(i + 1)
            if (next != null && (next.isDigit() || next == '.' || next == '(' || next == '-')) break
            i++
            v /= 100
        }
        return v
    }

    private fun atom(): Double {
        if (peek() == '(') {
            i++
            val v = sum()
            require(peek() == ')')
            i++
            return v
        }
        val start = i
        while (peek()?.let { it.isDigit() || it == '.' } == true) i++
        require(i > start)
        return s.substring(start, i).toDouble()
    }
}
