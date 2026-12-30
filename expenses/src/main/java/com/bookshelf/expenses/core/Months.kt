package com.bookshelf.expenses.core

import java.util.Calendar
import java.util.TimeZone

/** A calendar month as year*12 + month index, in the phone's time zone. */
object Months {
    fun of(time: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = time }
        return c.get(Calendar.YEAR) * 12 + c.get(Calendar.MONTH)
    }

    fun start(month: Int, tz: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(tz).apply {
        clear()
        set(month / 12, month % 12, 1, 0, 0, 0)
    }.timeInMillis

    fun label(month: Int): String {
        val names = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        return names[month % 12] + " " + (month / 12)
    }

    fun shortLabel(month: Int): String = label(month).take(3)
}

data class MonthSummary(
    val spent: Long,
    val income: Long,
    val byCategory: List<Pair<String, Long>>,
    val count: Int,
)

object Reports {
    fun month(txns: List<Txn>, shares: List<Txn>, month: Int, tz: TimeZone = TimeZone.getDefault()): MonthSummary {
        val inMonth = (txns + shares).filter { Months.of(it.time, tz) == month }
        val spent = inMonth.sumOf { it.spentAmount }
        val income = inMonth.sumOf { it.incomeAmount }
        val byCat = inMonth.filter { it.spentAmount > 0 }.groupBy { it.category }
            .map { it.key to it.value.sumOf { t -> t.spentAmount } }.sortedByDescending { it.second }
        return MonthSummary(spent, income, byCat, inMonth.size)
    }
}
