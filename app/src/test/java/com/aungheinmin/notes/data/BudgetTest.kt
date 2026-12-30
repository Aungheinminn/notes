package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetTest {
    private fun value(body: String, caret: Int = 0) = RichValue(RichDoc.fromBody(body), caret)

    private fun pay(name: String, amount: Long, uid: String = name) = Payment(uid, name, amount, "default", 1)

    private fun write(body: String, amount: Long = 30_000_000, word: String = "Budget") =
        writeBudgetLine(value(body), word, amount).value.doc.body

    @Test
    fun amountsAreWholeKyatWithCommas() {
        assertEquals("300,000", formatKyat(30_000_000))
        assertEquals("0", formatKyat(0))
        assertEquals("16", formatKyat(1_550))
        assertEquals(30_000_000L, parseKyat("300,000"))
        assertEquals(0L, parseKyat(""))
    }

    @Test
    fun anAmountIsGroupedAsItIsTyped() {
        assertEquals("1,234", groupKyat("1234"))
        assertEquals("", groupKyat("0"))
        assertEquals("15,000", groupKyat("15.000x"))
        assertEquals("123,456,789,012", groupKyat("1234567890123"))
        assertEquals(5, groupedCaret("1234", 4, "1,234"))
        assertEquals(3, groupedCaret("1234", 2, "1,234"))
        assertEquals(0, groupedCaret("1,234", 0, "1,234"))
    }

    @Test
    fun theBudgetLineGoesUnderTheTitle() {
        assertEquals("Trip\nBudget: 300,000\nLeave Friday", write("Trip\nLeave Friday"))
        assertEquals("\nTrip\nBudget: 300,000", write("\nTrip"))
    }

    @Test
    fun anEmptyNoteAlsoGetsAnItemToStartFrom() {
        assertEquals("\nBudget: 300,000\n☐ ", write(""))
    }

    @Test
    fun aBudgetLineInEitherLanguageIsReplaced() {
        assertEquals("Trip\nHotel\nBudget: 300,000", write("Trip\nHotel\nBudget: 5,000 "))
        assertEquals("Trip\nBudget: 300,000", write("Trip\nဘတ်ဂျက်: 5,000"))
        assertEquals("Trip\nဘတ်ဂျက်: 300,000", write("Trip\nBudget: 5,000", word = "ဘတ်ဂျက်"))
    }

    @Test
    fun aTitleOrAnItemOrOtherTextIsNotTheBudgetLine() {
        assertEquals("Budget: 5,000\nBudget: 300,000", write("Budget: 5,000"))
        assertEquals("Trip\nBudget: 300,000\n☐ Budget: 5,000", write("Trip\n☐ Budget: 5,000"))
        assertEquals("Trip\nBudget: 300,000\nBudget: 5,000 each", write("Trip\nBudget: 5,000 each"))
    }

    @Test
    fun writingTheLineKeepsTheOtherLinesLookAndTheCaretInItsText() {
        val bold = RichLine("Trip", List(4) { Marks.BOLD }, style = LineStyle.TITLE)
        val hotel = RichLine("Hotel", List(5) { Marks.ITALIC }, check = false, indent = 1)
        val doc = RichDoc(listOf(bold, hotel))
        val before = RichValue(doc, doc.lineStart(1) + 2)

        val added = writeBudgetLine(before, "Budget", 100).value
        assertEquals(listOf(bold, RichLine("Budget: 1"), hotel), added.doc.lines)
        assertEquals(added.doc.lineStart(2) + 2, added.selectionStart)
        assertEquals(EditKind.Other, writeBudgetLine(before, "Budget", 100).kind)

        val styled = RichDoc(listOf(bold, RichLine("Budget: 1", List(9) { Marks.BOLD }, quote = true)))
        assertEquals(RichLine("Budget: 20", List(10) { Marks.BOLD }, quote = true), writeBudgetLine(RichValue(styled), "Budget", 2_000).value.doc.lines[1])
    }

    @Test
    fun undoTakesTheLineOutAgain() {
        val before = value("Trip\nHotel", caret = 7)
        val history = EditHistory(before)
        val change = writeBudgetLine(before, "Budget", 100)
        history.record(before, change.value, change.kind)
        assertEquals(before, history.undo())
    }

    @Test
    fun itemsShowWhatWasPaidOrAnAddButton() {
        val doc = RichDoc.fromBody("Trip\n☑ Hotel \n☐ Food\n☑ Bus\n☐ \n☐ Hotel\nHotel")
        assertEquals(
            listOf(ItemPay(1, "Hotel", 300), ItemPay(2, "Food", null), ItemPay(5, "Hotel", 300)),
            itemPays(doc, listOf(pay("Hotel", 100, "a"), pay("Hotel", 200, "b"), pay("hotel", 5))),
        )
    }

    @Test
    fun onlyAnUnpaidItemUnderTheCaretIsFilledIn() {
        val body = "Trip\n☐ Hotel\n☐ Food"
        assertEquals(PaidItem(2, "Food"), itemAtCaret(value(body, caret = 13), listOf(pay("Hotel", 1))))
        assertNull(itemAtCaret(value(body, caret = 6), listOf(pay("Hotel", 1))))
        assertNull(itemAtCaret(value(body, caret = 1), emptyList()))
    }

    private fun tick(body: String, name: String, from: PaidItem? = null) =
        tickPaidItem(value(body), name, from, "Budget").value.doc.body

    @Test
    fun anExpenseFromAnItemNamesAndTicksIt() {
        assertEquals("Trip\n☑ Lunch\n☐ Bus", tick("Trip\n☐ Food\n☐ Bus", "Lunch", PaidItem(1, "Food")))
        assertEquals("Trip\nNew\n☑ Food", tick("Trip\nNew\n☐ Food", "Food", PaidItem(1, "Food")))
    }

    @Test
    fun anExpenseWithoutAnItemFindsItsPlace() {
        assertEquals("Trip\n☐ \n☑ Bus", tick("Trip\n☐ \n☐ Bus", "Bus"))
        assertEquals("Trip\n☑ Food\n☑ Bus", tick("Trip\n☑ Food\n☐ ", "Bus"))
        assertEquals("Trip\n☐ Food\n☑ Bus\nEnd", tick("Trip\n☐ Food\nEnd", "Bus"))
        assertEquals("Trip\nBudget: 5\n☑ Bus\nEnd", tick("Trip\nBudget: 5\nEnd", "Bus"))
        assertEquals("Trip\nEnd\n☑ Bus\n", tick("Trip\nEnd\n", "Bus"))
    }

    private fun rename(body: String, was: String, name: String, vararg others: Payment) =
        renamePaidItem(value(body), was, name, others.toList(), "Budget")?.value?.doc?.body

    @Test
    fun renamingAPaymentRenamesItsItem() {
        assertEquals("Trip\n☑ Inn", rename("Trip\n☑ Hotel", "Hotel", "Inn"))
        assertEquals("Trip\n☐ Inn", rename("Trip\n☐ Hotel", "Hotel", "Inn"))
        assertNull(rename("Trip\n☑ Hotel", "Hotel", "Hotel"))
        assertNull(rename("Trip\n☑ Hotel\n☐ Inn", "Hotel", "Inn"))
        assertNull(rename("Trip", "Hotel", "Inn"))
        assertEquals("Trip\n☑ Hotel\n☑ Inn", rename("Trip\n☑ Hotel", "Hotel", "Inn", pay("Hotel", 1)))
    }

    @Test
    fun totalsSayWhatIsLeft() {
        val totals = budgetTotals(30_000, listOf(pay("a", 10_000), pay("b", 5_000)))
        assertEquals(15_000L, totals.left)
        assertEquals(0.5f, totals.progress)
        assertFalse(totals.over)
        val over = budgetTotals(100, listOf(pay("a", 150)))
        assertTrue(over.over)
        assertEquals(1f, over.progress)
    }

    @Test
    fun namesAndTitlesAreCleanForKashy() {
        assertEquals("Bus fare", cleanPaymentName(" Bus\nfare\u0000 "))
        assertEquals("Milk", kashyTitle("\n☐ Milk\nEggs"))
        assertEquals("", kashyTitle(""))
        val emoji = "😀"
        val title = kashyTitle("a" + emoji.repeat(150))
        assertEquals("a" + emoji.repeat(99), title)
    }
}
