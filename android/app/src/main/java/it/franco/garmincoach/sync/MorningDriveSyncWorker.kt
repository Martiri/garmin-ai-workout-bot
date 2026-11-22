package it.franco.garmincoach.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import it.franco.garmincoach.data.GarminApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.IOException

/**
 * Worker di sincronizzazione mattutina (06:00) e manuale on-demand.
 * Raccoglie dati Garmin + Health Connect (opzionale), genera `garmin_coach_briefing.json`
 * e lo carica/sovrascrive su Google Drive (`GarminAICoach/garmin_coach_briefing.json`).
 */
class MorningDriveSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trigger = inputData.getString(DriveSyncScheduler.KEY_TRIGGER)
            ?: DriveSyncScheduler.TRIGGER_AUTO_0600
        val isBackground = trigger != DriveSyncScheduler.TRIGGER_MANUAL

        val store = SyncStateStore(applicationContext)
        val authManager = GoogleDriveAuthManager(applicationContext, store)
        val driveClient = GoogleDriveApiClient(authManager, store)
        val garminClient = GarminApiClient(applicationContext)
        val hcReader = HealthConnectReader(applicationContext)

        store.markSyncRunning(trigger)

        if (!store.hasRefreshToken()) {
            val msg = "Account Google Drive non collegato. Apri la scheda Drive Sync per autorizzare."
            store.recordSyncFailure(SyncStateStore.SyncStatus.ERROR_AUTH, trigger, msg)
            return Result.failure(workDataOf(KEY_ERROR to msg))
        }

        return try {
            val gathered = coroutineScope {
                val wellnessDef = async { garminClient.fetchWellnessHistory(days = 7, compact = true) }
                val activitiesDef = async { garminClient.getRecentActivities(days = 7, limit = 15) }
                val workoutsDef = async { garminClient.getWorkouts() }
                val weightsDef = async { garminClient.getWeights() }
                val hcDef = async { hcReader.readRecentRecovery(days = 7, isBackground = isBackground) }

                val wellnessRes = wellnessDef.await()
                val activitiesRes = activitiesDef.await()
                val workoutsRes = workoutsDef.await()
                val weightsRes = weightsDef.await()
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
                    weightsResponse = weightsRes.getOrNull(),
                    weightsOk = weightsRes.isSuccess,
                    weeklyPlanState = store.getWeeklyPlanState()
                )
            }

            if (!gathered.wellnessOk && !gathered.activitiesOk && !gathered.workoutsOk &&
                gathered.healthConnectResult.dailyByDate.isEmpty()
            ) {
                throw IOException("Backend Garmin non raggiungibile e nessun dato Health Connect disponibile.")
            }

            val briefingJson = BriefingAggregator.buildBriefingJson(gathered)
            val uploadResult = driveClient.uploadOrOverwriteBriefing(briefingJson)

            val hcNote = when (gathered.healthConnectResult.status) {
                "ok" -> "HC attivo"
                "background_permission_missing" -> "HC senza permesso background"
                "permission_denied" -> "HC non autorizzato"
                else -> "HC non disponibile"
            }
            val successMsg = "Caricato ${uploadResult.fileName} (${uploadResult.bytesUploaded} B • $hcNote)"

            store.recordSyncSuccess(
                trigger = trigger,
                message = successMsg,
                bytesUploaded = uploadResult.bytesUploaded,
                hcStatus = gathered.healthConnectResult.status,
                briefingPreview = briefingJson
            )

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
