package com.bookshelf.expenses.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpsTest {
    private val swiggy = "Sent Rs.900.00 From HDFC Bank A/C *1234 To SWIGGY On 12/01/24 Ref 401234567890 Not You? Call 18002586161"

    @Test fun ingestAddsOnceAndSkipsPhoneNumbers() {
        var d = AppData()
        val (d1, r1) = Ops.ingestSms(d, "VM-HDFCBK", swiggy, 1_000_000)
        assertEquals(IngestResult.ADDED, r1.first)
        assertEquals(Categories.FOOD, r1.second!!.category)
        d = d1
        assertEquals(IngestResult.SEEN, Ops.ingestSms(d, "VM-HDFCBK", swiggy, 1_000_000).second.first)
        // Same payment, second text from another sender ID -> duplicate by reference number.
        assertEquals(IngestResult.DUPLICATE, Ops.ingestSms(d, "AD-HDFCBK", "$swiggy.", 1_100_000).second.first)
        assertEquals(IngestResult.PHONE_SENDER, Ops.ingestSms(d, "+919876543210", swiggy.replace("890", "891"), 2_000_000).second.first)
        assertEquals(1, d.txns.size)
    }

    @Test fun reviewModeKeepsTextsPending() {
        val d0 = AppData(settings = Settings(autoAdd = false))
        val (d1, r) = Ops.ingestSms(d0, "VM-HDFCBK", swiggy, 1_000_000)
        assertEquals(IngestResult.PENDING, r.first)
        assertEquals(1, d1.pending.size)
        val d2 = Ops.acceptPending(d1, listOf(d1.pending[0].key))
        assertEquals(0, d2.pending.size)
        assertEquals(1, d2.txns.size)
    }

    @Test fun splitLinkedToBankTextCountsOnlyMyShare() {
        var d = Ops.ingestSms(AppData(), "VM-HDFCBK", swiggy, 1_000_000).first
        val txn = d.txns[0]
        val (d1, a) = Ops.addPerson(d, "Arun"); d = d1
        val (d2, b) = Ops.addPerson(d, "Bala"); d = d2
        val (d3, g) = Ops.addGroup(d, "Goa trip", listOf(a.id, b.id), 0); d = d3
        assertEquals(listOf(txn.id), Ops.linkCandidates(d, 90000, 1_000_000).map { it.id })
        val owed = Splits.compute(90000, SplitType.EQUAL, mapOf(ME to 1.0, a.id to 1.0, b.id to 1.0))!!
        val e = GroupExpense("e1", g.id, "Dinner", 90000, mapOf(ME to 90000L), owed, SplitType.EQUAL, emptyMap(), Categories.FOOD, 1_000_000, linkedTxnId = txn.id)
        d = Ops.saveGroupExpense(d, e)
        assertEquals(30000L, d.txns[0].spentAmount)
        assertTrue(Ops.shareTxns(d).isEmpty())
        assertEquals(60000L, Ops.totals(d).first)
        val fb = Ops.friendBalances(d).associate { it.person.name to it.net }
        assertEquals(30000L, fb["Arun"]); assertEquals(30000L, fb["Bala"])

        // Arun pays the user back by UPI: the credit text becomes a settle-up and is not income.
        val back = "Received Rs.300.00 in your Kotak Bank AC X1122 from arun@oksbi on 12-01-24.UPI Ref:401234567897."
        val (d4, r) = Ops.ingestSms(d, "VM-KOTAKB", back, 2_000_000); d = d4
        d = Ops.settleFromTxn(d, r.second!!.id, a.id, 2_000_000)
        assertEquals(0L, Ops.friendBalances(d).first { it.person.id == a.id }.net)
        assertEquals(0L, d.txns.first { it.id == r.second!!.id }.incomeAmount)

        // Deleting the split gives the full amount back to the bank text.
        d = Ops.deleteGroupExpense(d, "e1")
        assertEquals(90000L, d.txns[0].spentAmount)
        assertNull(d.txns[0].linkedGroupExpenseId)
    }

    @Test fun unpaidShareShowsAsSpending() {
        var d = AppData()
        val (d1, a) = Ops.addPerson(d, "Arun"); d = d1
        val (d2, g) = Ops.directGroup(d, a.id, 0); d = d2
        assertTrue(g.direct)
        val e = GroupExpense("e1", g.id, "Movie", 60000, mapOf(a.id to 60000L), mapOf(ME to 30000L, a.id to 30000L), SplitType.EQUAL, emptyMap(), Categories.ENTERTAINMENT, 5)
        d = Ops.saveGroupExpense(d, e)
        val shares = Ops.shareTxns(d)
        assertEquals(1, shares.size)
        assertEquals(30000L, shares[0].spentAmount)
        assertEquals("Movie · with Arun", shares[0].merchant)
        assertEquals(-30000L, Ops.friendBalances(d)[0].net)
        assertEquals(0L to 30000L, Ops.totals(d))
        // Same direct group comes back for the same friend.
        assertEquals(g.id, Ops.directGroup(d, a.id, 9).second.id)
    }

    @Test fun learnsCategories() {
        var d = Ops.ingestSms(AppData(), "VM-HDFCBK", swiggy, 1_000_000).first
        d = Ops.setCategory(d, d.txns[0].id, Categories.GROCERIES, true)
        val next = swiggy.replace("401234567890", "401234567999").replace("900.00", "120.00")
        val (d2, r) = Ops.ingestSms(d, "VM-HDFCBK", next, 9_000_000)
        assertEquals(Categories.GROCERIES, r.second!!.category)
        assertEquals(2, d2.txns.size)
    }

    @Test fun jsonRoundTrip() {
        var d = Ops.ingestSms(AppData(settings = Settings(myName = "Mohan", monthlyBudget = 2000000)), "VM-HDFCBK", swiggy, 1_000_000).first
        val (d1, a) = Ops.addPerson(d, "Arun"); d = d1
        val (d2, g) = Ops.addGroup(d, "Flat", listOf(a.id), 7); d = d2
        d = Ops.saveGroupExpense(d, GroupExpense("e1", g.id, "Rent", 2000000, mapOf(ME to 2000000L), mapOf(ME to 1000000L, a.id to 1000000L),
            SplitType.SHARES, mapOf(ME to 1.0, a.id to 1.0), Categories.RENT, 9, linkedTxnId = d.txns[0].id))
        d = Ops.addSettlement(d, Settlement("s1", g.id, a.id, ME, 500000, 10))
        d = d.copy(pending = listOf(Pending("k", SmsParser.parse(swiggy, "X")!!, "X", swiggy, 3)), learnedCategories = mapOf("swiggy" to Categories.FOOD))
        val back = AppDataJson.decode(AppDataJson.encode(d))
        assertEquals(d, back)
    }
}
