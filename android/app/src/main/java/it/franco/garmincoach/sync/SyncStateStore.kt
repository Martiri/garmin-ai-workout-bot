package it.franco.garmincoach.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import it.franco.garmincoach.BuildConfig
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Persistenza thread-safe dei token OAuth Google Drive (cifrati con Android Keystore)
 * e dello stato di sincronizzazione + settimana attiva del programma.
 */
class SyncStateStore(context: Context) {

    enum class SyncStatus(val label: String) {
        NEVER("Mai sincronizzato"),
        RUNNING("Sincronizzazione in corso..."),
        WAITING_WAKEUP("In attesa del risveglio (sonno Garmin)"),
        SUCCESS("Sincronizzazione completata"),
        ERROR_AUTH("Autenticazione Google richiesta"),
        ERROR_PERMISSIONS("Permessi mancanti"),
        ERROR_NETWORK("Errore di rete o server"),
        ERROR_UNKNOWN("Errore imprevisto");

        companion object {
            fun fromRaw(raw: String?): SyncStatus {
                return entries.firstOrNull { it.name == raw } ?: NEVER
            }
        }
    }

    data class WeeklyPlanState(
        val plan: String,
        val week: Int,
        val seduta: String,
        val appliedAtIso: String
    )

    data class SyncSnapshot(
        val status: SyncStatus,
        val lastSyncEpochMs: Long,
        val lastSuccessEpochMs: Long,
        val lastTrigger: String,
        val lastMessage: String,
        val lastBytes: Int,
        val lastHcStatus: String,
        val lastBriefingPreview: String,
        val dailySyncEnabled: Boolean,
        val googleEmail: String,
        val isDriveConnected: Boolean,
        val customWebClientId: String,
        val effectiveWebClientId: String,
        val driveFileId: String
    )

    private val appContext = context.applicationContext

    private val securePrefs: SharedPreferences by lazy {
        createEncryptedPrefsWithRecovery(appContext)
    }

    private val statePrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun createEncryptedPrefsWithRecovery(ctx: Context): SharedPreferences {
        fun build(): SharedPreferences {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                ctx,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        return try {
            build()
        } catch (e: GeneralSecurityException) {
            wipeCorruptedSecurePrefs(ctx)
            build()
        } catch (e: IOException) {
            wipeCorruptedSecurePrefs(ctx)
            build()
        }
    }

    private fun wipeCorruptedSecurePrefs(ctx: Context) {
        runCatching { ctx.deleteSharedPreferences(SECURE_PREFS_NAME) }
        runCatching {
            val prefsFile = File(ctx.applicationInfo.dataDir, "shared_prefs/$SECURE_PREFS_NAME.xml")
            if (prefsFile.exists()) prefsFile.delete()
        }
    }

    // --- Token & IDs cifrati ---

    fun getAccessToken(): String = securePrefs.getString(KEY_ACCESS_TOKEN, "").orEmpty()

    fun getAccessTokenExpiresAtMs(): Long = securePrefs.getLong(KEY_ACCESS_EXPIRES_AT, 0L)

    fun getRefreshToken(): String = securePrefs.getString(KEY_REFRESH_TOKEN, "").orEmpty()

    fun getGoogleEmail(): String = securePrefs.getString(KEY_GOOGLE_EMAIL, "").orEmpty()

    fun setGoogleEmail(email: String) {
        securePrefs.edit().putString(KEY_GOOGLE_EMAIL, email.trim()).apply()
    }

    fun saveOAuthTokens(
        accessToken: String,
        refreshToken: String?,
        expiresInSeconds: Long,
        email: String? = null
    ) {
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds.coerceAtLeast(60L) * 1000L)
        securePrefs.edit().apply {
            putString(KEY_ACCESS_TOKEN, accessToken)
            putLong(KEY_ACCESS_EXPIRES_AT, expiresAtMs)
            if (!refreshToken.isNullOrBlank()) {
                putString(KEY_REFRESH_TOKEN, refreshToken)
            }
            if (!email.isNullOrBlank()) {
                putString(KEY_GOOGLE_EMAIL, email.trim())
            }
        }.apply()
    }

