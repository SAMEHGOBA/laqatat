package com.laqatat.gallery

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom

object Prefs {
    private const val FILE = "laqatat_prefs"
    private const val KEY_HIDDEN = "hidden_folders"
    private const val KEY_SECURE = "secure_folders"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_NOMEDIA = "nomedia_enabled"
    private const val KEY_BAR_BOTTOM = "viewer_bar_bottom"
    private const val KEY_SLIDESHOW_MS = "slideshow_ms"
    private const val KEY_BIN_PURGE_DAYS = "bin_purge_days"
    private const val KEY_THUMBS = "thumbs_enabled"
    private const val KEY_REMEMBER_BRIGHTNESS = "remember_brightness"
    private const val KEY_VIEWER_BRIGHTNESS = "viewer_brightness"

    private fun p(c: Context): SharedPreferences =
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun hiddenFolders(c: Context): MutableSet<String> =
        (p(c).getStringSet(KEY_HIDDEN, emptySet()) ?: emptySet()).toMutableSet()

    fun setHiddenFolders(c: Context, s: Set<String>) {
        p(c).edit().putStringSet(KEY_HIDDEN, s).apply()
    }

    fun secureFolders(c: Context): MutableSet<String> =
        (p(c).getStringSet(KEY_SECURE, emptySet()) ?: emptySet()).toMutableSet()

    fun setSecureFolders(c: Context, s: Set<String>) {
        p(c).edit().putStringSet(KEY_SECURE, s).apply()
    }

    fun hasPin(c: Context): Boolean = p(c).contains(KEY_PIN_HASH)

    fun setPin(c: Context, pin: String) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        p(c).edit()
            .putString(KEY_PIN_SALT, salt.toHex())
            .putString(KEY_PIN_HASH, hashPin(pin, salt))
            .apply()
    }

    fun clearPin(c: Context) {
        p(c).edit().remove(KEY_PIN_HASH).remove(KEY_PIN_SALT).apply()
    }

    fun checkPin(c: Context, pin: String): Boolean {
        val saltHex = p(c).getString(KEY_PIN_SALT, null) ?: return false
        val hashHex = p(c).getString(KEY_PIN_HASH, null) ?: return false
        return hashPin(pin, saltHex.hexToBytes()) == hashHex
    }

    fun barBottom(c: Context): Boolean = p(c).getBoolean(KEY_BAR_BOTTOM, true)

    fun setBarBottom(c: Context, b: Boolean) {
        p(c).edit().putBoolean(KEY_BAR_BOTTOM, b).apply()
    }

    fun slideshowMs(c: Context): Long = p(c).getLong(KEY_SLIDESHOW_MS, 3000L)

    fun setSlideshowMs(c: Context, ms: Long) {
        p(c).edit().putLong(KEY_SLIDESHOW_MS, ms).apply()
    }

    fun thumbsEnabled(c: Context): Boolean = p(c).getBoolean(KEY_THUMBS, true)

    fun setThumbsEnabled(c: Context, b: Boolean) {
        p(c).edit().putBoolean(KEY_THUMBS, b).apply()
    }

    fun rememberBrightness(c: Context): Boolean = p(c).getBoolean(KEY_REMEMBER_BRIGHTNESS, true)

    fun setRememberBrightness(c: Context, b: Boolean) {
        p(c).edit().putBoolean(KEY_REMEMBER_BRIGHTNESS, b).apply()
        if (!b) p(c).edit().remove(KEY_VIEWER_BRIGHTNESS).apply()
    }

    fun savedBrightness(c: Context): Float = p(c).getFloat(KEY_VIEWER_BRIGHTNESS, -1f)

    fun setSavedBrightness(c: Context, v: Float) {
        p(c).edit().putFloat(KEY_VIEWER_BRIGHTNESS, v).apply()
    }

    fun clearSavedBrightness(c: Context) {
        p(c).edit().remove(KEY_VIEWER_BRIGHTNESS).apply()
    }

    fun binPurgeDays(c: Context): Int = p(c).getInt(KEY_BIN_PURGE_DAYS, 0)

    fun setBinPurgeDays(c: Context, d: Int) {
        p(c).edit().putInt(KEY_BIN_PURGE_DAYS, d).apply()
    }

    fun nomediaEnabled(c: Context): Boolean = p(c).getBoolean(KEY_NOMEDIA, false)

    fun setNomediaEnabled(c: Context, b: Boolean) {
        p(c).edit().putBoolean(KEY_NOMEDIA, b).apply()
    }

    /** The values that may leave the app in a settings backup. Anything not listed here
     *  (PIN, protected folder lists, vault flags) never gets exported. */
    fun exportableValues(c: Context): Map<String, Any?> = linkedMapOf(
        KEY_BAR_BOTTOM to barBottom(c),
        KEY_SLIDESHOW_MS to slideshowMs(c),
        KEY_THUMBS to thumbsEnabled(c),
        KEY_REMEMBER_BRIGHTNESS to rememberBrightness(c),
        KEY_BIN_PURGE_DAYS to binPurgeDays(c)
    )

    /** Applies imported settings. Only keys this app knows are written; callers are expected
     *  to have filtered through SettingsBackup.parseImport first. */
    fun applyImported(c: Context, values: Map<String, Any>) {
        for ((k, v) in values) {
            when (k) {
                KEY_BAR_BOTTOM -> if (v is Boolean) setBarBottom(c, v)
                KEY_SLIDESHOW_MS -> if (v is Long || v is Int) setSlideshowMs(c, (v as Number).toLong())
                KEY_THUMBS -> if (v is Boolean) setThumbsEnabled(c, v)
                KEY_REMEMBER_BRIGHTNESS -> if (v is Boolean) setRememberBrightness(c, v)
                KEY_BIN_PURGE_DAYS -> if (v is Long || v is Int) setBinPurgeDays(c, (v as Number).toInt())
            }
        }
    }

    private fun hashPin(pin: String, salt: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        md.update(pin.toByteArray(Charsets.UTF_8))
        return md.digest().toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
