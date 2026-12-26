package com.laqatat.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec

/**
 * Reads the app's own private storage directly from the filesystem (never from
 * the vault/bin index files, which can be missing or stale), and copies
 * everything it can recover to Pictures/Recovered.
 *
 * The source is never deleted, moved or modified - every operation is a read
 * followed by a copy somewhere else.
 */
object RecoveryEngine {

    enum class Kind(val label: String) {
        VAULT("خزنة مشفرة"),
        BIN("سلة المحذوفات"),
        CACHE("كاش"),
        PREFS("إعدادات"),
        DB("قاعدة بيانات"),
        OTHER("ملف تاني")
    }

    data class Entry(
        val file: File,
        val rel: String,
        val size: Long,
        val kind: Kind,
        val media: String?,          // "image" / "video" / "doc" / null (by magic bytes)
        var status: String = "لسه ما اتجربش"
    )

    data class Summary(
        var scannedFiles: Int = 0,
        var scannedBytes: Long = 0L,
        var vaultFiles: Int = 0,
        var vaultBytes: Long = 0L,
        var binFiles: Int = 0,
        var binBytes: Long = 0L,
        var cacheFiles: Int = 0,
        var cacheBytes: Long = 0L,
        var candidates: Int = 0,
        var candidateBytes: Long = 0L,
        var exportedFiles: Int = 0,
        var exportedBytes: Long = 0L,
        var failedFiles: Int = 0,
        var failedBytes: Long = 0L,
        var decryptedFiles: Int = 0,
        var plainFiles: Int = 0,
        var images: Int = 0,
        var videos: Int = 0,
        var others: Int = 0
    )

    // ---------------------------------------------------------------- scanning

    fun scan(context: Context, includeCache: Boolean, onProgress: (String) -> Unit): List<Entry> {
        val out = ArrayList<Entry>()
        val roots = ArrayList<File>()
        roots.add(File(context.applicationInfo.dataDir))
        context.getExternalFilesDir(null)?.let { roots.add(it) }
        context.externalCacheDir?.let { roots.add(it) }

        for (root in roots) {
            val stack = ArrayDeque<File>()
            stack.add(root)
            while (stack.isNotEmpty()) {
                val dir = stack.removeLast()
                val kids = try {
                    dir.listFiles()
                } catch (e: Exception) {
                    null
                } ?: continue
                for (f in kids) {
                    try {
                        if (f.isDirectory) {
                            if (!isCacheDirName(f.name) || includeCache) stack.add(f)
                        } else {
                            val rel = relativeTo(root, f)
                            if (!includeCache && rel.startsWith("cache/")) continue
                            out.add(Entry(f, rel, f.length(), kindOf(rel), magicOf(f)))
                            if (out.size % 25 == 0) onProgress(rel)
                        }
                    } catch (e: Exception) {
                        // unreadable entry - skip
                    }
                }
            }
        }
        out.sortWith(compareByDescending<Entry> { it.size })
        return out
    }

    fun summarize(entries: List<Entry>): Summary {
        val s = Summary()
        for (e in entries) {
            s.scannedFiles++
            s.scannedBytes += e.size
            when (e.kind) {
                Kind.VAULT -> { s.vaultFiles++; s.vaultBytes += e.size }
                Kind.BIN -> { s.binFiles++; s.binBytes += e.size }
                Kind.CACHE -> { s.cacheFiles++; s.cacheBytes += e.size }
                else -> {}
            }
            if (isCandidate(e)) {
                s.candidates++
                s.candidateBytes += e.size
            }
        }
        return s
    }

    private fun isCacheDirName(name: String): Boolean {
        return name == "cache" || name == "code_cache" || name == "no_backup"
    }

    private fun relativeTo(root: File, f: File): String {
        val r = try {
            root.canonicalPath
        } catch (e: Exception) {
            root.absolutePath
        }
        val p = try {
            f.canonicalPath
        } catch (e: Exception) {
            f.absolutePath
        }
        val prefix = if (r.endsWith("/")) r else r + "/"
        return if (p.startsWith(prefix)) p.substring(prefix.length) else p
    }

