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
 * Scheduler WorkManager per la sincronizzazione automatica a doppia velocità:
 * - Fascia notturna 00:00–05:59: pausa (quiet hours).
 * - Dalle 06:00 fino al risveglio: controllo leggero ogni 20 minuti finché Garmin pubblica i dati sonno.
 * - Resto della giornata (06:00–23:59): aggiornamento automatico ogni 1 ora con nuovi allenamenti/stress/Body Battery.
 */
object DriveSyncScheduler {

    const val UNIQUE_PERIODIC_WORK_NAME = "garmin_coach_daily_drive_sync"
    const val UNIQUE_WAKE_POLL_WORK_NAME = "garmin_coach_wake_poll_sync"
    const val UNIQUE_MANUAL_WORK_NAME = "garmin_coach_manual_drive_sync"

    const val CURRENT_SCHEDULE_VERSION = 2

    const val KEY_TRIGGER = "sync_trigger"
    const val KEY_WAKE_POLL_ATTEMPT = "wake_poll_attempt"
    const val TRIGGER_AUTO_0600 = "AUTO_0600"
    const val TRIGGER_AUTO_HOURLY = "AUTO_HOURLY"
    const val TRIGGER_AUTO_WAKE_POLL = "AUTO_WAKE_POLL"
    const val TRIGGER_MANUAL = "MANUAL"

    const val HOURLY_REPEAT_HOURS = 1L
    const val HOURLY_FLEX_MINUTES = 15L
    const val QUIET_NIGHT_END_HOUR = 6

    const val WAKE_POLL_INTERVAL_MINUTES = 20L
    const val MAX_WAKE_POLL_ATTEMPTS = 18
    const val WAKE_POLL_CUTOFF_HOUR = 12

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

    fun isQuietNightHours(now: ZonedDateTime): Boolean {
        return now.toLocalTime().hour in 0 until QUIET_NIGHT_END_HOUR
    }

    fun calculateInitialDelayForPeriodicSync(now: ZonedDateTime): Duration {
        return if (isQuietNightHours(now)) {
            calculateInitialDelayToSixAm(now)
        } else {
            Duration.ZERO
        }
    }

    /**
     * Determina se il worker automatico deve attendere altri 20 minuti prima di caricare
     * il briefing su Google Drive perché il sonno di oggi non è ancora stato pubblicato.
     */
    fun shouldContinueWaitingForWakeup(
        now: ZonedDateTime,
        hasTodaySleepData: Boolean,
        pollAttempt: Int
    ): Boolean {
        if (hasTodaySleepData) return false
        if (pollAttempt >= MAX_WAKE_POLL_ATTEMPTS) return false
        val localHour = now.toLocalTime().hour
        return localHour in 5 until WAKE_POLL_CUTOFF_HOUR
    }

    fun ensureDailyMorningSyncScheduled(
        context: Context,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        val currentTzId = ZoneId.systemDefault().id
        val tzChanged = store.getLastScheduledTzId().isNotBlank() &&
            store.getLastScheduledTzId() != currentTzId
        val needsUpgrade = store.getScheduleVersion() < CURRENT_SCHEDULE_VERSION
        scheduleDailyMorningSync(context, forceUpdate = tzChanged || needsUpgrade, store = store)
    }

    fun scheduleDailyMorningSync(
        context: Context,
        forceUpdate: Boolean = false,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        val now = ZonedDateTime.now()
        val initialDelay = calculateInitialDelayForPeriodicSync(now)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val builder = PeriodicWorkRequestBuilder<MorningDriveSyncWorker>(
            HOURLY_REPEAT_HOURS,
            TimeUnit.HOURS,
            HOURLY_FLEX_MINUTES,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_TRIGGER to TRIGGER_AUTO_HOURLY))

        if (initialDelay > Duration.ZERO) {
            builder.setInitialDelay(initialDelay.toMillis(), TimeUnit.MILLISECONDS)
        }

        val policy = if (forceUpdate) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC_WORK_NAME, policy, builder.build())

        store.setDailySyncEnabled(true)
        store.setLastScheduledTzId(now.zone.id)
        store.setScheduleVersion(CURRENT_SCHEDULE_VERSION)
    }

    fun enqueueWakePollCheck(
        context: Context,
        nextAttempt: Int,
        delayMinutes: Long = WAKE_POLL_INTERVAL_MINUTES
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<MorningDriveSyncWorker>()
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(
                    KEY_TRIGGER to TRIGGER_AUTO_WAKE_POLL,
                    KEY_WAKE_POLL_ATTEMPT to nextAttempt
                )
            )
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WAKE_POLL_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelWakePollCheck(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_WAKE_POLL_WORK_NAME)
    }

    fun cancelDailyMorningSync(
        context: Context,
        store: SyncStateStore = SyncStateStore(context)
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        wm.cancelUniqueWork(UNIQUE_WAKE_POLL_WORK_NAME)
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
