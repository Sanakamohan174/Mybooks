package com.bookshelf.expenses

import android.Manifest
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) {
            // Android did not ask, or "don't ask again" was chosen. Sideloaded apps on Android 13+ also land here:
            // SMS is a "restricted setting" until it is allowed on the App info page. Show the steps.
            vm.smsHelp = true
        } else {
            vm.message = "SpendSplit can't read bank texts yet. Tap \"Allow reading bank texts\" to try again."
        }
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun askSms() = smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))

    /** The App info page, where SMS can be allowed by hand (and restricted settings unlocked). */
    fun openAppSettings() {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(i) }.onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { AppTheme { AppRoot(vm, onAskSms = ::askSms, onOpenSettings = ::openAppSettings) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Pick up texts that arrived while the app was closed and the receiver could not run (or was off).
        val d = vm.repo.current
        if (SmsReader.hasPermission(this) && d.lastScan == 0L) {
            // Allowed in the phone's settings (not in our dialog): first look at the inbox now.
            vm.smsHelp = false
            vm.settings { it.copy(onboarded = true, smsEnabled = true) }
            vm.scan(90)
            askNotifications()
        } else if (d.settings.smsEnabled && SmsReader.hasPermission(this) && d.lastScan > 0) {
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
