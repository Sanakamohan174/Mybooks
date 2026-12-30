package com.bookshelf.expenses.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AppRoot(vm: AppViewModel, onAskSms: () -> Unit, onOpenSettings: () -> Unit = {}) {
    val data by vm.data.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let { snack.showSnackbar(it); vm.message = null }
    }
    BackHandler(enabled = vm.stack.isNotEmpty() || vm.tab != Tab.HOME) {
        if (!vm.back()) vm.tab = Tab.HOME
    }
    if (vm.smsHelp) SmsHelpDialog(onOpen = { onOpenSettings() }, onDismiss = { vm.smsHelp = false })
    val top = vm.stack.lastOrNull()
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(top, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { screen ->
            if (screen == null) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snack) },
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                            Tab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = vm.tab == t,
                                    onClick = { vm.tab = t },
                                    icon = {
                                        Icon(when (t) {
                                            Tab.HOME -> Icons.Filled.Home
                                            Tab.EXPENSES -> Icons.Filled.ReceiptLong
                                            Tab.SPLIT -> Icons.Filled.Groups
                                            Tab.SETTINGS -> Icons.Filled.Settings
                                        }, null)
                                    },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.padding(pad)) {
                        when (vm.tab) {
                            Tab.HOME -> HomeScreen(vm, data, onAskSms)
                            Tab.EXPENSES -> ExpensesScreen(vm, data)
                            Tab.SPLIT -> SplitScreen(vm, data)
                            Tab.SETTINGS -> SettingsScreen(vm, data, onAskSms)
                        }
                    }
                }
            } else {
                Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
                    Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) {
                        when (screen) {
                            is Screen.TxnDetail -> TxnDetailScreen(vm, data, screen.id)
                            is Screen.EditTxn -> EditTxnScreen(vm, data, screen.id)
                            Screen.Review -> ReviewScreen(vm, data)
                            is Screen.GroupDetail -> GroupDetailScreen(vm, data, screen.id)
                            is Screen.FriendDetail -> FriendDetailScreen(vm, data, screen.id)
                            is Screen.EditGroup -> EditGroupScreen(vm, data, screen.id)
                            is Screen.EditSplit -> EditSplitScreen(vm, data, screen)
                            is Screen.SettleUp -> SettleUpScreen(vm, data, screen)
                            is Screen.LinkSettle -> LinkSettleScreen(vm, data, screen.txnId)
                        }
                    }
                }
            }
        }
    }
}

/** Steps to allow SMS by hand: Android blocks the normal prompt for apps installed from an APK (restricted settings). */
@Composable
fun SmsHelpDialog(onOpen: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Allow SMS in the phone's settings") },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text("Android didn't show the permission prompt. Apps installed from an APK need one extra step:")
                Text("1. Tap \"Open app settings\" below.")
                Text("2. On the App info page, tap ⋮ (top right) and choose \"Allow restricted settings\". Confirm with your PIN or fingerprint. If you don't see it, skip this step.")
                Text("3. Open Permissions, then SMS (on some phones \"Messages\"), and choose Allow.")
                Text("4. Come back to SpendSplit. It reads your bank texts straight away.")
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onOpen) { Text("Open app settings") } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text("Not now") } },
    )
}
