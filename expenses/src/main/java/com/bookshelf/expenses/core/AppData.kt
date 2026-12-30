package com.bookshelf.expenses.core

import org.json.JSONArray
import org.json.JSONObject

/** Everything the app keeps, in one file on the phone. */
data class AppData(
    val txns: List<Txn> = emptyList(),
    val pending: List<Pending> = emptyList(),
    /** Keys of texts already looked at (added, ignored or skipped), so a rescan never brings them back. */
    val seenSms: Set<String> = emptySet(),
    val people: List<Person> = emptyList(),
    val groups: List<Group> = emptyList(),
    val groupExpenses: List<GroupExpense> = emptyList(),
    val settlements: List<Settlement> = emptyList(),
    /** merchant (lower case) -> category the user chose. */
    val learnedCategories: Map<String, String> = emptyMap(),
    val settings: Settings = Settings(),
    val lastScan: Long = 0,
) {
    fun personName(id: String): String = if (id == ME) "You" else people.firstOrNull { it.id == id }?.name ?: "Someone"
}

/** Hand-written JSON so release builds need no reflection rules. */
object AppDataJson {
    const val VERSION = 1

    fun encode(d: AppData): String = JSONObject().apply {
        put("version", VERSION)
        put("txns", JSONArray(d.txns.map(::txn)))
        put("pending", JSONArray(d.pending.map { p ->
            JSONObject().put("key", p.key).put("sender", p.sender).put("body", p.body).put("time", p.time).put("parsed", parsed(p.parsed))
        }))
        put("seenSms", JSONArray(d.seenSms.toList()))
        put("people", JSONArray(d.people.map { JSONObject().put("id", it.id).put("name", it.name).putOpt("phone", it.phone) }))
        put("groups", JSONArray(d.groups.map {
            JSONObject().put("id", it.id).put("name", it.name).put("members", JSONArray(it.memberIds)).put("createdAt", it.createdAt).put("direct", it.direct)
        }))
        put("groupExpenses", JSONArray(d.groupExpenses.map { e ->
            JSONObject().put("id", e.id).put("groupId", e.groupId).put("title", e.title).put("amount", e.amount)
                .put("paidBy", longMap(e.paidBy)).put("owed", longMap(e.owed)).put("splitType", e.splitType.name)
                .put("splitInput", JSONObject().apply { e.splitInput.forEach { (k, v) -> put(k, v) } })
                .put("category", e.category).put("time", e.time).putOpt("linkedTxnId", e.linkedTxnId).put("note", e.note)
        }))
        put("settlements", JSONArray(d.settlements.map { s ->
            JSONObject().put("id", s.id).put("groupId", s.groupId).put("from", s.fromId).put("to", s.toId).put("amount", s.amount)
                .put("time", s.time).putOpt("linkedTxnId", s.linkedTxnId).put("note", s.note)
        }))
        put("learned", JSONObject().apply { d.learnedCategories.forEach { (k, v) -> put(k, v) } })
        val st = d.settings
        put("settings", JSONObject().put("myName", st.myName).put("smsEnabled", st.smsEnabled).put("autoAdd", st.autoAdd)
            .put("includePhoneSenders", st.includePhoneSenders).put("notify", st.notify).put("monthlyBudget", st.monthlyBudget)
            .put("onboarded", st.onboarded))
        put("lastScan", d.lastScan)
    }.toString()

