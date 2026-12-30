package com.bookshelf.expenses.sms

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bookshelf.expenses.MainActivity
import com.bookshelf.expenses.R
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.core.Txn
import com.bookshelf.expenses.core.TxnType
import com.bookshelf.expenses.data.Repository

object Notifier {
    private const val CHANNEL = "new_expenses"
    const val EXTRA_TXN = "open_txn"
    const val EXTRA_REVIEW = "open_review"

    private fun ready(c: Context): Boolean {
        if (!Repository.get(c).current.settings.notify) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "New expenses from bank texts", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        return true
    }

    fun added(c: Context, t: Txn) {
        if (!ready(c)) return
        val intent = Intent(c, MainActivity::class.java).putExtra(EXTRA_TXN, t.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, t.id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (t.type == TxnType.DEBIT) "${Money.format(t.amount)} spent · ${t.merchant}" else "${Money.format(t.amount)} received · ${t.merchant}"
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText("${t.category}. Tap to change it or split it with friends.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(c).notify(t.id.hashCode(), n) } catch (_: SecurityException) {}
    }

    fun toReview(c: Context) {
        if (!ready(c)) return
        val n = Repository.get(c).current.pending.size
        val intent = Intent(c, MainActivity::class.java).putExtra(EXTRA_REVIEW, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notif = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (n == 1) "1 bank text to review" else "$n bank texts to review")
            .setContentText("Tap to add them to your expenses.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(c).notify(7, notif) } catch (_: SecurityException) {}
    }
}
