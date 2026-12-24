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
    }

    @Test
    fun versionComparator_handlesCleanSemverAndPreRelease() {
        assertTrue(VersionComparator.isNewerVersion("1.0.0", "v1.0.1"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0", "v1.1.0"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0-beta", "v1.0.0"))
        assertFalse(VersionComparator.isNewerVersion("1.0.0", "v1.0.0"))
        assertFalse(VersionComparator.isNewerVersion("1.1.0", "v1.0.9"))
    }

    @Test
    fun formatBytes_formatsReadableUnits() {
        assertEquals("512 B", UpdateManager.formatBytes(512L))
        assertEquals("2 KB", UpdateManager.formatBytes(2048L))
        assertEquals("7.0 MB", UpdateManager.formatBytes(7_340_032L))
    }
}