    fun decode(json: String): AppData {
        val o = JSONObject(json)
        val st = o.optJSONObject("settings") ?: JSONObject()
        val def = Settings()
        return AppData(
            txns = o.optJSONArray("txns").objects().map(::txn),
            pending = o.optJSONArray("pending").objects().mapNotNull { p ->
                val parsed = p.optJSONObject("parsed")?.let(::parsed) ?: return@mapNotNull null
                Pending(p.getString("key"), parsed, p.optString("sender"), p.optString("body"), p.optLong("time"))
            },
            seenSms = o.optJSONArray("seenSms").strings().toSet(),
            people = o.optJSONArray("people").objects().map { Person(it.getString("id"), it.getString("name"), it.optStr("phone")) },
            groups = o.optJSONArray("groups").objects().map {
                Group(it.getString("id"), it.getString("name"), it.optJSONArray("members").strings(), it.optLong("createdAt"), it.optBoolean("direct"))
            },
            groupExpenses = o.optJSONArray("groupExpenses").objects().map { e ->
                GroupExpense(
                    e.getString("id"), e.getString("groupId"), e.optString("title"), e.getLong("amount"),
                    longMap(e.optJSONObject("paidBy")), longMap(e.optJSONObject("owed")),
                    runCatching { SplitType.valueOf(e.optString("splitType")) }.getOrDefault(SplitType.EQUAL),
                    e.optJSONObject("splitInput")?.let { si -> si.keys().asSequence().associateWith { si.getDouble(it) } } ?: emptyMap(),
                    e.optString("category", Categories.OTHER), e.optLong("time"), e.optStr("linkedTxnId"), e.optString("note"),
                )
            },
            settlements = o.optJSONArray("settlements").objects().map { s ->
                Settlement(s.getString("id"), s.getString("groupId"), s.getString("from"), s.getString("to"), s.getLong("amount"),
                    s.optLong("time"), s.optStr("linkedTxnId"), s.optString("note"))
            },
            learnedCategories = o.optJSONObject("learned")?.let { l -> l.keys().asSequence().associateWith { l.getString(it) } } ?: emptyMap(),
            settings = Settings(
                myName = st.optString("myName", def.myName),
                smsEnabled = st.optBoolean("smsEnabled", def.smsEnabled),
                autoAdd = st.optBoolean("autoAdd", def.autoAdd),
                includePhoneSenders = st.optBoolean("includePhoneSenders", def.includePhoneSenders),
                notify = st.optBoolean("notify", def.notify),
                monthlyBudget = st.optLong("monthlyBudget", def.monthlyBudget),
                onboarded = st.optBoolean("onboarded", def.onboarded),
            ),
            lastScan = o.optLong("lastScan"),
        )
    }

    private fun txn(t: Txn) = JSONObject().put("id", t.id).put("amount", t.amount).put("type", t.type.name).put("merchant", t.merchant)
        .put("category", t.category).put("time", t.time).put("source", t.source.name).put("mode", t.mode.name)
        .putOpt("account", t.account).putOpt("ref", t.ref).put("note", t.note).putOpt("smsSender", t.smsSender).putOpt("smsBody", t.smsBody)
        .put("excluded", t.excluded).putOpt("excludeReason", t.excludeReason).putOpt("myShare", t.myShareOverride)
        .putOpt("linkedGroupExpenseId", t.linkedGroupExpenseId).putOpt("linkedSettlementId", t.linkedSettlementId)

    private fun txn(o: JSONObject) = Txn(
        id = o.getString("id"), amount = o.getLong("amount"),
        type = runCatching { TxnType.valueOf(o.getString("type")) }.getOrDefault(TxnType.DEBIT),
        merchant = o.optString("merchant"), category = o.optString("category", Categories.OTHER), time = o.optLong("time"),
        source = runCatching { Source.valueOf(o.getString("source")) }.getOrDefault(Source.MANUAL),
        mode = runCatching { PayMode.valueOf(o.getString("mode")) }.getOrDefault(PayMode.OTHER),
        account = o.optStr("account"), ref = o.optStr("ref"), note = o.optString("note"),
        smsSender = o.optStr("smsSender"), smsBody = o.optStr("smsBody"),
        excluded = o.optBoolean("excluded"), excludeReason = o.optStr("excludeReason"),
        myShareOverride = if (o.has("myShare") && !o.isNull("myShare")) o.getLong("myShare") else null,
        linkedGroupExpenseId = o.optStr("linkedGroupExpenseId"), linkedSettlementId = o.optStr("linkedSettlementId"),
    )

    private fun parsed(p: ParsedSms) = JSONObject().put("amount", p.amount).put("type", p.type.name).put("merchant", p.merchant)
        .put("mode", p.mode.name).putOpt("account", p.account).putOpt("ref", p.ref).putOpt("bank", p.bank)

    private fun parsed(o: JSONObject) = ParsedSms(
        o.getLong("amount"), runCatching { TxnType.valueOf(o.getString("type")) }.getOrDefault(TxnType.DEBIT), o.optString("merchant"),
        runCatching { PayMode.valueOf(o.getString("mode")) }.getOrDefault(PayMode.OTHER), o.optStr("account"), o.optStr("ref"), o.optStr("bank"),
    )

    private fun longMap(m: Map<String, Long>) = JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }
    private fun longMap(o: JSONObject?): Map<String, Long> = o?.let { j -> j.keys().asSequence().associateWith { j.getLong(it) } } ?: emptyMap()

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
    private fun JSONObject.optStr(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null
}
