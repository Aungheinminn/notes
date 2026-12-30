package com.aungheinmin.notes.data

import java.util.Locale

/** One expense of a note, as Kashy has it. [amount] is in hundredths of a kyat. */
data class Payment(val uid: String, val name: String, val amount: Long, val walletUid: String, val timestamp: Long)

/** A wallet in Kashy. [selected] is the one Kashy itself is on. */
data class KashyWallet(val uid: String, val name: String, val emoji: String, val selected: Boolean)

const val MAX_KYAT_DIGITS = 12

/** Kashy's kyat has no decimals, so a stray fraction is rounded the way Kashy shows it. */
private fun wholeKyat(amount: Long): Long = Math.floorDiv(amount + 50, 100L)

/** [amount] in whole kyat with commas and Latin digits in every language, as the budget line in a note needs. */
fun formatKyat(amount: Long): String = "%,d".format(Locale.US, wholeKyat(amount))

/** What an amount field shows for [typed]: only its digits, grouped. */
fun groupKyat(typed: String): String {
    val digits = typed.filter { it in '0'..'9' }.trimStart('0').take(MAX_KYAT_DIGITS)
    return if (digits.isEmpty()) "" else "%,d".format(Locale.US, digits.toLong())
}

/** The hundredths [typed] stands for, or 0 while it holds no amount. */
fun parseKyat(typed: String): Long = typed.filter { it in '0'..'9' }.take(MAX_KYAT_DIGITS).toLongOrNull()?.times(100L) ?: 0L

/** Where the caret goes when [old] is regrouped into [new]: still before the same digits. */
fun groupedCaret(old: String, caret: Int, new: String): Int {
    var after = old.drop(caret).count { it in '0'..'9' }
    var i = new.length
    while (after > 0 && i > 0) if (new[--i] in '0'..'9') after--
    return i
}

data class BudgetTotals(val budget: Long, val spent: Long) {
    val left: Long get() = budget - spent
    val over: Boolean get() = left < 0
    val progress: Float get() = if (budget <= 0) 0f else (spent.toDouble() / budget).coerceIn(0.0, 1.0).toFloat()
}

fun budgetTotals(budget: Long, payments: List<Payment>) = BudgetTotals(budget, payments.sumOf { it.amount })

/** The budget line's word in every language of the app, so a line written in one is found again in the other. */
private val BUDGET_WORDS = listOf("Budget", "ဘတ်ဂျက်")

private fun isBudgetLine(line: RichLine, word: String): Boolean =
    line.embed == null && line.check == null &&
        (BUDGET_WORDS + word).any { w -> line.text.startsWith("$w:") && BUDGET_AMOUNT.matches(line.text.substring(w.length + 1)) }

// No \d: on Android it also matches Burmese digits, which the app never writes.
private val BUDGET_AMOUNT = Regex("\\s*[0-9,]+\\s*")

/** The first line that isn't blank, which is the note's title, or null in a note with nothing in it. */
private fun RichDoc.titleLine(): Int? = lines.indexOfFirst { it.embed != null || it.text.isNotBlank() }.takeIf { it >= 0 }

private fun RichDoc.budgetLine(word: String): Int? {
    val title = titleLine() ?: return null
    return (title + 1..lines.lastIndex).firstOrNull { isBudgetLine(lines[it], word) }
}

/** The same line with other text, which takes the look the old text started with. */
private fun RichLine.saying(text: String): RichLine {
    val mark = marks.firstOrNull() ?: 0
    return withText(text, List(text.length) { mark })
}

/** Swaps line [i]; a caret in it stays in it. */
private fun RichValue.replacing(i: Int, line: RichLine): RichValue {
    val next = RichDoc(doc.lines.toMutableList().also { it[i] = line })
    return moved(next) { it }
}

/** Puts [added] in before line [at]; the selection stays with the text it was in. */
private fun RichValue.inserting(at: Int, added: List<RichLine>): RichValue {
    val next = RichDoc(doc.lines.subList(0, at) + added + doc.lines.subList(at, doc.lines.size))
    return moved(next) { if (it >= at) it + added.size else it }
}

private fun RichValue.moved(next: RichDoc, line: (Int) -> Int): RichValue {
    fun at(offset: Int): Int {
        val i = doc.lineAt(offset)
        val to = line(i)
        return next.lineStart(to) + (offset - doc.lineStart(i)).coerceAtMost(next.lines[to].text.length)
    }
    return RichValue(next, at(selectionStart), at(selectionEnd))
}

/**
 * Writes the budget into the text as "[word]: 300,000": over the line already saying one, or else as a new line under
 * the title. A note with nothing in it also gets an empty checklist item to start from. The text is only ever written;
 * nothing reads the budget back from it.
 */
