package com.bookshelf.expenses.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.bookshelf.expenses.core.IngestResult

/** Picks up bank texts the moment they arrive, so expenses show up without opening the app. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        // A long text arrives in parts; join parts from the same sender.
        val sender = msgs[0].displayOriginatingAddress ?: msgs[0].originatingAddress ?: ""
        val body = msgs.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
        val time = msgs[0].timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
        val pending = goAsync()
        Thread {
            try {
                val (r, txn) = SmsReader.ingestOne(context, sender, body, time)
                when (r) {
                    IngestResult.ADDED -> if (txn != null) Notifier.added(context, txn)
                    IngestResult.PENDING -> Notifier.toReview(context)
                    else -> {}
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
