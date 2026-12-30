package com.bookshelf.expenses.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** Amounts are kept as whole paise (1 rupee = 100 paise) so sums never drift. */
object Money {
    /** "₹1,23,456.50" with Indian digit grouping; whole rupees drop the ".00". */
    fun format(paise: Long, showSign: Boolean = false, alwaysDecimals: Boolean = false): String {
        val sign = when {
            paise < 0 -> "-"
            showSign && paise > 0 -> "+"
            else -> ""
        }
        val a = abs(paise)
        val rupees = a / 100
        val p = a % 100
        val body = group(rupees.toString())
        val dec = if (p != 0L || alwaysDecimals) "." + p.toString().padStart(2, '0') else ""
        return "$sign₹$body$dec"
    }

    /** Indian grouping: last three digits, then pairs (12,34,567). */
    fun group(digits: String): String {
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        var rest = digits.dropLast(3)
        val parts = ArrayList<String>()
        while (rest.length > 2) {
            parts.add(0, rest.takeLast(2))
            rest = rest.dropLast(2)
        }
        if (rest.isNotEmpty()) parts.add(0, rest)
        return parts.joinToString(",") + "," + last3
    }

    /** Parses "1,234.5", "₹ 250", "Rs.99" into paise. Null if it is not a positive amount. */
    fun parse(text: String): Long? {
        val cleaned = text.trim()
            .replace("₹", "").replace(Regex("(?i)^(rs\\.?|inr)"), "")
            .replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        if (!Regex("^\\d+(\\.\\d{0,2})?$").matches(cleaned)) {
            // Allow a long decimal tail like "20.000" from some banks, rounded to paise.
            if (!Regex("^\\d+\\.\\d+$").matches(cleaned)) return null
        }
        val v = cleaned.toBigDecimalOrNull() ?: return null
        val paise = v.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
        return if (paise > 0) paise else null
    }

    /** Plain number for edit fields: "1234.5" -> "1234.50", whole rupees -> "1234". */
    fun toInput(paise: Long): String {
        val r = paise / 100
        val p = paise % 100
        return if (p == 0L) r.toString() else "$r.${p.toString().padStart(2, '0')}"
    }

    fun fromRupees(r: Double): Long = (r * 100).roundToLong()
}
