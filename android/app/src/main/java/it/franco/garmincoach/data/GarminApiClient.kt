package it.franco.garmincoach.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class GarminApiClient(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val briefingHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // Endpoint Vercel / Cloud Sync per ottenere sessione sempre fresca o operare direttamente
    private var baseUrl = "https://garmin-ai-workout-bot.vercel.app"

    suspend fun getWorkouts(): Result<List<WorkoutItemModel>> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/workouts")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("HTTP ${resp.code}: ${resp.message}"))
            }
            val body = resp.body?.string().orEmpty()
            val arr = JSONArray(body)
            val list = mutableListOf<WorkoutItemModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    WorkoutItemModel(
                        workoutId = obj.optLong("workoutId"),
                        workoutName = obj.optString("workoutName"),
                        sportType = obj.optJSONObject("sportType")?.optString("sportTypeKey") ?: "strength_training",
                        updatedDate = obj.optString("updatedDate")
                    )
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadWorkout(proposalJson: String): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val reqBody = proposalJson.toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("$baseUrl/api/upload_workout")
                .post(reqBody)
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Upload fallito: $body"))
            }
            val json = JSONObject(body)
            val wId = json.optLong("workoutId", 0L)
            Result.success(wId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class ApplyWeekResult(
        val status: String,
        val message: String,
        val workouts: List<String>,
        val scheduledCount: Int = 0
    )

    suspend fun applyPlanWeek(
        plan: String,
        week: Int,
        seduta: String = "ALL",
        scheduleCalendar: Boolean = true
    ): Result<ApplyWeekResult> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("plan", plan)
                put("week", week)
                put("seduta", seduta)
                put("replace_existing", true)
                put("schedule_calendar", scheduleCalendar)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/apply_plan_week")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore aggiornamento settimana: $body"))
            }
            val json = JSONObject(body)
            val wArr = json.optJSONArray("workouts")
            val wList = mutableListOf<String>()
            if (wArr != null) {
                for (i in 0 until wArr.length()) {
                    wList.add(wArr.getString(i))
                }
            }
            val scheduledCount = json.optJSONArray("scheduled")?.length() ?: 0
            Result.success(
                ApplyWeekResult(
                    status = json.optString("status", "ok"),
                    message = json.optString("message", "Settimana aggiornata con successo!"),
                    workouts = wList,
                    scheduledCount = scheduledCount
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseWellnessJson(json: JSONObject, defaultDateStr: String): DailyWellnessData {
        val dateStr = json.optString("date", defaultDateStr)
        val levelsList = mutableListOf<SleepLevelItem>()
        val levelsArr = json.optJSONArray("sleep_levels")
        if (levelsArr != null) {
            for (i in 0 until levelsArr.length()) {
                val obj = levelsArr.getJSONObject(i)
                levelsList.add(
                    SleepLevelItem(
                        stage = obj.optString("stage", "light"),
                        startEpoch = obj.optLong("start_epoch", 0L),
                        endEpoch = obj.optLong("end_epoch", 0L)
                    )
                )
            }
        }

        val hrList = mutableListOf<HeartRateSample>()
        val hrArr = json.optJSONArray("heart_rate_samples")
        if (hrArr != null) {
            for (i in 0 until hrArr.length()) {
                val obj = hrArr.getJSONObject(i)
                hrList.add(
                    HeartRateSample(
                        epoch = obj.optLong("epoch", 0L),
                        bpm = obj.optInt("bpm", 0)
                    )
                )
            }
        }

        return DailyWellnessData(
            date = dateStr,
            sleepScore = json.optInt("sleep_score", 0),
            sleepDurationSeconds = json.optLong("sleep_duration_seconds", 0L),
            sleepStartEpoch = json.optLong("sleep_start_epoch", 0L),
            sleepEndEpoch = json.optLong("sleep_end_epoch", 0L),
            deepSleepSeconds = json.optLong("deep_sleep_seconds", 0L),
            lightSleepSeconds = json.optLong("light_sleep_seconds", 0L),
            remSleepSeconds = json.optLong("rem_sleep_seconds", 0L),
            awakeSeconds = json.optLong("awake_seconds", 0L),
            avgRespiration = json.optDouble("avg_respiration", 0.0),
            hrvRmssd = json.optDouble("hrv_rmssd", 0.0),
            hrvStatus = json.optString("hrv_status", ""),
            hrvWeeklyAvg = json.optDouble("hrv_weekly_avg", 0.0),
            hrv5MinHigh = json.optInt("hrv_5min_high", 0),
            hrvBaselineLow = json.optInt("hrv_baseline_low", 0),
            hrvBaselineUpper = json.optInt("hrv_baseline_upper", 0),
            hrvFeedback = json.optString("hrv_feedback", ""),
            sleepScoreFeedback = json.optString("sleep_score_feedback", ""),
            sleepScoreInsight = json.optString("sleep_score_insight", ""),
            sleepNeedMin = json.optInt("sleep_need_min", 0),
            nextSleepNeedMin = json.optInt("next_sleep_need_min", 0),
            awakeCount = json.optInt("awake_count", 0),
            restlessMoments = json.optInt("restless_moments", 0),
            avgSleepStress = json.optDouble("avg_sleep_stress", 0.0),
            avgSleepHr = json.optInt("avg_sleep_hr", 0),
            sleepBbChange = json.optInt("sleep_bb_change", 0),
            napMin = json.optInt("nap_min", 0),
            hydrationMl = json.optInt("hydration_ml", 0),
            hydrationGoalMl = json.optInt("hydration_goal_ml", 0),
            sweatLossMl = json.optInt("sweat_loss_ml", 0),
            restingHrBpm = json.optLong("resting_hr", 0L),
            vo2Max = json.optDouble("vo2_max", 0.0),
            steps = json.optLong("steps", 0L),
            stepGoal = json.optInt("step_goal", 0),
            floorsAscended = json.optDouble("floors_ascended", 0.0),
            floorsDescended = json.optDouble("floors_descended", 0.0),
            activeMin = json.optInt("active_min", 0),
            highlyActiveMin = json.optInt("highly_active_min", 0),
            sedentaryMin = json.optInt("sedentary_min", 0),
            activeCalories = json.optDouble("active_calories", 0.0),
            distanceMeters = json.optDouble("distance_meters", 0.0),
            bodyBatteryHigh = json.optInt("body_battery_high", 0),
            bodyBatteryLow = json.optInt("body_battery_low", 0),
            bodyBatteryCurrent = json.optInt("body_battery_current", 0),
            bodyBatteryAtWake = json.optInt("body_battery_at_wake", 0),
            bodyBatteryCharged = json.optInt("body_battery_charged", 0),
            bodyBatteryDrained = json.optInt("body_battery_drained", 0),
            bodyBatteryFeedback = json.optString("body_battery_feedback", ""),
            avgStress = json.optInt("avg_stress", 0),
            maxStress = json.optInt("max_stress", 0),
            stressQualifier = json.optString("stress_qualifier", ""),
            stressRestMin = json.optInt("stress_rest_min", 0),
            stressLowMin = json.optInt("stress_low_min", 0),
            stressMediumMin = json.optInt("stress_medium_min", 0),
            stressHighMin = json.optInt("stress_high_min", 0),
            stressActivityMin = json.optInt("stress_activity_min", 0),
            stressPct = json.optDouble("stress_pct", 0.0),
            minHr = json.optInt("min_hr", 0),
            maxHr = json.optInt("max_hr", 0),
            moderateIntensityMin = json.optInt("moderate_intensity_min", 0),
            vigorousIntensityMin = json.optInt("vigorous_intensity_min", 0),
            sleepLevels = levelsList,
            heartRateSamples = hrList
        )
    }

    suspend fun fetchDailyWellness(
        date: LocalDate = LocalDate.now(),
        compact: Boolean = false
    ): Result<DailyWellnessData> = withContext(Dispatchers.IO) {
        try {
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val compactParam = if (compact) "&compact=1" else ""
            val req = Request.Builder()
                .url("$baseUrl/api/wellness?date=$dateStr$compactParam")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch wellness: ${resp.code}"))
            }
            val json = JSONObject(body)
            Result.success(parseWellnessJson(json, dateStr))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchWellnessHistory(
        days: Int = 7,
        compact: Boolean = false
    ): Result<List<DailyWellnessData>> = withContext(Dispatchers.IO) {
        try {
            val compactParam = if (compact) "&compact=1" else ""
            val req = Request.Builder()
                .url("$baseUrl/api/wellness?days=$days$compactParam")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch wellness history: ${resp.code}"))
            }
            val arr = JSONArray(body)
            val list = mutableListOf<DailyWellnessData>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(parseWellnessJson(obj, ""))
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchTrainingProfile(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/training_profile")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch training profile: ${resp.code}"))
            }
            Result.success(JSONObject(body).toString())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchActivityCharts(
        days: Int = 14,
        limit: Int = 12,
        maxPoints: Int = 80,
        intradayDays: Int = 3
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/activity_charts?days=$days&limit=$limit&max_points=$maxPoints&intraday_days=$intradayDays")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch activity charts: ${resp.code}"))
            }
            Result.success(JSONObject(body).toString())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getRecentActivities(
        days: Int = 14,
        limit: Int = 20,
        includeLaps: Boolean = true
    ): Result<List<RecentActivityModel>> = withContext(Dispatchers.IO) {
        try {
            val lapsParam = if (includeLaps) "1" else "0"
            val req = Request.Builder()
                .url("$baseUrl/api/activities?days=$days&limit=$limit&include_laps=$lapsParam")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch activities: ${resp.code}"))
            }
            val arr = JSONArray(body)
            val list = mutableListOf<RecentActivityModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    RecentActivityModel(
                        activityId = obj.optLong("activity_id", 0L),
                        name = obj.optString("name", ""),
                        sportType = obj.optString("sport_type", ""),
                        startLocal = obj.optString("start_local", ""),
                        date = obj.optString("date", ""),
                        durationSeconds = obj.optInt("duration_seconds", 0),
                        distanceMeters = obj.optDouble("distance_meters", 0.0),
                        calories = obj.optDouble("calories", 0.0),
                        avgHr = obj.optInt("avg_hr", 0),
                        maxHr = obj.optInt("max_hr", 0),
                        aerobicTe = obj.optDouble("aerobic_te", 0.0),
                        anaerobicTe = obj.optDouble("anaerobic_te", 0.0),
                        trainingLoad = obj.optDouble("training_load", 0.0),
                        dynamicsJson = obj.optJSONObject("dynamics")?.toString().orEmpty(),
                        strengthSetsJson = obj.optJSONArray("strength_sets")?.toString().orEmpty(),
                        lapsJson = obj.optJSONArray("laps")?.toString().orEmpty(),
                        splitSummariesJson = obj.optJSONArray("split_summaries")?.toString().orEmpty(),
                        strengthTimelineJson = obj.optJSONArray("strength_timeline")?.toString().orEmpty()
                    )
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteWorkout(workoutId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("workout_id", workoutId).toString()
            val reqBody = payload.toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("$baseUrl/api/delete_workout")
                .post(reqBody)
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Eliminazione fallita: $body"))
            }
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchPlanOverview(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/plan_overview")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch plan overview: ${resp.code}"))
            }
            Result.success(JSONObject(body).toString())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun scheduleWorkout(workoutId: Long, isoDate: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("workout_id", workoutId)
                .put("date", isoDate)
                .toString()
            val req = Request.Builder()
                .url("$baseUrl/api/schedule_workout")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Ripianificazione fallita: $body"))
            }
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRecentActivitiesRaw(
        days: Int = 30,
        limit: Int = 25,
        includeLaps: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val lapsParam = if (includeLaps) "1" else "0"
            val req = Request.Builder()
                .url("$baseUrl/api/activities?days=$days&limit=$limit&include_laps=$lapsParam")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch activities raw: ${resp.code}"))
            }
            Result.success(body)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchWellnessHistoryRaw(
        days: Int = 7,
        compact: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val compactParam = if (compact) "&compact=1" else ""
            val req = Request.Builder()
                .url("$baseUrl/api/wellness?days=$days$compactParam")
                .get()
                .build()
            val resp = briefingHttpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch wellness raw: ${resp.code}"))
            }
            Result.success(body)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchWorkoutsRaw(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/workouts")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore fetch workouts raw: ${resp.code}"))
            }
            Result.success(body)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getWorkoutDetail(workoutId: Long): Result<WorkoutDetailModel> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/workout_detail?workout_id=$workoutId")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Lettura dettagli fallita: $body"))
            }
            val json = JSONObject(body)
            val wName = json.optString("workoutName", "Senza nome")
            val sType = json.optJSONObject("sportType")?.optString("sportTypeKey") ?: "strength_training"
            val desc = json.optString("description", "")

            val stepList = mutableListOf<WorkoutStepModel>()
            val segments = json.optJSONArray("workoutSegments") ?: JSONArray()
            for (s in 0 until segments.length()) {
                val seg = segments.getJSONObject(s)
                val steps = seg.optJSONArray("workoutSteps") ?: JSONArray()
                for (st in 0 until steps.length()) {
                    val stepObj = steps.getJSONObject(st)
                    val sOrder = stepObj.optInt("stepOrder", st + 1)
                    val sTypeKey = stepObj.optJSONObject("stepType")?.optString("stepTypeKey") ?: "interval"
                    val endCond = stepObj.optJSONObject("endCondition")?.optString("conditionTypeKey") ?: "lap.button"
                    val endVal = stepObj.optDouble("endConditionValue", 0.0)
                    val weight = if (stepObj.has("weight")) stepObj.optDouble("weight") else null
                    val exName = stepObj.optString("exerciseName", "").ifBlank {
                        stepObj.optJSONObject("category")?.optString("categoryKey") ?: ""
                    }
                    val notes = stepObj.optString("description", "")

                    stepList.add(
                        WorkoutStepModel(
                            stepOrder = sOrder,
                            stepType = sTypeKey,
                            exerciseName = exName,
                            endCondition = endCond,
                            endConditionValue = endVal,
                            weightKg = weight,
                            notes = notes
                        )
                    )
                }
            }

            Result.success(
                WorkoutDetailModel(
                    workoutId = workoutId,
                    workoutName = wName,
                    sportType = sType,
                    description = desc,
                    steps = stepList,
                    rawJson = body
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @Immutable
    data class WorkoutItemModel(
        val workoutId: Long,
        val workoutName: String,
        val sportType: String,
        val updatedDate: String
    )

    @Immutable
    data class WorkoutDetailModel(
        val workoutId: Long,
        val workoutName: String,
        val sportType: String,
        val description: String,
        val steps: List<WorkoutStepModel>,
        val rawJson: String
    ) {
        fun toReadableSummary(): String {
            val sb = StringBuilder()
            sb.appendLine("📋 **$workoutName** (ID: $workoutId)")
            if (description.isNotBlank()) sb.appendLine("Descrizione: $description")
            sb.appendLine("\n**Passi ed Esercizi:**")
            for (s in steps) {
                val typeIcon = when (s.stepType) {
                    "warmup" -> "🔥 Riscaldamento"
                    "cooldown" -> "🧊 Defaticamento"
                    "recovery" -> "⏳ Recupero"
                    else -> "🏋️ Esercizio"
                }
                val condStr = when {
                    s.endCondition.contains("lap") -> "Termina con: Tasto LAP"
                    s.endCondition.contains("time") -> "Durata: ${s.endConditionValue.toInt()}s"
                    s.endCondition.contains("reps") || s.endCondition.contains("iteration") -> "Ripetizioni: ${s.endConditionValue.toInt()}"
                    else -> "${s.endCondition} (${s.endConditionValue})"
                }
                val weightStr = if (s.weightKg != null && s.weightKg > 0) " | Carico: ${s.weightKg} kg" else ""
                val exStr = if (s.exerciseName.isNotBlank()) ": ${s.exerciseName}" else ""
                val notesStr = if (s.notes.isNotBlank()) " (${s.notes})" else ""
                sb.appendLine("${s.stepOrder}. $typeIcon$exStr - $condStr$weightStr$notesStr")
            }
            return sb.toString().trim()
        }
    }

    @Immutable
    data class WorkoutStepModel(
        val stepOrder: Int,
        val stepType: String,
        val exerciseName: String,
        val endCondition: String,
        val endConditionValue: Double,
        val weightKg: Double?,
        val notes: String
    )

    data class SleepLevelItem(
        val stage: String,
        val startEpoch: Long,
        val endEpoch: Long
    )

    data class HeartRateSample(
        val epoch: Long,
        val bpm: Int
    )

    data class DailyWellnessData(
        val date: String,
        val sleepScore: Int,
        val sleepDurationSeconds: Long,
        val sleepStartEpoch: Long,
        val sleepEndEpoch: Long,
        val deepSleepSeconds: Long,
        val lightSleepSeconds: Long,
        val remSleepSeconds: Long,
        val awakeSeconds: Long,
        val avgRespiration: Double,
        val hrvRmssd: Double,
        val hrvStatus: String = "",
        val hrvWeeklyAvg: Double = 0.0,
        val hrv5MinHigh: Int = 0,
        val hrvBaselineLow: Int = 0,
        val hrvBaselineUpper: Int = 0,
        val hrvFeedback: String = "",
        val sleepScoreFeedback: String = "",
        val sleepScoreInsight: String = "",
        val sleepNeedMin: Int = 0,
        val nextSleepNeedMin: Int = 0,
        val awakeCount: Int = 0,
        val restlessMoments: Int = 0,
        val avgSleepStress: Double = 0.0,
        val avgSleepHr: Int = 0,
        val sleepBbChange: Int = 0,
        val napMin: Int = 0,
        val hydrationMl: Int = 0,
        val hydrationGoalMl: Int = 0,
        val sweatLossMl: Int = 0,
        val restingHrBpm: Long,
        val vo2Max: Double,
        val steps: Long,
        val stepGoal: Int = 0,
        val floorsAscended: Double = 0.0,
        val floorsDescended: Double = 0.0,
        val activeMin: Int = 0,
        val highlyActiveMin: Int = 0,
        val sedentaryMin: Int = 0,
        val activeCalories: Double,
        val distanceMeters: Double,
        val bodyBatteryHigh: Int = 0,
        val bodyBatteryLow: Int = 0,
        val bodyBatteryCurrent: Int = 0,
        val bodyBatteryAtWake: Int = 0,
        val bodyBatteryCharged: Int = 0,
        val bodyBatteryDrained: Int = 0,
        val bodyBatteryFeedback: String = "",
        val avgStress: Int = 0,
        val maxStress: Int = 0,
        val stressQualifier: String = "",
        val stressRestMin: Int = 0,
        val stressLowMin: Int = 0,
        val stressMediumMin: Int = 0,
        val stressHighMin: Int = 0,
        val stressActivityMin: Int = 0,
        val stressPct: Double = 0.0,
        val minHr: Int = 0,
        val maxHr: Int = 0,
        val moderateIntensityMin: Int = 0,
        val vigorousIntensityMin: Int = 0,
        val sleepLevels: List<SleepLevelItem> = emptyList(),
        val heartRateSamples: List<HeartRateSample> = emptyList()
    )

    @Immutable
    data class RecentActivityModel(
        val activityId: Long,
        val name: String,
        val sportType: String,
        val startLocal: String,
        val date: String,
        val durationSeconds: Int,
        val distanceMeters: Double,
        val calories: Double,
        val avgHr: Int,
        val maxHr: Int,
        val aerobicTe: Double,
        val anaerobicTe: Double,
        val trainingLoad: Double,
        val dynamicsJson: String = "",
        val strengthSetsJson: String = "",
        val lapsJson: String = "",
        val splitSummariesJson: String = "",
        val strengthTimelineJson: String = ""
    )
}
