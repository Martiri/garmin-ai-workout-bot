package it.franco.garmincoach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray

class CoachRepository(
    context: Context,
    private val garminClient: GarminApiClient
) {
    private val cacheStore = CoachCacheStore(context)

    suspend fun loadCachedSnapshot(): CoachDashboardState = withContext(Dispatchers.IO) {
        val raw = cacheStore.loadRawSnapshot()
        buildStateFromRaw(raw, errorMessage = null)
    }

    suspend fun refreshFromNetwork(): Result<CoachDashboardState> = withContext(Dispatchers.IO) {
        try {
            val prev = cacheStore.loadRawSnapshot()
            val results = coroutineScope {
                val pDef = async { garminClient.fetchTrainingProfile() }
                val aDef = async { garminClient.fetchRecentActivitiesRaw(days = 30, limit = 25, includeLaps = true) }
                val cDef = async { garminClient.fetchActivityCharts(days = 14, limit = 12, maxPoints = 80, intradayDays = 3) }
                val wDef = async { garminClient.fetchWellnessHistoryRaw(days = 7, compact = true) }
                val plDef = async { garminClient.fetchPlanOverview() }
                val wkDef = async { garminClient.fetchWorkoutsRaw() }
                listOf(pDef.await(), aDef.await(), cDef.await(), wDef.await(), plDef.await(), wkDef.await())
            }

            val pJson = results[0].getOrNull()?.also { cacheStore.saveTrainingProfile(it) } ?: prev.profileJson
            val aJson = results[1].getOrNull()?.also { cacheStore.saveActivities(it) } ?: prev.activitiesJson
            val cJson = results[2].getOrNull()?.also { cacheStore.saveActivityCharts(it) } ?: prev.chartsJson
            val wJson = results[3].getOrNull()?.also { cacheStore.saveWellness7d(it) } ?: prev.wellnessJson
            val plJson = results[4].getOrNull()?.also { cacheStore.savePlanOverview(it) } ?: prev.planOverviewJson
            val wkJson = results[5].getOrNull()?.also { cacheStore.saveWorkouts(it) } ?: prev.workoutsJson

            val anySuccess = results.any { it.isSuccess }
            val err = if (!anySuccess) {
                results.firstOrNull { it.isFailure }?.exceptionOrNull()?.localizedMessage
                    ?: "Impossibile aggiornare i dati da Garmin Connect"
            } else null

            val updatedAt = if (anySuccess) System.currentTimeMillis() else prev.lastUpdatedEpochMs
            val snapshot = CoachCacheStore.RawCacheSnapshot(
                profileJson = pJson,
                activitiesJson = aJson,
                chartsJson = cJson,
                wellnessJson = wJson,
                planOverviewJson = plJson,
                workoutsJson = wkJson,
                lastUpdatedEpochMs = updatedAt
            )
            val state = buildStateFromRaw(snapshot, errorMessage = err)
            if (anySuccess) Result.success(state) else Result.failure(Exception(err))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun rescheduleWorkout(workoutId: Long, isoDate: String): Result<Boolean> {
        return garminClient.scheduleWorkout(workoutId, isoDate)
    }

    private fun buildStateFromRaw(
        raw: CoachCacheStore.RawCacheSnapshot,
        errorMessage: String?
    ): CoachDashboardState {
        val profile = CoachParsers.parseTrainingProfile(raw.profileJson)
        val activities = CoachParsers.parseActivities(raw.activitiesJson)
        val charts = CoachParsers.parseActivityCharts(raw.chartsJson)
        val planOverview = CoachParsers.parsePlanOverview(raw.planOverviewJson)
        val wellness = parseWellnessArray(raw.wellnessJson)
        val workouts = parseWorkoutsArray(raw.workoutsJson)
        return CoachDashboardState(
            profile = profile,
            activities = activities,
            chartsByActivityId = charts,
            wellness7d = wellness,
            planOverview = planOverview,
            plannedWorkouts = workouts,
            lastUpdatedEpochMs = raw.lastUpdatedEpochMs,
            isRefreshing = false,
            hasCacheLoaded = true,
            errorMessage = errorMessage
        )
    }

    private fun parseWellnessArray(rawJson: String): List<GarminApiClient.DailyWellnessData> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val out = mutableListOf<GarminApiClient.DailyWellnessData>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    GarminApiClient.DailyWellnessData(
                        date = obj.optString("date"),
                        sleepScore = obj.optInt("sleep_score", 0),
                        sleepDurationSeconds = obj.optLong("sleep_duration_seconds", 0L),
                        sleepStartEpoch = obj.optLong("sleep_start_epoch", 0L),
                        sleepEndEpoch = obj.optLong("sleep_end_epoch", 0L),
                        deepSleepSeconds = obj.optLong("deep_sleep_seconds", 0L),
                        lightSleepSeconds = obj.optLong("light_sleep_seconds", 0L),
                        remSleepSeconds = obj.optLong("rem_sleep_seconds", 0L),
                        awakeSeconds = obj.optLong("awake_seconds", 0L),
                        avgRespiration = obj.optDouble("avg_respiration", 0.0),
                        hrvRmssd = obj.optDouble("hrv_rmssd", 0.0),
                        hrvStatus = obj.optString("hrv_status", ""),
                        hrvWeeklyAvg = obj.optDouble("hrv_weekly_avg", 0.0),
                        hrvBaselineLow = obj.optInt("hrv_baseline_low", 0),
                        hrvBaselineUpper = obj.optInt("hrv_baseline_upper", 0),
                        sleepNeedMin = obj.optInt("sleep_need_min", 0),
                        hydrationMl = obj.optInt("hydration_ml", 0),
                        hydrationGoalMl = obj.optInt("hydration_goal_ml", 0),
                        restingHrBpm = obj.optLong("resting_hr", 0L),
                        vo2Max = obj.optDouble("vo2_max", 0.0),
                        steps = obj.optLong("steps", 0L),
                        stepGoal = obj.optInt("step_goal", 0),
                        activeCalories = obj.optDouble("active_calories", 0.0),
                        distanceMeters = obj.optDouble("distance_meters", 0.0),
                        bodyBatteryHigh = obj.optInt("body_battery_high", 0),
                        bodyBatteryLow = obj.optInt("body_battery_low", 0),
                        bodyBatteryCurrent = obj.optInt("body_battery_current", 0),
                        avgStress = obj.optInt("avg_stress", 0),
                        maxStress = obj.optInt("max_stress", 0)
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun parseWorkoutsArray(rawJson: String): List<GarminApiClient.WorkoutItemModel> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val list = mutableListOf<GarminApiClient.WorkoutItemModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    GarminApiClient.WorkoutItemModel(
                        workoutId = obj.optLong("workoutId"),
                        workoutName = obj.optString("workoutName"),
                        sportType = obj.optJSONObject("sportType")?.optString("sportTypeKey") ?: "strength_training",
                        updatedDate = obj.optString("updatedDate")
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}
