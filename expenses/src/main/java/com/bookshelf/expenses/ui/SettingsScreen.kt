package com.bookshelf.expenses.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.data.Exporter
import com.bookshelf.expenses.sms.SmsReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(vm: AppViewModel, data: AppData, onAskSms: () -> Unit) {
    val ctx = LocalContext.current
    val s = data.settings
    val hasSms = SmsReader.hasPermission(ctx)
    var budgetDialog by remember { mutableStateOf(false) }
    var scanDialog by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { Exporter.writeBackup(ctx, uri, vm.repo.current) }
            .onSuccess { vm.message = "Backup saved." }.onFailure { vm.message = "Could not save the backup: ${it.message}" }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SectionCard {
            Text("Bank texts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "SpendSplit reads SMS from banks, cards and UPI on this phone and turns them into expenses. " +
                    "The app has no internet permission, so nothing you read here can leave the phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (!hasSms) {
                Button(onClick = onAskSms, modifier = Modifier.fillMaxWidth()) { Text("Allow reading bank texts") }
                Text("If Android stops asking, allow SMS for SpendSplit in Settings > Apps > SpendSplit > Permissions.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ToggleRow("Read new bank texts", "Add expenses as texts arrive.", s.smsEnabled) { v -> vm.settings { it.copy(smsEnabled = v) } }
            ToggleRow("Add automatically", "Off: new texts wait in Review until you add them.", s.autoAdd) { v -> vm.settings { it.copy(autoAdd = v) } }
            ToggleRow("Also read texts from phone numbers", "Banks send from names like VM-HDFCBK. Leave off so messages from friends are never added.", s.includePhoneSenders) { v ->
                vm.settings { it.copy(includePhoneSenders = v) }
            }
            ToggleRow("Notify me", "A notification for each new expense, with a tap to split it.", s.notify) { v -> vm.settings { it.copy(notify = v) } }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { scanDialog = true }, enabled = hasSms && !vm.scanning) { Text("Scan old texts") }
                if (vm.scanning) { HSpace(12.dp); CircularProgressIndicator(Modifier.height(24.dp)) }
            }
            if (data.lastScan > 0) Text("Last scanned ${dateLabel(data.lastScan)}, ${timeLabel(data.lastScan)}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard {
            Text("Budget", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().clickable { budgetDialog = true }.padding(vertical = 8.dp)) {
                Text("Monthly budget", Modifier.weight(1f))
                Text(if (s.monthlyBudget > 0) Money.format(s.monthlyBudget) else "Not set", color = MaterialTheme.colorScheme.primary)
            }
        }

        SectionCard {
            Text("Your data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("${data.txns.size} transactions, ${data.people.size} friends, ${data.groups.count { !it.direct }} groups",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                runCatching { Exporter.saveToDownloads(ctx, "spendsplit-$stamp.csv", "text/csv", Exporter.csv(vm.repo.current)) }
                    .onSuccess { vm.message = "Saved to $it" }.onFailure { vm.message = "Could not export: ${it.message}" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Export to Excel (CSV)") }
            OutlinedButton(onClick = { backupLauncher.launch("spendsplit-backup-$stamp.json") }, modifier = Modifier.fillMaxWidth()) { Text("Back up to a file") }
            OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Restore from a backup") }
            Text("Data is kept only inside the app. Uninstalling removes it unless you keep a backup.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider()
        Text("SpendSplit · expenses and bill splitting, offline", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (budgetDialog) {
        var v by remember { mutableStateOf(if (s.monthlyBudget > 0) Money.toInput(s.monthlyBudget) else "") }
        AlertDialog(
            onDismissRequest = { budgetDialog = false },
            title = { Text("Monthly budget") },
            text = { OutlinedTextField(v, { v = it }, label = { Text("Amount (₹), empty for none") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) },
            confirmButton = { TextButton({ vm.settings { it.copy(monthlyBudget = Money.parse(v) ?: 0) }; budgetDialog = false }) { Text("Save") } },
            dismissButton = { TextButton({ budgetDialog = false }) { Text("Cancel") } },
        )
    }
    if (scanDialog) AlertDialog(
        onDismissRequest = { scanDialog = false },
        title = { Text("Scan old texts") },
        text = {
            Column {
                Text("Look through bank texts from:")
                listOf(30 to "Last 30 days", 90 to "Last 3 months", 180 to "Last 6 months", 365 to "Last year").forEach { (d, l) ->
                    Text(l, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().clickable { vm.scan(d); scanDialog = false }.padding(vertical = 10.dp))
                }
                Text("Texts already added or ignored are skipped.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ scanDialog = false }) { Text("Cancel") } },
    )
    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("Replace all data?") },
            text = { Text("Everything in the app now is replaced by the backup.") },
            confirmButton = {
                TextButton({
                    runCatching { Exporter.readBackup(ctx, uri) }
                        .onSuccess { vm.repo.replaceAll(it); vm.message = "Backup restored." }
                        .onFailure { vm.message = "That file is not a SpendSplit backup." }
                    restoreUri = null
                }) { Text("Replace") }
            },
            dismissButton = { TextButton({ restoreUri = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ToggleRow(title: String, body: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HSpace(8.dp)
        Switch(value, onChange)
    }
}
