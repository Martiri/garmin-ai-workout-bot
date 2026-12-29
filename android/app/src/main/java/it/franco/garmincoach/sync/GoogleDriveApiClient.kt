package it.franco.garmincoach.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Client REST ufficiale Google Drive v3 (`drive.file` scope) tramite OkHttp.
 * Crea/usa la cartella `GarminAICoach` e sovrascrive in-place `garmin_coach_briefing.json`
 * mantenendo lo stesso `fileId`.
 */
class GoogleDriveApiClient(
    private val authManager: GoogleDriveAuthManager,
    private val store: SyncStateStore
) {
    data class DriveUploadResult(
        val fileId: String,
        val fileName: String,
        val modifiedTime: String,
        val bytesUploaded: Int,
        val createdNewFile: Boolean
    )

    private class DriveHttpException(val code: Int, message: String) : IOException(message)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun uploadOrOverwriteBriefing(jsonContent: String): DriveUploadResult =
        uploadOrOverwriteJsonFile(
            fileName = FILE_NAME,
            jsonContent = jsonContent,
            getCachedId = { store.getDriveFileId() },
            setCachedId = { store.setDriveFileId(it) }
        )

    suspend fun uploadOrOverwriteActivityCharts(jsonContent: String): DriveUploadResult =
        uploadOrOverwriteJsonFile(
            fileName = CHARTS_FILE_NAME,
            jsonContent = jsonContent,
            getCachedId = { store.getDriveChartsFileId() },
            setCachedId = { store.setDriveChartsFileId(it) }
        )

    private suspend fun uploadOrOverwriteJsonFile(
        fileName: String,
        jsonContent: String,
        getCachedId: () -> String,
        setCachedId: (String) -> Unit
    ): DriveUploadResult = withContext(Dispatchers.IO) {
        val bytesCount = jsonContent.toByteArray(StandardCharsets.UTF_8).size
        executeWithAuthRetry { accessToken ->
            val cachedFileId = getCachedId()
            if (cachedFileId.isNotBlank()) {
                val patchOutcome = tryPatchExistingFile(accessToken, cachedFileId, fileName, jsonContent, bytesCount)
                if (patchOutcome != null) {
                    return@executeWithAuthRetry patchOutcome
                }
                // File eliminato manualmente da Drive -> azzera cache e cerca/ricrea
                setCachedId("")
            }

            val folderId = ensureFolderId(accessToken)
            val existingId = findFileIdInFolder(accessToken, folderId, fileName)
            if (!existingId.isNullOrBlank()) {
                val patched = tryPatchExistingFile(accessToken, existingId, fileName, jsonContent, bytesCount)
                if (patched != null) {
                    setCachedId(patched.fileId)
                    return@executeWithAuthRetry patched
                }
            }

            val created = createMultipartFile(accessToken, folderId, fileName, jsonContent, bytesCount)
            setCachedId(created.fileId)
            created
        }
    }

    private suspend fun <T> executeWithAuthRetry(block: (String) -> T): T {
        val firstToken = authManager.getValidAccessToken(forceRefresh = false)
        return try {
            block(firstToken)
        } catch (e: DriveHttpException) {
            if (e.code == 401) {
                val refreshedToken = authManager.getValidAccessToken(forceRefresh = true)
                block(refreshedToken)
            } else {
                throw e
            }
        }
    }

    private fun ensureFolderId(accessToken: String): String {
        val cachedFolderId = store.getDriveFolderId()
        if (cachedFolderId.isNotBlank()) {
            if (verifyFileExistsAndNotTrashed(accessToken, cachedFolderId)) {
                return cachedFolderId
            }
            store.setDriveFolderId("")
        }

        val query = "name='$FOLDER_NAME' and mimeType='$FOLDER_MIME_TYPE' and trashed=false and 'root' in parents"
        val url = FILES_API_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name)")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            throwIfDriveError(resp, body, "ricerca cartella $FOLDER_NAME")
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) {
                val id = files.getJSONObject(0).optString("id", "")
                if (id.isNotBlank()) {
                    store.setDriveFolderId(id)
                    return id
                }
            }
        }

        val folderMeta = JSONObject()
            .put("name", FOLDER_NAME)
            .put("mimeType", FOLDER_MIME_TYPE)
            .toString()

        val createUrl = FILES_API_URL.toHttpUrl().newBuilder()
            .addQueryParameter("fields", "id")
            .build()

        val createReq = Request.Builder()
            .url(createUrl)
            .header("Authorization", "Bearer $accessToken")
            .post(folderMeta.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            throwIfDriveError(resp, body, "creazione cartella $FOLDER_NAME")
            val id = JSONObject(body).optString("id", "")
            if (id.isBlank()) {
                throw IOException("Creazione cartella Drive senza ID restituito")
            }
            store.setDriveFolderId(id)
            return id
        }
    }

    private fun verifyFileExistsAndNotTrashed(accessToken: String, fileId: String): Boolean {
        val url = "$FILES_API_URL/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "id,trashed")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) return@use false
            throwIfDriveError(resp, body, "verifica cartella Drive")
            !JSONObject(body).optBoolean("trashed", false)
        }
    }

    private fun findFileIdInFolder(accessToken: String, folderId: String, fileName: String): String? {
        val query = "name='$fileName' and '$folderId' in parents and trashed=false"
        val url = FILES_API_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("fields", "files(id,name,modifiedTime)")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            throwIfDriveError(resp, body, "ricerca file $fileName")
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) {
                files.getJSONObject(0).optString("id", "").ifBlank { null }
            } else {
                null
            }
        }
    }

    private fun tryPatchExistingFile(
        accessToken: String,
        fileId: String,
        fileName: String,
        jsonContent: String,
        bytesCount: Int
    ): DriveUploadResult? {
        val url = "$UPLOAD_FILES_API_URL/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "media")
            .addQueryParameter("fields", "id,name,modifiedTime,trashed")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .patch(jsonContent.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) return@use null
            throwIfDriveError(resp, body, "aggiornamento $fileName")
            val obj = JSONObject(body)
            if (obj.optBoolean("trashed", false)) {
                return@use null
            }
            DriveUploadResult(
                fileId = obj.optString("id", fileId),
                fileName = obj.optString("name", fileName),
                modifiedTime = obj.optString("modifiedTime", ""),
                bytesUploaded = bytesCount,
                createdNewFile = false
            )
        }
    }

    private fun createMultipartFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        jsonContent: String,
        bytesCount: Int
    ): DriveUploadResult {
        val metadataJson = JSONObject()
            .put("name", fileName)
            .put("mimeType", "application/json")
            .put("parents", JSONArray().put(folderId))
            .toString()

        val multipartBody = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .addPart(jsonContent.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val url = UPLOAD_FILES_API_URL.toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", "id,name,modifiedTime")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .post(multipartBody)
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            throwIfDriveError(resp, body, "creazione $fileName")
            val obj = JSONObject(body)
            DriveUploadResult(
                fileId = obj.optString("id", ""),
                fileName = obj.optString("name", fileName),
                modifiedTime = obj.optString("modifiedTime", ""),
                bytesUploaded = bytesCount,
                createdNewFile = true
            )
        }
    }

    private fun throwIfDriveError(resp: Response, body: String, operation: String) {
        if (resp.isSuccessful) return
        val errMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message", "").orEmpty()
        }.getOrDefault("").ifBlank { body.ifBlank { resp.message } }

        if (resp.code == 401) {
            throw DriveHttpException(401, "Google Drive 401 durante $operation: $errMsg")
        }
        if (resp.code == 403 && (body.contains("insufficientPermissions", ignoreCase = true) ||
                body.contains("ACCESS_TOKEN_SCOPE_INSUFFICIENT", ignoreCase = true))
        ) {
            throw DriveAuthExpiredException(
                "Permessi Google Drive (drive.file) insufficienti. Ricollega l'account dalla scheda Drive Sync."
            )
        }
        throw DriveHttpException(resp.code, "Errore Drive HTTP ${resp.code} ($operation): $errMsg")
    }

    companion object {
        const val FOLDER_NAME = "GarminAICoach"
        const val FILE_NAME = "garmin_coach_briefing.json"
        const val CHARTS_FILE_NAME = "garmin_activity_charts.json"
        private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        private const val FILES_API_URL = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD_FILES_API_URL = "https://www.googleapis.com/upload/drive/v3/files"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
