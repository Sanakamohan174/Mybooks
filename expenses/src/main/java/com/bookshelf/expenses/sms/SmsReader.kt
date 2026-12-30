package com.bookshelf.expenses.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.bookshelf.expenses.core.IngestResult
import com.bookshelf.expenses.core.Ops
import com.bookshelf.expenses.core.Txn
import com.bookshelf.expenses.data.Repository

data class ScanResult(val looked: Int, val added: Int, val pending: Int, val duplicates: Int)

/** Reads the phone's SMS inbox on the phone itself. Only the parsed result is kept; nothing leaves the device. */
object SmsReader {
    private const val TAG = "ExpenseSms"

    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Goes through texts from the last [days] days, oldest first, and adds the transactions found. */
    fun scanInbox(c: Context, days: Int): ScanResult {
        if (!hasPermission(c)) return ScanResult(0, 0, 0, 0)
        val repo = Repository.get(c)
        val since = System.currentTimeMillis() - days * 24L * 3600_000L
        var looked = 0
        var added = 0
        var pending = 0
        var dup = 0
        val found = ArrayList<Triple<String, String, Long>>()
        try {
            c.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC",
            )?.use { cur ->
                val ia = cur.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val ib = cur.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val id = cur.getColumnIndexOrThrow(Telephony.Sms.DATE)
                while (cur.moveToNext()) {
                    found += Triple(cur.getString(ia) ?: "", cur.getString(ib) ?: "", cur.getLong(id))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "inbox read failed", e)
        }
        repo.updateNow { d0 ->
            var d = d0
            for ((sender, body, time) in found) {
                looked++
                val (nd, r) = Ops.ingestSms(d, sender, body, time)
                d = nd
                when (r.first) {
                    IngestResult.ADDED -> added++
                    IngestResult.PENDING -> pending++
                    IngestResult.DUPLICATE -> dup++
                    else -> {}
                }
            }
            d.copy(lastScan = System.currentTimeMillis())
        }
        Log.i(TAG, "scan: looked=$looked added=$added pending=$pending dup=$dup")
        return ScanResult(looked, added, pending, dup)
    }

    /** One incoming text (from [SmsReceiver]). */
    fun ingestOne(c: Context, sender: String, body: String, time: Long): Pair<IngestResult, Txn?> {
        var result: Pair<IngestResult, Txn?> = IngestResult.NOT_A_TRANSACTION to null
        Repository.get(c).updateNow { d0 ->
            if (!d0.settings.smsEnabled) return@updateNow d0
            val (d, r) = Ops.ingestSms(d0, sender, body, time)
            result = r
            d
        }
        return result
    }
}
