package it.franco.garmincoach.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.Instant

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val hcManager = HealthConnectManager(applicationContext)
        if (!hcManager.isAvailable() || !hcManager.hasAllPermissions()) {
            return Result.retry()
        }

        val garminClient = GarminApiClient(applicationContext)
        val wellnessResult = garminClient.fetchDailyWellness()

        return if (wellnessResult.isSuccess) {
            val data = wellnessResult.getOrThrow()

            try {
                // 1. Sincronizza Sonno con Fasi (Deep, Light, REM, Awake)
                if (data.sleepStartEpoch > 0 && data.sleepEndEpoch > data.sleepStartEpoch) {
                    val startInst = Instant.ofEpochSecond(data.sleepStartEpoch)
                    val endInst = Instant.ofEpochSecond(data.sleepEndEpoch)

                    val stages = mutableListOf<HealthConnectManager.SleepStageItem>()
                    var curr = startInst

                    if (data.lightSleepSeconds > 0) {
                        val next = curr.plusSeconds(data.lightSleepSeconds)
                        stages.add(HealthConnectManager.SleepStageItem("light", curr, next))
                        curr = next
                    }
                    if (data.deepSleepSeconds > 0) {
                        val next = curr.plusSeconds(data.deepSleepSeconds)
                        stages.add(HealthConnectManager.SleepStageItem("deep", curr, next))
                        curr = next
                    }
                    if (data.remSleepSeconds > 0) {
                        val next = curr.plusSeconds(data.remSleepSeconds)
                        stages.add(HealthConnectManager.SleepStageItem("rem", curr, next))
                        curr = next
                    }
                    if (data.awakeSeconds > 0) {
                        val next = curr.plusSeconds(data.awakeSeconds)
                        stages.add(HealthConnectManager.SleepStageItem("awake", curr, next))
                    }

                    hcManager.syncSleepSession(
                        startTime = startInst,
                        endTime = endInst,
                        stages = stages,
                        avgRespiration = if (data.avgRespiration > 0) data.avgRespiration else null
                    )
                }

                // 2. Sincronizza HRV (RMSSD)
                if (data.hrvRmssd > 0) {
                    val hrvTime = if (data.sleepEndEpoch > 0) Instant.ofEpochSecond(data.sleepEndEpoch) else Instant.now()
                    hcManager.syncHrv(data.hrvRmssd, hrvTime)
                }

                // 3. Sincronizza Frequenza Cardiaca a Riposo (RHR)
                if (data.restingHrBpm > 0) {
                    val rhrTime = if (data.sleepEndEpoch > 0) Instant.ofEpochSecond(data.sleepEndEpoch) else Instant.now()
                    hcManager.syncHeartRate(
                        startTime = rhrTime,
                        endTime = rhrTime,
                        samples = emptyList(),
                        restingHrBpm = data.restingHrBpm
                    )
                }

                // 4. Sincronizza VO2 Max
                if (data.vo2Max > 0) {
                    hcManager.syncVo2Max(data.vo2Max, Instant.now())
                }

                // 5. Sincronizza Attività Giornaliera (Passi, Calorie, Distanza)
                if (data.steps > 0 || data.activeCalories > 0) {
                    val todayStart = Instant.now().minusSeconds(3600 * 12)
                    hcManager.syncDailyActivity(
                        startTime = todayStart,
                        endTime = Instant.now(),
                        steps = data.steps,
                        caloriesKcal = data.activeCalories,
                        distanceMeters = data.distanceMeters
                    )
                }

                // Salva timestamp ultimo sync riuscito
                val prefs = applicationContext.getSharedPreferences("garmin_coach_sync", Context.MODE_PRIVATE)
                prefs.edit()
                    .putLong("last_sync_time", System.currentTimeMillis())
                    .putInt("last_sleep_score", data.sleepScore)
                    .putFloat("last_hrv", data.hrvRmssd.toFloat())
                    .apply()

                Result.success()
            } catch (e: Exception) {
                Result.retry()
            }
        } else {
            Result.retry()
        }
    }
}
