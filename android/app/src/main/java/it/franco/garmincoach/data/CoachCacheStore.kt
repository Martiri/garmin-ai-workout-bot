package it.franco.garmincoach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Cache JSON atomica su disco (`context.filesDir/coach_cache/`) per apertura istantanea (0ms)
 * e supporto offline della sezione `Coach`. Condivisa con `MorningDriveSyncWorker`.
 */
class CoachCacheStore(context: Context) {

    private val cacheDir = File(context.applicationContext.filesDir, "coach_cache").apply {
        if (!exists()) mkdirs()
    }

    private fun writeAtomic(fileName: String, content: String) {
        if (content.isBlank()) return
        runCatching {
            val target = File(cacheDir, fileName)
            val tmp = File(cacheDir, "$fileName.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }

    private fun readFileOrEmpty(fileName: String): String {
        return runCatching {
            val target = File(cacheDir, fileName)
            if (target.exists()) target.readText(Charsets.UTF_8) else ""
        }.getOrDefault("")
    }

    suspend fun saveTrainingProfile(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_PROFILE, json)
        touchMeta()
    }

    suspend fun saveActivities(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_ACTIVITIES, json)
        touchMeta()
    }

    suspend fun saveActivityCharts(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_CHARTS, json)
        touchMeta()
    }

    suspend fun saveWellness7d(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_WELLNESS, json)
        touchMeta()
    }

    suspend fun savePlanOverview(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_PLAN_OVERVIEW, json)
        touchMeta()
    }

    suspend fun saveWorkouts(json: String) = withContext(Dispatchers.IO) {
        writeAtomic(FILE_WORKOUTS, json)
        touchMeta()
    }

    private fun touchMeta() {
        val meta = JSONObject().put("updated_at_ms", System.currentTimeMillis()).toString()
        writeAtomic(FILE_META, meta)
    }

    data class RawCacheSnapshot(
        val profileJson: String,
        val activitiesJson: String,
        val chartsJson: String,
        val wellnessJson: String,
        val planOverviewJson: String,
        val workoutsJson: String,
        val lastUpdatedEpochMs: Long
    )

    suspend fun loadRawSnapshot(): RawCacheSnapshot = withContext(Dispatchers.IO) {
        val metaRaw = readFileOrEmpty(FILE_META)
        val updatedAt = runCatching {
            if (metaRaw.isNotBlank()) JSONObject(metaRaw).optLong("updated_at_ms", 0L) else 0L
        }.getOrDefault(0L)
        RawCacheSnapshot(
            profileJson = readFileOrEmpty(FILE_PROFILE),
            activitiesJson = readFileOrEmpty(FILE_ACTIVITIES),
            chartsJson = readFileOrEmpty(FILE_CHARTS),
            wellnessJson = readFileOrEmpty(FILE_WELLNESS),
            planOverviewJson = readFileOrEmpty(FILE_PLAN_OVERVIEW),
            workoutsJson = readFileOrEmpty(FILE_WORKOUTS),
            lastUpdatedEpochMs = updatedAt
        )
    }

    companion object {
        private const val FILE_PROFILE = "training_profile.json"
        private const val FILE_ACTIVITIES = "activities.json"
        private const val FILE_CHARTS = "activity_charts.json"
        private const val FILE_WELLNESS = "wellness_7d.json"
        private const val FILE_PLAN_OVERVIEW = "plan_overview.json"
        private const val FILE_WORKOUTS = "workouts.json"
        private const val FILE_META = "meta.json"
    }
}
