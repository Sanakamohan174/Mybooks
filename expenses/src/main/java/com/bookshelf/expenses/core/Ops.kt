package com.bookshelf.expenses.core

import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

enum class IngestResult { ADDED, PENDING, DUPLICATE, SEEN, NOT_A_TRANSACTION, PHONE_SENDER }

data class FriendBalance(val person: Person, val net: Long, val perGroup: List<Pair<Group, Long>>)

/** Every change to the app's data, as pure functions (AppData in, AppData out) so they are unit tested. */
object Ops {
    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

    // ---------- bank texts ----------

    fun ingestSms(d: AppData, sender: String, body: String, time: Long): Pair<AppData, Pair<IngestResult, Txn?>> {
        val key = Dedupe.smsKey(sender, body, time)
        if (key in d.seenSms) return d to (IngestResult.SEEN to null)
        if (!d.settings.includePhoneSenders && SmsParser.isPhoneNumber(sender)) return d to (IngestResult.PHONE_SENDER to null)
        val p = SmsParser.parse(body, sender) ?: return d to (IngestResult.NOT_A_TRANSACTION to null)
        if (Dedupe.isDuplicate(p, time, d.txns) || d.pending.any { it.parsed.ref != null && it.parsed.ref == p.ref && it.parsed.amount == p.amount }) {
            return d.copy(seenSms = d.seenSms + key) to (IngestResult.DUPLICATE to null)
        }
        return if (d.settings.autoAdd) {
            val t = txnFromSms(d, p, sender, body, time)
            d.copy(txns = d.txns + t, seenSms = d.seenSms + key) to (IngestResult.ADDED to t)
        } else {
            d.copy(pending = d.pending + Pending(key, p, sender, body, time), seenSms = d.seenSms + key) to (IngestResult.PENDING to null)
        }
    }

    fun txnFromSms(d: AppData, p: ParsedSms, sender: String, body: String, time: Long) = Txn(
        id = newId(), amount = p.amount, type = p.type, merchant = p.merchant,
        category = Categories.guess(p.merchant, p.type, p.mode, d.learnedCategories),
        time = time, source = Source.SMS, mode = p.mode, account = p.account, ref = p.ref,
        smsSender = sender, smsBody = body,
    )

    fun acceptPending(d: AppData, keys: Collection<String>): AppData {
        val take = d.pending.filter { it.key in keys }
        val added = take.map { txnFromSms(d, it.parsed, it.sender, it.body, it.time) }
        return d.copy(txns = d.txns + added, pending = d.pending.filter { it.key !in keys })
    }

    fun ignorePending(d: AppData, keys: Collection<String>): AppData = d.copy(pending = d.pending.filter { it.key !in keys })

    // ---------- personal transactions ----------

    fun upsertTxn(d: AppData, t: Txn): AppData =
        if (d.txns.any { it.id == t.id }) d.copy(txns = d.txns.map { if (it.id == t.id) t else it }) else d.copy(txns = d.txns + t)

    fun deleteTxn(d: AppData, id: String): AppData {
        val t = d.txns.firstOrNull { it.id == id } ?: return d
        return d.copy(
            txns = d.txns.filter { it.id != id },
            groupExpenses = d.groupExpenses.map { if (it.linkedTxnId == t.id) it.copy(linkedTxnId = null) else it },
            settlements = d.settlements.map { if (it.linkedTxnId == t.id) it.copy(linkedTxnId = null) else it },
        )
    }

    /** Sets a category and remembers it for this merchant; [applyToSame] also changes earlier texts from that merchant. */
    fun setCategory(d: AppData, id: String, category: String, applyToSame: Boolean): AppData {
        val t = d.txns.firstOrNull { it.id == id } ?: return d
        val key = t.merchant.lowercase().trim()
        val learned = if (t.type == TxnType.DEBIT) d.learnedCategories + (key to category) else d.learnedCategories
        return d.copy(
            learnedCategories = learned,
            txns = d.txns.map {
                when {
                    it.id == id -> it.copy(category = category)
                    applyToSame && it.type == t.type && it.merchant.lowercase().trim() == key -> it.copy(category = category)
                    else -> it
                }
            },
        )
    }

