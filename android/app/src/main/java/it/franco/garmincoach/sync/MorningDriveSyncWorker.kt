package it.franco.garmincoach.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import it.franco.garmincoach.data.GarminApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Worker di sincronizzazione mattutina (dalle 06:00 con controllo risveglio ogni 20 min)
 * e manuale on-demand. Raccoglie dati Garmin + Health Connect (opzionale), genera
 * `garmin_coach_briefing.json` e lo carica/sovrascrive su Google Drive.
 */
class MorningDriveSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trigger = inputData.getString(DriveSyncScheduler.KEY_TRIGGER)
            ?: DriveSyncScheduler.TRIGGER_AUTO_0600
        val pollAttempt = inputData.getInt(DriveSyncScheduler.KEY_WAKE_POLL_ATTEMPT, 0)
        val isManual = trigger == DriveSyncScheduler.TRIGGER_MANUAL
        val isBackground = !isManual

        val nowZoned = ZonedDateTime.now()
        val todayDate = nowZoned.toLocalDate()
        val todayStr = todayDate.format(DateTimeFormatter.ISO_LOCAL_DATE)

        val store = SyncStateStore(applicationContext)
        val authManager = GoogleDriveAuthManager(applicationContext, store)
        val driveClient = GoogleDriveApiClient(authManager, store)
        val garminClient = GarminApiClient(applicationContext)
        val hcReader = HealthConnectReader(applicationContext)

        if (!store.hasRefreshToken()) {
            val msg = "Account Google Drive non collegato. Apri la scheda Drive Sync per autorizzare."
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_AUTH, trigger, msg)
            return Result.failure(workDataOf(KEY_ERROR to msg))
        }

        // Fascia notturna e controllo risveglio in background prima dell'aggiornamento Drive
        if (isBackground) {
            if (DriveSyncScheduler.isQuietNightHours(nowZoned)) {
                return Result.success()
            }

            if (store.getLastCompletedWakeSyncDate() != todayStr) {
                val todayWellnessRes = garminClient.fetchDailyWellness(date = todayDate, compact = true)
                val todayGarmin = todayWellnessRes.getOrNull()
                val hasGarminSleep = todayGarmin != null &&
                    (todayGarmin.sleepScore > 0 || todayGarmin.sleepDurationSeconds > 0L)

                val hasHcSleep = if (!hasGarminSleep) {
                    val hcCheck = hcReader.readRecentRecovery(days = 1, isBackground = true)
                    (hcCheck.dailyByDate[todayStr]?.sleepDurationSeconds ?: 0L) > 0L
                } else {
                    false
                }

                val hasTodaySleepData = hasGarminSleep || hasHcSleep
                if (DriveSyncScheduler.shouldContinueWaitingForWakeup(nowZoned, hasTodaySleepData, pollAttempt)) {
                    val nextAttempt = pollAttempt + 1
                    val waitMsg = if (todayWellnessRes.isFailure) {
                        "⏳ Controllo risveglio ($todayStr) non riuscito (${todayWellnessRes.exceptionOrNull()?.localizedMessage ?: "rete"}). Nuovo controllo tra ${DriveSyncScheduler.WAKE_POLL_INTERVAL_MINUTES} min (tentativo $nextAttempt/${DriveSyncScheduler.MAX_WAKE_POLL_ATTEMPTS})."
                    } else {
                        "⏳ Sonno di oggi ($todayStr) non ancora pubblicato su Garmin Connect. Nuovo controllo tra ${DriveSyncScheduler.WAKE_POLL_INTERVAL_MINUTES} min (tentativo $nextAttempt/${DriveSyncScheduler.MAX_WAKE_POLL_ATTEMPTS})."
                    }
                    store.recordWakePollWaiting(trigger, waitMsg)
                    DriveSyncScheduler.enqueueWakePollCheck(applicationContext, nextAttempt = nextAttempt)
                    return Result.success()
                }
            }
        }

        store.markSyncRunning(trigger)

        return try {
            val gathered = coroutineScope {
                val wellnessDef = async { garminClient.fetchWellnessHistory(days = 7, compact = true) }
                val profileDef = async { garminClient.fetchTrainingProfile() }
                val activitiesDef = async { garminClient.getRecentActivities(days = 14, limit = 20, includeLaps = true) }
                val chartsDef = async {
                    garminClient.fetchActivityCharts(
                        days = 14,
                        limit = 12,
                        maxPoints = 80,
                        intradayDays = 3
                    )
                }
                val workoutsDef = async { garminClient.getWorkouts() }
                val hcDef = async { hcReader.readRecentRecovery(days = 7, isBackground = isBackground) }

                val wellnessRes = wellnessDef.await()
                val profileRes = profileDef.await()
                val activitiesRes = activitiesDef.await()
                val chartsRes = chartsDef.await()
                val workoutsRes = workoutsDef.await()
                val hcRes = hcDef.await()

                BriefingAggregator.BriefingInput(
                    trigger = trigger,
                    wellnessDays = wellnessRes.getOrElse { emptyList() },
                    wellnessOk = wellnessRes.isSuccess,
                    healthConnectResult = hcRes,
                    recentActivities = activitiesRes.getOrElse { emptyList() },
                    activitiesOk = activitiesRes.isSuccess,
                    plannedWorkouts = workoutsRes.getOrElse { emptyList() },
                    workoutsOk = workoutsRes.isSuccess,
                    weeklyPlanState = store.getWeeklyPlanState(),
                    trainingProfileJson = profileRes.getOrElse { "" },
                    trainingProfileOk = profileRes.isSuccess,
                    activityChartsJson = chartsRes.getOrElse { "" },
                    activityChartsOk = chartsRes.isSuccess
                )
            }

            if (!gathered.wellnessOk && !gathered.trainingProfileOk &&
                !gathered.activitiesOk && !gathered.workoutsOk &&
                gathered.healthConnectResult.dailyByDate.isEmpty()
            ) {
                throw IOException("Backend Garmin non raggiungibile e nessun dato Health Connect disponibile.")
            }

            val briefingJson = BriefingAggregator.buildBriefingJson(gathered)
            val uploadResult = driveClient.uploadOrOverwriteBriefing(briefingJson)

            // Pre-warma anche la cache locale della sezione Coach
            runCatching {
                val coachCache = it.franco.garmincoach.data.CoachCacheStore(applicationContext)
                if (gathered.trainingProfileOk && gathered.trainingProfileJson.isNotBlank()) {
                    coachCache.saveTrainingProfile(gathered.trainingProfileJson)
                }
                if (gathered.activityChartsOk && gathered.activityChartsJson.isNotBlank()) {
                    coachCache.saveActivityCharts(gathered.activityChartsJson)
                }
            }

            val chartsJson = BriefingAggregator.buildActivityChartsJson(gathered)
            var chartsUploadedBytes = 0
            var chartsNote = ""
            if (chartsJson != null) {
                val chartsRes = runCatching { driveClient.uploadOrOverwriteActivityCharts(chartsJson) }
                if (chartsRes.isSuccess) {
                    chartsUploadedBytes = chartsRes.getOrThrow().bytesUploaded
                    chartsNote = " + grafici (${chartsUploadedBytes / 1024} KB)"
                } else {
                    chartsNote = " (grafici non caricati)"
                }
            }

            val totalBytes = uploadResult.bytesUploaded + chartsUploadedBytes
            val hcNote = when (gathered.healthConnectResult.status) {
                "ok" -> "HC attivo"
                "background_permission_missing" -> "HC senza permesso background"
                "permission_denied" -> "HC non autorizzato"
                else -> "HC non disponibile"
            }
            val successMsg = "Caricato briefing (${uploadResult.bytesUploaded / 1024} KB)$chartsNote • $hcNote"

            store.recordSyncSuccess(
                trigger = trigger,
                message = successMsg,
                bytesUploaded = totalBytes,
                hcStatus = gathered.healthConnectResult.status,
                briefingPreview = briefingJson
            )

            val hasTodaySleepInBriefing = gathered.wellnessDays.any {
                it.date == todayStr && (it.sleepScore > 0 || it.sleepDurationSeconds > 0L)
            } || (gathered.healthConnectResult.dailyByDate[todayStr]?.sleepDurationSeconds ?: 0L) > 0L

            if (isBackground || hasTodaySleepInBriefing) {
                store.setLastCompletedWakeSyncDate(todayStr)
                DriveSyncScheduler.cancelWakePollCheck(applicationContext)
            }

            Result.success(
                workDataOf(
                    KEY_FILE_ID to uploadResult.fileId,
                    KEY_BYTES to uploadResult.bytesUploaded
                )
            )
        } catch (e: DriveAuthExpiredException) {
            val msg = e.localizedMessage ?: "Autenticazione Google Drive scaduta o revocata."
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_AUTH, trigger, msg)
            Result.failure(workDataOf(KEY_ERROR to msg))
        } catch (e: DriveAuthConfigException) {
            val msg = e.localizedMessage ?: "Configurazione OAuth Google incompleta."
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_AUTH, trigger, msg)
            Result.failure(workDataOf(KEY_ERROR to msg))
        } catch (e: SecurityException) {
            val msg = "Permessi insufficienti: ${e.localizedMessage ?: "accesso negato"}"
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_PERMISSIONS, trigger, msg)
            Result.failure(workDataOf(KEY_ERROR to msg))
        } catch (e: IOException) {
            val msg = "Errore rete/Drive: ${e.localizedMessage ?: "connessione fallita"}"
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_NETWORK, trigger, msg)
            if (isBackground && runAttemptCount < MAX_BACKGROUND_RETRIES) {
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_ERROR to msg))
            }
        } catch (e: Exception) {
            val msg = "Errore imprevisto: ${e.localizedMessage ?: e.javaClass.simpleName}"
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_UNKNOWN, trigger, msg)
            Result.failure(workDataOf(KEY_ERROR to msg))
        }
    }

    companion object {
        private const val MAX_BACKGROUND_RETRIES = 3
        const val KEY_ERROR = "error_message"
        const val KEY_FILE_ID = "drive_file_id"
        const val KEY_BYTES = "bytes_uploaded"
    }
}
