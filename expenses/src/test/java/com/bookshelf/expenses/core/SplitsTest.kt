package com.bookshelf.expenses.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitsTest {
    private fun exp(paid: String, amount: Long, owed: Map<String, Long>) =
        GroupExpense("e" + owed.hashCode(), "g", "t", amount, mapOf(paid to amount), owed, SplitType.EQUAL, emptyMap(), Categories.FOOD, 0)

    @Test fun equalSplitAddsUpToThePaisa() {
        val r = Splits.compute(10000, SplitType.EQUAL, mapOf("a" to 1.0, "b" to 1.0, "c" to 1.0))!!
        assertEquals(10000L, r.values.sum())
        assertEquals(listOf(3334L, 3333L, 3333L), listOf(r["a"], r["b"], r["c"]))
    }

    @Test fun exactMustMatch() {
        assertNull(Splits.compute(10000, SplitType.EXACT, mapOf("a" to 60.0, "b" to 30.0)))
        assertEquals(mapOf("a" to 6000L, "b" to 4000L), Splits.compute(10000, SplitType.EXACT, mapOf("a" to 60.0, "b" to 40.0)))
        assertEquals(1000L, Splits.remaining(10000, SplitType.EXACT, mapOf("a" to 60.0, "b" to 30.0)))
    }

    @Test fun sharesAndPercent() {
        val s = Splits.compute(90000, SplitType.SHARES, mapOf("a" to 2.0, "b" to 1.0))!!
        assertEquals(60000L, s["a"]); assertEquals(30000L, s["b"])
        val p = Splits.compute(100001, SplitType.PERCENT, mapOf("a" to 50.0, "b" to 25.0, "c" to 25.0))!!
        assertEquals(100001L, p.values.sum())
        assertNull(Splits.compute(1000, SplitType.PERCENT, mapOf("a" to 50.0, "b" to 40.0)))
    }

    @Test fun balancesAndSimplify() {
        // Me pays 900 for 3, A pays 300 for 3.
        val e1 = exp(ME, 90000, mapOf(ME to 30000L, "a" to 30000L, "b" to 30000L))
        val e2 = exp("a", 30000, mapOf(ME to 10000L, "a" to 10000L, "b" to 10000L))
        val net = Splits.balances(listOf(e1, e2), emptyList())
        assertEquals(50000L, net[ME]); assertEquals(-10000L, net["a"]); assertEquals(-40000L, net["b"])
        val t = Splits.simplify(net)
        assertEquals(2, t.size)
        assertTrue(t.contains(Transfer("b", ME, 40000)))
        assertTrue(t.contains(Transfer("a", ME, 10000)))
        assertEquals(40000L, Splits.between(ME, "b", t))
        // b pays back 40000 -> only a owes.
        val net2 = Splits.balances(listOf(e1, e2), listOf(Settlement("s", "g", "b", ME, 40000, 0)))
        assertEquals(listOf(Transfer("a", ME, 10000)), Splits.simplify(net2))
    }

    @Test fun simplifyChain() {
        // a owes b 100, b owes c 100 -> a pays c directly.
        val t = Splits.simplify(mapOf("a" to -100L, "b" to 0L, "c" to 100L))
        assertEquals(listOf(Transfer("a", "c", 100)), t)
    }
}
