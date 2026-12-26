package com.laqatat.gallery

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule this guards: the export is an allow-list of named keys, never "everything except
 * a few", and the import refuses keys it does not know instead of taking whatever is there.
 */
class SettingsBackupTest {

    private val everythingInTheApp = mapOf<String, Any?>(
        "viewer_bar_bottom" to true,
        "slideshow_ms" to 3000L,
        "thumbs_enabled" to true,
        "remember_brightness" to false,
        "bin_purge_days" to 7,
        // the ones that must never leave:
        "pin_hash" to "deadbeef",
        "pin_salt" to "cafebabe",
        "hidden_folders" to setOf("/storage/emulated/0/Private"),
        "secure_folders" to setOf("/storage/emulated/0/DCIM/Secret"),
        "nomedia_enabled" to true,
        "viewer_brightness" to 0.7f,
        "some_future_key" to "value"
    )

    @Test
    fun exportContainsOnlyAllowListedKeys() {
        val json = JSONObject(SettingsBackup.buildExport(everythingInTheApp, 1_000L, 20))
        val keys = json.getJSONObject("settings").keys().asSequence().toList()
        assertTrue("unexpected key in export: $keys", SettingsBackup.ALLOWED_KEYS.containsAll(keys))
        assertEquals(SettingsBackup.ALLOWED_KEYS.sorted(), keys.sorted())
    }

    @Test
    fun exportCarriesNoSecrets() {
        val text = SettingsBackup.buildExport(everythingInTheApp, 1_000L, 20)
        assertFalse(text.contains("pin_hash"))
        assertFalse(text.contains("pin_salt"))
        assertFalse(text.contains("deadbeef"))
        assertFalse(text.contains("hidden_folders"))
        assertFalse(text.contains("secure_folders"))
        assertFalse(text.contains("Private"))
        assertFalse(text.contains("Secret"))
    }

    @Test
    fun allowListItselfHoldsNothingSecretLooking() {
        for (k in SettingsBackup.ALLOWED_KEYS) {
            assertFalse("allow-list contains a secret-looking key: $k", k.contains("pin"))
            assertFalse("allow-list contains a secret-looking key: $k", k.contains("hash"))
            assertFalse("allow-list contains a secret-looking key: $k", k.contains("salt"))
            assertFalse("allow-list contains a secret-looking key: $k", k.contains("folder"))
        }
    }

    @Test
    fun importAppliesKnownKeysAndCountsUnknownOnes() {
        val file = """
            {"app":"com.laqatat.gallery","schema":1,"settings":{
              "slideshow_ms":5000,
              "thumbs_enabled":false,
              "pin_hash":"attacker",
              "hidden_folders":["/x"],
              "made_up_key":1
            }}
        """.trimIndent()
        val p = SettingsBackup.parseImport(file)!!
        assertEquals(2, p.settings.size)
        assertEquals(5000L, (p.settings["slideshow_ms"] as Number).toLong())
        assertEquals(false, p.settings["thumbs_enabled"])
        assertEquals(listOf("pin_hash", "hidden_folders", "made_up_key").sorted(), p.unknown.sorted())
        assertFalse(p.settings.containsKey("pin_hash"))
    }

    @Test
    fun importRejectsWrongTypesWithoutFailing() {
        val file = """{"app":"com.laqatat.gallery","schema":1,"settings":{"thumbs_enabled":"yes","slideshow_ms":{"a":1}}}"""
        val p = SettingsBackup.parseImport(file)!!
        assertEquals(0, p.settings.size)
        assertEquals(2, p.rejected)
    }

    @Test
    fun foreignFileIsRefused() {
        assertNull(SettingsBackup.parseImport("""{"app":"com.other.app","schema":1,"settings":{}}"""))
        assertNull(SettingsBackup.parseImport("not json at all"))
        assertNull(SettingsBackup.parseImport("""{"app":"com.laqatat.gallery","schema":99,"settings":{}}"""))
    }

    @Test
    fun roundTripKeepsTheAllowedValues() {
        val exported = SettingsBackup.buildExport(everythingInTheApp, 5L, 20)
        val p = SettingsBackup.parseImport(exported)!!
        assertEquals(5, p.settings.size)
        assertEquals(0, p.unknown.size)
        assertEquals(0, p.rejected)
        assertEquals(true, p.settings["viewer_bar_bottom"])
        assertEquals(7, (p.settings["bin_purge_days"] as Number).toInt())
    }
}
