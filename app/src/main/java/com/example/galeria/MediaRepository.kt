package com.example.galeria

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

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

private class Doc(val id: String, val mime: String, val modified: Long, val size: Long)

/** Guarda largura/altura de cada arquivo para não reabri-los a cada início do app. */
private class DimCache(context: Context) {
    private val file = File(context.filesDir, "dims-v1.txt")
    private val map = ConcurrentHashMap<String, IntArray>()
    private val used = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var dirty = false

    init {
        try {
            if (file.exists()) {
                file.forEachLine { line ->
                    val a = line.indexOf('\t')
                    val b = line.indexOf('\t', a + 1)
                    if (a > 0 && b > a) {
                        val w = line.substring(0, a).toIntOrNull()
                        val h = line.substring(a + 1, b).toIntOrNull()
                        if (w != null && h != null) map[line.substring(b + 1)] = intArrayOf(w, h)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun get(key: String): IntArray? = map[key]?.also { used.add(key) }

    fun put(key: String, dim: IntArray) {
        map[key] = dim
        used.add(key)
        dirty = true
    }

    fun save() {
        if (!dirty && used.size == map.size) return
        try {
            file.bufferedWriter().use { w ->
                for (k in used) {
                    val d = map[k] ?: continue
                    w.write("${d[0]}\t${d[1]}\t$k\n")
                }
            }
        } catch (_: Exception) {
        }
    }
}

object MediaRepository {

    // 4 threads fixas (daemon) para ler as dimensões dos arquivos em paralelo.
    private val pool = Executors.newFixedThreadPool(4) { r ->
        Thread(r).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** Lê fotos, GIFs e vídeos da pasta escolhida (e subpastas), do mais recente ao mais antigo. */
    suspend fun loadFolder(context: Context, tree: Uri): List<MediaEntry> {
        val docs = ArrayList<Doc>()
        walk(context, tree, DocumentsContract.getTreeDocumentId(tree), docs)

        val cache = DimCache(context)
        val entries = coroutineScope {
            docs.map { d ->
                async(pool) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, d.id)
                    val isVideo = d.mime.startsWith("video/")
                    val key = "${d.id}|${d.modified}|${d.size}"
                    val dim = cache.get(key)
                        ?: dimensions(context, uri, isVideo).also { cache.put(key, it) }
                    d.modified to MediaEntry(uri, isVideo, d.mime == "image/gif", dim[0], dim[1])
                }
            }.awaitAll()
        }
        cache.save()
        return entries.sortedByDescending { it.first }.map { it.second }
    }

    private fun walk(context: Context, tree: Uri, parentId: String, out: MutableList<Doc>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
            Document.COLUMN_DISPLAY_NAME,
        )
        val dirs = mutableListOf<String>()
        try {
            context.contentResolver.query(children, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(4).orEmpty()
                    if (name.startsWith(".")) continue          // ocultos: .thumbnails, .trashed-*
                    val id = c.getString(0)
                    val mime = c.getString(1).orEmpty()
                    when {
                        mime == Document.MIME_TYPE_DIR -> dirs += id
                        mime.startsWith("image/") || mime.startsWith("video/") ->
                            out += Doc(id, mime, c.getLong(2), c.getLong(3))
                    }
                }
            }
        } catch (_: Exception) {
            return
        }
        for (d in dirs) walk(context, tree, d, out)
    }

    private fun dimensions(context: Context, uri: Uri, isVideo: Boolean): IntArray {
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
                    val o = ExifInterface(it).getAttributeInt(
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
        return if (rotation == 90 || rotation == 270) intArrayOf(h, w) else intArrayOf(w, h)
    }
}
