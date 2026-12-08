package com.example.galeria

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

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

    /** Lê fotos, GIFs e vídeos da pasta escolhida (e subpastas), do mais recente ao mais antigo. */
    fun loadFolder(context: Context, tree: Uri): List<MediaEntry> {
        val out = mutableListOf<Pair<Long, MediaEntry>>()
        walk(context, tree, DocumentsContract.getTreeDocumentId(tree), out)
        return out.sortedByDescending { it.first }.map { it.second }
    }

    private fun walk(
        context: Context,
        tree: Uri,
        parentId: String,
        out: MutableList<Pair<Long, MediaEntry>>,
    ) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val files = mutableListOf<Triple<String, String, Long>>()
        try {
            context.contentResolver.query(children, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    files += Triple(c.getString(0), c.getString(1).orEmpty(), c.getLong(2))
                }
            }
        } catch (e: Exception) {
            return
        }

        for ((id, mime, modified) in files) {
            when {
                mime == Document.MIME_TYPE_DIR -> walk(context, tree, id, out)
                mime.startsWith("image/") || mime.startsWith("video/") -> {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    val isVideo = mime.startsWith("video/")
                    val (w, h) = dimensions(context, uri, isVideo)
                    out += modified to MediaEntry(uri, isVideo, mime == "image/gif", w, h)
                }
            }
        }
    }

    private fun dimensions(context: Context, uri: Uri, isVideo: Boolean): Pair<Int, Int> {
        var w = 0
        var h = 0
        var rotation = 0
        try {
            if (isVideo) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                } finally {
                    r.release()
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(it, null, o)
                    w = o.outWidth; h = o.outHeight
                }
                context.contentResolver.openInputStream(uri)?.use {
                    val exif = ExifInterface(it)
                    val o = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                    )
                    if (o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270) {
                        rotation = 90
                    }
                }
            }
        } catch (_: Exception) {
        }
        if (w <= 0 || h <= 0) { w = 1; h = 1 }
        return if (rotation == 90 || rotation == 270) h to w else w to h
    }
}