    private fun kindOf(rel: String): Kind = when {
        rel.contains("files/vault/") -> Kind.VAULT
        rel.contains("files/recycle_bin/") -> Kind.BIN
        rel.contains("shared_prefs/") -> Kind.PREFS
        rel.contains("/databases/") || rel.startsWith("databases/") -> Kind.DB
        rel.contains("cache/") -> Kind.CACHE
        else -> Kind.OTHER
    }

    private fun isCandidate(e: Entry): Boolean = when {
        e.file.name == "index.json" -> false
        e.kind == Kind.VAULT -> true
        e.kind == Kind.PREFS || e.kind == Kind.DB -> false
        else -> e.media != null || e.size > 4096L
    }

    // ------------------------------------------------------------- magic bytes

    private fun magicOf(f: File): String? {
        if (f.length() < 4) return null
        val b = ByteArray(16)
        var n = 0
        try {
            FileInputStream(f).use { n = it.read(b) }
        } catch (e: Exception) {
            return null
        }
        if (n < 4) return null
        fun u(i: Int): Int = b[i].toInt() and 0xFF
        return when {
            u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF -> "image"
            u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4E && u(3) == 0x47 -> "image"
            u(0) == 0x47 && u(1) == 0x49 && u(2) == 0x46 -> "image"
            u(0) == 0x42 && u(1) == 0x4D && f.length() > 1000 -> "image"
            n >= 12 && u(0) == 0x52 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x46 -> "image"
            n >= 12 && u(4) == 0x66 && u(5) == 0x74 && u(6) == 0x79 && u(7) == 0x70 -> {
                val brand = String(b, 8, 4, Charsets.US_ASCII)
                if (brand == "heic" || brand == "heix" || brand == "mif1" || brand == "msf1" || brand == "hevc") "image" else "video"
            }
            u(0) == 0x25 && u(1) == 0x50 && u(2) == 0x44 && u(3) == 0x46 -> "doc"
            u(0) == 0x50 && u(1) == 0x4B -> "doc"
            u(0) == 0x1A && u(1) == 0x45 && u(2) == 0xDF && u(3) == 0xA3 -> "video"
            else -> null
        }
    }

