package com.bookshelf.expenses.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiscTest {
    @Test fun money() {
        assertEquals("₹1,23,456.50", Money.format(12345650))
        assertEquals("₹500", Money.format(50000))
        assertEquals("-₹10,00,000", Money.format(-100000000))
        assertEquals(123450L, Money.parse("1,234.5"))
        assertEquals(2000L, Money.parse("20.000"))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("0"))
        assertEquals("1234.50", Money.toInput(123450))
    }

    @Test fun categories() {
        assertEquals(Categories.FOOD, Categories.guess("Swiggy", TxnType.DEBIT, PayMode.UPI))
        assertEquals(Categories.TRANSPORT, Categories.guess("Uber India Systems", TxnType.DEBIT, PayMode.UPI))
        assertEquals(Categories.SHOPPING, Categories.guess("Amazon", TxnType.DEBIT, PayMode.CARD))
        assertEquals(Categories.GROCERIES, Categories.guess("Bigbasket", TxnType.DEBIT, PayMode.CARD))
        assertEquals(Categories.CASH, Categories.guess("ATM withdrawal", TxnType.DEBIT, PayMode.ATM))
        assertEquals(Categories.INCOME, Categories.guess("Ramesh", TxnType.CREDIT, PayMode.UPI))
        assertEquals(Categories.TRANSFER, Categories.guess("9876543210@ybl", TxnType.DEBIT, PayMode.UPI))
        assertEquals(Categories.HEALTH, Categories.guess("Chai Point", TxnType.DEBIT, PayMode.UPI, mapOf("chai point" to Categories.HEALTH)))
    }

    @Test fun dedupe() {
        val p = SmsParser.parse("Sent Rs.500.00 From HDFC Bank A/C *1234 To SWIGGY On 12/01/24 Ref 401234567890", "VM-HDFCBK")!!
        val t = Txn("1", 50000, TxnType.DEBIT, "Swiggy", Categories.FOOD, 1_000_000, Source.SMS, account = "1234", ref = "401234567890")
        assertTrue(Dedupe.isDuplicate(p, 5_000_000, listOf(t)))
        assertFalse(Dedupe.isDuplicate(p, 5_000_000, listOf(t.copy(ref = "999999999"))))
        val noRef = p.copy(ref = null)
        assertTrue(Dedupe.isDuplicate(noRef, 1_000_000 + 5 * 60_000, listOf(t)))
        assertFalse(Dedupe.isDuplicate(noRef, 1_000_000 + 60 * 60_000, listOf(t)))
        assertEquals(Dedupe.smsKey("VM-HDFCBK", "a  b", 60_000), Dedupe.smsKey("AD-HDFCBK", "a b", 60_500))
    }

    @Test fun reports() {
        val tz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val m = Months.of(Months.start(2026 * 12 + 11, tz), tz)
        assertEquals(2026 * 12 + 11, m)
        val t0 = Months.start(m, tz) + 3600_000
        val txns = listOf(
            Txn("1", 50000, TxnType.DEBIT, "Swiggy", Categories.FOOD, t0, Source.SMS),
            Txn("2", 90000, TxnType.DEBIT, "Dinner", Categories.FOOD, t0, Source.SMS, myShareOverride = 30000),
            Txn("3", 100000, TxnType.CREDIT, "Salary", Categories.INCOME, t0, Source.SMS),
            Txn("4", 70000, TxnType.DEBIT, "Own account", Categories.TRANSFER, t0, Source.SMS, excluded = true),
        )
        val s = Reports.month(txns, emptyList(), m, tz)
        assertEquals(80000L, s.spent)
        assertEquals(100000L, s.income)
        assertEquals(listOf(Categories.FOOD to 80000L), s.byCategory)
        assertEquals("December 2026", Months.label(m))
    }
}
