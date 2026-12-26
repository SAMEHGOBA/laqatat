package com.laqatat.gallery

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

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

    fun totalSize(c: Context): Long = list(c).sumOf { it.size }

    /** Encrypted blob files present on disk, regardless of the index. */
    fun blobCount(c: Context): Int =
        dir(c).listFiles()?.count { it.isFile && it.name.endsWith(".enc") } ?: 0

    /** Looks for index.json backups exported by the recovery screen into
     *  Pictures/Recovered (any subfolder, up to depth 3). */
    fun findIndexBackups(): List<File> {
        val root = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "Recovered"
        )
        val out = ArrayList<File>()
        try {
            root.walkTopDown().maxDepth(3)
                .filter { it.isFile && it.name == "index.json" }
                .forEach { out.add(it) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // prefer the copy from the vault subfolder over other index.json files
        out.sortByDescending { it.parentFile?.name == "vault" }
        return out
    }

    /** Copies a recovered index.json back into the vault dir after validating
     *  it parses and has the expected fields. Enables exact original-path
     *  restore through the normal restore flow. */
    fun reinstallIndex(c: Context, candidate: File): Boolean {
        return try {
            val arr = JSONArray(candidate.readText())
            if (arr.length() == 0) return false
            var blobMatches = 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                o.getString("name")
                o.getString("originalPath")
                if (File(dir(c), "$id.enc").exists()) blobMatches++
            }
            // a valid vault index must reference blobs that actually exist
            if (blobMatches == 0) return false
            candidate.copyTo(indexFile(c), overwrite = true)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** Decrypts the entry back to its original path. Never overwrites (adds _1,
     *  _2...), and the encrypted blob is deleted ONLY after the decrypted file
     *  is verified on disk (GCM auth tag + non-empty output). Nothing is lost
     *  if a restore fails halfway. */
    enum class RestoreResult { RESTORED, ALREADY_THERE, FAILED }

    /** COPY-ONLY restore (v1.13): decrypts the blob to a temp file, verifies
     *  the temp by content hash after writing it to the destination, checks
     *  the destination actually opens, and NEVER deletes the encrypted blob
     *  or removes the index entry. Never overwrites: if an identical file
     *  (same SHA-256) already sits at the original path it counts as
     *  ALREADY_THERE; otherwise it writes to a _1/_2 suffixed name. */
    fun restore(c: Context, e: VaultEntry): RestoreResult {
        val tmp = File(c.cacheDir, "restore_" + e.id)
        return try {
            val blob = e.blob(c)
            if (!blob.exists()) return RestoreResult.FAILED
            // decrypt (GCM authenticates content while streaming)
            try {
                VaultCrypto.decryptFile(blob, tmp)
            } catch (ex: Exception) {
                tmp.delete()
                return RestoreResult.FAILED
            }
            if (!tmp.exists() || tmp.length() == 0L) {
                tmp.delete()
                return RestoreResult.FAILED
            }
            val tmpHash = MediaRepo.sha256(tmp)
            if (tmpHash == null) {
                tmp.delete()
                return RestoreResult.FAILED
            }
            val original = File(e.originalPath)
            if (original.exists() && MediaRepo.sha256(original) == tmpHash) {
                tmp.delete()
                return RestoreResult.ALREADY_THERE
            }
            var dest = original
            val parent = dest.parentFile
            parent?.mkdirs()
            var n = 1
            while (dest.exists()) {
                val base = original.nameWithoutExtension
                val ext = if (original.extension.isEmpty()) "" else "." + original.extension
                dest = File(parent, base + "_" + n + ext)
                n++
            }
            FileInputStream(tmp).use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            }
            tmp.delete()
            // verify the written copy: same content hash AND it opens
            val ok = MediaRepo.sha256(dest) == tmpHash && MediaRepo.opensOk(dest.absolutePath)
            if (!ok) {
                dest.delete()
                return RestoreResult.FAILED
            }
            MediaRepo.scan(c, dest.absolutePath)
            RestoreResult.RESTORED
        } catch (ex: Exception) {
            ex.printStackTrace()
            tmp.delete()
            RestoreResult.FAILED
        }
    }

    /** Deletes every encrypted blob and the index. Explicit, separate user
     *  action only — the restore flow never calls this. */
    fun purgeAll(c: Context): Int {
        val blobs = dir(c).listFiles()?.filter { it.isFile && it.name.endsWith(".enc") }
            ?: emptyList()
        var n = 0
        for (b in blobs) {
            if (b.delete()) n++
        }
        save(c, emptyList())
        try {
            cacheDir(c).deleteRecursively()
            cacheDir(c).mkdirs()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return n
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
