package com.bookshelf.expenses.core

import kotlin.math.abs

object Dedupe {
    /** Stable key for one text, so scanning the inbox again never adds it twice. */
    fun smsKey(sender: String, body: String, time: Long): String {
        val norm = body.replace(Regex("\\s+"), " ").trim()
        return (sender.uppercase().takeLast(6) + "|" + (time / 60_000) + "|" + norm).hashCode().toUInt().toString(16) +
            "-" + norm.length
    }

    /**
     * True when [p] at [time] is the same money movement as an existing transaction.
     * Same reference number = same; otherwise same amount, direction and account within 10 minutes
     * (some banks send a second text for one UPI payment).
     */
    fun isDuplicate(p: ParsedSms, time: Long, existing: List<Txn>): Boolean = existing.any { t ->
        if (t.amount != p.amount || t.type != p.type) return@any false
        if (p.ref != null && t.ref != null) return@any p.ref == t.ref
        val near = abs(t.time - time) <= 10 * 60_000
        val sameAccount = p.account == null || t.account == null || p.account == t.account
        near && sameAccount && t.source == Source.SMS
    }
}
