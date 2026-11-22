package it.franco.garmincoach.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Scheduler WorkManager per il briefing mattutino automatico alle 06:00
 * e per l'esecuzione manuale immediata ("Sincronizza ora su Drive").
 */
object DriveSyncScheduler {

    const val UNIQUE_PERIODIC_WORK_NAME = "garmin_coach_daily_drive_sync"
    const val UNIQUE_MANUAL_WORK_NAME = "garmin_coach_manual_drive_sync"

    const val KEY_TRIGGER = "sync_trigger"
    const val TRIGGER_AUTO_0600 = "AUTO_0600"
    const val TRIGGER_MANUAL = "MANUAL"

    private val TARGET_MORNING_TIME: LocalTime = LocalTime.of(6, 0)

    /**
     * Calcola il ritardo iniziale verso le prossime 06:00 nel fuso orario locale
     * gestendo correttamente anche i cambi di ora legale (DST).
     */
    fun calculateInitialDelayToSixAm(now: ZonedDateTime): Duration {
        val todayAtSix = now.toLocalDate().atTime(TARGET_MORNING_TIME).atZone(now.zone)
        val nextRun = if (now.isBefore(todayAtSix)) {
            todayAtSix
        } else {
            now.toLocalDate().plusDays(1).atTime(TARGET_MORNING_TIME).atZone(now.zone)
        }
        return Duration.between(now, nextRun).coerceAtLeast(Duration.ofMinutes(1))
    }

    fun ensureDailyMorningSyncScheduled(
        context: Context,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        val currentTzId = ZoneId.systemDefault().id
        val tzChanged = store.getLastScheduledTzId().isNotBlank() &&
            store.getLastScheduledTzId() != currentTzId
        scheduleDailyMorningSync(context, forceUpdate = tzChanged, store = store)
    }

    fun scheduleDailyMorningSync(
        context: Context,
        forceUpdate: Boolean = false,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        val now = ZonedDateTime.now()
        val initialDelay = calculateInitialDelayToSixAm(now)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<MorningDriveSyncWorker>(
            24,
            TimeUnit.HOURS,
            30,
            TimeUnit.MINUTES
        )
            .setInitialDelay(initialDelay.toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_TRIGGER to TRIGGER_AUTO_0600))
            .build()

        val policy = if (forceUpdate) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC_WORK_NAME, policy, request)

        store.setDailySyncEnabled(true)
        store.setLastScheduledTzId(now.zone.id)
    }

    fun cancelDailyMorningSync(
        context: Context,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        store.setDailySyncEnabled(false)
    }

    fun enqueueImmediateManualSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<MorningDriveSyncWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(KEY_TRIGGER to TRIGGER_MANUAL))
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_MANUAL_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}
