package com.bookshelf.videoplayer.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.bookshelf.videoplayer.core.Library
import com.bookshelf.videoplayer.core.VideoItem
import java.io.File

/** Reads the phone's videos from Android's media library (the same list galleries use). */
object MediaRepository {

    fun loadVideos(context: Context, includeHidden: Boolean): List<VideoItem> {
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.RELATIVE_PATH,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.VOLUME_NAME,
        )
        val out = ArrayList<VideoItem>()
        context.contentResolver.query(collection, projection, null, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val iData = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
            val iW = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
            val iVol = c.getColumnIndexOrThrow(MediaStore.Video.Media.VOLUME_NAME)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val path = c.getString(iData)
                val name = c.getString(iName) ?: path?.substringAfterLast('/') ?: "Video"
                if (!includeHidden && (name.startsWith(".") || (path != null && isInHiddenFolder(path)))) continue
                val volume = c.getString(iVol) ?: MediaStore.VOLUME_EXTERNAL
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.getContentUri(volume), id)
                val folderPath = path?.let { File(it).parent } ?: (c.getString(iRel) ?: "")
                out += VideoItem(
                    id = id,
                    uri = uri.toString(),
                    name = name,
                    path = path,
                    folderPath = folderPath,
                    folderName = c.getString(iBucket) ?: Library.folderNameOf(folderPath),
                    durationMs = c.getLong(iDur),
                    sizeBytes = c.getLong(iSize),
                    dateAddedMs = c.getLong(iDate) * 1000,
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    relativePath = c.getString(iRel),
                )
            }
        }
        return out
    }

    private fun isInHiddenFolder(path: String): Boolean =
        path.split('/').dropLast(1).any { it.startsWith(".") && it.length > 1 }
}