    fun updateAccessToken(accessToken: String, expiresInSeconds: Long) {
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds.coerceAtLeast(60L) * 1000L)
        securePrefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putLong(KEY_ACCESS_EXPIRES_AT, expiresAtMs)
            .apply()
    }

    fun clearOAuthTokens() {
        securePrefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_ACCESS_EXPIRES_AT)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_GOOGLE_EMAIL)
            .remove(KEY_DRIVE_FOLDER_ID)
            .remove(KEY_DRIVE_FILE_ID)
            .remove(KEY_DRIVE_CHARTS_FILE_ID)
            .apply()
    }

    fun hasRefreshToken(): Boolean = getRefreshToken().isNotBlank()

    fun getDriveFolderId(): String = securePrefs.getString(KEY_DRIVE_FOLDER_ID, "").orEmpty()

    fun setDriveFolderId(folderId: String) {
        securePrefs.edit().putString(KEY_DRIVE_FOLDER_ID, folderId.trim()).apply()
    }

    fun getDriveFileId(): String = securePrefs.getString(KEY_DRIVE_FILE_ID, "").orEmpty()

    fun setDriveFileId(fileId: String) {
        securePrefs.edit().putString(KEY_DRIVE_FILE_ID, fileId.trim()).apply()
    }

    fun getDriveChartsFileId(): String = securePrefs.getString(KEY_DRIVE_CHARTS_FILE_ID, "").orEmpty()

    fun setDriveChartsFileId(fileId: String) {
        securePrefs.edit().putString(KEY_DRIVE_CHARTS_FILE_ID, fileId.trim()).apply()
    }

    fun getCustomWebClientId(): String = securePrefs.getString(KEY_CUSTOM_WEB_CLIENT_ID, "").orEmpty()

    fun setCustomWebClientId(clientId: String) {
        securePrefs.edit().putString(KEY_CUSTOM_WEB_CLIENT_ID, clientId.trim()).apply()
    }

    fun getEffectiveWebClientId(): String {
        return getCustomWebClientId().ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }
    }

    // --- Stato schedulazione & sync ---

    fun isDailySyncEnabled(): Boolean = statePrefs.getBoolean(KEY_DAILY_SYNC_ENABLED, true)

    fun setDailySyncEnabled(enabled: Boolean) {
        statePrefs.edit().putBoolean(KEY_DAILY_SYNC_ENABLED, enabled).apply()
    }

    fun getLastScheduledTzId(): String = statePrefs.getString(KEY_LAST_SCHEDULED_TZ, "").orEmpty()

    fun setLastScheduledTzId(tzId: String) {
        statePrefs.edit().putString(KEY_LAST_SCHEDULED_TZ, tzId).apply()
    }

    fun getScheduleVersion(): Int = statePrefs.getInt(KEY_SCHEDULE_VERSION, 1)

    fun setScheduleVersion(version: Int) {
        statePrefs.edit().putInt(KEY_SCHEDULE_VERSION, version).apply()
    }

    fun getLastCompletedWakeSyncDate(): String = statePrefs.getString(KEY_LAST_WAKE_SYNC_DATE, "").orEmpty()

    fun setLastCompletedWakeSyncDate(isoDate: String) {
        statePrefs.edit().putString(KEY_LAST_WAKE_SYNC_DATE, isoDate).apply()
    }

    fun recordWakePollWaiting(trigger: String, message: String) {
        statePrefs.edit()
            .putString(KEY_LAST_SYNC_STATUS, SyncStatus.WAITING_WAKEUP.name)
            .putLong(KEY_LAST_SYNC_EPOCH, System.currentTimeMillis())
            .putString(KEY_LAST_SYNC_TRIGGER, trigger)
            .putString(KEY_LAST_SYNC_MESSAGE, message)
            .apply()
    }

    fun markSyncRunning(trigger: String) {
        statePrefs.edit()
            .putString(KEY_LAST_SYNC_STATUS, SyncStatus.RUNNING.name)
            .putString(KEY_LAST_SYNC_TRIGGER, trigger)
            .putString(KEY_LAST_SYNC_MESSAGE, "Raccolta dati Garmin/Health Connect e invio su Google Drive...")
            .apply()
    }

    fun recordSyncSuccess(
        trigger: String,
        message: String,
        bytesUploaded: Int,
        hcStatus: String,
        briefingPreview: String
    ) {
        val now = System.currentTimeMillis()
        val clippedPreview = if (briefingPreview.length > MAX_PREVIEW_CHARS) {
            briefingPreview.take(MAX_PREVIEW_CHARS) + "\n... (troncato)"
        } else {
            briefingPreview
        }
        statePrefs.edit()
            .putString(KEY_LAST_SYNC_STATUS, SyncStatus.SUCCESS.name)
            .putLong(KEY_LAST_SYNC_EPOCH, now)
            .putLong(KEY_LAST_SUCCESS_EPOCH, now)
            .putString(KEY_LAST_SYNC_TRIGGER, trigger)
            .putString(KEY_LAST_SYNC_MESSAGE, message)
            .putInt(KEY_LAST_SYNC_BYTES, bytesUploaded)
            .putString(KEY_LAST_HC_STATUS, hcStatus)
            .putString(KEY_LAST_BRIEFING_PREVIEW, clippedPreview)
            .apply()
    }

    fun recordSyncFailure(
        status: SyncStatus,
        trigger: String,
        message: String,
        hcStatus: String = ""
    ) {
        statePrefs.edit().apply {
            putString(KEY_LAST_SYNC_STATUS, status.name)
            putLong(KEY_LAST_SYNC_EPOCH, System.currentTimeMillis())
            putString(KEY_LAST_SYNC_TRIGGER, trigger)
            putString(KEY_LAST_SYNC_MESSAGE, message)
            if (hcStatus.isNotBlank()) {
                putString(KEY_LAST_HC_STATUS, hcStatus)
            }
        }.apply()
    }

    fun getSnapshot(): SyncSnapshot {
        val status = SyncStatus.fromRaw(statePrefs.getString(KEY_LAST_SYNC_STATUS, null))
        return SyncSnapshot(
            status = status,
            lastSyncEpochMs = statePrefs.getLong(KEY_LAST_SYNC_EPOCH, 0L),
            lastSuccessEpochMs = statePrefs.getLong(KEY_LAST_SUCCESS_EPOCH, 0L),
            lastTrigger = statePrefs.getString(KEY_LAST_SYNC_TRIGGER, "").orEmpty(),
            lastMessage = statePrefs.getString(KEY_LAST_SYNC_MESSAGE, "").orEmpty(),
            lastBytes = statePrefs.getInt(KEY_LAST_SYNC_BYTES, 0),
            lastHcStatus = statePrefs.getString(KEY_LAST_HC_STATUS, "").orEmpty(),
            lastBriefingPreview = statePrefs.getString(KEY_LAST_BRIEFING_PREVIEW, "").orEmpty(),
            dailySyncEnabled = isDailySyncEnabled(),
            googleEmail = getGoogleEmail(),
            isDriveConnected = hasRefreshToken(),
            customWebClientId = getCustomWebClientId(),
            effectiveWebClientId = getEffectiveWebClientId(),
            driveFileId = getDriveFileId()
        )
    }

    // --- Stato scheda settimanale corrente (condiviso con WorkoutScreen) ---

    fun saveWeeklyPlanSelection(plan: String, week: Int, seduta: String) {
        statePrefs.edit()
            .putString(KEY_ACTIVE_PLAN, plan)
            .putInt(KEY_ACTIVE_WEEK, week)
            .putString(KEY_ACTIVE_SEDUTA, seduta)
            .apply()
    }

    fun markWeeklyPlanAppliedNow(plan: String, week: Int, seduta: String, isoTimestamp: String) {
        statePrefs.edit()
            .putString(KEY_ACTIVE_PLAN, plan)
            .putInt(KEY_ACTIVE_WEEK, week)
            .putString(KEY_ACTIVE_SEDUTA, seduta)
            .putString(KEY_ACTIVE_APPLIED_AT, isoTimestamp)
            .apply()
    }

    fun getWeeklyPlanState(): WeeklyPlanState {
        val plan = statePrefs.getString(KEY_ACTIVE_PLAN, "PALESTRA").orEmpty().ifBlank { "PALESTRA" }
        val maxWeek = when (plan.uppercase()) {
            "PALESTRA", "VOLPE_2" -> 8
            "VOLPE" -> 9
            "CORSA_10K" -> 13
            else -> 13
        }
        return WeeklyPlanState(
            plan = plan,
            week = statePrefs.getInt(KEY_ACTIVE_WEEK, 1).coerceIn(1, maxWeek),
            seduta = statePrefs.getString(KEY_ACTIVE_SEDUTA, "ALL").orEmpty().ifBlank { "ALL" },
            appliedAtIso = statePrefs.getString(KEY_ACTIVE_APPLIED_AT, "").orEmpty()
        )
    }

    companion object {
        const val SECURE_PREFS_NAME = "drive_oauth_secure_prefs"
        private const val STATE_PREFS_NAME = "garmin_coach_sync_state"
        private const val MAX_PREVIEW_CHARS = 12000

        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_ACCESS_EXPIRES_AT = "access_token_expires_at_ms"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_GOOGLE_EMAIL = "google_email"
        private const val KEY_DRIVE_FOLDER_ID = "drive_folder_id"
        private const val KEY_DRIVE_FILE_ID = "drive_file_id"
        private const val KEY_DRIVE_CHARTS_FILE_ID = "drive_charts_file_id"
        private const val KEY_CUSTOM_WEB_CLIENT_ID = "custom_web_client_id"

        private const val KEY_DAILY_SYNC_ENABLED = "daily_sync_enabled"
        private const val KEY_LAST_SCHEDULED_TZ = "last_scheduled_tz_id"
        private const val KEY_SCHEDULE_VERSION = "schedule_version"
        private const val KEY_LAST_WAKE_SYNC_DATE = "last_completed_wake_sync_date"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_LAST_SYNC_EPOCH = "last_sync_epoch_ms"
        private const val KEY_LAST_SUCCESS_EPOCH = "last_success_epoch_ms"
        private const val KEY_LAST_SYNC_TRIGGER = "last_sync_trigger"
        private const val KEY_LAST_SYNC_MESSAGE = "last_sync_message"
        private const val KEY_LAST_SYNC_BYTES = "last_sync_bytes"
        private const val KEY_LAST_HC_STATUS = "last_hc_status"
        private const val KEY_LAST_BRIEFING_PREVIEW = "last_briefing_preview"

        private const val KEY_ACTIVE_PLAN = "active_plan"
        private const val KEY_ACTIVE_WEEK = "active_week"
        private const val KEY_ACTIVE_SEDUTA = "active_seduta"
        private const val KEY_ACTIVE_APPLIED_AT = "active_plan_applied_at_iso"
    }
}
