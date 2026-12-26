package com.laqatat.gallery

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest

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
            if (System.currentTimeMillis() - it.first < 30000) return it.second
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

    /** Images in PIN-secured folders only. Listed from the filesystem (not
     *  MediaStore) so they still show even with a .nomedia file in place. */
    fun secureImages(context: Context): List<ImageItem> {
        val secure = Prefs.secureFolders(context)
        if (secure.isEmpty()) return emptyList()
        val out = ArrayList<ImageItem>()
        for (folder in secure) {
            val dir = File(folder)
            if (!dir.exists() || !dir.isDirectory) continue
            try {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && IMAGE_EXTENSIONS.contains(f.extension.lowercase())) {
                        out.add(
                            ImageItem(0, f.absolutePath, f.name, f.length(),
                                f.lastModified() / 1000, 0, 0)
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        out.sortByDescending { it.dateModified }
        return out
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
                    // copy, prove the copy matches the source, and only then let a move
                    // delete the source. A copy that cannot be proven is thrown away.
                    val srcHash = MediaRepo.sha256(src)
                    FileInputStream(src).use { inp ->
                        FileOutputStream(dest).use { out -> inp.copyTo(out) }
                    }
                    val copyOk = srcHash != null && MediaRepo.sha256(dest) == srcHash
                    if (!copyOk) {
                        dest.delete()
                        continue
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

    /** Re-scan every file in a folder so MediaStore picks it up again
     *  (used after removing a .nomedia file). */
    fun rescanFolder(context: Context, folder: String) {
        try {
            val paths = File(folder).listFiles()
                ?.filter { it.isFile && !it.name.startsWith(".") }
                ?.map { it.absolutePath }?.toTypedArray() ?: return
            if (paths.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, paths, null, null)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Removes .nomedia markers so a folder shows up again everywhere.
     *  This app no longer writes .nomedia anywhere: a folder hidden that way outlives an
     *  uninstall and cannot be undone from inside the app, which is the worst kind of hidden. */
    fun removeNomedia(folders: Set<String>) {
        for (f in folders) {
            try {
                val nomedia = File(f, ".nomedia")
                if (nomedia.exists()) nomedia.delete()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    data class DirStat(val label: String, val path: String, val files: Int, val size: Long)

    private fun statDir(label: String, dir: File?): DirStat {
        var count = 0
        var size = 0L
        if (dir != null && dir.exists()) {
            try {
                dir.walkTopDown().forEach {
                    if (it.isFile) { count++; size += it.length() }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return DirStat(label, dir?.absolutePath ?: "", count, size)
    }

    /** Every directory inside the app's private data dir, with size. */
    fun appStorageReport(context: Context): List<DirStat> {
        val out = ArrayList<DirStat>()
        val dataDir = File(context.applicationInfo.dataDir)
        try {
            dataDir.listFiles()?.sortedBy { it.name }?.forEach { child ->
                if (child.isDirectory) out.add(statDir(child.name, child))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            context.getExternalFilesDir(null)?.parentFile?.let {
                out.add(statDir("Android/data (تخزين خارجي)", it))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return out
    }

    /** Clears only temporary caches (thumbnails etc). Never touches photos. */
    fun clearCaches(context: Context) {
        try {
            context.cacheDir.deleteRecursively()
            context.cacheDir.mkdirs()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            context.externalCacheDir?.let {
                it.deleteRecursively()
                it.mkdirs()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    data class FolderScan(
        val path: String,
        var count: Int,
        var size: Long,
        var hasNomedia: Boolean,
        var inMediaStore: Boolean,
        var hiddenByApp: Boolean,
        var securedByApp: Boolean
    )

    /** Walks ALL shared storage on the filesystem (bypassing MediaStore, so it
     *  finds photos hidden by .nomedia too) and groups images by folder. */
    fun deepScanImages(context: Context, onProgress: (String) -> Unit): List<FolderScan> {
        val root = Environment.getExternalStorageDirectory()
        val map = LinkedHashMap<String, FolderScan>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        var visited = 0
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            if (++visited % 40 == 0) onProgress(dir.absolutePath)
            val files = try {
                dir.listFiles()
            } catch (e: Exception) {
                null
            } ?: continue
            var hasNomedia = false
            for (f in files) {
                try {
                    if (f.isDirectory) {
                        if (!f.name.startsWith(".")) stack.add(f)
                    } else if (f.name == ".nomedia") {
                        hasNomedia = true
                    } else if (IMAGE_EXTENSIONS.contains(f.extension.lowercase())) {
                        val s = map.getOrPut(dir.absolutePath) {
                            FolderScan(dir.absolutePath, 0, 0L, false, false, false, false)
                        }
                        s.count++
                        s.size += f.length()
                    }
                } catch (e: Exception) {
                    // skip unreadable entries
                }
            }
            if (hasNomedia) map[dir.absolutePath]?.hasNomedia = true
        }
        val msFolders = HashSet<String>()
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media.DATA), null, null, null
            )?.use { c ->
                val i = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                while (c.moveToNext()) {
                    c.getString(i)?.let { p -> File(p).parent?.let { msFolders.add(it) } }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        val hidden = Prefs.hiddenFolders(context)
        val secure = Prefs.secureFolders(context)
        for (fs in map.values) {
            fs.inMediaStore = msFolders.contains(fs.path)
            fs.hiddenByApp = hidden.contains(fs.path)
            fs.securedByApp = secure.contains(fs.path)
        }
        return map.values.sortedByDescending { it.size }
    }

    /** Removes .nomedia, un-hides from the app's main view, and re-scans the
     *  folder's files into MediaStore so every gallery app sees it again.
     *  Never deletes or moves any photo. */
    fun revealFolder(context: Context, folder: String) {
        try {
            File(folder, ".nomedia").delete()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        val hidden = Prefs.hiddenFolders(context)
        if (hidden.remove(folder)) Prefs.setHiddenFolders(context, hidden)
        rescanFolder(context, folder)
        invalidateCache()
    }

    private val VIDEO_EXT = setOf("mp4", "3gp", "mkv", "webm", "avi", "mov", "ts")

    /** SHA-256 of a file's content, or null on read failure. */
    fun sha256(f: File): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(f).use { inp ->
                val buf = ByteArray(64 * 1024)
                var r = inp.read(buf)
                while (r >= 0) {
                    if (r > 0) md.update(buf, 0, r)
                    r = inp.read(buf)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
    }

    /** True when the file actually opens as a readable image/video. */
    fun opensOk(path: String): Boolean {
        return try {
            val ext = File(path).extension.lowercase()
            if (VIDEO_EXT.contains(ext)) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    true
                } finally {
                    try { r.release() } catch (e: Exception) { }
                }
            } else {
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(path, o)
                o.outWidth > 0 && o.outHeight > 0
            }
        } catch (e: Exception) {
            false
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
