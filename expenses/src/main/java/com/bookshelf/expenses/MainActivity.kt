package com.bookshelf.expenses

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.bookshelf.expenses.sms.Notifier
import com.bookshelf.expenses.sms.SmsReader
import com.bookshelf.expenses.ui.AppRoot
import com.bookshelf.expenses.ui.AppTheme
import com.bookshelf.expenses.ui.AppViewModel
import com.bookshelf.expenses.ui.Screen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.settings { it.copy(onboarded = true) }
        if (res[Manifest.permission.READ_SMS] == true) {
            vm.scan(90)
            askNotifications()
        } else {
            vm.message = "No problem. You can still add expenses by hand, and allow texts later in Settings."
        }
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun askSms() = smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { AppTheme { AppRoot(vm, onAskSms = ::askSms) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Pick up texts that arrived while the app was closed and the receiver could not run (or was off).
        val d = vm.repo.current
        if (d.settings.smsEnabled && SmsReader.hasPermission(this) && d.lastScan > 0) {
            val days = ((System.currentTimeMillis() - d.lastScan) / 86_400_000L + 2).toInt().coerceIn(2, 400)
            vm.scan(days) { vm.message = null }
        }
    }

    private fun handle(i: Intent?) {
        i ?: return
        i.getStringExtra(Notifier.EXTRA_TXN)?.let { vm.stack.clear(); vm.open(Screen.TxnDetail(it)) }
        if (i.getBooleanExtra(Notifier.EXTRA_REVIEW, false)) { vm.stack.clear(); vm.open(Screen.Review) }
        i.removeExtra(Notifier.EXTRA_TXN)
        i.removeExtra(Notifier.EXTRA_REVIEW)
    }
}
