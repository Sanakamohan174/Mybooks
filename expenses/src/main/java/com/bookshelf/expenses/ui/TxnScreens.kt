@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.bookshelf.expenses.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.Categories
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.core.Months
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.PayMode
import com.bookshelf.expenses.core.Source
import com.bookshelf.expenses.core.Txn
import com.bookshelf.expenses.core.TxnType
import java.util.Calendar

private enum class Filter(val label: String) { ALL("All"), SPENT("Spent"), RECEIVED("Received"), SPLIT("Split"), NOT_COUNTED("Not counted") }

@Composable
fun ExpensesScreen(vm: AppViewModel, data: AppData) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val shares = remember(data) { Ops.shareTxns(data) }
    val list = remember(data, vm.month, query, filter, category) {
        (data.txns + shares).filter { Months.of(it.time) == vm.month }
            .filter { query.isBlank() || it.merchant.contains(query, true) || it.note.contains(query, true) || it.category.contains(query, true) }
            .filter {
                when (filter) {
                    Filter.ALL -> true
                    Filter.SPENT -> it.type == TxnType.DEBIT && !it.excluded
                    Filter.RECEIVED -> it.type == TxnType.CREDIT
                    Filter.SPLIT -> it.myShareOverride != null || it.id.startsWith("share-")
                    Filter.NOT_COUNTED -> it.excluded
                }
            }
            .filter { category == null || it.category == category }
            .sortedByDescending { it.time }
    }
    val total = list.sumOf { it.spentAmount }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Expenses", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                    MonthSwitcher(vm.month, { vm.month = it })
                }
            }
            item {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search shop, note or category") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    shape = RoundedCornerShape(16.dp),
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Filter.entries.forEach { f -> FilterChip(filter == f, { filter = f }, { Text(f.label) }) }
                    if (category != null) FilterChip(true, { category = null }, { Text("$category ✕") })
                }
            }
            item {
                Text("${list.size} items · ${Money.format(total)} spent", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (list.isEmpty()) item { EmptyState("No expenses", "Nothing matches for ${Months.label(vm.month)}.") }
            var lastDay = ""
            list.forEach { t ->
                val day = dayLabel(t.time)
                if (day != lastDay) {
                    lastDay = day
                    item(key = "d$day") { Text(day, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
                }
                item(key = t.id) { TxnRow(t) { openTxn(vm, t) } }
            }
        }
        FloatingActionButton(onClick = { vm.open(Screen.EditTxn(null)) }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Filled.Add, "Add expense")
        }
    }
}

