package com.laqatat.gallery

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class BinEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val size: Long,
    val deletedAt: Long
) {
    fun file(c: Context): File = File(BinManager.dir(c), id + "_" + name)
}

object BinManager {

    fun dir(c: Context): File = File(c.filesDir, "recycle_bin").apply { mkdirs() }
    private fun indexFile(c: Context) = File(dir(c), "index.json")

    fun list(c: Context): MutableList<BinEntry> {
        val out = ArrayList<BinEntry>()
        try {
            val f = indexFile(c)
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val e = BinEntry(
                    o.getString("id"), o.getString("name"),
                    o.getString("originalPath"), o.getLong("size"),
                    o.getLong("deletedAt")
                )
                if (e.file(c).exists()) out.add(e)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        out.sortByDescending { it.deletedAt }
        return out
    }

    private fun save(c: Context, entries: List<BinEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            val o = JSONObject()
            o.put("id", e.id); o.put("name", e.name)
            o.put("originalPath", e.originalPath); o.put("size", e.size)
            o.put("deletedAt", e.deletedAt)
            arr.put(o)
        }
        indexFile(c).writeText(arr.toString())
    }

    /** Moves files into the app-private recycle bin. Returns count moved. */
    fun moveToBin(c: Context, paths: List<String>): Int {
        val entries = list(c)
        var ok = 0
        for (p in paths) {
            val src = File(p)
            if (!src.exists() || src.isDirectory) continue
            try {
                val id = UUID.randomUUID().toString()
                val dest = File(dir(c), id + "_" + src.name)
                val moved = src.renameTo(dest) || run {
                    FileInputStream(src).use { inp ->
                        FileOutputStream(dest).use { out -> inp.copyTo(out) }
                    }
                    src.delete()
                }
                if (moved) {
                    entries.add(
                        BinEntry(id, src.name, src.absolutePath, dest.length(),
                            System.currentTimeMillis())
                    )
                    MediaRepo.scan(c, src.absolutePath)
                    ok++
                } else {
                    dest.delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        save(c, entries)
        MediaRepo.invalidateCache()
        return ok
    }

    /** COPY-ONLY restore (v1.13): copies the bin file back, verifies the copy
     *  by content hash AND that it opens, and keeps both the bin copy and the
     *  index entry. If an identical file (same SHA-256) already sits at the
     *  original path it counts as restored without duplicating. Deletion of
     *  bin copies stays a separate explicit user action. */
    fun restore(c: Context, e: BinEntry): Boolean {
        return try {
            val src = e.file(c)
            if (!src.exists()) return false
            val srcHash = MediaRepo.sha256(src) ?: return false
            val original = File(e.originalPath)
            if (original.exists() && MediaRepo.sha256(original) == srcHash) return true
            var dest = original
            dest.parentFile?.mkdirs()
            var n = 1
            while (dest.exists()) {
                val base = original.nameWithoutExtension
                val ext = original.extension.let { if (it.isEmpty()) "" else ".$it" }
                dest = File(dest.parentFile, base + "_" + n + ext)
                n++
            }
            FileInputStream(src).use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            }
            val ok = MediaRepo.sha256(dest) == srcHash && MediaRepo.opensOk(dest.absolutePath)
            if (!ok) {
                dest.delete()
                return false
            }
            MediaRepo.scan(c, dest.absolutePath)
            MediaRepo.invalidateCache()
            true
        } catch (ex: Exception) {
            ex.printStackTrace()
            false
        }
    }

    fun deletePermanent(c: Context, items: List<BinEntry>): Int {
        val entries = list(c)
        var ok = 0
        for (e in items) {
            if (e.file(c).delete() || !e.file(c).exists()) {
                entries.removeAll { it.id == e.id }
                ok++
            }
        }
        save(c, entries)
        return ok
    }

    fun empty(c: Context): Int = deletePermanent(c, list(c))

    fun purgeOlderThan(c: Context, days: Int): Int {
        if (days <= 0) return 0
        val cutoff = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        return deletePermanent(c, list(c).filter { it.deletedAt < cutoff })
    }

    fun totalSize(c: Context): Long = list(c).sumOf { it.size }
}
