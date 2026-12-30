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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.Categories
import com.bookshelf.expenses.core.Group
import com.bookshelf.expenses.core.GroupExpense
import com.bookshelf.expenses.core.ME
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.Settlement
import com.bookshelf.expenses.core.SplitType
import com.bookshelf.expenses.core.Splits
import java.util.Calendar

fun groupLabel(d: AppData, g: Group): String = if (g.direct) "With ${g.memberIds.filter { it != ME }.joinToString { d.personName(it) }}" else g.name

@Composable
fun SplitScreen(vm: AppViewModel, data: AppData) {
    var page by rememberSaveable { mutableStateOf(0) }
    val totals = remember(data) { Ops.totals(data) }
    val friends = remember(data) { Ops.friendBalances(data).sortedByDescending { kotlin.math.abs(it.net) } }
    var addFriend by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp)) {
                Text("Split", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val net = totals.first - totals.second
                Text(
                    when {
                        net > 0 -> "Overall, you are owed ${Money.format(net)}"
                        net < 0 -> "Overall, you owe ${Money.format(-net)}"
                        else -> "You are all settled up"
                    },
                    color = if (net > 0) Owed else if (net < 0) Owe else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            PrimaryTabRow(selectedTabIndex = page, containerColor = MaterialTheme.colorScheme.background) {
                Tab(page == 0, { page = 0 }, text = { Text("Friends") })
                Tab(page == 1, { page = 1 }, text = { Text("Groups") })
            }
            LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page == 0) {
                    if (friends.isEmpty()) item { EmptyState("No friends yet", "Add the people you share costs with.") }
                    items(friends, key = { it.person.id }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.open(Screen.FriendDetail(f.person.id)) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(f.person.name); HSpace(12.dp)
                            Column(Modifier.weight(1f)) {
                                Text(f.person.name, fontWeight = FontWeight.SemiBold)
                                if (f.perGroup.size > 1) Text("in ${f.perGroup.size} groups", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            BalanceText(f.net, small = true)
                        }
                    }
                    item { TextButton({ addFriend = true }) { Icon(Icons.Filled.PersonAdd, null); HSpace(8.dp); Text("Add friend") } }
                } else {
                    val groups = data.groups.filter { !it.direct }
                    if (groups.isEmpty()) item { EmptyState("No groups yet", "Make a group for a trip, your flat or a team lunch.") }
                    items(groups, key = { it.id }) { g ->
                        val mine = Ops.groupBalances(data, g.id)[ME] ?: 0
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.open(Screen.GroupDetail(g.id)) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(g.name); HSpace(12.dp)
                            Column(Modifier.weight(1f)) {
                                Text(g.name, fontWeight = FontWeight.SemiBold)
                                Text("${g.memberIds.size} people", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                when { mine > 0 -> "you get ${Money.format(mine)}"; mine < 0 -> "you owe ${Money.format(-mine)}"; else -> "settled" },
                                color = if (mine > 0) Owed else if (mine < 0) Owe else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    item { TextButton({ vm.open(Screen.EditGroup(null)) }) { Icon(Icons.Filled.GroupAdd, null); HSpace(8.dp); Text("New group") } }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.open(Screen.EditSplit()) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Split an expense") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (addFriend) NameDialog("Add friend", "Name", "", { addFriend = false }) { vm.addPerson(it); addFriend = false }
}

@Composable
fun NameDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ActivityList(vm: AppViewModel, data: AppData, groupIds: Set<String>, personId: String? = null) {
    val exps = data.groupExpenses.filter { it.groupId in groupIds && (personId == null || personId in it.owed || personId in it.paidBy) }
    val sets = data.settlements.filter { it.groupId in groupIds && (personId == null || it.fromId == personId || it.toId == personId) }
    val items = (exps.map { it.time to (it as Any) } + sets.map { it.time to (it as Any) }).sortedByDescending { it.first }
    if (items.isEmpty()) EmptyState("No expenses yet", "Tap \"Add expense\" to split something.")
    items.forEach { (_, item) -> androidx.compose.runtime.key(if (item is GroupExpense) item.id else (item as Settlement).id) {
        when (item) {
            is GroupExpense -> {
                val payer = item.paidBy.keys.firstOrNull() ?: ME
                val mine = (item.paidBy[ME] ?: 0) - (item.owed[ME] ?: 0)
                Row(
                    Modifier.fillMaxWidth().clickable { vm.open(Screen.EditSplit(groupId = item.groupId, editId = item.id)) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryBadge(item.category); HSpace(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${dayLabel(item.time)} · ${data.personName(payer)} paid ${Money.format(item.amount)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        when { mine > 0 -> "you lent\n${Money.format(mine)}"; mine < 0 -> "you borrowed\n${Money.format(-mine)}"; else -> "not involved" },
                        style = MaterialTheme.typography.bodySmall, color = if (mine > 0) Owed else if (mine < 0) Owe else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            is Settlement -> {
                var ask by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { ask = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("💸", modifier = Modifier.width(40.dp), style = MaterialTheme.typography.titleLarge); HSpace(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text("${data.personName(item.fromId)} paid ${data.personName(item.toId)} ${Money.format(item.amount)}")
                        Text(dayLabel(item.time) + if (item.linkedTxnId != null) " · from a bank text" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (ask) AlertDialog(
                    onDismissRequest = { ask = false },
                    title = { Text("Delete this payment?") },
                    text = { Text("The balance goes back to what it was before.") },
                    confirmButton = { TextButton({ vm.deleteSettlement(item.id); ask = false }) { Text("Delete") } },
                    dismissButton = { TextButton({ ask = false }) { Text("Cancel") } },
                )
            }
        }
    } }
}

@Composable
fun GroupDetailScreen(vm: AppViewModel, data: AppData, id: String) {
    val g = data.groups.firstOrNull { it.id == id } ?: run { BackBar("Group", { vm.back() }); EmptyState("Not found", "This group was deleted."); return }
    val transfers = remember(data) { Ops.groupTransfers(data, id) }
    val bal = remember(data) { Ops.groupBalances(data, id) }
    var confirmDelete by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackBar(groupLabel(data, g), { vm.back() }) {
                if (!g.direct) IconButton({ vm.open(Screen.EditGroup(g.id)) }) { Icon(Icons.Filled.Edit, "Edit group") }
                IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete group") }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCard {
                    Text("Balances", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    g.memberIds.forEach { m ->
                        val b = bal[m] ?: 0
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(data.personName(m), 28.dp); HSpace(10.dp)
                            Text(data.personName(m), Modifier.weight(1f))
                            Text(
                                when { b > 0 -> "gets back ${Money.format(b)}"; b < 0 -> "owes ${Money.format(-b)}"; else -> "settled" },
                                color = if (b > 0) Owed else if (b < 0) Owe else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                if (transfers.isNotEmpty()) SectionCard {
                    Text("Fewest payments to settle", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    transfers.forEach { t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${data.personName(t.fromId)} → ${data.personName(t.toId)}", Modifier.weight(1f))
                            Text(Money.format(t.amount), fontWeight = FontWeight.SemiBold)
                            HSpace(8.dp)
                            FilledTonalButton({ vm.open(Screen.SettleUp(g.id, t.fromId, t.toId, t.amount)) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Settle") }
                        }
                    }
                }
                SectionTitle("Activity")
                ActivityList(vm, data, setOf(g.id))
            }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.open(Screen.EditSplit(groupId = g.id)) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add expense") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${groupLabel(data, g)}?") },
        text = { Text(if (transfers.isEmpty()) "All its expenses and payments are removed." else "This group still has open balances. All its expenses and payments are removed.") },
        confirmButton = { TextButton({ vm.deleteGroup(g.id); confirmDelete = false; vm.back() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
fun FriendDetailScreen(vm: AppViewModel, data: AppData, id: String) {
    val p = data.people.firstOrNull { it.id == id } ?: run { vm.back(); return }
    val fb = remember(data) { Ops.friendBalances(data).first { it.person.id == id } }
    var rename by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackBar(p.name, { vm.back() }) { IconButton({ rename = true }) { Icon(Icons.Filled.Edit, "Rename") } }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(p.name, 48.dp); HSpace(12.dp)
                        Column {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            BalanceText(fb.net)
                        }
                    }
                    fb.perGroup.forEach { (g, amt) ->
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(groupLabel(data, g), style = MaterialTheme.typography.bodyMedium)
                                BalanceText(amt, small = true)
                            }
                            OutlinedButton({
                                if (amt > 0) vm.open(Screen.SettleUp(g.id, p.id, ME, amt)) else vm.open(Screen.SettleUp(g.id, ME, p.id, -amt))
                            }) { Text("Settle") }
                        }
                    }
                }
                SectionTitle("Shared expenses")
                ActivityList(vm, data, data.groups.filter { id in it.memberIds }.map { it.id }.toSet(), personId = id)
            }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.open(Screen.EditSplit(personId = p.id)) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add expense") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (rename) NameDialog("Rename", "Name", p.name, { rename = false }) { n -> vm.repo.update { Ops.renamePerson(it, p.id, n) }; rename = false }
}

@Composable
fun EditGroupScreen(vm: AppViewModel, data: AppData, id: String?) {
    val old = id?.let { i -> data.groups.firstOrNull { it.id == i } }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    val selected = remember { mutableStateMapOf<String, Boolean>().apply { old?.memberIds?.forEach { put(it, true) } } }
    var addFriend by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackBar(if (old == null) "New group" else "Edit group", { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Group name (Goa trip, Flat, Office lunch)") }, singleLine = true)
            Text("Members", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(true, null, enabled = false); Text("You") }
            data.people.forEach { p ->
                val inUse = old != null && data.groupExpenses.any { it.groupId == old.id && (p.id in it.owed || p.id in it.paidBy) }
                Row(Modifier.fillMaxWidth().clickable(enabled = !inUse) { selected[p.id] = !(selected[p.id] ?: false) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(selected[p.id] == true, { if (!inUse) selected[p.id] = it }, enabled = !inUse)
                    Avatar(p.name, 28.dp); HSpace(10.dp); Text(p.name)
                    if (inUse) Text("  (has expenses)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton({ addFriend = true }) { Icon(Icons.Filled.PersonAdd, null); HSpace(8.dp); Text("Add a new person") }
            val members = selected.filterValues { it }.keys.filter { it != ME }
            Button(
                onClick = {
                    if (old == null) {
                        var gid = ""
                        vm.repo.update { d -> val (nd, g) = Ops.addGroup(d, name, members, System.currentTimeMillis()); gid = g.id; nd }
                        vm.replaceTop(Screen.GroupDetail(gid))
                    } else {
                        vm.repo.update { Ops.updateGroup(it, old.copy(name = name.trim(), memberIds = listOf(ME) + members)) }
                        vm.back()
                    }
                },
                enabled = name.isNotBlank() && members.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
        }
    }
    if (addFriend) NameDialog("Add person", "Name", "", { addFriend = false }) { n -> val pid = vm.addPerson(n); selected[pid] = true; addFriend = false }
}

/** Add or edit a split expense: amount, who paid, who shares and how. */
@Composable
fun EditSplitScreen(vm: AppViewModel, data: AppData, s: Screen.EditSplit) {
    val old = s.editId?.let { i -> data.groupExpenses.firstOrNull { it.id == i } }
    val fromTxn = (s.txnId ?: old?.linkedTxnId)?.let { i -> data.txns.firstOrNull { it.id == i } }
    val ctx = LocalContext.current

    // Where it goes: a group, or one friend (their hidden one-to-one group).
    var groupId by rememberSaveable { mutableStateOf(old?.groupId ?: s.groupId) }
    var personId by rememberSaveable { mutableStateOf(s.personId) }
    var title by rememberSaveable { mutableStateOf(old?.title ?: fromTxn?.merchant ?: "") }
    var amount by rememberSaveable { mutableStateOf((old?.amount ?: fromTxn?.amount)?.let { Money.toInput(it) } ?: "") }
    var category by rememberSaveable { mutableStateOf(old?.category ?: fromTxn?.category ?: Categories.FOOD) }
    var time by rememberSaveable { mutableStateOf(old?.time ?: fromTxn?.time ?: System.currentTimeMillis()) }
    var payer by rememberSaveable { mutableStateOf(old?.paidBy?.keys?.firstOrNull() ?: ME) }
    var type by rememberSaveable { mutableStateOf(old?.splitType ?: SplitType.EQUAL) }
    var linkTxn by rememberSaveable { mutableStateOf(old?.linkedTxnId ?: s.txnId) }
    var catDialog by remember { mutableStateOf(false) }
    var pickWho by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val group = groupId?.let { g -> data.groups.firstOrNull { it.id == g } }
    val members: List<String> = group?.memberIds ?: personId?.let { listOf(ME, it) } ?: emptyList()
    // Per-member input: included flag for equal, typed number for the other types.
    val included = remember(members.joinToString()) {
        mutableStateMapOf<String, Boolean>().apply { members.forEach { put(it, old?.owed?.containsKey(it) ?: true) } }
    }
    val inputs = remember(members.joinToString(), type) {
        mutableStateMapOf<String, String>().apply {
            members.forEach { m ->
                val v = if (old != null && old.splitType == type) old.splitInput[m] else null
                put(m, v?.let { if (it == kotlin.math.floor(it)) it.toLong().toString() else it.toString() } ?: if (type == SplitType.SHARES) "1" else "")
            }
        }
    }
    val total = Money.parse(amount)
    val input: Map<String, Double> = when (type) {
        SplitType.EQUAL -> members.filter { included[it] == true }.associateWith { 1.0 }
        else -> members.associateWith { (inputs[it] ?: "").replace(",", "").toDoubleOrNull() ?: 0.0 }
    }
    val owed = total?.let { Splits.compute(it, type, input) }
    val remaining = total?.let { Splits.remaining(it, type, input) }
    val candidates = remember(data, total, time) { if (total != null && payer == ME) Ops.linkCandidates(data, total, time) else emptyList() }

    Column(Modifier.fillMaxSize()) {
        BackBar(if (old == null) "Split an expense" else "Edit split", { vm.back() }) {
            if (old != null) IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // With whom
            Row(
                Modifier.fillMaxWidth().clickable(enabled = old == null) { pickWho = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("With", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
                Text(
                    when {
                        group != null -> groupLabel(data, group)
                        personId != null -> data.personName(personId!!)
                        else -> "Choose a friend or group"
                    },
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                )
            }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Description") }, singleLine = true)
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = amount.isNotBlank() && total == null)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.clickable { catDialog = true }, verticalAlignment = Alignment.CenterVertically) {
                    CategoryBadge(category, 32.dp); HSpace(8.dp); Text(category)
                }
                Text(dateLabel(time), color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable {
                    val c = Calendar.getInstance().apply { timeInMillis = time }
                    DatePickerDialog(ctx, { _, y, m, dd -> time = Calendar.getInstance().apply { timeInMillis = time; set(y, m, dd) }.timeInMillis },
                        c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
                }.padding(top = 6.dp))
            }
            if (members.isNotEmpty()) {
                Text("Paid by", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    members.forEach { m -> FilterChip(payer == m, { payer = m; if (m != ME) linkTxn = null }, { Text(data.personName(m)) }) }
                }
                Text("Split", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SplitType.entries.forEach { t -> FilterChip(type == t, { type = t }, { Text(t.label) }) }
                }
                members.forEach { m ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (type == SplitType.EQUAL) Checkbox(included[m] == true, { included[m] = it })
                        Avatar(data.personName(m), 28.dp); HSpace(10.dp)
                        Text(data.personName(m), Modifier.weight(1f))
                        if (type != SplitType.EQUAL) {
                            OutlinedTextField(
                                inputs[m] ?: "", { inputs[m] = it }, Modifier.width(110.dp), singleLine = true,
                                suffix = { Text(when (type) { SplitType.PERCENT -> "%"; SplitType.SHARES -> "sh"; else -> "₹" }) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            HSpace(8.dp)
                        }
                        Text(owed?.get(m)?.let { Money.format(it) } ?: "–", Modifier.width(84.dp), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
                if (remaining != null && remaining != 0L && total != null) {
                    Text(
                        if (type == SplitType.EXACT) (if (remaining > 0) "${Money.format(remaining)} still to assign" else "${Money.format(-remaining)} too much")
                        else "${"%.2f".format(remaining / 100.0)}% still to assign",
                        color = Owe, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (payer == ME && (candidates.isNotEmpty() || linkTxn != null)) {
                SectionCard {
                    Text("Your bank payment", style = MaterialTheme.typography.titleSmall)
                    Text("Link the bank text so only your share counts in your spending.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val shown = (listOfNotNull(data.txns.firstOrNull { it.id == linkTxn }) + candidates).distinctBy { it.id }
                    shown.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { linkTxn = if (linkTxn == t.id) null else t.id }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(linkTxn == t.id, { linkTxn = if (it) t.id else null })
                            Text("${t.merchant} · ${dayLabel(t.time)} · ${Money.format(t.amount)}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Button(
                onClick = {
                    var gid = groupId
                    if (gid == null && personId != null) gid = vm.directGroup(personId!!)
                    val e = GroupExpense(
                        id = old?.id ?: Ops.newId(), groupId = gid!!, title = title.trim().ifEmpty { category }, amount = total!!,
                        paidBy = mapOf(payer to total), owed = owed!!, splitType = type, splitInput = input, category = category, time = time,
                        linkedTxnId = if (payer == ME) linkTxn?.takeIf { id -> data.txns.firstOrNull { it.id == id }?.amount == total } else null,
                    )
                    vm.saveGroupExpense(e)
                    vm.back()
                },
                enabled = total != null && owed != null && members.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
        }
    }
    if (catDialog) CategoryDialog(category, null, { catDialog = false }) { c, _ -> category = c; catDialog = false }
    if (pickWho) WhoDialog(data, onDismiss = { pickWho = false }, onGroup = { groupId = it; personId = null; pickWho = false },
        onPerson = { personId = it; groupId = null; pickWho = false }, onNewPerson = { n -> personId = vm.addPerson(n); groupId = null; pickWho = false })
    if (confirmDelete && old != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this expense?") },
        text = { Text("Balances are worked out again without it.") },
        confirmButton = { TextButton({ vm.deleteGroupExpense(old.id); confirmDelete = false; vm.back() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
    // First open from a bank text or the Split tab: ask who to split with straight away.
    if (old == null && group == null && personId == null && !pickWho) {
        androidx.compose.runtime.LaunchedEffect(Unit) { pickWho = true }
    }
}

@Composable
private fun WhoDialog(data: AppData, onDismiss: () -> Unit, onGroup: (String) -> Unit, onPerson: (String) -> Unit, onNewPerson: (String) -> Unit) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split with") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val groups = data.groups.filter { !it.direct }
                if (groups.isNotEmpty()) Text("Groups", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                groups.forEach { g ->
                    Row(Modifier.fillMaxWidth().clickable { onGroup(g.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(g.name, 32.dp); HSpace(10.dp); Text(g.name)
                    }
                }
                if (data.people.isNotEmpty()) Text("Friends", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                data.people.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { onPerson(p.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(p.name, 32.dp); HSpace(10.dp); Text(p.name)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(newName, { newName = it }, label = { Text("Or a new friend's name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ onNewPerson(newName.trim()) }, enabled = newName.isNotBlank()) { Text("Add friend") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SettleUpScreen(vm: AppViewModel, data: AppData, s: Screen.SettleUp) {
    var amount by rememberSaveable { mutableStateOf(Money.toInput(s.amount)) }
    val parsed = Money.parse(amount)
    // A matching bank text: the user paying (debit) or being paid (credit) the same amount in the last week.
    val wantType = if (s.fromId == ME) com.bookshelf.expenses.core.TxnType.DEBIT else com.bookshelf.expenses.core.TxnType.CREDIT
    val candidates = remember(data, parsed) {
        data.txns.filter {
            it.type == wantType && it.amount == parsed && it.linkedSettlementId == null && it.linkedGroupExpenseId == null &&
                System.currentTimeMillis() - it.time < 7 * 86_400_000L
        }
    }
    var link by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackBar("Settle up", { vm.back() })
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(data.personName(s.fromId), 48.dp); Text("  →  ", style = MaterialTheme.typography.titleLarge); Avatar(data.personName(s.toId), 48.dp)
            }
            Text("${data.personName(s.fromId)} paid ${data.personName(s.toId)}", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (candidates.isNotEmpty()) SectionCard {
                Text("Matching bank text", style = MaterialTheme.typography.titleSmall)
                candidates.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { link = if (link == t.id) null else t.id }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(link == t.id, { link = if (it) t.id else null })
                        Text("${t.merchant} · ${dayLabel(t.time)} · ${Money.format(t.amount)}")
                    }
                }
            }
            Button(
                onClick = {
                    vm.addSettlement(Settlement(Ops.newId(), s.groupId, s.fromId, s.toId, parsed!!, System.currentTimeMillis(), linkedTxnId = link))
                    vm.back()
                    vm.message = "Payment recorded."
                },
                enabled = parsed != null, modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Record payment") }
            Text("This only records the payment here. Pay with any UPI app as usual.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
