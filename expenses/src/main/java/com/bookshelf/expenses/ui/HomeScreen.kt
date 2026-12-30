package com.bookshelf.expenses.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.core.Months
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.Reports
import com.bookshelf.expenses.core.Txn
import com.bookshelf.expenses.core.TxnType
import com.bookshelf.expenses.sms.SmsReader

@Composable
fun HomeScreen(vm: AppViewModel, data: AppData, onAskSms: () -> Unit) {
    val ctx = LocalContext.current
    val shares = remember(data) { Ops.shareTxns(data) }
    val summary = remember(data, vm.month) { Reports.month(data.txns, shares, vm.month) }
    val totals = remember(data) { Ops.totals(data) }
    val recent = remember(data) { (data.txns + shares).sortedByDescending { it.time }.take(6) }
    val hasSms = SmsReader.hasPermission(ctx)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SpendSplit", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                    MonthSwitcher(vm.month, { vm.month = it })
                }
            }
            if (!hasSms && data.settings.smsEnabled) item { SmsCard(onAskSms) }
            if (data.pending.isNotEmpty()) item {
                Card(
                    Modifier.fillMaxWidth().clickable { vm.open(Screen.Review) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Sms, null)
                        HSpace(12.dp)
                        Text(
                            if (data.pending.size == 1) "1 bank text to review" else "${data.pending.size} bank texts to review",
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        )
                        Text("Review", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            item { SpentCard(summary.spent, summary.income, data.settings.monthlyBudget, vm.month) }
            item {
                SectionCard(Modifier.clickable { vm.tab = Tab.SPLIT }) {
                    Text("Split with friends", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text("You are owed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Money.format(totals.first), style = MaterialTheme.typography.titleLarge, color = Owed, fontWeight = FontWeight.SemiBold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("You owe", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Money.format(totals.second), style = MaterialTheme.typography.titleLarge, color = Owe, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (summary.byCategory.isNotEmpty()) item {
                SectionCard {
                    Text("Where it went", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    val max = summary.byCategory.first().second.coerceAtLeast(1)
                    summary.byCategory.take(8).forEach { (cat, amt) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            CategoryBadge(cat, 32.dp)
                            HSpace(10.dp)
                            Column(Modifier.weight(1f)) {
                                Row {
                                    Text(cat, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Text(Money.format(amt), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                                    Box(Modifier.fillMaxWidth(amt.toFloat() / max).height(6.dp).clip(RoundedCornerShape(3.dp)).background(categoryColor(cat)))
                                }
                            }
                        }
                    }
                }
            }
            item { SectionTitle("Recent", action = "See all") { vm.tab = Tab.EXPENSES } }
            if (recent.isEmpty()) item {
                EmptyState("Nothing here yet", if (hasSms) "New bank and UPI texts will show up here." else "Add an expense, or allow bank texts to fill this in for you.")
            }
            items(recent, key = { it.id }) { t -> TxnRow(t) { openTxn(vm, t) } }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.open(Screen.EditTxn(null)) },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text("Add expense") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

fun openTxn(vm: AppViewModel, t: Txn) {
    if (t.id.startsWith("share-")) {
        t.linkedGroupExpenseId?.let { id ->
            val e = vm.repo.current.groupExpenses.firstOrNull { it.id == id } ?: return
            vm.open(Screen.EditSplit(groupId = e.groupId, editId = e.id))
        }
    } else vm.open(Screen.TxnDetail(t.id))
}

@Composable
private fun SmsCard(onAskSms: () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sms, null)
                HSpace(10.dp)
                Text("Fill in expenses from bank texts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "SpendSplit can read the SMS your bank, card and UPI apps send, and pick out the amount, the shop and the date. " +
                    "It reads them on this phone only. The app has no internet access, so your messages never leave the phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onAskSms) { Text("Allow reading bank texts") }
        }
    }
}

@Composable
private fun SpentCard(spent: Long, income: Long, budget: Long, month: Int) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("Spent in ${Months.label(month).substringBefore(' ')}", style = MaterialTheme.typography.bodyMedium)
            Text(Money.format(spent), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (budget > 0) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (spent.toFloat() / budget).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (spent > budget) Owe else MaterialTheme.colorScheme.onPrimary,
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (spent <= budget) "${Money.format(budget - spent)} left of ${Money.format(budget)} budget"
                    else "${Money.format(spent - budget)} over your ${Money.format(budget)} budget",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (income > 0) {
                Spacer(Modifier.height(6.dp))
                Text("Received ${Money.format(income)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun TxnRow(t: Txn, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(t.category)
        HSpace(12.dp)
        Column(Modifier.weight(1f)) {
            Text(t.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                add(dayLabel(t.time))
                add(t.category)
                if (t.excluded) add(t.excludeReason ?: "Not counted")
                else if (t.myShareOverride != null) add("Split")
                if (t.note.isNotBlank() && !t.id.startsWith("share-")) add(t.note)
                if (t.id.startsWith("share-")) add("Your share")
            }.joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HSpace(8.dp)
        Column(horizontalAlignment = Alignment.End) {
            val credit = t.type == TxnType.CREDIT
            Text(
                (if (credit) "+" else "") + Money.format(t.amount),
                fontWeight = FontWeight.SemiBold,
                color = when {
                    t.excluded -> MaterialTheme.colorScheme.onSurfaceVariant
                    credit -> Owed
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (t.myShareOverride != null && !t.excluded) {
                Text("yours ${Money.format(t.myShareOverride)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
