package com.bookshelf.expenses.core

import java.util.Locale

/** What a bank, card or UPI text says happened. */
data class ParsedSms(
    val amount: Long,
    val type: TxnType,
    val merchant: String,
    val mode: PayMode,
    val account: String?,
    val ref: String?,
    val bank: String?,
)

/**
 * Reads Indian bank, credit card, UPI and wallet transaction texts on the phone.
 * Pure Kotlin so it is unit tested on the desktop with real-world message shapes.
 */
object SmsParser {

    private val amountRx = Regex(
        "(?i)(?:₹|\\binr\\b|\\brs\\b\\.?|\\brs\\.)\\s*:?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)"
    )
    // SBI and some others write "debited by 20.0" / "credited by 500" with no currency.
    private val bareAmountRx = Regex(
        "(?i)\\b(?:debited|credited|withdrawn|spent|paid|sent|received)\\s+(?:by|for|of|with)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\b"
    )

    private val debitRx = Regex(
        "\\b(debited|debit|spent|paid|sent|withdrawn|withdrawal|purchase|purchased|deducted|dr|used for|used at|txn of|" +
            "transferred to|transfer to|payment of|charged|autopay|auto pay|trf to)\\b"
    )
    private val creditRx = Regex(
        "\\b(credited|credit|received|deposited|refund|refunded|reversed|reversal|cashback|cr|added to)\\b"
    )
    // "credit card" / "debit card" name the card, not the direction of the money.
    private val cardWordRx = Regex("\\b(credit|debit)\\s*(card|limit|lmt)\\b|available credit|avl credit")

    /** Texts that mention money but are not a completed transaction. */
    private val skipRx = Regex(
        "(?i)(\\botp\\b|one[ -]time password|verification code|\\bcode is\\b|" +
            "will be debited|will be deducted|will be auto[- ]?debited|to be debited|scheduled|" +
            "is due|are due|due on|due date|payment due|amount due|min(imum)? (amt|amount)|total due|bill (of|for).*generated|statement (is|has been) generated|" +
            "\\bfailed\\b|\\bdeclined\\b|unsuccessful|could not be|has been rejected|insufficient|" +
            "requested (money|rs|inr|₹)|has requested|collect request|request(ed)? (for|of) (rs|inr|₹)|" +
            "pre-?approved|loan of up ?to|apply now|eligible for|limited period|get up ?to|" +
            "mandate (created|registered|set up)|autopay (set|registered|activated)|e-?mandate)"
    )

    /** A real transaction text names an account, card, UPI ID, wallet or a reference number. */
    private val accountHintRx = Regex(
        "(?i)(a/c|\\bac\\b|acct|account|card|upi|vpa|\\bref|rrn|utr|txn|transaction|wallet|bank|imps|neft|rtgs|atm)"
    )

    private val accountRx = listOf(
        Regex("(?i)(?:a/c|\\bac\\b|acct|account|card)(?:\\s*(?:no|number|num)\\.?)?\\s*(?:ending(?:\\s*(?:with|in))?)?\\s*[:.\\s]*[xX*•.]+\\s*([0-9]{3,6})"),
        Regex("(?i)(?:ending|ending with|ending in)\\s*[xX*]*\\s*([0-9]{4})"),
        Regex("(?i)\\b[xX*]{2,}([0-9]{3,6})\\b"),
    )

    private val refRx = listOf(
        Regex("(?i)upi/(?:p2[am]|dr|cr)?/?([0-9]{9,})"),
        Regex("(?i)(?:upi\\s*ref(?:\\.|erence)?(?:\\s*no)?|ref(?:erence)?(?:\\s*no| num(?:ber)?| id)?|rrn|utr(?:\\s*no)?|txn\\s*(?:id|no)|transaction\\s*(?:id|no)|upi(?:\\s*(?:txn|id))?)\\s*[:.#-]?\\s*(?:no\\.?|number|num)?(?:\\s*is)?\\s*[:.#-]?\\s*([0-9]{6,})"),
    )

    private val bankNames = linkedMapOf(
        "hdfc" to "HDFC Bank", "icici" to "ICICI Bank", "sbi" to "SBI", "axis" to "Axis Bank", "kotak" to "Kotak Bank",
        "pnb" to "PNB", "bob" to "Bank of Baroda", "baroda" to "Bank of Baroda", "canara" to "Canara Bank", "union" to "Union Bank",
        "idfc" to "IDFC First", "indusind" to "IndusInd Bank", "yes bank" to "Yes Bank", "yesbnk" to "Yes Bank", "federal" to "Federal Bank",
        "au bank" to "AU Bank", "rbl" to "RBL Bank", "paytm" to "Paytm", "airtel" to "Airtel Payments Bank", "indian bank" to "Indian Bank",
        "iob" to "Indian Overseas Bank", "boi" to "Bank of India", "central bank" to "Central Bank", "uco" to "UCO Bank", "idbi" to "IDBI Bank",
        "amazon pay" to "Amazon Pay", "mobikwik" to "MobiKwik", "onecard" to "OneCard", "slice" to "Slice", "jupiter" to "Jupiter", "fi " to "Fi",
    )