    private fun plausible(f: File): Boolean {
        if (f.length() <= 0L) return false
        if (magicOf(f) != null) return true
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.absolutePath, o)
            o.outWidth > 0 && o.outHeight > 0
        } catch (e: Exception) {
            false
        }
    }

    // -------------------------------------------------------------- decryption

    /**
     * Every AES key the app ever created in the AndroidKeyStore. Only the app's
     * own keys can be here, and they only exist while its data exists.
     */
    private fun aesKeys(): List<SecretKey> {
        val out = ArrayList<SecretKey>()
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val a = aliases.nextElement()
                try {
                    val k = ks.getKey(a, null)
                    if (k is SecretKey && "AES".equals(k.algorithm, true)) out.add(k)
                } catch (e: Exception) {
                    // skip unusable alias
                }
            }
        } catch (e: Exception) {
            // keystore unavailable
        }
        return out
    }

    /**
     * Formats this app has written over its versions:
     *  A) [1 byte IV length][IV][AES/GCM ciphertext + tag]  - v1.1 to v1.10
     *  B) [12 byte IV][AES/GCM ciphertext + tag]            - defensive variant
     *  C) [16 byte IV][AES/CBC/PKCS5 ciphertext]
     *  D) [16 byte IV][AES/CBC/NoPadding ciphertext]
     * GCM authenticates, so a wrong key or format fails instead of returning junk.
     */
    private var lastGoodKey: SecretKey? = null

    private fun decryptAny(src: File, tmp: File): Boolean {
        val keys = aesKeys()
        if (keys.isEmpty()) return false
        val ordered = ArrayList<SecretKey>()
        lastGoodKey?.let { ordered.add(it) }
        for (k in keys) ordered.add(k)
        for (k in ordered) {
            if (decryptGcmPrefixed(src, k, tmp)) { lastGoodKey = k; return true }
            if (decryptGcm(src, k, tmp, 12)) { lastGoodKey = k; return true }
            if (decryptCbc(src, k, tmp, true)) { lastGoodKey = k; return true }
            if (decryptCbc(src, k, tmp, false)) { lastGoodKey = k; return true }
        }
        return false
    }

    private fun decryptGcmPrefixed(src: File, key: SecretKey, tmp: File): Boolean {
        return try {
            FileInputStream(src).use { fis ->
                val len = fis.read()
                if (len < 8 || len > 64) return false
                val iv = ByteArray(len)
                var read = 0
                while (read < len) {
                    val r = fis.read(iv, read, len - read)
                    if (r < 0) return false
                    read += r
                }
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                FileOutputStream(tmp).use { fos ->
                    CipherInputStream(fis, c).use { cis -> cis.copyTo(fos, 64 * 1024) }
                }
            }
            tmp.length() > 0L
        } catch (e: Exception) {
            try { tmp.delete() } catch (x: Exception) { }
            false
        }
    }

    private fun decryptGcm(src: File, key: SecretKey, tmp: File, ivLen: Int): Boolean {
        return try {
            FileInputStream(src).use { fis ->
                val iv = ByteArray(ivLen)
                var read = 0
                while (read < ivLen) {
                    val r = fis.read(iv, read, ivLen - read)
                    if (r < 0) return false
                    read += r
                }
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                FileOutputStream(tmp).use { fos ->
                    CipherInputStream(fis, c).use { cis -> cis.copyTo(fos, 64 * 1024) }
                }
            }
            tmp.length() > 0L
        } catch (e: Exception) {
            try { tmp.delete() } catch (x: Exception) { }
            false
        }
    }

    private fun decryptCbc(src: File, key: SecretKey, tmp: File, pkcs: Boolean): Boolean {
        return try {
            FileInputStream(src).use { fis ->
                val iv = ByteArray(16)
                var read = 0
                while (read < 16) {
                    val r = fis.read(iv, read, 16 - read)
                    if (r < 0) return false
                    read += r
                }
                val c = Cipher.getInstance(if (pkcs) "AES/CBC/PKCS5Padding" else "AES/CBC/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
                FileOutputStream(tmp).use { fos ->
                    CipherInputStream(fis, c).use { cis -> cis.copyTo(fos, 64 * 1024) }
                }
            }
            plausible(tmp)
        } catch (e: Exception) {
            try { tmp.delete() } catch (x: Exception) { }
            false
        }
    }

    // ------------------------------------------------------------ index names

    private fun indexNames(context: Context): Map<String, String> {
        val map = HashMap<String, String>()
        val files = arrayOf(
            File(VaultManager.dir(context), "index.json"),
            File(BinManager.dir(context), "index.json")
        )
        for (f in files) {
            try {
                if (!f.exists()) continue
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("id", "")
                    val name = o.optString("name", "")
                    if (id.isNotEmpty() && name.isNotEmpty()) map[id] = name
                }
            } catch (e: Exception) {
                // a broken index must not stop the recovery
            }
        }
        return map
    }

    // ----------------------------------------------------------------- export

    fun destRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Recovered")

    private fun subDirFor(kind: Kind): String = when (kind) {
        Kind.VAULT -> "vault"
        Kind.BIN -> "recycle_bin"
        Kind.CACHE -> "cache"
        else -> "other"
    }

    fun export(
        context: Context,
        entries: List<Entry>,
        onProgress: (String) -> Unit,
        onEntryDone: (Entry) -> Unit
    ): Summary {
        val summary = summarize(entries)
        val names = indexNames(context)
        val tmpDir = File(context.cacheDir, "recovery_tmp").apply { mkdirs() }
        val done = HashSet<String>()

        for (e in entries) {
            if (!isCandidate(e)) {
                e.status = when (e.kind) {
                    Kind.PREFS, Kind.DB -> "إعدادات التطبيق — مش صورة"
                    else -> "صغير جدًا / مش صورة"
                }
                continue
            }
            onProgress("بيتعامل مع: ${e.file.name}")
            val sub = subDirFor(e.kind)
            val destDir = File(destRoot(), sub)

            var ok = false
            var exportedName: String? = null
            var wasEncrypted = false

            val mediaKind = e.media
            if (mediaKind != null) {
                // plain file: copy as it is
                val name = nameFor(e, names, mediaKind)
                val dest = unique(destDir, name)
                ok = copyFile(e.file, dest)
                if (ok) exportedName = dest.name
            } else {
                // encrypted or unknown: try every vault format
                val tmp = File(tmpDir, "dec_${System.currentTimeMillis()}.bin")
                wasEncrypted = decryptAny(e.file, tmp)
                if (wasEncrypted && plausible(tmp)) {
                    val kind = magicOf(tmp) ?: mediaKind ?: "doc"
                    val name = nameFor(e, names, kind)
                    val dest = unique(destDir, name)
                    ok = copyFile(tmp, dest)
                    if (ok) exportedName = dest.name
                } else {
                    wasEncrypted = false
                }
                try { tmp.delete() } catch (x: Exception) { }
            }

            if (!ok && mediaKind != null) {
                // Pictures may be read-only for direct writes on some devices:
                // fall back to inserting through MediaStore instead.
                val fallbackName = nameFor(e, names, mediaKind)
                if (insertViaMediaStore(context, e.file, fallbackName, sub)) {
                    ok = true
                    exportedName = fallbackName
                }
            }

            if (ok && exportedName != null) {
                val dest = File(destDir, exportedName)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), null, null)
                summary.exportedFiles++
                summary.exportedBytes += e.size
                if (wasEncrypted) summary.decryptedFiles++ else summary.plainFiles++
                val isMedia = magicOf(dest)
                when (isMedia) {
                    "image" -> summary.images++
                    "video" -> summary.videos++
                    else -> summary.others++
                }
                e.status = "اتصدّر: $exportedName"
                done.add(e.rel)
            } else {
                summary.failedFiles++
                summary.failedBytes += e.size
                e.status = if (e.kind == Kind.VAULT || e.size > 4096L)
                    "مش قادر أفك تشفيره — المصدر زي ما هو"
                else
                    "متخطى"
            }
            onEntryDone(e)
        }
        try { tmpDir.deleteRecursively() } catch (e: Exception) { }
        return summary
    }

    private fun nameFor(e: Entry, names: Map<String, String>, media: String): String {
        val fromIndex = when (e.kind) {
            Kind.VAULT -> names[e.file.name.removeSuffix(".enc")]
            Kind.BIN -> {
                val base = e.file.name
                val idx = base.indexOf('_')
                val id = if (idx > 0) base.substring(0, idx) else ""
                names[id] ?: if (idx > 0) base.substring(idx + 1) else base
            }
            else -> null
        }
        val base = fromIndex ?: e.file.name
        val known = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif",
            "mp4", "3gp", "mkv", "webm", "avi", "mov", "pdf", "zip"
        )
        val ext = base.substringAfterLast('.', "").lowercase()
        if (ext in known) return base
        val add = when (media) {
            "image" -> "jpg"
            "video" -> "mp4"
            else -> "bin"
        }
        return "$base.$add"
    }

    private fun unique(dir: File, name: String): File {
        try { dir.mkdirs() } catch (e: Exception) { }
        var dest = File(dir, name)
        if (!dest.exists()) return dest
        val stem = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var n = 1
        while (dest.exists()) {
            dest = File(dir, stem + "_" + n + if (ext.isEmpty()) "" else "." + ext)
            n++
        }
        return dest
    }

    private fun copyFile(src: File, dest: File): Boolean {
        return try {
            dest.parentFile?.mkdirs()
            FileInputStream(src).use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out, 128 * 1024) }
            }
            dest.length() == src.length()
        } catch (e: Exception) {
            try { dest.delete() } catch (x: Exception) { }
            false
        }
    }

    fun mimeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "heic", "heif" -> "image/heic"
            "mp4" -> "video/mp4"
            "3gp" -> "video/3gpp"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    /** Fallback for devices where writing to Pictures directly is blocked:
     *  insert through MediaStore instead. */
    fun insertViaMediaStore(context: Context, src: File, name: String, sub: String): Boolean {
        return try {
            val mime = mimeFor(name)
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/Recovered/" + sub
                )
                values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = when {
                mime.startsWith("video") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                mime.startsWith("image") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val uri = context.contentResolver.insert(collection, values) ?: return false
            val out = context.contentResolver.openOutputStream(uri) ?: return false
            out.use { o -> FileInputStream(src).use { it.copyTo(o, 128 * 1024) } }
            if (Build.VERSION.SDK_INT >= 29) {
                val doneValues = ContentValues()
                doneValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(uri, doneValues, null, null)
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