    /** Group expenses where the user owes a share but nothing on their bank side is linked: shown as spending of their share. */
    fun shareTxns(d: AppData): List<Txn> = d.groupExpenses.mapNotNull { e ->
        if (e.linkedTxnId != null && d.txns.any { it.id == e.linkedTxnId }) return@mapNotNull null
        val mine = e.owed[ME] ?: 0
        if (mine <= 0) return@mapNotNull null
        val g = d.groups.firstOrNull { it.id == e.groupId }
        val where = if (g == null) "" else if (g.direct) " · with " + g.memberIds.filter { it != ME }.joinToString { d.personName(it) } else " · ${g.name}"
        Txn(
            id = "share-" + e.id, amount = mine, type = TxnType.DEBIT, merchant = e.title + where, category = e.category,
            time = e.time, source = Source.MANUAL, mode = PayMode.OTHER, note = "Your share", linkedGroupExpenseId = e.id,
        )
    }

    // ---------- people and groups ----------

    fun addPerson(d: AppData, name: String, phone: String? = null): Pair<AppData, Person> {
        d.people.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.let { return d to it }
        val p = Person(newId(), name.trim(), phone)
        return d.copy(people = d.people + p) to p
    }

    fun renamePerson(d: AppData, id: String, name: String) = d.copy(people = d.people.map { if (it.id == id) it.copy(name = name.trim()) else it })

    fun addGroup(d: AppData, name: String, memberIds: List<String>, now: Long): Pair<AppData, Group> {
        val g = Group(newId(), name.trim(), (listOf(ME) + memberIds).distinct(), now)
        return d.copy(groups = d.groups + g) to g
    }

    fun updateGroup(d: AppData, g: Group) = d.copy(groups = d.groups.map { if (it.id == g.id) g.copy(memberIds = (listOf(ME) + g.memberIds).distinct()) else it })

    fun deleteGroup(d: AppData, id: String): AppData {
        val expIds = d.groupExpenses.filter { it.groupId == id }.map { it.id }.toSet()
        return d.copy(
            groups = d.groups.filter { it.id != id },
            groupExpenses = d.groupExpenses.filter { it.groupId != id },
            settlements = d.settlements.filter { it.groupId != id },
            txns = d.txns.map { if (it.linkedGroupExpenseId in expIds) it.copy(linkedGroupExpenseId = null, myShareOverride = null) else it },
        )
    }

    /** The hidden one-to-one group for expenses with a single friend. */
    fun directGroup(d: AppData, personId: String, now: Long): Pair<AppData, Group> {
        d.groups.firstOrNull { it.direct && it.memberIds.toSet() == setOf(ME, personId) }?.let { return d to it }
        val name = d.personName(personId)
        val g = Group(newId(), name, listOf(ME, personId), now, direct = true)
        return d.copy(groups = d.groups + g) to g
    }

    // ---------- split expenses ----------

    /** Adds or replaces a group expense. When it is linked to a bank transaction, that transaction then counts only the user's share. */
    fun saveGroupExpense(d: AppData, e: GroupExpense): AppData {
        val old = d.groupExpenses.firstOrNull { it.id == e.id }
        var txns = d.txns
        if (old?.linkedTxnId != null && old.linkedTxnId != e.linkedTxnId) {
            txns = txns.map { if (it.id == old.linkedTxnId) it.copy(myShareOverride = null, linkedGroupExpenseId = null) else it }
        }
        if (e.linkedTxnId != null) {
            txns = txns.map {
                if (it.id == e.linkedTxnId) it.copy(myShareOverride = e.owed[ME] ?: 0, linkedGroupExpenseId = e.id, category = e.category) else it
            }
        }
        val list = if (old != null) d.groupExpenses.map { if (it.id == e.id) e else it } else d.groupExpenses + e
        return d.copy(groupExpenses = list, txns = txns)
    }

    fun deleteGroupExpense(d: AppData, id: String): AppData {
        val e = d.groupExpenses.firstOrNull { it.id == id } ?: return d
        return d.copy(
            groupExpenses = d.groupExpenses.filter { it.id != id },
            txns = d.txns.map { if (it.id == e.linkedTxnId) it.copy(myShareOverride = null, linkedGroupExpenseId = null) else it },
        )
    }

