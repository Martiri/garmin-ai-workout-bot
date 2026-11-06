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
            val data = DailyWellnessData(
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
                restingHrBpm = json.optLong("resting_hr", 0L),
                vo2Max = json.optDouble("vo2_max", 0.0),
                steps = json.optLong("steps", 0L),
                activeCalories = json.optDouble("active_calories", 0.0),
                distanceMeters = json.optDouble("distance_meters", 0.0)
            )
            Result.success(data)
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
        val restingHrBpm: Long,
        val vo2Max: Double,
        val steps: Long,
        val activeCalories: Double,
        val distanceMeters: Double
    )
}