    fun isPhoneNumber(sender: String): Boolean {
        val s = sender.replace(" ", "").replace("-", "")
        return s.length >= 7 && s.removePrefix("+").all { it.isDigit() }
    }

    fun parse(body: String, sender: String = ""): ParsedSms? {
        val text = body.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (text.length < 15) return null
        val lower = " " + text.lowercase(Locale.ROOT) + " "
        if (skipRx.containsMatchIn(lower)) return null
        if (!accountHintRx.containsMatchIn(lower)) return null

        val type = detectType(lower) ?: return null
        val amount = findAmount(text) ?: return null
        if (amount <= 0 || amount > 10_000_000_00L) return null // over 1 crore is almost surely a misread

        val ref = refRx.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
        // UPI reference numbers (RRN) are 12 digits; "Sent Rs.. From HDFC Bank A/C .. To .. Ref 4012.." is a UPI text without the word UPI.
        val mode = detectMode(lower).let { m -> if (m == PayMode.OTHER && ref?.length == 12) PayMode.UPI else m }
        val account = accountRx.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
            ?.let { it.takeLast(4) }
        val merchant = findMerchant(text, type, mode)
        val bank = detectBank(sender.lowercase(Locale.ROOT) + " " + lower)
        return ParsedSms(amount, type, merchant, mode, account, ref, bank)
    }

    private fun detectType(lower: String): TxnType? {
        // "Rs 500 debited from A/c ... and credited to swiggy@icici": the first money word is about the user's account.
        val masked = cardWordRx.replace(lower) { " ".repeat(it.value.length) }
        val d = debitRx.find(masked)?.range?.first
        val c = creditRx.find(masked)?.range?.first
        return when {
            d == null && c == null -> null
            d == null -> TxnType.CREDIT
            c == null -> TxnType.DEBIT
            d <= c -> TxnType.DEBIT
            else -> TxnType.CREDIT
        }
    }

    private fun findAmount(text: String): Long? {
        val skipBefore = Regex("(?i)(bal|balance|limit|lmt|avl|available|outstanding|o/s|due|min)[^0-9]{0,14}$")
        for (m in amountRx.findAll(text)) {
            val before = text.substring(maxOf(0, m.range.first - 22), m.range.first)
            if (skipBefore.containsMatchIn(before)) continue
            val v = Money.parse(m.groupValues[1].trimEnd('.')) ?: continue
            return v
        }
        bareAmountRx.find(text)?.let { return Money.parse(it.groupValues[1]) }
        return null
    }

    private fun detectMode(lower: String): PayMode = when {
        Regex("\\bupi\\b|vpa|@ok|@ybl|@paytm|@ibl|@axl|@upi").containsMatchIn(lower) -> PayMode.UPI
        Regex("\\batm\\b|cash withdrawal|withdrawn").containsMatchIn(lower) -> PayMode.ATM
        Regex("card").containsMatchIn(lower) -> PayMode.CARD
        Regex("neft|imps|rtgs|net ?banking|transfer").containsMatchIn(lower) -> PayMode.NETBANKING
        Regex("wallet|paytm balance|amazon pay balance").containsMatchIn(lower) -> PayMode.WALLET
        else -> PayMode.OTHER
    }

    private fun detectBank(s: String): String? = bankNames.entries.firstOrNull { s.contains(it.key) }?.value

    private val stop = "(?=\\s+(?:on|via|using|ref|refno|ref\\.?no|upi|txn|transaction|avl|avbl|bal|from|thru|through|is|has|for|at|dated|w\\.e\\.f|not you|if not|call|sms|info|in your)\\b|\\s*[;,(]|\\.\\s|\\s*\\.$|\\s*$|\\s+[0-9]{2}[-/])"

