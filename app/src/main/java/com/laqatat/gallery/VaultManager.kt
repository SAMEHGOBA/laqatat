package com.laqatat.gallery

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class VaultEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val size: Long,
    val addedAt: Long,
    val isImage: Boolean,
    val isVideo: Boolean
) {
    fun blob(c: Context): File = File(VaultManager.dir(c), "$id.enc")
}

object VaultManager {

    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private val VIDEO_EXT = setOf("mp4", "3gp", "mkv", "webm", "avi", "mov", "ts")

    fun dir(c: Context): File = File(c.filesDir, "vault").apply { mkdirs() }
    private fun indexFile(c: Context) = File(dir(c), "index.json")
    private fun cacheDir(c: Context): File =
        File(c.cacheDir, "vault_cache").apply { mkdirs() }

    fun list(c: Context): MutableList<VaultEntry> {
        val out = ArrayList<VaultEntry>()
        try {
            val f = indexFile(c)
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    VaultEntry(
                        o.getString("id"), o.getString("name"),
                        o.getString("originalPath"), o.getLong("size"),
                        o.getLong("addedAt"), o.optBoolean("isImage"),
                        o.optBoolean("isVideo")
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        out.sortByDescending { it.addedAt }
        return out
    }

    private fun save(c: Context, entries: List<VaultEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            val o = JSONObject()
            o.put("id", e.id); o.put("name", e.name)
            o.put("originalPath", e.originalPath); o.put("size", e.size)
            o.put("addedAt", e.addedAt); o.put("isImage", e.isImage)
            o.put("isVideo", e.isVideo)
            arr.put(o)
        }
        indexFile(c).writeText(arr.toString())
    }

    /** Encrypt + move every file under the given paths (dirs recurse) into the vault. */
    fun importPaths(c: Context, paths: Collection<String>): Int {
        val entries = list(c)
        var ok = 0
        for (p in paths) {
            val f = File(p)
            if (!f.exists()) continue
            if (f.isDirectory) {
                val files = f.walkTopDown().filter { it.isFile }.toList()
                var dirOk = 0
                for (child in files) {
                    if (importOne(c, child, entries)) {
                        dirOk++
                        ok++
                    }
                }
                if (dirOk == files.size) removeEmptyDirs(f)
            } else {
                if (importOne(c, f, entries)) ok++
            }
        }
        save(c, entries)
        return ok
    }

    private fun importOne(c: Context, src: File, entries: MutableList<VaultEntry>): Boolean {
        return try {
            val id = UUID.randomUUID().toString()
            val blob = File(dir(c), "$id.enc")
            VaultCrypto.encryptFile(src, blob)
            val ext = src.extension.lowercase()
            if (src.delete()) {
                entries.add(
                    VaultEntry(
                        id, src.name, src.absolutePath, blob.length(),
                        System.currentTimeMillis(),
                        IMAGE_EXT.contains(ext), VIDEO_EXT.contains(ext)
                    )
                )
                MediaRepo.scan(c, src.absolutePath)
                true
            } else {
                blob.delete()
                false
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun removeEmptyDirs(root: File) {
        for (child in root.listFiles() ?: return) {
            if (child.isDirectory) removeEmptyDirs(child)
        }
        if (root.listFiles()?.isEmpty() == true) root.delete()
    }

    fun restore(c: Context, e: VaultEntry): Boolean {
        return try {
            var dest = File(e.originalPath)
            val parent = dest.parentFile
            parent?.mkdirs()
            var n = 1
            while (dest.exists()) {
                val base = dest.nameWithoutExtension
                val ext = if (dest.extension.isEmpty()) "" else "." + dest.extension
                dest = File(parent, base + "_" + n + ext)
                n++
            }
            VaultCrypto.decryptFile(e.blob(c), dest)
            e.blob(c).delete()
            MediaRepo.scan(c, dest.absolutePath)
            val entries = list(c)
            entries.removeAll { it.id == e.id }
            save(c, entries)
            true
        } catch (ex: Exception) {
            ex.printStackTrace()
            false
        }
    }

    fun delete(c: Context, e: VaultEntry) {
        e.blob(c).delete()
        val entries = list(c)
        entries.removeAll { it.id == e.id }
        save(c, entries)
    }

    /** Decrypts to a private cache file for viewing/opening. */
    fun decryptToCache(c: Context, e: VaultEntry): File {
        val f = File(cacheDir(c), e.id + "_" + e.name)
        if (!f.exists()) VaultCrypto.decryptFile(e.blob(c), f)
        return f
    }

    fun clearCache(c: Context) {
        try {
            cacheDir(c).deleteRecursively()
            cacheDir(c).mkdirs()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