    /** Bank debits that could be the payment behind a new split expense: same amount, within 3 days, not linked yet. */
    fun linkCandidates(d: AppData, amount: Long, time: Long): List<Txn> = d.txns.filter {
        it.type == TxnType.DEBIT && it.amount == amount && it.linkedGroupExpenseId == null && it.linkedSettlementId == null &&
            abs(it.time - time) <= 3 * 24 * 3600_000L
    }.sortedBy { abs(it.time - time) }

    fun addSettlement(d: AppData, s: Settlement): AppData {
        var txns = d.txns
        if (s.linkedTxnId != null) {
            txns = txns.map { if (it.id == s.linkedTxnId) it.copy(excluded = true, excludeReason = "Settle-up", linkedSettlementId = s.id, category = Categories.TRANSFER) else it }
        }
        return d.copy(settlements = d.settlements + s, txns = txns)
    }

    fun deleteSettlement(d: AppData, id: String): AppData {
        val s = d.settlements.firstOrNull { it.id == id } ?: return d
        return d.copy(
            settlements = d.settlements.filter { it.id != id },
            txns = d.txns.map { if (it.id == s.linkedTxnId) it.copy(excluded = false, excludeReason = null, linkedSettlementId = null) else it },
        )
    }

    /**
     * Records that a bank transaction was the user settling up with [personId]
     * (a debit: the user paid them; a credit: they paid the user). The amount is spread over the groups
     * where the two have open balances, the rest goes to their one-to-one group.
     */
    fun settleFromTxn(d0: AppData, txnId: String, personId: String, now: Long): AppData {
        val t = d0.txns.firstOrNull { it.id == txnId } ?: return d0
        val iPaid = t.type == TxnType.DEBIT
        var d = d0
        var left = t.amount
        val first = ArrayList<Settlement>()
        for (g in d.groups.filter { personId in it.memberIds }) {
            if (left <= 0) break
            val owe = Splits.between(ME, personId, groupTransfers(d, g.id)) // + they owe me
            val open = if (iPaid) -owe else owe
            if (open <= 0) continue
            val x = min(open, left)
            first += Settlement(newId(), g.id, if (iPaid) ME else personId, if (iPaid) personId else ME, x, t.time, linkedTxnId = t.id)
            left -= x
        }
        if (left > 0) {
            val (d2, g) = directGroup(d, personId, now)
            d = d2
            first += Settlement(newId(), g.id, if (iPaid) ME else personId, if (iPaid) personId else ME, left, t.time, linkedTxnId = t.id)
        }
        for (s in first) d = d.copy(settlements = d.settlements + s)
        return d.copy(txns = d.txns.map {
            if (it.id == t.id) it.copy(excluded = true, excludeReason = "Settle-up", linkedSettlementId = first.first().id, category = Categories.TRANSFER) else it
        })
    }

    // ---------- balances ----------

    fun groupBalances(d: AppData, groupId: String): Map<String, Long> =
        Splits.balances(d.groupExpenses.filter { it.groupId == groupId }, d.settlements.filter { it.groupId == groupId })

    fun groupTransfers(d: AppData, groupId: String): List<Transfer> = Splits.simplify(groupBalances(d, groupId))

    fun friendBalances(d: AppData): List<FriendBalance> = d.people.map { p ->
        val per = d.groups.filter { p.id in it.memberIds }.map { g -> g to Splits.between(ME, p.id, groupTransfers(d, g.id)) }
        FriendBalance(p, per.sumOf { it.second }, per.filter { it.second != 0L })
    }

    /** Total others owe the user (positive part) and the user owes others (negative part), over all groups. */
    fun totals(d: AppData): Pair<Long, Long> {
        var owed = 0L
        var owe = 0L
        for (g in d.groups) {
            val mine = groupBalances(d, g.id)[ME] ?: 0
            if (mine > 0) owed += mine else owe += -mine
        }
        return owed to owe
    }
}
