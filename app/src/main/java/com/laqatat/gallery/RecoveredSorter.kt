package com.laqatat.gallery

import android.content.Context
import android.media.ExifInterface
import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sorts the files the recovery screen exported into Pictures/Recovered into
 *  real subfolders: source app from the filename (screenshot / WhatsApp /
 *  camera / video / other), then capture month from EXIF (falling back to the
 *  file date). COPY-ONLY (v1.13): sources are never moved or deleted, copies
 *  are verified by SHA-256 content hash and by actually opening, nothing is
 *  ever overwritten, and the encrypted vault blobs are never touched. */
object RecoveredSorter {

    private val VIDEO_EXT = setOf("mp4", "3gp", "mkv", "webm", "avi", "mov", "ts")

    data class Result(
        var moved: Int = 0,
        var failed: Int = 0,
        var skippedSorted: Int = 0,
        val byCategory: MutableMap<String, Int> = LinkedHashMap()
    )

    fun recoveredRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        "Recovered"
    )

    fun countMedia(root: File): Int = try {
        root.walkTopDown().count {
            it.isFile && (MediaRepo.IMAGE_EXTENSIONS.contains(it.extension.lowercase()) ||
                VIDEO_EXT.contains(it.extension.lowercase()))
        }
    } catch (e: Exception) {
        0
    }

    private fun category(f: File, isVideo: Boolean, hasExifDate: Boolean): String {
        val n = f.name.lowercase()
        return when {
            n.contains("screenshot") -> "سكرين شوت"
            n.contains("-wa") && (n.startsWith("img") || n.startsWith("vid")) -> "واتساب"
            isVideo -> "فيديو"
            n.startsWith("img_") || n.startsWith("dsc") || n.startsWith("pxl_") ||
                n.startsWith("mvimg") || hasExifDate -> "كاميرا"
            else -> "أخرى"
        }
    }

    fun sort(context: Context, root: File, onProgress: (done: Int, total: Int) -> Unit): Result {
        val res = Result()
        val media = try {
            root.walkTopDown().filter {
                it.isFile && (MediaRepo.IMAGE_EXTENSIONS.contains(it.extension.lowercase()) ||
                    VIDEO_EXT.contains(it.extension.lowercase()))
            }.toList()
        } catch (e: Exception) {
            emptyList()
        }
        media.forEachIndexed { i, f ->
            onProgress(i + 1, media.size)
            try {
                val isVideo = VIDEO_EXT.contains(f.extension.lowercase())
                var dateMs = f.lastModified()
                var hasExif = false
                if (!isVideo) {
                    try {
                        val exif = ExifInterface(f.absolutePath)
                        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                        raw?.let { s ->
                            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.let {
                                dateMs = it.time
                                hasExif = true
                            }
                        }
                    } catch (e: Exception) {
                        // no EXIF - keep file date
                    }
                }
                val cat = category(f, isVideo, hasExif)
                val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date(dateMs))
                val dir = File(root, "$cat/$month")
                var dest = File(dir, f.name)
                if (dest.absolutePath == f.absolutePath) {
                    res.skippedSorted++
                    return@forEachIndexed
                }
                val srcHash = MediaRepo.sha256(f)
                if (srcHash == null) {
                    res.failed++
                    return@forEachIndexed
                }
                if (dest.exists() && MediaRepo.sha256(dest) == srcHash) {
                    res.skippedSorted++
                    return@forEachIndexed
                }
                dir.mkdirs()
                var n = 1
                while (dest.exists()) {
                    val base = f.nameWithoutExtension
                    val ext = if (f.extension.isEmpty()) "" else "." + f.extension
                    dest = File(dir, base + "_" + n + ext)
                    n++
                }
                FileInputStream(f).use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                }
                // verify the copy by content hash AND that it opens; the
                // source file is never deleted either way
                val ok = MediaRepo.sha256(dest) == srcHash &&
                    MediaRepo.opensOk(dest.absolutePath)
                if (ok) {
                    res.moved++
                    res.byCategory[cat] = (res.byCategory[cat] ?: 0) + 1
                    MediaRepo.scan(context, dest.absolutePath)
                } else {
                    dest.delete()
                    res.failed++
                }
            } catch (e: Exception) {
                res.failed++
            }
        }
        MediaRepo.invalidateCache()
        return res
    }
}
