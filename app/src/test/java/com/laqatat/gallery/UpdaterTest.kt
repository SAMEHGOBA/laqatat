package com.laqatat.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The three rules that matter more than the feature:
 *  - no versionCode line, or one that will not parse as a plain integer -> nothing
 *  - more than one line with different numbers -> nothing
 *  - equal or lower -> nothing (that comparison lives in check(); parseVersionCode
 *    only has to report the number faithfully)
 */
class UpdaterTest {

    @Test
    fun plainLineIsRead() {
        assertEquals(18, Updater.parseVersionCode("versionCode: 18"))
    }

    @Test
    fun lineSurroundedByReleaseNotesIsRead() {
        val body = """
            # لقطات 1.16

            - فلتر التاريخ في ألبوم لقطات الشاشة
            - تحديث من داخل التطبيق

            versionCode: 18
        """.trimIndent()
        assertEquals(18, Updater.parseVersionCode(body))
    }

    @Test
    fun crlfLineEndingsAreFine() {
        assertEquals(18, Updater.parseVersionCode("versionCode: 18\r\nmore text\r\n"))
    }

    @Test
    fun missingBodyIsNothing() {
        assertNull(Updater.parseVersionCode(null))
    }

    @Test
    fun missingLineIsNothing() {
        assertNull(Updater.parseVersionCode("# release\n\n- some change\n"))
    }

    @Test
    fun emptyValueIsNothing() {
        assertNull(Updater.parseVersionCode("versionCode:"))
    }

    @Test
    fun nonNumericValueIsNothing() {
        assertNull(Updater.parseVersionCode("versionCode: eighteen"))
    }

    @Test
    fun trailingTextIsNotAPlainInteger() {
        assertNull(Updater.parseVersionCode("versionCode: 18 beta"))
    }

    @Test
    fun decimalIsNotAPlainInteger() {
        assertNull(Updater.parseVersionCode("versionCode: 18.0"))
    }

    @Test
    fun negativeIsNotAPlainInteger() {
        assertNull(Updater.parseVersionCode("versionCode: -18"))
    }

    @Test
    fun bulletedLineIsNotBare() {
        assertNull(Updater.parseVersionCode("- versionCode: 18"))
    }

    @Test
    fun differentCaseIsNotTheLine() {
        assertNull(Updater.parseVersionCode("VersionCode: 18"))
    }

    @Test
    fun twoDisagreeingLinesAreNothing() {
        assertNull(Updater.parseVersionCode("versionCode: 18\nversionCode: 19"))
    }

    @Test
    fun oneBadLineKillsTheWholeBody() {
        assertNull(Updater.parseVersionCode("versionCode: 18\nversionCode: abc"))
    }

    @Test
    fun repeatedSameNumberIsStillThatNumber() {
        assertEquals(18, Updater.parseVersionCode("versionCode: 18\nversionCode: 18"))
    }

    @Test
    fun leadingZerosStillParse() {
        assertEquals(18, Updater.parseVersionCode("versionCode: 018"))
    }
}

/** The comparison rules, end to end, with the Android parts left out. */
class UpdaterChooseTest {

    private val apk = "laqatat-1.16.apk" to "https://example.invalid/laqatat-1.16.apk"

    @Test
    fun strictlyNewerIsOffered() {
        val u = Updater.choose("versionCode: 18", listOf(apk), installed = 17)
        assertEquals(18, u?.versionCode)
    }

    @Test
    fun equalIsSilent() {
        assertNull(Updater.choose("versionCode: 17", listOf(apk), installed = 17))
    }

    @Test
    fun lowerIsSilent() {
        assertNull(Updater.choose("versionCode: 16", listOf(apk), installed = 17))
    }

    @Test
    fun noLineIsSilent() {
        assertNull(Updater.choose("# notes\n\n- something", listOf(apk), installed = 17))
    }

    @Test
    fun disagreeingLinesAreSilent() {
        assertNull(Updater.choose("versionCode: 18\nversionCode: 19", listOf(apk), installed = 17))
    }

    @Test
    fun noApkAssetIsSilent() {
        assertNull(Updater.choose("versionCode: 18", listOf("notes.txt" to "https://example.invalid/n.txt"), installed = 17))
    }

    @Test
    fun noAssetsAtAllIsSilent() {
        assertNull(Updater.choose("versionCode: 18", emptyList(), installed = 17))
    }

    @Test
    fun twoApkAssetsAreAmbiguousAndSilent() {
        val other = "laqatat-1.15.apk" to "https://example.invalid/old.apk"
        assertNull(Updater.choose("versionCode: 18", listOf(other, apk), installed = 17))
    }

    @Test
    fun singleApkIsUsed() {
        assertEquals("https://example.invalid/laqatat-1.16.apk",
            Updater.choose("versionCode: 18", listOf("notes.txt" to "https://example.invalid/n.txt", apk), installed = 17)?.apkUrl)
    }
}
