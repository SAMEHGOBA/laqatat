package com.laqatat.gallery

import android.content.Context
import org.json.JSONObject

/**
 * Settings backup: export to a file the user saves into their own Google Drive, and import
 * it back.
 *
 * The export is an ALLOW-LIST of named keys, never "everything except a few". Anything that
 * is not on the list cannot leave the app, including the PIN, the vault index and the list
 * of protected folders. Import refuses keys it does not know and counts them instead of
 * accepting whatever the file contains.
 */
object SettingsBackup {

    const val APP_TAG = "com.laqatat.gallery"
    const val SCHEMA = 1

    /** The only keys that may ever appear in an export. Adding one here is a deliberate act. */
    val ALLOWED_KEYS: List<String> = listOf(
        "viewer_bar_bottom",
        "slideshow_ms",
        "thumbs_enabled",
        "remember_brightness",
        "bin_purge_days"
    )

    data class Parsed(
        val settings: Map<String, Any>,
        val unknown: List<String>,
        val rejected: Int
    )

    /** Builds the export document from a raw values map, keeping only allow-listed keys with
     *  a type this schema understands. Everything else is dropped without a trace. */
    fun buildExport(values: Map<String, Any?>, nowMs: Long, versionCode: Int): String {
        val settings = JSONObject()
        for (key in ALLOWED_KEYS) {
            val v = values[key] ?: continue
            when (v) {
                is Boolean -> settings.put(key, v)
                is Int -> settings.put(key, v)
                is Long -> settings.put(key, v)
                else -> continue
            }
        }
        return JSONObject()
            .put("app", APP_TAG)
            .put("schema", SCHEMA)
            .put("versionCode", versionCode)
            .put("exportedAt", nowMs)
            .put("settings", settings)
            .toString(2)
    }

    /** Reads a backup file. Returns null when this is not one of our files at all. */
    fun parseImport(text: String): Parsed? {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return null
        }
        if (root.optString("app") != APP_TAG) return null
        if (root.optInt("schema", 0) != SCHEMA) return null
        val obj = root.optJSONObject("settings") ?: return null
        val known = LinkedHashMap<String, Any>()
        val unknown = ArrayList<String>()
        var rejected = 0
        for (key in obj.keys()) {
            if (key !in ALLOWED_KEYS) {
                unknown.add(key)
                continue
            }
            val v = obj.opt(key)
            if (v is Boolean || v is Int || v is Long) known[key] = v else rejected++
        }
        return Parsed(known, unknown, rejected)
    }
}
