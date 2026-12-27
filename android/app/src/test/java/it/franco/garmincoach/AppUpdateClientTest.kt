package it.franco.garmincoach

import it.franco.garmincoach.data.AppUpdateClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateClientTest {

    @Test
    fun isRemoteNewer_comparesNumericSegmentsCorrectly() {
        assertTrue(AppUpdateClient.isRemoteNewer("1.2.0", "1.2.1"))
        assertTrue(AppUpdateClient.isRemoteNewer("1.2.0", "1.3.0"))
        assertTrue(AppUpdateClient.isRemoteNewer("1.2.0", "2.0.0"))
        assertTrue(AppUpdateClient.isRemoteNewer("2.1.2", "2.1.10"))
        assertTrue(AppUpdateClient.isRemoteNewer("v1.2.0", "v1.2.1"))
        assertTrue(AppUpdateClient.isRemoteNewer("1.2", "1.2.1"))
        assertTrue(AppUpdateClient.isRemoteNewer("1.2.0-beta", "1.2.1"))

        assertFalse(AppUpdateClient.isRemoteNewer("1.2.0", "1.2.0"))
        assertFalse(AppUpdateClient.isRemoteNewer("1.2.1", "1.2.0"))
        assertFalse(AppUpdateClient.isRemoteNewer("2.1.10", "2.1.2"))
        assertFalse(AppUpdateClient.isRemoteNewer("1.2.0", ""))
        assertFalse(AppUpdateClient.isRemoteNewer("1.2.0", "invalid"))
    }

    @Test
    fun parseReleaseJson_prefersVersionedGarminApk() {
        val json = """
            {
              "tag_name": "v1.3.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/Martiri/garmin-ai-workout-bot/releases/tag/v1.3.0",
              "body": "### Garmin v1.3.0\n\n- R8 enabled\n- Auto update",
              "assets": [
                {
                  "name": "garmin-ai-coach-release.apk",
                  "browser_download_url": "https://github.com/Martiri/garmin-ai-workout-bot/releases/download/v1.3.0/garmin-ai-coach-release.apk"
                },
                {
                  "name": "Garmin_AI_Coach_v1.3.0.apk",
                  "browser_download_url": "https://github.com/Martiri/garmin-ai-workout-bot/releases/download/v1.3.0/Garmin_AI_Coach_v1.3.0.apk"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdateClient.parseReleaseJson(json, "1.2.1")
        assertNotNull(result)
        assertEquals("1.3.0", result?.latestVersion)
        assertEquals(
            "https://github.com/Martiri/garmin-ai-workout-bot/releases/download/v1.3.0/Garmin_AI_Coach_v1.3.0.apk",
            result?.downloadUrl
        )
        assertEquals("https://github.com/Martiri/garmin-ai-workout-bot/releases/tag/v1.3.0", result?.releasePageUrl)
        assertEquals("Garmin v1.3.0\n- R8 enabled\n- Auto update", result?.releaseNotes)
    }

    @Test
    fun parseReleaseJson_fallsBackToHtmlUrlWhenNoApkAsset() {
        val json = """
            {
              "tag_name": "v1.3.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/Martiri/garmin-ai-workout-bot/releases/tag/v1.3.0",
              "body": "",
              "assets": []
            }
        """.trimIndent()

        val result = AppUpdateClient.parseReleaseJson(json, "1.2.1")
        assertNotNull(result)
        assertEquals("https://github.com/Martiri/garmin-ai-workout-bot/releases/tag/v1.3.0", result?.downloadUrl)
    }

    @Test
    fun parseReleaseJson_ignoresDraftPrereleaseAndOlderVersions() {
        val draftJson = """{"tag_name":"v9.0.0","draft":true,"prerelease":false,"assets":[]}"""
        val preJson = """{"tag_name":"v9.0.0","draft":false,"prerelease":true,"assets":[]}"""
        val sameJson = """{"tag_name":"v1.2.1","draft":false,"prerelease":false,"assets":[]}"""
        val olderJson = """{"tag_name":"v1.2.0","draft":false,"prerelease":false,"assets":[]}"""

        assertNull(AppUpdateClient.parseReleaseJson(draftJson, "1.2.1"))
        assertNull(AppUpdateClient.parseReleaseJson(preJson, "1.2.1"))
        assertNull(AppUpdateClient.parseReleaseJson(sameJson, "1.2.1"))
        assertNull(AppUpdateClient.parseReleaseJson(olderJson, "1.2.1"))
    }
}
