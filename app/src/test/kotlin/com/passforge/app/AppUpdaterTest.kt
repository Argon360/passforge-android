package com.passforge.app

import com.passforge.app.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun parseReleaseJsonFindsApkAndSha256Assets() {
        val sample = """
            {
              "tag_name": "v1.0.11",
              "name": "Tesseract v1.0.11",
              "published_at": "2026-12-25T12:00:00Z",
              "body": "Added Tesseract theme and in-app updater.",
              "html_url": "https://github.com/Argon360/tesseract/releases/tag/v1.0.11",
              "assets": [
                {
                  "name": "Tesseract-v1.0.11-release.apk",
                  "browser_download_url": "https://github.com/Argon360/tesseract/releases/download/v1.0.11/Tesseract-v1.0.11-release.apk",
                  "size": 12345678
                },
                {
                  "name": "Tesseract-v1.0.11-release.apk.sha256",
                  "browser_download_url": "https://github.com/Argon360/tesseract/releases/download/v1.0.11/Tesseract-v1.0.11-release.apk.sha256",
                  "size": 98
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseReleaseJson(sample)
        assertEquals("v1.0.11", release.tagName)
        assertEquals("Tesseract-v1.0.11-release.apk", release.apkName)
        assertEquals(12345678L, release.apkSizeBytes)
        assertTrue(release.sha256Url!!.endsWith(".sha256"))
        assertTrue(release.isNewerThan("1.0.10"))
        assertFalse(release.isNewerThan("1.0.11"))
        assertFalse(release.isNewerThan("1.0.12"))
    }

    @Test
    fun parseSha256TextExtractsValidDigestOnly() {
        val valid = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        assertEquals(valid, AppUpdater.parseSha256Text("$valid  Tesseract-v1.0.11-release.apk\n"))
        assertEquals(valid, AppUpdater.parseSha256Text(valid.uppercase()))
        assertNull(AppUpdater.parseSha256Text("not-a-hash file.apk"))
    }

    @Test
    fun compareSemverHandlesPrefixesAndPatchVersions() {
        assertTrue(AppUpdater.compareSemver("1.0.11", "1.0.10") > 0)
        assertTrue(AppUpdater.compareSemver("2.0.0", "1.9.9") > 0)
        assertEquals(0, AppUpdater.compareSemver("1.0.10", "1.0.10"))
        assertTrue(AppUpdater.compareSemver("1.0.9", "1.0.10") < 0)
    }
}