@Composable
fun TxnDetailScreen(vm: AppViewModel, data: AppData, id: String) {
    val t = data.txns.firstOrNull { it.id == id }
    if (t == null) { BackBar("Expense", { vm.back() }); EmptyState("Not found", "This expense was deleted."); return }
    var confirmDelete by remember { mutableStateOf(false) }
    var catDialog by remember { mutableStateOf(false) }
    val linkedExpense = data.groupExpenses.firstOrNull { it.id == t.linkedGroupExpenseId }
    val linkedSettle = data.settlements.firstOrNull { it.id == t.linkedSettlementId }
    Column(Modifier.fillMaxSize()) {
        BackBar("Details", { vm.back() }) {
            IconButton(onClick = { vm.open(Screen.EditTxn(t.id)) }) { Icon(Icons.Filled.Edit, "Edit") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CategoryBadge(t.category, 64.dp)
                Spacer(Modifier.height(10.dp))
                Text(t.merchant, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (t.type == TxnType.CREDIT) "+" else "") + Money.format(t.amount, alwaysDecimals = true),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                    color = if (t.type == TxnType.CREDIT) Owed else MaterialTheme.colorScheme.onSurface,
                )
                Text("${dateLabel(t.time)}, ${timeLabel(t.time)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard {
                InfoRow("Category", t.category) { catDialog = true }
                InfoRow(
                    if (t.type == TxnType.DEBIT) "Paid by" else "Received in",
                    listOfNotNull(t.mode.takeIf { it != PayMode.OTHER || t.account == null }?.label, t.account?.let { "a/c ··$it" }).joinToString(" · "),
                )
                if (t.ref != null) InfoRow("Reference", t.ref)
                if (t.note.isNotBlank()) InfoRow("Note", t.note)
                if (t.myShareOverride != null) InfoRow("Your share", Money.format(t.myShareOverride))
                if (t.excluded) InfoRow("Counted in spending", "No (${t.excludeReason ?: "not an expense"})")
                InfoRow("Added", if (t.source == Source.SMS) "From a bank text" else "By hand")
            }
            if (t.type == TxnType.DEBIT && linkedExpense == null && linkedSettle == null) {
                Button(onClick = { vm.open(Screen.EditSplit(txnId = t.id)) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CallSplit, null); HSpace(8.dp); Text("Split with friends")
                }
            }
            if (linkedExpense != null) {
                FilledTonalButton(onClick = { vm.open(Screen.EditSplit(groupId = linkedExpense.groupId, editId = linkedExpense.id)) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CallSplit, null); HSpace(8.dp)
                    Text("Split in ${data.groups.firstOrNull { it.id == linkedExpense.groupId }?.let { if (it.direct) "with ${it.name}" else it.name } ?: "a group"}")
                }
            }
            if (linkedSettle == null && linkedExpense == null && data.people.isNotEmpty()) {
                OutlinedButton(onClick = { vm.open(Screen.LinkSettle(t.id)) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Handshake, null); HSpace(8.dp)
                    Text(if (t.type == TxnType.DEBIT) "This was me paying a friend back" else "This was a friend paying me back")
                }
            }
            if (linkedSettle != null) {
                OutlinedButton(onClick = { vm.deleteSettlement(linkedSettle.id) }, Modifier.fillMaxWidth()) { Text("Undo settle-up with ${data.personName(if (linkedSettle.fromId == "me") linkedSettle.toId else linkedSettle.fromId)}") }
            }
            if (linkedSettle == null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Count in my spending")
                        Text("Turn off for transfers to your own account, investments and the like.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(!t.excluded, { on -> vm.saveTxn(t.copy(excluded = !on, excludeReason = if (on) null else "Not an expense")) })
                }
            }
            if (t.smsBody != null) {
                SectionCard {
                    Text("Original text from ${t.smsSender ?: "bank"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(t.smsBody, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
    if (catDialog) CategoryDialog(t.category, t.merchant, onDismiss = { catDialog = false }) { cat, all ->
        vm.setCategory(t.id, cat, all); catDialog = false
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this expense?") },
        text = { Text("The bank text stays on your phone. It will not be added again on the next scan.") },
        confirmButton = { TextButton({ vm.deleteTxn(t.id); confirmDelete = false; vm.back() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(value, modifier = Modifier.weight(0.6f), color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun CategoryDialog(current: String, merchant: String?, onDismiss: () -> Unit, onPick: (String, Boolean) -> Unit) {
    var applyAll by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Categories.all.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c.name, applyAll) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadge(c.name, 32.dp); HSpace(12.dp)
                        Text(c.name, fontWeight = if (c.name == current) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                if (merchant != null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { applyAll = !applyAll }) {
                        Checkbox(applyAll, { applyAll = it })
                        Text("Use for all from $merchant", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

/** Add an expense by hand, or edit one. */
@Composable
fun EditTxnScreen(vm: AppViewModel, data: AppData, id: String?) {
    val old = id?.let { i -> data.txns.firstOrNull { it.id == i } }
    var amount by rememberSaveable { mutableStateOf(old?.let { Money.toInput(it.amount) } ?: "") }
    var title by rememberSaveable { mutableStateOf(old?.merchant ?: "") }
    var category by rememberSaveable { mutableStateOf(old?.category ?: Categories.FOOD) }
    var type by rememberSaveable { mutableStateOf(old?.type ?: TxnType.DEBIT) }
    var mode by rememberSaveable { mutableStateOf(old?.mode ?: PayMode.CASH) }
    var note by rememberSaveable { mutableStateOf(old?.note ?: "") }
    var time by rememberSaveable { mutableStateOf(old?.time ?: System.currentTimeMillis()) }
    var catDialog by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val parsed = Money.parse(amount)
    Column(Modifier.fillMaxSize()) {
        BackBar(if (old == null) "Add expense" else "Edit", { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(TxnType.DEBIT to "Spent", TxnType.CREDIT to "Received").forEachIndexed { i, (v, l) ->
                    SegmentedButton(type == v, { type = v; if (v == TxnType.CREDIT) category = Categories.INCOME else if (category == Categories.INCOME) category = Categories.OTHER },
                        SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                }
            }
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = amount.isNotBlank() && parsed == null)
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(if (type == TxnType.DEBIT) "What for / where" else "From") }, singleLine = true)
            Row(Modifier.fillMaxWidth().clickable { catDialog = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(category); HSpace(12.dp)
                Column { Text("Category", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(category) }
            }
            Row(Modifier.fillMaxWidth().clickable {
                val c = Calendar.getInstance().apply { timeInMillis = time }
                DatePickerDialog(ctx, { _, y, m, dd ->
                    val n = Calendar.getInstance().apply { timeInMillis = time; set(y, m, dd) }
                    time = n.timeInMillis
                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
            }.padding(vertical = 4.dp)) {
                Column { Text("Date", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(dateLabel(time)) }
            }
            Text("Paid with", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PayMode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.label) }) }
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") })
            Button(
                onClick = {
                    val t = (old ?: Txn(Ops.newId(), 0, type, "", category, time, Source.MANUAL)).copy(
                        amount = parsed!!, type = type, merchant = title.trim().ifEmpty { category }, category = category,
                        time = time, mode = mode, note = note.trim(),
                    )
                    vm.saveTxn(t)
                    // A changed amount no longer matches its split; keep the share in step for an equal split is the user's call, so just go back.
                    vm.back()
                },
                enabled = parsed != null,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
        }
    }
    if (catDialog) CategoryDialog(category, null, { catDialog = false }) { c, _ -> category = c; catDialog = false }
}

/** Bank texts waiting to be added (when automatic adding is off). */
@Composable
fun ReviewScreen(vm: AppViewModel, data: AppData) {
    Column(Modifier.fillMaxSize()) {
        BackBar("Review bank texts", { vm.back() }) {
            if (data.pending.isNotEmpty()) TextButton({ vm.acceptPending(data.pending.map { it.key }) }) { Text("Add all") }
        }
        if (data.pending.isEmpty()) { EmptyState("All done", "New bank texts will wait here for you."); return }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(data.pending.sortedByDescending { it.time }, key = { it.key }) { p ->
                val cat = Categories.guess(p.parsed.merchant, p.parsed.type, p.parsed.mode, data.learnedCategories)
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryBadge(cat); HSpace(12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(p.parsed.merchant, fontWeight = FontWeight.SemiBold)
                            Text("${dayLabel(p.time)} · ${p.parsed.bank ?: p.sender}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text((if (p.parsed.type == TxnType.CREDIT) "+" else "") + Money.format(p.parsed.amount), fontWeight = FontWeight.Bold,
                            color = if (p.parsed.type == TxnType.CREDIT) Owed else MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(p.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton({ vm.ignorePending(listOf(p.key)) }) { Text("Ignore") }
                        FilledTonalButton({ vm.acceptPending(listOf(p.key)) }) { Text("Add") }
                    }
                }
            }
        }
    }
}

/** Marks a bank transaction as a settle-up with a friend. */
@Composable
fun LinkSettleScreen(vm: AppViewModel, data: AppData, txnId: String) {
    val t = data.txns.firstOrNull { it.id == txnId } ?: run { vm.back(); return }
    val balances = remember(data) { Ops.friendBalances(data).associateBy { it.person.id } }
    Column(Modifier.fillMaxSize()) {
        BackBar(if (t.type == TxnType.DEBIT) "Who did you pay back?" else "Who paid you back?", { vm.back() })
        Text(
            "${Money.format(t.amount)} · ${t.merchant}. It will count as a settle-up, not as spending or income.",
            Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val sorted = data.people.sortedByDescending {
                val n = balances[it.id]?.net ?: 0
                if (t.type == TxnType.DEBIT) -n else n
            }
            items(sorted, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.settleFromTxn(t.id, p.id); vm.back(); vm.message = "Recorded as a settle-up with ${p.name}." }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p.name); HSpace(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        BalanceText(balances[p.id]?.net ?: 0, small = true)
                    }
                }
            }
        }
    }
}
