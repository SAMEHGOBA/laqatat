package com.laqatat.gallery

import exportkit.Counts
import exportkit.SettingsBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.LinkedHashMap

/**
 * لقطات's own name lists, exercised through the export kit it ships with.
 *
 * The rule being guarded: an export carries only the keys named in the allow-list, and an import
 * refuses blocked and unknown keys even when an old file still carries them.
 */
class LaqatatExportPolicyTest {

    private fun everythingTheAppKnows(): Map<String, Any?> = linkedMapOf(
        "viewer_bar_bottom" to true,
        "slideshow_ms" to 3000L,
        "thumbs_enabled" to true,
        "remember_brightness" to false,
        "bin_purge_days" to 7,
        // must never travel:
        "pin_hash" to "abc123",
        "pin_salt" to "def456",
        "hidden_folders" to "/storage/emulated/0/Private",
        "secure_folders" to "/storage/emulated/0/DCIM/Secret",
        "nomedia_enabled" to true,
        // a key a future version might add without naming it:
        "some_future_key" to 5
    )

    @Test
    fun exportCarriesOnlyAllowedKeys() {
        val counts = Counts()
        val json = SettingsBundle.write(
            LaqatatExport.APP_ID, everythingTheAppKnows(), LaqatatExport.policy(), counts
        )
        assertEquals(5, counts.applied)
        assertEquals(6, counts.refused())
        assertTrue(json.contains("viewer_bar_bottom"))
        assertTrue(json.contains("bin_purge_days"))
        assertFalse(json.contains("pin_hash"))
        assertFalse(json.contains("pin_salt"))
        assertFalse(json.contains("abc123"))
        assertFalse(json.contains("hidden_folders"))
        assertFalse(json.contains("secure_folders"))
        assertFalse(json.contains("Private"))
        assertFalse(json.contains("Secret"))
        assertFalse(json.contains("some_future_key"))
    }

    @Test
    fun importRefusesBlockedAndUnknownKeys() {
        val file = """
            {"app":"com.laqatat.gallery","version":2,"prefs":{
              "thumbs_enabled":{"t":"b","v":false},
              "pin_hash":{"t":"s","v":"attacker"},
              "hidden_folders":{"t":"s","v":"/storage/emulated/0/X"},
              "made_up":{"t":"i","v":1}
            }}
        """.trimIndent()
        val into = LinkedHashMap<String, Any>()
        val counts = SettingsBundle.read(file, LaqatatExport.APP_ID, into, LaqatatExport.policy())
        assertEquals(1, counts.applied)
        assertEquals(2, counts.refusedBlocked)
        assertEquals(1, counts.refusedUnknown)
        assertEquals(false, into["thumbs_enabled"])
        assertFalse(into.containsKey("pin_hash"))
        assertFalse(into.containsKey("hidden_folders"))
        assertFalse(into.containsKey("made_up"))
    }

    @Test
    fun pathValuesAreRefusedEvenOnAnAllowedKey() {
        val policy = LaqatatExport.policy()
        assertFalse(policy.valueOk("slideshow_ms", "/storage/emulated/0/DCIM/a.jpg"))
        assertFalse(policy.valueOk("slideshow_ms", "content://media/external/images/media/42"))
        assertFalse(policy.valueOk("slideshow_ms", "file:///data/user/0/x"))
        assertTrue(policy.valueOk("slideshow_ms", 3000L))
    }

    @Test
    fun secretLookingValuesAreRefusedEvenOnAnAllowedKey() {
        val policy = LaqatatExport.policy()
        assertFalse(policy.valueOk("slideshow_ms", "sk-live-abcdefghijklmnop"))
        assertFalse(policy.valueOk("slideshow_ms", "password: hunter2"))
        assertTrue(policy.valueOk("slideshow_ms", "ar"))
    }

    @Test
    fun allowListHoldsNothingSecretLooking() {
        for (k in LaqatatExport.ALLOWED) {
            assertFalse("secret-looking key in the allow-list: $k", k.contains("pin"))
            assertFalse("secret-looking key in the allow-list: $k", k.contains("hash"))
            assertFalse("secret-looking key in the allow-list: $k", k.contains("salt"))
            assertFalse("secret-looking key in the allow-list: $k", k.contains("folder"))
        }
        assertTrue(LaqatatExport.BLOCKED.contains("pin_hash"))
        assertTrue(LaqatatExport.BLOCKED.contains("hidden_folders"))
        assertTrue(LaqatatExport.BLOCKED.contains("secure_folders"))
    }
}
