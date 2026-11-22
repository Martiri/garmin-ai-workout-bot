package it.franco.garmincoach.data

import android.content.Context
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
        .readTimeout(45, TimeUnit.SECONDS)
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
        val workouts: List<String>
    )

    suspend fun applyPlanWeek(
        plan: String,
        week: Int,
        seduta: String = "ALL"
    ): Result<ApplyWeekResult> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("plan", plan)
                put("week", week)
                put("seduta", seduta)
                put("replace_existing", true)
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
            Result.success(
                ApplyWeekResult(
                    status = json.optString("status", "ok"),
                    message = json.optString("message", "Settimana aggiornata con successo!"),
                    workouts = wList
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class WeightItemModel(
        val exercise: String,
        val weightKg: Double,
        val seduta: String?,
        val date: String?
    )

    data class WeightsResponse(
        val lastSyncedAt: String?,
        val items: List<WeightItemModel>
    )

    suspend fun getWeights(): Result<WeightsResponse> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/weights")
                .get()
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore caricamento pesi: ${resp.code}"))
            }
            val json = JSONObject(body)
            val dArr = json.optJSONArray("display_list")
            val items = mutableListOf<WeightItemModel>()
            if (dArr != null) {
                for (i in 0 until dArr.length()) {
                    val obj = dArr.getJSONObject(i)
                    items.add(
                        WeightItemModel(
                            exercise = obj.optString("exercise"),
                            weightKg = obj.optDouble("weight_kg", 0.0),
                            seduta = if (obj.has("seduta") && !obj.isNull("seduta")) obj.optString("seduta") else null,
                            date = obj.optString("date", "")
                        )
                    )
                }
            }
            Result.success(
                WeightsResponse(
                    lastSyncedAt = json.optString("last_synced_at"),
                    items = items
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun syncWeights(): Result<Pair<String, List<WeightItemModel>>> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/sync_weights")
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore sync pesi: $body"))
            }
            val json = JSONObject(body)
            val dArr = json.optJSONArray("display_list")
            val items = mutableListOf<WeightItemModel>()
            if (dArr != null) {
                for (i in 0 until dArr.length()) {
                    val obj = dArr.getJSONObject(i)
                    items.add(
                        WeightItemModel(
                            exercise = obj.optString("exercise"),
                            weightKg = obj.optDouble("weight_kg", 0.0),
                            seduta = if (obj.has("seduta") && !obj.isNull("seduta")) obj.optString("seduta") else null,
                            date = obj.optString("date", "")
                        )
                    )
                }
            }
            val msg = json.optString("message", "Sincronizzazione completata con successo!")
            Result.success(msg to items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun applyWeights(seduta: String = "ALL", week: Int = 0): Result<String> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("seduta", seduta)
                put("week", week)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/apply_weights")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            val resp = httpClient.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext Result.failure(IOException("Errore applicazione pesi: $body"))
            }
            val json = JSONObject(body)
            Result.success(json.optString("message", "Carichi applicati con successo a Garmin Connect!"))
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
            restingHrBpm = json.optLong("resting_hr", 0L),
            vo2Max = json.optDouble("vo2_max", 0.0),
            steps = json.optLong("steps", 0L),
            activeCalories = json.optDouble("active_calories", 0.0),
            distanceMeters = json.optDouble("distance_meters", 0.0),
            bodyBatteryHigh = json.optInt("body_battery_high", 0),
            bodyBatteryLow = json.optInt("body_battery_low", 0),
            bodyBatteryCurrent = json.optInt("body_battery_current", 0),
            avgStress = json.optInt("avg_stress", 0),
            maxStress = json.optInt("max_stress", 0),
            minHr = json.optInt("min_hr", 0),
            maxHr = json.optInt("max_hr", 0),
            moderateIntensityMin = json.optInt("moderate_intensity_min", 0),
            vigorousIntensityMin = json.optInt("vigorous_intensity_min", 0),
            sleepLevels = levelsList,
            heartRateSamples = hrList
        )
    }

    suspend fun fetchDailyWellness(date: LocalDate = LocalDate.now()): Result<DailyWellnessData> = withContext(Dispatchers.IO) {
        try {
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val req = Request.Builder()
                .url("$baseUrl/api/wellness?date=$dateStr")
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

    suspend fun getRecentActivities(
        days: Int = 7,
        limit: Int = 15
    ): Result<List<RecentActivityModel>> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/activities?days=$days&limit=$limit")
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
                        trainingLoad = obj.optDouble("training_load", 0.0)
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

    data class WorkoutItemModel(
        val workoutId: Long,
        val workoutName: String,
        val sportType: String,
        val updatedDate: String
    )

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
        val restingHrBpm: Long,
        val vo2Max: Double,
        val steps: Long,
        val activeCalories: Double,
        val distanceMeters: Double,
        val bodyBatteryHigh: Int = 0,
        val bodyBatteryLow: Int = 0,
        val bodyBatteryCurrent: Int = 0,
        val avgStress: Int = 0,
        val maxStress: Int = 0,
        val minHr: Int = 0,
        val maxHr: Int = 0,
        val moderateIntensityMin: Int = 0,
        val vigorousIntensityMin: Int = 0,
        val sleepLevels: List<SleepLevelItem> = emptyList(),
        val heartRateSamples: List<HeartRateSample> = emptyList()
    )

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
        val trainingLoad: Double
    )
}
