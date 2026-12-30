package com.bookshelf.expenses.core

/** Where a transaction came from. */
enum class Source { SMS, MANUAL }

enum class TxnType { DEBIT, CREDIT }

enum class PayMode(val label: String) {
    UPI("UPI"), CARD("Card"), ATM("ATM cash"), NETBANKING("Bank transfer"), WALLET("Wallet"), CASH("Cash"), OTHER("Other")
}

/**
 * One money movement in the personal tracker: from a bank text or added by hand.
 * [myShareOverride] is set when the expense was split with friends: only that part counts as the user's spending.
 * [excluded] marks things that are not spending (own-account transfers, settle-ups, investments).
 */
data class Txn(
    val id: String,
    val amount: Long,
    val type: TxnType,
    val merchant: String,
    val category: String,
    val time: Long,
    val source: Source,
    val mode: PayMode = PayMode.OTHER,
    val account: String? = null,
    val ref: String? = null,
    val note: String = "",
    val smsSender: String? = null,
    val smsBody: String? = null,
    val excluded: Boolean = false,
    val excludeReason: String? = null,
    val myShareOverride: Long? = null,
    val linkedGroupExpenseId: String? = null,
    val linkedSettlementId: String? = null,
) {
    /** What counts toward "spent" for this transaction. */
    val spentAmount: Long
        get() = if (type != TxnType.DEBIT || excluded) 0 else (myShareOverride ?: amount)
    val incomeAmount: Long
        get() = if (type != TxnType.CREDIT || excluded) 0 else amount
}

/** A text found in the inbox that looks like a transaction, waiting for the user to add or ignore it. */
data class Pending(
    val key: String,
    val parsed: ParsedSms,
    val sender: String,
    val body: String,
    val time: Long,
)

data class Person(val id: String, val name: String, val phone: String? = null)

data class Group(
    val id: String,
    val name: String,
    val memberIds: List<String>,
    val createdAt: Long,
    /** A hidden two-person group used for expenses with one friend outside any named group. */
    val direct: Boolean = false,
)

enum class SplitType(val label: String) { EQUAL("Equally"), EXACT("Exact amounts"), SHARES("Shares"), PERCENT("Percent") }

data class GroupExpense(
    val id: String,
    val groupId: String,
    val title: String,
    val amount: Long,
    /** memberId -> paise paid. Usually one payer. */
    val paidBy: Map<String, Long>,
    /** memberId -> paise owed (already worked out, sums to [amount]). */
    val owed: Map<String, Long>,
    val splitType: SplitType,
    /** What the user typed for each member (rupees, shares or percent) so the split can be edited again. */
    val splitInput: Map<String, Double>,
    val category: String,
    val time: Long,
    val linkedTxnId: String? = null,
    val note: String = "",
)

data class Settlement(
    val id: String,
    val groupId: String,
    val fromId: String,
    val toId: String,
    val amount: Long,
    val time: Long,
    val linkedTxnId: String? = null,
    val note: String = "",
)

data class Settings(
    val myName: String = "You",
    val smsEnabled: Boolean = true,
    /** true: new bank texts are added straight away; false: they wait in Review. */
    val autoAdd: Boolean = true,
    /** Bank texts come from sender IDs like VM-HDFCBK. Texts from phone numbers are skipped unless this is on. */
    val includePhoneSenders: Boolean = false,
    val notify: Boolean = true,
    val monthlyBudget: Long = 0,
    val onboarded: Boolean = false,
)

const val ME = "me"
