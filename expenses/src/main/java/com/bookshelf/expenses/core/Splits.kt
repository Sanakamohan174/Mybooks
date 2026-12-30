package com.bookshelf.expenses.core

import kotlin.math.abs
import kotlin.math.min

/** A "who pays whom" line after simplifying a group's debts. */
data class Transfer(val fromId: String, val toId: String, val amount: Long)

object Splits {

    /**
     * Works out what each member owes for [amount] paise.
     * EQUAL: [input] keys are the members sharing (values ignored).
     * EXACT: rupees per member, must add up to the amount.
     * SHARES: weights (1, 2, 1.5...).
     * PERCENT: must add up to 100.
     * Returns null with no result when the input does not add up.
     */
    fun compute(amount: Long, type: SplitType, input: Map<String, Double>): Map<String, Long>? {
        val members = input.keys.toList()
        if (amount <= 0 || members.isEmpty()) return null
        return when (type) {
            SplitType.EQUAL -> apportion(amount, members.associateWith { 1.0 })
            SplitType.EXACT -> {
                val p = input.mapValues { Money.fromRupees(it.value) }.filterValues { it != 0L }
                if (p.values.any { it < 0 } || p.values.sum() != amount) null else p
            }
            SplitType.SHARES -> {
                val w = input.filterValues { it > 0 }
                if (w.isEmpty() || input.values.any { it < 0 }) null else apportion(amount, w)
            }
            SplitType.PERCENT -> {
                val w = input.filterValues { it > 0 }
                if (input.values.any { it < 0 } || abs(input.values.sum() - 100.0) > 0.01 || w.isEmpty()) null else apportion(amount, w)
            }
        }
    }

    /** What is still left to assign in an EXACT or PERCENT split (for the live hint under the form). */
    fun remaining(amount: Long, type: SplitType, input: Map<String, Double>): Long? = when (type) {
        SplitType.EXACT -> amount - input.values.sumOf { Money.fromRupees(it) }
        SplitType.PERCENT -> Money.fromRupees(100.0 - input.values.sum()) // in hundredths of a percent
        else -> null
    }

    /** Splits [amount] in proportion to [weights]; leftover paise go to the largest remainders so the parts add up exactly. */
    fun apportion(amount: Long, weights: Map<String, Double>): Map<String, Long> {
        val total = weights.values.sum()
        val exact = weights.mapValues { amount * it.value / total }
        val floor = exact.mapValues { kotlin.math.floor(it.value).toLong() }.toMutableMap()
        var left = amount - floor.values.sum()
        val order = exact.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value - kotlin.math.floor(it.value) }
            .thenBy { weights.keys.indexOf(it.key) })
        var i = 0
        while (left > 0 && order.isNotEmpty()) {
            val k = order[i % order.size].key
            floor[k] = floor.getValue(k) + 1
            left--
            i++
        }
        return floor.filterValues { it != 0L }
    }

    /** Net balance per member: positive = others owe them, negative = they owe. */
    fun balances(expenses: List<GroupExpense>, settlements: List<Settlement>): Map<String, Long> {
        val net = HashMap<String, Long>()
        for (e in expenses) {
            for ((m, p) in e.paidBy) net[m] = (net[m] ?: 0) + p
            for ((m, o) in e.owed) net[m] = (net[m] ?: 0) - o
        }
        for (s in settlements) {
            net[s.fromId] = (net[s.fromId] ?: 0) + s.amount
            net[s.toId] = (net[s.toId] ?: 0) - s.amount
        }
        return net
    }

    /** Fewest payments that clear everyone: biggest debtor pays biggest creditor, repeat. */
    fun simplify(net: Map<String, Long>): List<Transfer> {
        val creditors = net.filterValues { it > 0 }.map { it.key to it.value }.sortedByDescending { it.second }.toMutableList()
        val debtors = net.filterValues { it < 0 }.map { it.key to -it.value }.sortedByDescending { it.second }.toMutableList()
        val out = ArrayList<Transfer>()
        while (creditors.isNotEmpty() && debtors.isNotEmpty()) {
            val (c, ca) = creditors[0]
            val (d, da) = debtors[0]
            val x = min(ca, da)
            out += Transfer(d, c, x)
            if (ca == x) creditors.removeAt(0) else creditors[0] = c to (ca - x)
            if (da == x) debtors.removeAt(0) else debtors[0] = d to (da - x)
            creditors.sortByDescending { it.second }
            debtors.sortByDescending { it.second }
        }
        return out
    }

    /**
     * What [who] and [other] owe each other inside one group, from the simplified payments.
     * Positive: [other] owes [who]. Used for the friend screens.
     */
    fun between(who: String, other: String, transfers: List<Transfer>): Long =
        transfers.sumOf {
            when {
                it.fromId == other && it.toId == who -> it.amount
                it.fromId == who && it.toId == other -> -it.amount
                else -> 0L
            }
        }
}