    private val merchantDebitRx = listOf(
        Regex("(?i)\\bIST\\s+([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,40}?)\\s+(?:avl|avbl|available)"),
        Regex("(?i);\\s*([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,40}?)\\s+credited"),
        Regex("(?i)upi/p2[am]/[0-9]+/([A-Za-z0-9][A-Za-z0-9 &._'-]{1,40}?)(?=/|\\s+(?:not you|if not|call|sms|avl|bal|ref)\\b|\\s*$|\\s*[.,;(])"),
        Regex("(?i)\\b(?:trf to|transfer to|transferred to|paid to|sent to|payment to)\\s+(?:vpa\\s+)?([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,50}?)$stop"),
        Regex("(?i)\\bat\\s+([A-Za-z0-9][A-Za-z0-9 &*._'@/-]{1,50}?)$stop"),
        Regex("(?i)\\bon\\s+((?:ind\\*|pos\\*|ecom\\*)?[A-Za-z][A-Za-z0-9 &*._'@-]{1,40}?)\\.?\\s+(?:avl|avbl|available)"),
        Regex("(?i)\\bto\\s+(?:vpa\\s+)?([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,50}?)$stop"),
        Regex("(?i)\\btowards\\s+([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,50}?)$stop"),
        Regex("(?i)\\b(?:info|desc)\\s*[:-]\\s*([A-Za-z0-9*/ _.-]{2,40}?)$stop"),
    )
    private val merchantCreditRx = listOf(
        Regex("(?i)\\b(?:neft|imps|rtgs)[ -](?:cr|dr)?-?[A-Z]{4}0[A-Z0-9]{6}-([A-Za-z][A-Za-z .]{1,40}?)-"),
        Regex("(?i)upi/p2[am]/[0-9]+/([A-Za-z0-9][A-Za-z0-9 &._'-]{1,40}?)(?=/|\\s+(?:not you|if not|call|sms|avl|bal|ref)\\b|\\s*$|\\s*[.,;(])"),
        Regex("(?i)\\bfrom\\s+(?:vpa\\s+)?([A-Za-z0-9][A-Za-z0-9 &*._'@-]{1,50}?)$stop"),
        Regex("(?i)\\b(?:info|desc)\\s*[:-]\\s*([A-Za-z0-9*/ _.-]{2,40}?)$stop"),
    )

    private val badMerchant = Regex(
        "(?i)^(rs\\.?\\s*[0-9,.]+|inr\\s*[0-9,.]+|report|dispute|block|your|you|a/?c|ac|acct|account|card|bank|the|rs|inr|upi|vpa|ref|xx+[0-9]*|[0-9 ./-]+|on|debit|credit|credited|debited|" +
            "hdfc bank|icici bank|axis bank|sbi|kotak bank|.*\\ba/c\\b.*|.*\\bacct\\b.*|.*\\bbank a/?c.*|.*\\bcard (no|ending|x).*)$"
    )

    private fun findMerchant(text: String, type: TxnType, mode: PayMode): String {
        if (mode == PayMode.ATM && type == TxnType.DEBIT) return "ATM withdrawal"
        val list = if (type == TxnType.DEBIT) merchantDebitRx else merchantCreditRx
        for (rx in list) {
            for (m in rx.findAll(text)) {
                val raw = m.groupValues[1].trim()
                val cleaned = cleanMerchant(raw) ?: continue
                return cleaned
            }
        }
        return when {
            mode == PayMode.ATM -> "ATM withdrawal"
            type == TxnType.CREDIT -> "Money received"
            mode == PayMode.UPI -> "UPI payment"
            mode == PayMode.CARD -> "Card payment"
            else -> "Bank debit"
        }
    }

    fun cleanMerchant(raw: String): String? {
        var s = raw.trim().trim('.', ',', ';', ':', '-', '/', '*', ' ')
        s = s.replace(Regex("(?i)^(vpa|upi|ind\\*|pos\\*|ecom\\*|pos |upi-|mr\\.?|mrs\\.?|ms\\.?)\\s*"), "")
        s = s.replace(Regex("(?i)\\s+(pvt\\.?\\s*ltd\\.?|private limited|ltd\\.?|limited|india|llp)$"), "")
        if (s.contains('@')) {
            // UPI ID: keep the readable part before @ ("swiggy@icici" -> "Swiggy", "9876543210@ybl" -> keep whole id).
            val local = s.substringBefore('@')
            s = if (local.any { it.isLetter() }) local.replace(Regex("[._-]+"), " ").replace(Regex("[0-9]{5,}"), "").trim() else s
        }
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.length < 2 || badMerchant.matches(s)) return null
        return titleCase(s)
    }

    fun titleCase(s: String): String {
        if (s.contains('@')) return s.lowercase(Locale.ROOT)
        return s.split(' ').joinToString(" ") { w ->
            when {
                w.isEmpty() -> w
                w.length <= 3 && w.all { it.isUpperCase() || it.isDigit() } && w.any { it.isLetter() } && w.length <= 3 -> w
                else -> w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }
    }
}
