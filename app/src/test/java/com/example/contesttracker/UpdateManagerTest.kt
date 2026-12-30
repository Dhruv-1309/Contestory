package com.example.contesttracker

import com.example.contesttracker.update.GitHubAsset
import com.example.contesttracker.update.UpdateManager
import com.example.contesttracker.update.VersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {

    private val validHash = "ea007ba911cef0ecb33a00853d50c9f4c5ee22501b9a25134239c89011ce413b"

    @Test
    fun selectUpdateApk_prefersMatchingAbiSplitThenUniversal() {
        val universal = GitHubAsset(
            name = "Contestory-v1.0.1.apk",
            downloadUrl = "https://example.com/universal.apk",
            size = 7_000_000L,
            state = "uploaded",
            digest = "sha256:$validHash"
        )
        val arm64 = GitHubAsset(
            name = "Contestory-v1.0.1_arm64-v8a.apk",
            downloadUrl = "https://example.com/arm64.apk",
            size = 5_000_000L,
            state = "uploaded",
            digest = "sha256:$validHash"
        )
        val shaSidecar = GitHubAsset(
            name = "Contestory-v1.0.1.sha256",
            downloadUrl = "https://example.com/hash.sha256",
            size = 64L,
            state = "uploaded"
        )

        val pickedArm64 = UpdateManager.selectUpdateApk(
            assets = listOf(universal, arm64, shaSidecar),
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            prefix = "Contestory"
        )
        assertNotNull(pickedArm64)
        assertEquals("Contestory-v1.0.1_arm64-v8a.apk", pickedArm64?.name)
        assertEquals(validHash, pickedArm64?.sha256)
        assertEquals(5_000_000L, pickedArm64?.size)

        val pickedUniversal = UpdateManager.selectUpdateApk(
            assets = listOf(universal, arm64, shaSidecar),
            supportedAbis = listOf("x86_64"),
            prefix = "Contestory"
        )
        assertNotNull(pickedUniversal)
        assertEquals("Contestory-v1.0.1.apk", pickedUniversal?.name)
    }

    @Test
    fun selectUpdateApk_ignoresIncompleteAssetsAndInvalidDigest() {
        val starter = GitHubAsset(
            name = "Contestory-v1.0.1.apk",
            downloadUrl = "https://example.com/starter.apk",
            size = 100L,
            state = "starter",
            digest = "sha256:$validHash"
        )
        val badDigest = GitHubAsset(
            name = "Contestory-v1.0.2.apk",
            downloadUrl = "https://example.com/bad.apk",
            size = 100L,
            state = "uploaded",
            digest = "sha256:not-a-valid-hash"
        )

        val picked = UpdateManager.selectUpdateApk(
            assets = listOf(starter, badDigest),
            supportedAbis = listOf("arm64-v8a"),
            prefix = "Contestory"
        )
        assertNotNull(picked)
        assertEquals("Contestory-v1.0.2.apk", picked?.name)
        assertNull(picked?.sha256)
    }

    @Test
    fun isExpectedPackage_rejectsNullAndMismatch() {
        assertTrue(UpdateManager.isExpectedPackage("com.dhruv.codecountdown", "com.dhruv.codecountdown"))
        assertFalse(UpdateManager.isExpectedPackage("com.other.app", "com.dhruv.codecountdown"))
        assertFalse(UpdateManager.isExpectedPackage(null, "com.dhruv.codecountdown"))
    }

    @Test
    fun isValidSha256_validatesStrictLowercaseHex64() {
        assertTrue(UpdateManager.isValidSha256(validHash))
        assertFalse(UpdateManager.isValidSha256(validHash.uppercase()))
        assertFalse(UpdateManager.isValidSha256("abc123"))
        assertFalse(UpdateManager.isValidSha256(""))
    }

    @Test
    fun formatReleaseNotes_stripsScreenshotTablesAndMarkdownTokens() {
        val raw = """
            ## Contestory v1.0.1
            
            Bug fixes and **faster** reminders.
            
            ### 📸 Screenshots
            <table><tr><td><img src="https://example.com/a.png" /></td></tr></table>
            
            ### ✨ Highlights
            - Added `in-app` updater
            - Fixed [notifications](https://example.com)
        """.trimIndent()

        val formatted = UpdateManager.formatReleaseNotes(raw)
        assertNotNull(formatted)
        assertFalse(formatted!!.contains("<table"))
        assertFalse(formatted.contains("<img"))
        assertFalse(formatted.contains("https://example.com"))
        assertTrue(formatted.contains("faster"))
        assertTrue(formatted.contains("• Added in-app updater"))
        assertTrue(formatted.contains("• Fixed notifications"))
        assertFalse(formatted.contains("Contestory v1.0.1"))
        assertFalse(formatted.contains("Highlights"))
    }

    @Test
    fun formatReleaseNotes_stripsDownloadShaSshAndScreenshotTables() {
        val v101Raw = """
            ## Contestory v1.0.1

            ### What's Changed
            - Removed the **Testing** section and **Diagnostics** screen from Settings
            - Redirected reminder scheduling error actions directly to **Reminder reliability**
            - Kept all existing contest tracking, reminder, alarm, and reliability features unchanged

            ### Download
            - **APK:** `Contestory-v1.0.1.apk` (Android 6.0+)
            - **SHA-256:** `0954fe72d62372139cb1bb7846c2c9444339f7bafa0a3409998f6d5929aa6719`
        """.trimIndent()

        val v101Formatted = UpdateManager.formatReleaseNotes(v101Raw)
        assertEquals(
            listOf(
                "• Removed the Testing section and Diagnostics screen from Settings",
                "• Redirected reminder scheduling error actions directly to Reminder reliability",
                "• Kept all existing contest tracking, reminder, alarm, and reliability features unchanged"
            ).joinToString("\n"),
            v101Formatted
        )

        val v100Raw = """
            ## Contestory v1.0.0

            First public release of **Contestory**.

            ### 📸 Screenshots

            | Contests | Schedule | Reminders | Settings |
            |:---:|:---:|:---:|:---:|
            | <img src="https://example.com/a.png" /> | <img src="https://example.com/b.png" /> | <img src="https://example.com/c.png" /> | <img src="https://example.com/d.png" /> |

            ### ✨ Highlights
            * Added *clean* Material 3 UI
            - Alerts at **1h**, **15m**, and **5m**

            ### SSH
            - Fingerprint: SHA256:abcdef123456

            ### 📲 Download
            - **APK:** `Contestory-v1.0.0.apk`
            - **SHA-256:** `75be7ef3073f2a1b61fb0b6d07e073d246ba98efafd871b55d13fde432b2cb90`

            75be7ef3073f2a1b61fb0b6d07e073d246ba98efafd871b55d13fde432b2cb90
        """.trimIndent()

        val v100Formatted = UpdateManager.formatReleaseNotes(v100Raw)
        assertNotNull(v100Formatted)
        assertFalse(v100Formatted!!.contains("Screenshots"))
        assertFalse(v100Formatted.contains("| Contests"))
        assertFalse(v100Formatted.contains("SSH"))
        assertFalse(v100Formatted.contains("Download"))
        assertFalse(v100Formatted.contains("APK:"))
        assertFalse(v100Formatted.contains("75be7ef3"))
        assertTrue(v100Formatted.contains("First public release of Contestory."))
        assertTrue(v100Formatted.contains("• Added clean Material 3 UI"))
        assertTrue(v100Formatted.contains("• Alerts at 1h, 15m, and 5m"))
    }

    @Test
    fun versionComparator_handlesCleanSemverAndPreRelease() {
        assertTrue(VersionComparator.isNewerVersion("1.0.0", "v1.0.1"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0", "v1.1.0"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0-beta", "v1.0.0"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0-alpha.2", "1.0.0-alpha.10"))
        assertFalse(VersionComparator.isNewerVersion("1.0.0", "v1.0.0"))
        assertFalse(VersionComparator.isNewerVersion("1.1.0", "v1.0.9"))
        assertNull(VersionComparator.parse("1.2.invalid"))
        assertNull(VersionComparator.parse(""))
    }

    @Test
    fun parseContentRange_handlesCaseInsensitiveAndMalformedHeaders() {
        assertEquals(1024L, UpdateManager.parseContentRangeStart("bytes 1024-7481505/7481506"))
        assertEquals(512L, UpdateManager.parseContentRangeStart("BYTES 512-1023/*"))
        assertNull(UpdateManager.parseContentRangeStart("invalid"))
        assertEquals(7481506L, UpdateManager.parseContentRangeTotal("bytes */7481506"))
        assertEquals(42L, UpdateManager.parseContentRangeTotal("BYTES */42"))
        assertNull(UpdateManager.parseContentRangeTotal("bytes 0-10/11"))
    }

    @Test
    fun formatBytes_formatsReadableUnits() {
        assertEquals("512 B", UpdateManager.formatBytes(512L))
        assertEquals("2 KB", UpdateManager.formatBytes(2048L))
        assertEquals("7.0 MB", UpdateManager.formatBytes(7_340_032L))
    }
}
