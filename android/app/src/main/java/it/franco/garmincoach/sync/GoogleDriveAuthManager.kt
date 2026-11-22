package it.franco.garmincoach.sync

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import it.franco.garmincoach.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class DriveAuthConfigException(message: String) : Exception(message)

class DriveAuthExpiredException(message: String) : Exception(message)

/**
 * Gestisce il flusso OAuth 2.0 per Google Drive (`drive.file` scope) con architettura ibrida:
 * - Foreground: Google Play Services AuthorizationClient (`requestOfflineAccess`) -> `serverAuthCode`
 * - Exchange & Refresh silenzioso (alle 06:00): mini-endpoint stateless su Vercel (`GOOGLE_CLIENT_SECRET` mai nell'APK).
 */
class GoogleDriveAuthManager(
    context: Context,
    private val store: SyncStateStore = SyncStateStore(context)
) {
    private val appContext = context.applicationContext

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    sealed class AuthStartOutcome {
        data class NeedsResolution(val pendingIntent: PendingIntent) : AuthStartOutcome()
        data class Authorized(val email: String) : AuthStartOutcome()
        data class Error(val message: String) : AuthStartOutcome()
    }

    suspend fun startAuthorization(activity: Activity): AuthStartOutcome = withContext(Dispatchers.Main) {
        val webClientId = store.getEffectiveWebClientId()
        if (webClientId.isBlank()) {
            return@withContext AuthStartOutcome.Error(
                "Web Client ID OAuth non configurato. Inseriscilo dalle impostazioni oppure nei secret di build."
            )
        }

        try {
            @Suppress("DEPRECATION")
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                .requestOfflineAccess(webClientId, true)
                .build()

            val result = Identity.getAuthorizationClient(activity)
                .authorize(request)
                .await()

            if (result.hasResolution()) {
                val pi = result.pendingIntent
                return@withContext if (pi != null) {
                    AuthStartOutcome.NeedsResolution(pi)
                } else {
                    AuthStartOutcome.Error("Google Authorization ha richiesto risoluzione ma non ha fornito un PendingIntent.")
                }
            }

            val authCode = result.serverAuthCode.orEmpty()
            if (authCode.isBlank()) {
                return@withContext AuthStartOutcome.Error(
                    "Google Play Services non ha restituito un serverAuthCode valido. Riprova."
                )
            }

            val email = exchangeServerAuthCode(authCode)
            AuthStartOutcome.Authorized(email)
        } catch (e: Exception) {
            AuthStartOutcome.Error(e.localizedMessage ?: "Errore durante l'autorizzazione Google")
        }
    }

    suspend fun handleAuthorizationIntent(activity: Activity, data: Intent?): Result<String> {
        return try {
            val result = withContext(Dispatchers.Main) {
                Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            }
            val authCode = result.serverAuthCode.orEmpty()
            if (authCode.isBlank()) {
                return Result.failure(
                    IllegalStateException("Nessun serverAuthCode ricevuto dal consenso Google.")
                )
            }
            val email = exchangeServerAuthCode(authCode)
            Result.success(email)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun exchangeServerAuthCode(serverAuthCode: String): String = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("server_auth_code", serverAuthCode).toString()
        val reqBuilder = Request.Builder()
            .url("$BACKEND_BASE_URL/api/google_oauth/exchange")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))

        val appSecret = BuildConfig.APP_SYNC_SECRET.trim()
        if (appSecret.isNotBlank()) {
            reqBuilder.header("X-App-Secret", appSecret)
        }

        val resp = httpClient.newCall(reqBuilder.build()).execute()
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
            val errMsg = parseBackendOAuthError(body, resp.code)
            if (resp.code == 503) {
                throw DriveAuthConfigException(errMsg)
            }
            throw IOException("Exchange OAuth fallito: $errMsg")
        }

        val json = JSONObject(body)
        val accessToken = json.optString("access_token", "")
        val refreshToken = json.optString("refresh_token", "")
        val expiresIn = json.optLong("expires_in", 3600L)

        if (accessToken.isBlank()) {
            throw IOException("Risposta OAuth senza access_token")
        }
        if (refreshToken.isBlank() && !store.hasRefreshToken()) {
            throw DriveAuthExpiredException(
                "Google non ha rilasciato un refresh_token. Revoca l'accesso all'app dall'account Google e ricollega."
            )
        }

        val email = fetchGoogleEmail(accessToken).ifBlank { store.getGoogleEmail() }
        store.saveOAuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken.ifBlank { null },
            expiresInSeconds = expiresIn,
            email = email
        )
        email
    }

    /**
     * Restituisce un access token valido in background senza alcuna interazione UI.
     * Se necessario rinnova silenziosamente tramite `/api/google_oauth/refresh`.
     */
    suspend fun getValidAccessToken(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val cachedToken = store.getAccessToken()
        val expiresAtMs = store.getAccessTokenExpiresAtMs()
        val now = System.currentTimeMillis()

        if (!forceRefresh && cachedToken.isNotBlank() && now < (expiresAtMs - TOKEN_EXPIRY_SAFETY_MARGIN_MS)) {
            return@withContext cachedToken
        }

        val refreshToken = store.getRefreshToken()
        if (refreshToken.isBlank()) {
            throw DriveAuthExpiredException("Account Google Drive non collegato. Apri la scheda Drive Sync e autorizza.")
        }

        val payload = JSONObject().put("refresh_token", refreshToken).toString()
        val reqBuilder = Request.Builder()
            .url("$BACKEND_BASE_URL/api/google_oauth/refresh")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))

        val appSecret = BuildConfig.APP_SYNC_SECRET.trim()
        if (appSecret.isNotBlank()) {
            reqBuilder.header("X-App-Secret", appSecret)
        }

        val resp = httpClient.newCall(reqBuilder.build()).execute()
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
            val parsedErr = runCatching { JSONObject(body) }.getOrNull()
            val errorCode = parsedErr?.optString("error", "").orEmpty()
            val errorDesc = parsedErr?.optString("error_description", "").orEmpty()

            if (resp.code == 401 || errorCode == "invalid_grant") {
                store.clearOAuthTokens()
                throw DriveAuthExpiredException(
                    "Sessione Google Drive scaduta o revocata ($errorCode). Ricollega l'account dalla scheda Drive Sync."
                )
            }
            if (resp.code == 503) {
                throw DriveAuthConfigException(errorDesc.ifBlank { "Backend OAuth non configurato su Vercel" })
            }
            throw IOException("Refresh token fallito (HTTP ${resp.code}): ${errorDesc.ifBlank { body }}")
        }

        val json = JSONObject(body)
        val newAccessToken = json.optString("access_token", "")
        val expiresIn = json.optLong("expires_in", 3600L)
        if (newAccessToken.isBlank()) {
            throw IOException("Refresh OAuth riuscito ma access_token vuoto")
        }

        store.updateAccessToken(newAccessToken, expiresIn)
        newAccessToken
    }

    private fun fetchGoogleEmail(accessToken: String): String {
        return try {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress,displayName)")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return ""
            val user = JSONObject(body).optJSONObject("user") ?: return ""
            user.optString("emailAddress", "").ifBlank { user.optString("displayName", "") }
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        val tokenToRevoke = store.getRefreshToken().ifBlank { store.getAccessToken() }
        if (tokenToRevoke.isNotBlank()) {
            runCatching {
                val formBody = FormBody.Builder()
                    .add("token", tokenToRevoke)
                    .build()
                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/revoke")
                    .post(formBody)
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
        store.clearOAuthTokens()
    }

    private fun parseBackendOAuthError(body: String, httpCode: Int): String {
        val json = runCatching { JSONObject(body) }.getOrNull()
        val err = json?.optString("error", "").orEmpty()
        val desc = json?.optString("error_description", "").orEmpty()
        return listOf(err, desc).filter { it.isNotBlank() }.joinToString(": ")
            .ifBlank { "HTTP $httpCode ($body)" }
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val BACKEND_BASE_URL = "https://garmin-ai-workout-bot.vercel.app"
        private const val TOKEN_EXPIRY_SAFETY_MARGIN_MS = 120_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
