package com.bookshelf.expenses.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.bookshelf.expenses.core.AppData
import com.bookshelf.expenses.core.AppDataJson
import com.bookshelf.expenses.core.Ops
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Exporter {
    fun csv(d: AppData): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder("Date,Type,Merchant,Category,Amount,Your share,Counted,Mode,Account,Ref,Note\n")
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        for (t in (d.txns + Ops.shareTxns(d)).sortedBy { it.time }) {
            sb.append(fmt.format(Date(t.time))).append(',')
                .append(if (t.type.name == "DEBIT") "Spent" else "Received").append(',')
                .append(q(t.merchant)).append(',').append(q(t.category)).append(',')
                .append(t.amount / 100.0).append(',')
                .append((t.myShareOverride ?: t.amount) / 100.0).append(',')
                .append(if (t.excluded) "No" else "Yes").append(',')
                .append(t.mode.label).append(',').append(q(t.account)).append(',').append(q(t.ref)).append(',').append(q(t.note)).append('\n')
        }
        return sb.toString()
    }

    /** Saves to Download/SpendSplit and returns a readable place name. */
    fun saveToDownloads(c: Context, name: String, mime: String, text: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SpendSplit")
            }
            val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("could not create file")
            c.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SpendSplit").apply { mkdirs() }
            File(dir, name).writeText(text)
        }
        return "Download/SpendSplit/$name"
    }

    fun writeBackup(c: Context, uri: Uri, d: AppData) {
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(AppDataJson.encode(d).toByteArray()) }
    }

    fun readBackup(c: Context, uri: Uri): AppData =
        c.contentResolver.openInputStream(uri)!!.use { AppDataJson.decode(it.readBytes().decodeToString()) }
}