fun writeBudgetLine(value: RichValue, word: String, budget: Long): RichChange {
    val text = "$word: ${formatKyat(budget)}"
    value.doc.budgetLine(word)?.let { i ->
        return RichChange(value.replacing(i, value.doc.lines[i].saying(text)), EditKind.Other, i..i)
    }
    val title = value.doc.titleLine()
    val at = (title ?: 0) + 1
    val added = listOfNotNull(RichLine(text), if (title == null) RichLine(check = false) else null)
    return RichChange(value.inserting(at, added), EditKind.Other, at..at)
}

/** What a checklist item is called when matching it to payments; empty for an item with no text, null for other lines. */
val RichLine.itemName: String? get() = if (check == null || embed != null) null else text.trim()

private fun RichDoc.itemNamed(name: String): Int? = lines.indexOfFirst { it.itemName == name }.takeIf { it >= 0 && name.isNotEmpty() }

/** What shows at the right of the checklist item on [line]: what was [paid] for it, or an Add button when that is null. */
data class ItemPay(val line: Int, val name: String, val paid: Long?)

fun itemPays(doc: RichDoc, payments: List<Payment>): List<ItemPay> {
    val paid = payments.groupBy({ it.name }, { it.amount }).mapValues { (_, amounts) -> amounts.sum() }
    return doc.lines.mapIndexedNotNull { i, line ->
        val name = line.itemName?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
        val sum = paid[name]
        if (sum == null && line.check == true) null else ItemPay(i, name, sum)
    }
}

/** A checklist item an expense is being added for. */
data class PaidItem(val line: Int, val name: String)

/** The checklist item the caret is on, unless it is empty or already has a payment. */
fun itemAtCaret(value: RichValue, payments: List<Payment>): PaidItem? {
    val line = value.doc.lineAt(value.selectionEnd)
    val name = value.doc.lines[line].itemName?.takeIf { it.isNotEmpty() } ?: return null
    return PaidItem(line, name).takeIf { payments.none { it.name == name } }
}

/** A payment's name as a line of a note can hold it. */
fun cleanPaymentName(typed: String): String =
    typed.map { if (it == '\n' || it == '\r' || it == '\u0000') ' ' else it }.filter { it != EMBED_CHAR }.joinToString("").trim()

/**
 * Ticks what a new expense called [name] was for: the item it was added from ([from]), which also takes the name; else
 * an item already called that; else an empty unticked item. With none of those it is added as a new ticked item, after
 * the last one, or after the budget line, or at the end of the text.
 */
fun tickPaidItem(value: RichValue, name: String, from: PaidItem?, budgetWord: String): RichChange {
    val doc = value.doc
    val source = from?.let { item -> item.line.takeIf { doc.lines.getOrNull(it)?.itemName == item.name } ?: doc.itemNamed(item.name) }
    val i = source ?: doc.itemNamed(name) ?: doc.lines.indexOfFirst { it.check == false && it.itemName == "" }.takeIf { it >= 0 }
    if (i != null) {
        val line = doc.lines[i]
        val named = if (line.itemName == name) line else line.saying(name)
        return RichChange(value.replacing(i, named.copy(check = true)), EditKind.Other, i..i)
    }
    val lastItem = doc.lines.indexOfLast { it.itemName != null }.takeIf { it >= 0 }
    val lastText = doc.lines.indexOfLast { it.embed != null || it.text.isNotBlank() }.coerceAtLeast(0)
    val at = (lastItem ?: doc.budgetLine(budgetWord) ?: lastText) + 1
    return RichChange(value.inserting(at, listOf(RichLine(name, check = true))), EditKind.Other, at..at)
}

/**
 * Follows a payment renamed from [was] to [name] in the text. [others] are the note's other payments: while one of them
 * still goes by the old name the item stays its, and the new name is treated as a new expense's. Null when the text
 * stays as it is.
 */
fun renamePaidItem(value: RichValue, was: String, name: String, others: List<Payment>, budgetWord: String): RichChange? {
    if (was == name) return null
    if (others.any { it.name == was }) return tickPaidItem(value, name, null, budgetWord)
    val i = value.doc.itemNamed(was) ?: return null
    if (value.doc.itemNamed(name) != null) return null
    return RichChange(value.replacing(i, value.doc.lines[i].saying(name)), EditKind.Other, i..i)
}

const val MAX_KASHY_TITLE = 200

/** The note's title as Kashy shows it under a payment: no checklist box, and never cut through a character. */
fun kashyTitle(body: String): String {
    val title = noteTitle(body).orEmpty().removePrefix(UNCHECKED_PREFIX).removePrefix(CHECKED_PREFIX).replace("\u0000", "").trim()
    if (title.length <= MAX_KASHY_TITLE) return title
    return title.take(if (title[MAX_KASHY_TITLE - 1].isHighSurrogate()) MAX_KASHY_TITLE - 1 else MAX_KASHY_TITLE)
}
