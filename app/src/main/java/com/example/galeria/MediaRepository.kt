package com.example.galeria

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.MediaColumns

data class MediaEntry(
    val uri: Uri,
    val isVideo: Boolean,
    val isGif: Boolean,
    val width: Int,
    val height: Int,
) {
    /** Proporção limitada, como no Pinterest (evita cards finos/altos demais). */
    val aspect: Float get() = (width.toFloat() / height).coerceIn(0.55f, 1.8f)
}

object MediaRepository {

    fun load(context: Context): List<MediaEntry> {
        val all = mutableListOf<Pair<Long, MediaEntry>>()
        query(context, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, all)
        query(context, android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, all)
        return all.sortedByDescending { it.first }.map { it.second }
    }

    private fun query(
        context: Context,
        collection: Uri,
        isVideo: Boolean,
        out: MutableList<Pair<Long, MediaEntry>>,
    ) {
        val hasOrientation = Build.VERSION.SDK_INT >= 29
        val projection = buildList {
            add(MediaColumns._ID); add(MediaColumns.MIME_TYPE)
            add(MediaColumns.WIDTH); add(MediaColumns.HEIGHT)
            add(MediaColumns.DATE_ADDED)
            if (hasOrientation) add(MediaColumns.ORIENTATION)
        }.toTypedArray()

        context.contentResolver.query(collection, projection, null, null, null)?.use { c ->
            val idC = c.getColumnIndexOrThrow(MediaColumns._ID)
            val mimeC = c.getColumnIndexOrThrow(MediaColumns.MIME_TYPE)
            val wC = c.getColumnIndexOrThrow(MediaColumns.WIDTH)
            val hC = c.getColumnIndexOrThrow(MediaColumns.HEIGHT)
            val dC = c.getColumnIndexOrThrow(MediaColumns.DATE_ADDED)
            val oC = if (hasOrientation) c.getColumnIndexOrThrow(MediaColumns.ORIENTATION) else -1

            while (c.moveToNext()) {
                var w = c.getInt(wC).takeIf { it > 0 } ?: 1
                var h = c.getInt(hC).takeIf { it > 0 } ?: 1
                val rot = if (oC >= 0) c.getInt(oC) else 0
                if (rot == 90 || rot == 270) { val t = w; w = h; h = t }

                val mime = c.getString(mimeC).orEmpty()
                out += c.getLong(dC) to MediaEntry(
                    uri = ContentUris.withAppendedId(collection, c.getLong(idC)),
                    isVideo = isVideo,
                    isGif = mime == "image/gif",
                    width = w,
                    height = h,
                )
            }
        }
    }
}
