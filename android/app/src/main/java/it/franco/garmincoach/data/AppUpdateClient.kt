package it.franco.garmincoach.data

import androidx.compose.runtime.Immutable
import it.franco.garmincoach.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@Immutable
data class AppUpdateInfo(
    val latestVersion: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val releaseNotes: String
)

class AppUpdateClient(
    private val client: OkHttpClient = OkHttpClient()
) {
    suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "GarminAICoach/$currentVersion")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                parseReleaseJson(body, currentVersion)
            }
        }.getOrNull()
    }

    companion object {
        const val LATEST_RELEASE_API = "https://api.github.com/repos/Martiri/garmin-ai-workout-bot/releases/latest"
        const val FALLBACK_RELEASE_URL = "https://github.com/Martiri/garmin-ai-workout-bot/releases/latest"

        fun parseReleaseJson(jsonBody: String, currentVersion: String): AppUpdateInfo? {
            return runCatching {
                val obj = JSONObject(jsonBody)
                if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
                    return null
                }

                val remoteVersion = normalizeVersion(obj.optString("tag_name"))
                if (remoteVersion.isBlank() || !isRemoteNewer(currentVersion, remoteVersion)) {
                    return null
                }

                val releasePageUrl = obj.optString("html_url").ifBlank { FALLBACK_RELEASE_URL }
                val downloadUrl = selectApkUrl(obj) ?: releasePageUrl
                val releaseNotes = cleanReleaseNotes(obj.optString("body"))

                AppUpdateInfo(
                    latestVersion = remoteVersion,
                    downloadUrl = downloadUrl,
                    releasePageUrl = releasePageUrl,
                    releaseNotes = releaseNotes
                )
            }.getOrNull()
        }

        fun isRemoteNewer(currentVersion: String, remoteVersion: String): Boolean {
            val currentParts = parseVersionParts(currentVersion) ?: return false
            val remoteParts = parseVersionParts(remoteVersion) ?: return false
            val maxLen = maxOf(currentParts.size, remoteParts.size)
            for (i in 0 until maxLen) {
                val c = currentParts.getOrElse(i) { 0 }
                val r = remoteParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun selectApkUrl(obj: JSONObject): String? {
            val assets = obj.optJSONArray("assets") ?: return null
            var fallbackApk: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (url.isBlank() || !name.endsWith(".apk", ignoreCase = true)) continue
                if (name.startsWith("Garmin_AI_Coach_v", ignoreCase = true)) {
                    return url
                }
                if (fallbackApk == null) {
                    fallbackApk = url
                }
            }
            return fallbackApk
        }

        private fun cleanReleaseNotes(rawBody: String): String {
            return rawBody
                .lineSequence()
                .map { line -> line.trim().trimStart('#').trim() }
                .filter { it.isNotBlank() }
                .take(6)
                .joinToString("\n")
        }

        private fun normalizeVersion(version: String): String {
            return version.trim().removePrefix("v").removePrefix("V").trim()
        }

        private fun parseVersionParts(version: String): List<Int>? {
            val core = normalizeVersion(version).substringBefore('-').substringBefore('+')
            if (core.isBlank()) return null
            val parts = core.split('.')
            val numeric = parts.map { part -> part.toIntOrNull() ?: return null }
            return numeric.ifEmpty { null }
        }
    }
}
