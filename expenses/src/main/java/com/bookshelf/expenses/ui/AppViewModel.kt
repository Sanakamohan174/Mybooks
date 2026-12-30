package com.bookshelf.expenses.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.GroupExpense
import com.bookshelf.expenses.core.Months
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.Settings
import com.bookshelf.expenses.core.Settlement
import com.bookshelf.expenses.core.Txn
import com.bookshelf.expenses.data.Repository
import com.bookshelf.expenses.sms.ScanResult
import com.bookshelf.expenses.sms.SmsReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screens shown on top of the four tabs. */
sealed interface Screen {
    data class TxnDetail(val id: String) : Screen
    data class EditTxn(val id: String?) : Screen
    data object Review : Screen
    data class GroupDetail(val id: String) : Screen
    data class FriendDetail(val id: String) : Screen
    data class EditGroup(val id: String?) : Screen
    /** New or edited split expense. [personId] starts it with one friend, [txnId] starts it from a bank transaction. */
    data class EditSplit(val groupId: String? = null, val personId: String? = null, val txnId: String? = null, val editId: String? = null) : Screen
    data class SettleUp(val groupId: String, val fromId: String, val toId: String, val amount: Long) : Screen
    data class LinkSettle(val txnId: String) : Screen
}

enum class Tab(val label: String) { HOME("Home"), EXPENSES("Expenses"), SPLIT("Split"), SETTINGS("Settings") }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository.get(app)
    val data: StateFlow<AppData> = repo.data

    var tab by mutableStateOf(Tab.HOME)
    var month by mutableStateOf(Months.of(System.currentTimeMillis()))
    val stack = mutableStateListOf<Screen>()
    var scanning by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** Shows the steps for allowing SMS by hand in the phone's settings. */
    var smsHelp by mutableStateOf(false)

    fun open(s: Screen) { stack.add(s) }
    fun back(): Boolean = if (stack.isEmpty()) false else { stack.removeAt(stack.lastIndex); true }
    fun replaceTop(s: Screen) { if (stack.isNotEmpty()) stack[stack.lastIndex] = s else stack.add(s) }

    fun scan(days: Int, onDone: (ScanResult) -> Unit = {}) {
        if (scanning) return
        scanning = true
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { SmsReader.scanInbox(getApplication(), days) }
            scanning = false
            message = when {
                r.looked == 0 -> "No texts found in that period."
                r.added + r.pending == 0 -> "Looked at ${r.looked} texts. No new transactions."
                r.pending > 0 -> "Found ${r.pending} new transactions to review."
                else -> "Added ${r.added} new transactions from ${r.looked} texts."
            }
            onDone(r)
        }
    }

    fun settings(change: (Settings) -> Settings) = repo.update { it.copy(settings = change(it.settings)) }

    fun saveTxn(t: Txn) = repo.update { Ops.upsertTxn(it, t) }
    fun deleteTxn(id: String) = repo.update { Ops.deleteTxn(it, id) }
    fun setCategory(id: String, cat: String, applyToSame: Boolean) = repo.update { Ops.setCategory(it, id, cat, applyToSame) }
    fun acceptPending(keys: Collection<String>) = repo.update { Ops.acceptPending(it, keys) }
    fun ignorePending(keys: Collection<String>) = repo.update { Ops.ignorePending(it, keys) }

    fun saveGroupExpense(e: GroupExpense) = repo.update { Ops.saveGroupExpense(it, e) }
    fun deleteGroupExpense(id: String) = repo.update { Ops.deleteGroupExpense(it, id) }
    fun addSettlement(s: Settlement) = repo.update { Ops.addSettlement(it, s) }
    fun deleteSettlement(id: String) = repo.update { Ops.deleteSettlement(it, id) }
    fun settleFromTxn(txnId: String, personId: String) = repo.update { Ops.settleFromTxn(it, txnId, personId, System.currentTimeMillis()) }

    fun addPerson(name: String): String {
        var id = ""
        repo.update { d -> val (nd, p) = Ops.addPerson(d, name); id = p.id; nd }
        return id
    }

    fun deleteGroup(id: String) = repo.update { Ops.deleteGroup(it, id) }

    /** Group for a one-to-one expense with [personId], created if needed. */
    fun directGroup(personId: String): String {
        var id = ""
        repo.update { d -> val (nd, g) = Ops.directGroup(d, personId, System.currentTimeMillis()); id = g.id; nd }
        return id
    }
}
