package com.osbin.butaca

import com.osbin.butaca.update.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun versionComparisonDetectsNewerSemanticVersions() {
        assertTrue(AppUpdateManager.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.2.0", "1.1.9"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0", "1.9.9"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.0", "1.0.1"))
    }

    @Test
    fun parseReleaseJsonExtractsChangelogAndApkAsset() {
        val json = """
            {
              "tag_name": "v1.1.0",
              "name": "Actualización 1.1.0",
              "body": "- Mejora en reproductor embed\n- Corrección en descargas",
              "html_url": "https://github.com/Linarez12/nexusfilm/releases/tag/v1.1.0",
              "draft": false,
              "assets": [
                {
                  "name": "notes.txt",
                  "size": 120,
                  "browser_download_url": "https://example.com/notes.txt"
                },
                {
                  "name": "nexusfilm-v1.1.0.apk",
                  "size": 52428800,
                  "browser_download_url": "https://github.com/Linarez12/nexusfilm/releases/download/v1.1.0/nexusfilm-v1.1.0.apk"
                }
              ]
            }
        """.trimIndent()

        val rel = AppUpdateManager.parseReleaseJson(json)
        assertNotNull(rel)
        assertEquals("v1.1.0", rel?.tagName)
        assertEquals("1.1.0", rel?.versionName)
        assertEquals("Actualización 1.1.0", rel?.title)
        assertTrue(rel?.changelog?.contains("Mejora en reproductor embed") == true)
        assertEquals(
            "https://github.com/Linarez12/nexusfilm/releases/download/v1.1.0/nexusfilm-v1.1.0.apk",
            rel?.apkUrl,
        )
        assertEquals(52428800L, rel?.apkSizeBytes)
    }

    @Test
    fun parseReleaseJsonIgnoresDrafts() {
        val draftJson = """{"tag_name":"v9.9.9","draft":true}"""
        assertNull(AppUpdateManager.parseReleaseJson(draftJson))
    }
}
