package com.laqatat.gallery

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update check against the GitHub release.
 *
 * Fixed shape: read the release body's bare `versionCode: N` line, compare it to the
 * installed versionCode, and offer only when it is strictly greater. Anything unclear -
 * no line, a line that is not a plain integer, two lines that disagree, a network error -
 * means the app says nothing at all.
 */
object Updater {

    private const val API = "https://api.github.com/repos/SAMEHGOBA/laqatat/releases/latest"
    private const val AUTHORITY = "com.laqatat.gallery.fileprovider"

    data class Update(val versionCode: Int, val apkUrl: String)

    /** True once the check ran in this process, so it does not repeat on every resume. */
    @Volatile
    private var checkedThisRun = false

    /**
     * Pulls the versionCode out of a release body.
     * Returns null when there is no `versionCode:` line, when a line is not a plain
     * integer, or when two lines disagree.
     */
    fun parseVersionCode(body: String?): Int? {
        if (body == null) return null
        val found = LinkedHashSet<Int>()
        for (raw in body.split('\n')) {
            val line = raw.trim()
            if (!line.startsWith("versionCode:")) continue
            val value = line.removePrefix("versionCode:").trim()
            if (value.isEmpty()) return null
            if (!value.all { it in '0'..'9' }) return null
            val n = value.toIntOrNull() ?: return null
            found.add(n)
        }
        if (found.isEmpty()) return null
        if (found.size > 1) return null
        return found.first()
    }

    /**
     * The whole decision, with no Android in it: version line -> number, strictly greater
     * than installed, and an APK asset to download. Anything else is null, meaning silence.
     */
    fun choose(body: String?, assets: List<Pair<String, String>>, installed: Int): Update? {
        val code = parseVersionCode(body) ?: return null
        if (code <= installed) return null
        // Exactly one APK, or silence: a release carrying two APKs is ambiguous and we
        // would rather say nothing than hand the user the wrong file.
        val apks = assets.filter { it.first.endsWith(".apk", ignoreCase = true) && it.second.isNotEmpty() }
        if (apks.size != 1) return null
        return Update(code, apks[0].second)
    }

    fun installedVersionCode(context: Context): Int {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }

    /** Quiet check. Calls [onUpdate] only when a strictly newer release exists. */
    fun check(context: Context, onUpdate: (Update) -> Unit) {
        if (checkedThisRun) return
        checkedThisRun = true
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            val update = try {
                fetchLatest(installedVersionCode(app))
            } catch (e: Exception) {
                null
            }
            if (update != null) main.post { onUpdate(update) }
        }.start()
    }

    private fun fetchLatest(installed: Int): Update? {
        val conn = URL(API).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "Laqatat-Android")
        val text = try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val json = JSONObject(text)
        val assets = ArrayList<Pair<String, String>>()
        val array = json.optJSONArray("assets")
        if (array != null) {
            for (i in 0 until array.length()) {
                val asset = array.optJSONObject(i) ?: continue
                assets.add(asset.optString("name", "") to asset.optString("browser_download_url", ""))
            }
        }
        return choose(json.optString("body", ""), assets, installed)
    }

    /** Asks the user, then downloads and hands the APK to the system installer. Never silent. */
    fun offer(activity: Activity, update: Update) {
        AlertDialog.Builder(activity)
            .setTitle("فيه نسخة جديدة")
            .setMessage("نزلت نسخة أحدث من لقطات. تحب تنزلها دلوقتي؟")
            .setPositiveButton("تنزيل") { _, _ -> downloadAndInstall(activity, update) }
            .setNegativeButton("لاحقاً", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, update: Update) {
        Toast.makeText(activity, "بينزّل التحديث…", Toast.LENGTH_SHORT).show()
        Thread {
            val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val apk = File(dir, "laqatat-${update.versionCode}.apk")
            try {
                val conn = URL(update.apkUrl).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "Laqatat-Android")
                conn.inputStream.use { input -> apk.outputStream().use { input.copyTo(it) } }
                conn.disconnect()
                activity.runOnUiThread { handToInstaller(activity, apk) }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "التنزيل فشل، جرب تاني بعدين", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun handToInstaller(activity: Activity, apk: File) {
        try {
            val uri = FileProvider.getUriForFile(activity, AUTHORITY, apk)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(activity, "مش قادر أفتح المثبّت", Toast.LENGTH_SHORT).show()
        }
    }
}
