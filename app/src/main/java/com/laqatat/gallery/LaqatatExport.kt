package com.laqatat.gallery

import android.content.Context
import exportkit.Counts
import exportkit.ExportPolicy
import exportkit.SettingsBundle
import java.util.LinkedHashMap

/**
 * لقطات's own name lists for the export kit.
 *
 * The kit decides nothing by itself: it is handed the names that may travel, the names that must
 * never travel, and it refuses everything else in both directions. This object is where those
 * names live, so there is exactly one place to change them.
 */
object LaqatatExport {

    const val APP_ID = "com.laqatat.gallery"

    /** Settings that travel. Nothing outside this list is ever written or applied. */
    val ALLOWED: Set<String> = linkedSetOf(
        "viewer_bar_bottom",
        "slideshow_ms",
        "thumbs_enabled",
        "remember_brightness",
        "bin_purge_days"
    )

    /** Settings that must never travel, refused on import as well - an old file may still carry
     *  them, and import is the second front door. */
    val BLOCKED: Set<String> = linkedSetOf(
        "pin_hash",
        "pin_salt",
        "hidden_folders",
        "secure_folders",
        "nomedia_enabled",
        "viewer_brightness"
    )

    fun policy(): ExportPolicy = ExportPolicy(ALLOWED, BLOCKED)

    /** The app's settings as a plain map. Read through Prefs, which already exposes only the
     *  keys that may leave; the policy is the second gate and the one import uses. */
    fun prefsMap(c: Context): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in Prefs.exportableValues(c)) {
            when (v) {
                is Boolean, is Int, is Long, is String -> out[k] = v
            }
        }
        return out
    }

    fun settingsJson(c: Context, counts: Counts): String =
        SettingsBundle.write(APP_ID, prefsMap(c), policy(), counts)
}
