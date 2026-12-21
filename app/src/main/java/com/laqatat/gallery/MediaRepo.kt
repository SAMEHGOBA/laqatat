package com.laqatat.gallery

import android.content.Context
import android.media.MediaScannerConnection
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ImageItem(
    val id: Long,
    val path: String,
    val name: String,
    val size: Long,
    val dateModified: Long,
    val width: Int,
    val height: Int
) {
    val folder: String get() = File(path).parent ?: ""
}

data class Album(
    val name: String,
    val path: String,
    var count: Int,
    val coverPath: String?
)

object MediaRepo {

    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")

    @Volatile
    private var cache: Pair<Long, List<ImageItem>>? = null

    fun invalidateCache() {
        cache = null
    }

    private fun queryRaw(context: Context): List<ImageItem> {
        cache?.let {
            if (System.currentTimeMillis() - it.first < 5000) return it.second
        }
        val list = ArrayList<ImageItem>()
        val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT
        )
        val sort = MediaStore.Images.Media.DATE_MODIFIED + " DESC"
        try {
            context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
                val iId = c.getColumnIndexOrThrow(proj[0])
                val iData = c.getColumnIndexOrThrow(proj[1])
                val iName = c.getColumnIndexOrThrow(proj[2])
                val iSize = c.getColumnIndexOrThrow(proj[3])
                val iDate = c.getColumnIndexOrThrow(proj[4])
                val iW = c.getColumnIndexOrThrow(proj[5])
                val iH = c.getColumnIndexOrThrow(proj[6])
                while (c.moveToNext()) {
                    val path = c.getString(iData) ?: continue
                    val f = File(path)
                    if (!f.exists()) continue
                    list.add(
                        ImageItem(
                            c.getLong(iId), path,
                            c.getString(iName) ?: f.name,
                            c.getLong(iSize), c.getLong(iDate),
                            c.getInt(iW), c.getInt(iH)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        cache = System.currentTimeMillis() to list
        return list
    }

    /** All images except those in user-hidden or PIN-secured folders. */
    fun visibleImages(context: Context): List<ImageItem> {
        val hidden = Prefs.hiddenFolders(context)
        val secure = Prefs.secureFolders(context)
        return queryRaw(context).filter {
            !hidden.contains(it.folder) && !secure.contains(it.folder)
        }
    }

    /** Images in PIN-secured folders only. */
    fun secureImages(context: Context): List<ImageItem> {
        val secure = Prefs.secureFolders(context)
        if (secure.isEmpty()) return emptyList()
        return queryRaw(context).filter { secure.contains(it.folder) }
    }

    fun albums(context: Context): List<Album> {
        return toAlbums(visibleImages(context))
    }

    fun secureAlbums(context: Context): List<Album> {
        return toAlbums(secureImages(context))
    }

    /** Every folder that contains images, ignoring visibility/secure filters. */
    fun allImageFolders(context: Context): List<Album> {
        return toAlbums(queryRaw(context))
    }

    private fun toAlbums(images: List<ImageItem>): List<Album> {
        val map = LinkedHashMap<String, Album>()
        for (img in images) {
            val existing = map[img.folder]
            if (existing == null) {
                map[img.folder] = Album(File(img.folder).name, img.folder, 1, img.path)
            } else {
                existing.count++
            }
        }
        return map.values.toList()
    }

    fun imagesInFolder(context: Context, folder: String): List<ImageItem> {
        return queryRaw(context).filter { it.folder == folder }
    }

    fun delete(context: Context, items: List<ImageItem>): Int {
        invalidateCache()
        var ok = 0
        for (it in items) {
            try {
                if (File(it.path).delete()) {
                    ok++
                    scan(context, it.path)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return ok
    }

    fun uniqueDest(destDir: File, name: String): File {
        var dest = File(destDir, name)
        var n = 1
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        while (dest.exists()) {
            dest = File(destDir, base + "_" + n + if (ext.isEmpty()) "" else "." + ext)
            n++
        }
        return dest
    }

    fun copyOrMove(context: Context, items: List<ImageItem>, destDir: File, move: Boolean): Int {
        invalidateCache()
        var ok = 0
        try {
            destDir.mkdirs()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        for (it in items) {
            val src = File(it.path)
            if (!src.exists()) continue
            var dest = File(destDir, src.name)
            var n = 1
            while (dest.exists()) {
                val base = src.nameWithoutExtension
                val ext = if (src.extension.isEmpty()) "" else "." + src.extension
                dest = File(destDir, base + "_" + n + ext)
                n++
            }
            try {
                if (move && src.renameTo(dest)) {
                    ok++
                } else {
                    FileInputStream(src).use { inp ->
                        FileOutputStream(dest).use { out -> inp.copyTo(out) }
                    }
                    if (move) {
                        if (src.delete()) ok++ else {
                            dest.delete()
                            continue
                        }
                    } else {
                        ok++
                    }
                }
                scan(context, dest.path)
                if (move) scan(context, src.path)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return ok
    }

    fun scan(context: Context, path: String) {
        try {
            MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun applyNomedia(folders: Set<String>, enable: Boolean) {
        for (f in folders) {
            try {
                val nomedia = File(f, ".nomedia")
                if (enable) {
                    if (!nomedia.exists()) nomedia.createNewFile()
                } else {
                    if (nomedia.exists()) nomedia.delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 KB"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDate(sec: Long): String {
        return SimpleDateFormat("yyyy/MM/dd hh:mm a", Locale("ar")).format(Date(sec * 1000))
    }
}
