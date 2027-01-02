package it.franco.garmincoach.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// 1. Training Profile Models (from GET /api/training_profile)
// ---------------------------------------------------------------------------

@Immutable
data class Vo2Point(val date: String, val vo2: Float)

@Immutable
data class Vo2MaxModel(
    val runningPrecise: Float = 0f,
    val running: Int = 0,
    val cyclingPrecise: Float = 0f,
    val date: String = "",
    val history90d: List<Vo2Point> = emptyList()
)

@Immutable
data class TrainingStatusModel(
    val date: String = "",
    val statusCode: Int = 0,
    val phrase: String = "",
    val fitnessTrend: Int = 0,
    val acuteLoad: Int = 0,
    val chronicLoad: Int = 0,
    val optimalMin: Float = 0f,
    val optimalMax: Float = 0f,
    val acwr: Float = 0f,
    val acwrStatus: String = "",
    val acwrPct: Int = 0,
    val acwrFeedback: String = ""
)

@Immutable
data class LoadFocus4wModel(
    val date: String = "",
    val aerobicLow: Float = 0f,
    val aerobicLowTargetMin: Int = 0,
    val aerobicLowTargetMax: Int = 0,
    val aerobicHigh: Float = 0f,
    val aerobicHighTargetMin: Int = 0,
    val aerobicHighTargetMax: Int = 0,
    val anaerobic: Float = 0f,
    val anaerobicTargetMin: Int = 0,
    val anaerobicTargetMax: Int = 0,
    val feedback: String = ""
)

@Immutable
data class LoadHistoryPoint(
    val date: String,
    val status: String = "",
    val acute: Int = 0,
    val chronic: Int = 0,
    val minOpt: Float = 0f,
    val maxOpt: Float = 0f,
    val acwr: Float = 0f,
    val acwrStatus: String = ""
)

@Immutable
data class LtHistoryPoint(val date: String, val valueText: String, val numericValue: Float = 0f)

@Immutable
data class LactateThresholdModel(
    val hrBpm: Int = 0,
    val paceMinKm: String = "",
    val speedMps: Float = 0f,
    val powerW: Int = 0,
    val updatedDate: String = "",
    val paceHistory180d: List<LtHistoryPoint> = emptyList(),
    val hrHistory180d: List<LtHistoryPoint> = emptyList(),
    val powerHistory180d: List<LtHistoryPoint> = emptyList()
)

@Immutable
data class ReadinessSnapshot(
    val score: Int = 0,
    val level: String = "",
    val recoveryTimeHours: Float = 0f,
    val sleepScore: Int = 0,
    val sleepScorePct: Int = 0,
    val hrvStatus: String = "",
    val hrvPct: Int = 0,
    val hrvWeeklyAvg: Int = 0,
    val acuteLoad: Int = 0,
    val feedbackShort: String = ""
)

@Immutable
data class ReadinessDailyPoint(
    val date: String,
    val morningScore: Int = 0,
    val latestScore: Int = 0,
    val level: String = "",
    val recoveryTimeHours: Float = 0f,
    val acuteLoad: Int = 0
)

@Immutable
data class TrainingReadinessModel(
    val current: ReadinessSnapshot? = null,
    val morning: ReadinessSnapshot? = null,
    val daily7d: List<ReadinessDailyPoint> = emptyList()
)

@Immutable
data class HrZoneFloors(
    val sport: String = "",
    val method: String = "",
    val maxHr: Int = 0,
    val restingHr: Int = 0,
    val lthr: Int = 0,
    val z1Floor: Int = 0,
    val z2Floor: Int = 0,
    val z3Floor: Int = 0,
    val z4Floor: Int = 0,
    val z5Floor: Int = 0
) {
    fun floorList(): List<Int> = listOf(z1Floor, z2Floor, z3Floor, z4Floor, z5Floor)
}

@Immutable
data class PowerZoneFloors(
    val sport: String = "",
    val ftpW: Int = 0,
    val z1Floor: Int = 0,
    val z2Floor: Int = 0,
    val z3Floor: Int = 0,
    val z4Floor: Int = 0,
    val z5Floor: Int = 0
)

@Immutable
data class RacePredictionsModel(
    val date: String = "",
    val time5k: String = "",
    val time10k: String = "",
    val time10kSec: Int = 0,
    val timeHalfMarathon: String = "",
    val timeMarathon: String = "",
    val time10k30dAgo: String = "",
    val delta30d10kSec: Int = 0,
    val time10k90dAgo: String = "",
    val delta90d10kSec: Int = 0
)

@Immutable
data class ScoreModel(
    val current: Int = 0,
    val avg30d: Int = 0,
    val max30d: Int = 0,
    val classification: String = ""
)

@Immutable
data class FitnessAgeModel(
    val fitnessAge: Int = 0,
    val chronologicalAge: Int = 0,
    val achievableFitnessAge: Int = 0
)

@Immutable
data class PersonalRecordItem(
    val record: String,
    val sport: String = "",
    val value: String = "",
    val date: String = "",
    val activity: String = ""
)

@Immutable
data class GearItemModel(
    val name: String,
    val type: String = "",
    val distanceKm: Float = 0f,
    val maxDistanceKm: Float = 0f,
    val activities: Int = 0
)

@Immutable
data class ScheduledCalendarItem(
    val date: String,
    val workoutId: Long = 0L,
    val name: String = "",
    val sport: String = "",
    val scheduleId: Long = 0L
)

@Immutable
data class TrainingProfileModel(
    val device: String = "",
    val vo2Max: Vo2MaxModel? = null,
    val trainingStatus: TrainingStatusModel? = null,
    val loadFocus4w: LoadFocus4wModel? = null,
    val loadHistory28d: List<LoadHistoryPoint> = emptyList(),
    val lactateThreshold: LactateThresholdModel? = null,
    val trainingReadiness: TrainingReadinessModel? = null,
    val hrZonesBySport: Map<String, HrZoneFloors> = emptyMap(),
    val powerZonesBySport: Map<String, PowerZoneFloors> = emptyMap(),
    val racePredictions: RacePredictionsModel? = null,
    val enduranceScore: ScoreModel? = null,
    val hillScore: ScoreModel? = null,
    val fitnessAge: FitnessAgeModel? = null,
    val personalRecords: List<PersonalRecordItem> = emptyList(),
    val gear: List<GearItemModel> = emptyList(),
    val scheduledCalendar: List<ScheduledCalendarItem> = emptyList()
)

// ---------------------------------------------------------------------------
// 2. Activity & Charts Models (from /api/activities and /api/activity_charts)
// ---------------------------------------------------------------------------

@Immutable
data class ActivityWeatherModel(
    val tempC: Float? = null,
    val apparentTempC: Float? = null,
    val humidityPct: Int? = null,
    val windKmh: Float? = null,
    val condition: String = ""
)

@Immutable
data class ActivityDynamicsModel(
    val avgPace: String = "",
    val gapPace: String = "",
    val avgSpeedKmh: Float = 0f,
    val cadenceSpm: Float = 0f,
    val strideLengthCm: Float = 0f,
    val groundContactTimeMs: Float = 0f,
    val verticalOscillationCm: Float = 0f,
    val verticalRatioPct: Float = 0f,
    val avgPowerW: Int = 0,
    val normPowerW: Int = 0,
    val elevationGainM: Int = 0,
    val elevationLossM: Int = 0,
    val executionScore: Int? = null,
    val rpe: Int? = null,
    val workoutFeel: String = "",
    val trainingEffectLabel: String = "",
    val vo2MaxActivity: Float = 0f,
    val avgRespiration: Float = 0f,
    val sweatLossMl: Int = 0,
    val hrZoneMinutes: Map<String, Float> = emptyMap(),
    val hrZoneBounds: Map<String, Int> = emptyMap(),
    val powerZoneMinutes: Map<String, Float> = emptyMap(),
    val powerZoneBounds: Map<String, Int> = emptyMap(),
    val weather: ActivityWeatherModel? = null,
    val gearNames: List<String> = emptyList()
)

@Immutable
data class ActivityLapItem(
    val lapIndex: Int,
    val label: String = "",
    val distanceMeters: Float = 0f,
    val durationSec: Float = 0f,
    val pace: String = "",
    val speedMps: Float = 0f,
    val avgHr: Int = 0,
    val maxHr: Int = 0,
    val cadence: Int = 0,
    val powerW: Int = 0,
    val elevationGainM: Int = 0,
    val elevationLossM: Int = 0
)

@Immutable
data class ActivitySplitSummaryItem(
    val splitType: String,
    val distanceMeters: Float = 0f,
    val durationSec: Float = 0f,
    val pace: String = "",
    val avgHr: Int = 0
)

@Immutable
data class StrengthSetItem(
    val exerciseName: String,
    val sets: Int = 0,
    val reps: Int = 0,
    val weightKg: Float = 0f,
    val volumeKg: Float = 0f
)

@Immutable
data class StrengthTimelineItem(
    val index: Int,
    val exerciseName: String,
    val setType: String = "ACTIVE",
    val reps: Int = 0,
    val weightKg: Float = 0f,
    val durationSec: Int = 0
)

@Immutable
data class CompletedActivityItem(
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
    val dynamics: ActivityDynamicsModel = ActivityDynamicsModel(),
    val laps: List<ActivityLapItem> = emptyList(),
    val splitSummaries: List<ActivitySplitSummaryItem> = emptyList(),
    val strengthSets: List<StrengthSetItem> = emptyList(),
    val strengthTimeline: List<StrengthTimelineItem> = emptyList()
)

@Immutable
data class ChartSummaryStats(
    val perfStart: Int? = null,
    val perfMin: Int? = null,
    val perfMax: Int? = null,
    val perfEnd: Int? = null,
    val hrFirstHalfAvg: Int? = null,
    val hrSecondHalfAvg: Int? = null,
    val cardiacDriftBpm: Float? = null,
    val paceFirstHalf: String = "",
    val paceSecondHalf: String = ""
)

@Immutable
data class ActivityChartModel(
    val activityId: Long,
    val date: String = "",
    val name: String = "",
    val sport: String = "",
    val points: Int = 0,
    val summaryStats: ChartSummaryStats = ChartSummaryStats(),
    val series: Map<String, List<Float?>> = emptyMap()
)

// ---------------------------------------------------------------------------
// 3. Plan Overview Models (from GET /api/plan_overview)
// ---------------------------------------------------------------------------

@Immutable
data class StepBlockModel(
    val kind: String, // warmup | interval | recovery | cooldown
    val durationMin: Int,
    val intensity: Float, // 0.2..1.0
    val label: String = ""
)

@Immutable
data class PlannedSessionModel(
    val plan: String,
    val week: Int,
    val seduta: String,
    val dayOfWeek: String, // MON..SUN
    val sportType: String,
    val title: String,
    val summary: String,
    val estDurationMin: Int,
    val stepBlocks: List<StepBlockModel> = emptyList()
)

@Immutable
data class PlanWeekModel(
    val week: Int,
    val phase: String,
    val label: String,
    val short: String,
    val isDeload: Boolean,
    val sessions: List<PlannedSessionModel>
)

@Immutable
data class PlanSpecModel(
    val plan: String,
    val title: String,
    val totalWeeks: Int,
    val goalPacePhase1: String = "",
    val goalPacePhase2: String = "",
    val weeks: List<PlanWeekModel> = emptyList()
)

@Immutable
data class PlanOverviewModel(
    val primaryPlan: String = "CORSA_10K",
    val goalTitle: String = "10K Primavera",
    val goalTargetTime: String = "1:00:00",
    val goalTargetPace: String = "6:00/km",
    val plans: List<PlanSpecModel> = emptyList()
)

// ---------------------------------------------------------------------------
// 4. Unified Dashboard State & Readiness Advice
// ---------------------------------------------------------------------------

@Immutable
enum class AdviceLevel { OPTIMAL, MODERATE, CAUTION }

@Immutable
data class DailyReadinessAdvice(
    val level: AdviceLevel,
    val title: String,
    val reason: String,
    val readinessScore: Int,
    val recoveryHours: Float,
    val acwr: Float
)

@Immutable
data class CoachDashboardState(
    val profile: TrainingProfileModel? = null,
    val activities: List<CompletedActivityItem> = emptyList(),
    val chartsByActivityId: Map<Long, ActivityChartModel> = emptyMap(),
    val wellness7d: List<GarminApiClient.DailyWellnessData> = emptyList(),
    val planOverview: PlanOverviewModel? = null,
    val plannedWorkouts: List<GarminApiClient.WorkoutItemModel> = emptyList(),
    val lastUpdatedEpochMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val hasCacheLoaded: Boolean = false,
    val errorMessage: String? = null
)

// ---------------------------------------------------------------------------
// 5. Pure Kotlin Parsers & Deterministic Helpers (JVM Testable)
// ---------------------------------------------------------------------------

object CoachParsers {

    fun parseTrainingProfile(rawJson: String): TrainingProfileModel? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val obj = JSONObject(rawJson)

            val vo2Obj = obj.optJSONObject("vo2_max")
            val vo2Model = vo2Obj?.let { v ->
                val hist = mutableListOf<Vo2Point>()
                v.optJSONArray("history_90d")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val pt = arr.optJSONObject(i) ?: continue
                        val valF = pt.optDouble("vo2", 0.0).toFloat()
                        if (valF > 0f) hist.add(Vo2Point(pt.optString("date"), valF))
                    }
                }
                Vo2MaxModel(
                    runningPrecise = v.optDouble("running_precise", 0.0).toFloat(),
                    running = v.optInt("running", 0),
                    cyclingPrecise = v.optDouble("cycling_precise", 0.0).toFloat(),
                    date = v.optString("date"),
                    history90d = hist
                )
            }

            val tsObj = obj.optJSONObject("training_status")
            val tsModel = tsObj?.let { t ->
                TrainingStatusModel(
                    date = t.optString("date"),
                    statusCode = t.optInt("status_code", 0),
                    phrase = t.optString("phrase"),
                    fitnessTrend = t.optInt("fitness_trend", 0),
                    acuteLoad = t.optInt("acute_load", 0),
                    chronicLoad = t.optInt("chronic_load", 0),
                    optimalMin = t.optDouble("optimal_min", 0.0).toFloat(),
                    optimalMax = t.optDouble("optimal_max", 0.0).toFloat(),
                    acwr = t.optDouble("acwr", 0.0).toFloat(),
                    acwrStatus = t.optString("acwr_status"),
                    acwrPct = t.optInt("acwr_pct", 0),
                    acwrFeedback = t.optString("acwr_feedback")
                )
            }

            val lfObj = obj.optJSONObject("load_focus_4w")
            val lfModel = lfObj?.let { lf ->
                val lowT = lf.optJSONArray("aerobic_low_target")
                val highT = lf.optJSONArray("aerobic_high_target")
                val anaT = lf.optJSONArray("anaerobic_target")
                LoadFocus4wModel(
                    date = lf.optString("date"),
                    aerobicLow = lf.optDouble("aerobic_low", 0.0).toFloat(),
                    aerobicLowTargetMin = lowT?.optInt(0, 0) ?: 0,
                    aerobicLowTargetMax = lowT?.optInt(1, 0) ?: 0,
                    aerobicHigh = lf.optDouble("aerobic_high", 0.0).toFloat(),
                    aerobicHighTargetMin = highT?.optInt(0, 0) ?: 0,
                    aerobicHighTargetMax = highT?.optInt(1, 0) ?: 0,
                    anaerobic = lf.optDouble("anaerobic", 0.0).toFloat(),
                    anaerobicTargetMin = anaT?.optInt(0, 0) ?: 0,
                    anaerobicTargetMax = anaT?.optInt(1, 0) ?: 0,
                    feedback = lf.optString("feedback")
                )
            }

            val loadHist = mutableListOf<LoadHistoryPoint>()
            obj.optJSONArray("training_load_history_28d")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    loadHist.add(
                        LoadHistoryPoint(
                            date = p.optString("date"),
                            status = p.optString("status"),
                            acute = p.optInt("acute", 0),
                            chronic = p.optInt("chronic", 0),
                            minOpt = p.optDouble("min_opt", 0.0).toFloat(),
                            maxOpt = p.optDouble("max_opt", 0.0).toFloat(),
                            acwr = p.optDouble("acwr", 0.0).toFloat(),
                            acwrStatus = p.optString("acwr_status")
                        )
                    )
                }
            }

            val ltObj = obj.optJSONObject("lactate_threshold")
            val ltModel = ltObj?.let { lt ->
                val h180 = lt.optJSONObject("history_180d")
                val paceHist = parseLtSeries(h180?.optJSONArray("pace_min_km"), isPace = true)
                val hrHist = parseLtSeries(h180?.optJSONArray("hr_bpm"), isPace = false)
                val pwrHist = parseLtSeries(h180?.optJSONArray("power_w"), isPace = false)
                LactateThresholdModel(
                    hrBpm = lt.optInt("hr_bpm", 0),
                    paceMinKm = lt.optString("pace_min_km"),
                    speedMps = lt.optDouble("speed_mps", 0.0).toFloat(),
                    powerW = lt.optInt("power_w", 0),
                    updatedDate = lt.optString("updated_date"),
                    paceHistory180d = paceHist,
                    hrHistory180d = hrHist,
                    powerHistory180d = pwrHist
                )
            }

            val trObj = obj.optJSONObject("training_readiness")
            val trModel = trObj?.let { tr ->
                val daily = mutableListOf<ReadinessDailyPoint>()
                tr.optJSONArray("daily_7d")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val d = arr.optJSONObject(i) ?: continue
                        daily.add(
                            ReadinessDailyPoint(
                                date = d.optString("date"),
                                morningScore = d.optInt("morning_score", 0),
                                latestScore = d.optInt("latest_score", 0),
                                level = d.optString("level"),
                                recoveryTimeHours = d.optDouble("recovery_time_hours", 0.0).toFloat(),
                                acuteLoad = d.optInt("acute_load", 0)
                            )
                        )
                    }
                }
                TrainingReadinessModel(
                    current = parseReadinessSnap(tr.optJSONObject("current")),
                    morning = parseReadinessSnap(tr.optJSONObject("morning")),
                    daily7d = daily
                )
            }

            val hrZonesMap = mutableMapOf<String, HrZoneFloors>()
            obj.optJSONObject("hr_zones_by_sport")?.let { zm ->
                zm.keys().forEach { sport ->
                    val z = zm.optJSONObject(sport) ?: return@forEach
                    hrZonesMap[sport] = HrZoneFloors(
                        sport = sport,
                        method = z.optString("method"),
                        maxHr = z.optInt("max_hr", 0),
                        restingHr = z.optInt("resting_hr", 0),
                        lthr = z.optInt("lthr", 0),
                        z1Floor = z.optInt("z1_floor", 0),
                        z2Floor = z.optInt("z2_floor", 0),
                        z3Floor = z.optInt("z3_floor", 0),
                        z4Floor = z.optInt("z4_floor", 0),
                        z5Floor = z.optInt("z5_floor", 0)
                    )
                }
            }

            val pwrZonesMap = mutableMapOf<String, PowerZoneFloors>()
            obj.optJSONObject("power_zones_by_sport")?.let { pm ->
                pm.keys().forEach { sport ->
                    val z = pm.optJSONObject(sport) ?: return@forEach
                    pwrZonesMap[sport] = PowerZoneFloors(
                        sport = sport,
                        ftpW = z.optInt("ftp_w", 0),
                        z1Floor = z.optInt("z1_floor", 0),
                        z2Floor = z.optInt("z2_floor", 0),
                        z3Floor = z.optInt("z3_floor", 0),
                        z4Floor = z.optInt("z4_floor", 0),
                        z5Floor = z.optInt("z5_floor", 0)
                    )
                }
            }

            val rpObj = obj.optJSONObject("race_predictions")
            val rpModel = rpObj?.let { rp ->
                RacePredictionsModel(
                    date = rp.optString("date"),
                    time5k = rp.optString("5k"),
                    time10k = rp.optString("10k"),
                    time10kSec = rp.optInt("10k_sec", 0),
                    timeHalfMarathon = rp.optString("half_marathon"),
                    timeMarathon = rp.optString("marathon"),
                    time10k30dAgo = rp.optString("10k_30d_ago"),
                    delta30d10kSec = rp.optInt("delta_30d_10k_sec", 0),
                    time10k90dAgo = rp.optString("10k_90d_ago"),
                    delta90d10kSec = rp.optInt("delta_90d_10k_sec", 0)
                )
            }

            val esModel = obj.optJSONObject("endurance_score")?.let { es ->
                ScoreModel(
                    current = es.optInt("current", 0),
                    avg30d = es.optInt("avg_30d", 0),
                    max30d = es.optInt("max_30d", 0),
                    classification = es.optString("classification")
                )
            }

            val hsModel = obj.optJSONObject("hill_score")?.let { hs ->
                ScoreModel(
                    current = hs.optInt("overall", hs.optInt("current", 0)),
                    avg30d = hs.optInt("endurance", hs.optInt("avg_30d", 0)),
                    max30d = hs.optInt("strength", hs.optInt("max_30d", 0)),
                    classification = hs.optString("classification")
                )
            }

            val faModel = obj.optJSONObject("fitness_age")?.let { fa ->
                FitnessAgeModel(
                    fitnessAge = fa.optInt("fitness_age", 0),
                    chronologicalAge = fa.optInt("chronological_age", 0),
                    achievableFitnessAge = fa.optInt("achievable_fitness_age", 0)
                )
            }

            val prs = mutableListOf<PersonalRecordItem>()
            obj.optJSONArray("personal_records")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    prs.add(
                        PersonalRecordItem(
                            record = p.optString("record"),
                            sport = p.optString("sport"),
                            value = p.optString("value"),
                            date = p.optString("date"),
                            activity = p.optString("activity")
                        )
                    )
                }
            }

            val gearList = mutableListOf<GearItemModel>()
            obj.optJSONArray("gear")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val g = arr.optJSONObject(i) ?: continue
                    gearList.add(
                        GearItemModel(
                            name = g.optString("name"),
                            type = g.optString("type"),
                            distanceKm = g.optDouble("distance_km", 0.0).toFloat(),
                            maxDistanceKm = g.optDouble("max_distance_km", 0.0).toFloat(),
                            activities = g.optInt("activities", 0)
                        )
                    )
                }
            }

            val calList = mutableListOf<ScheduledCalendarItem>()
            obj.optJSONArray("scheduled_calendar")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    calList.add(
                        ScheduledCalendarItem(
                            date = c.optString("date"),
                            workoutId = c.optLong("workout_id", 0L),
                            name = c.optString("name"),
                            sport = c.optString("sport"),
                            scheduleId = c.optLong("schedule_id", 0L)
                        )
                    )
                }
            }

            TrainingProfileModel(
                device = obj.optString("device"),
                vo2Max = vo2Model,
                trainingStatus = tsModel,
                loadFocus4w = lfModel,
                loadHistory28d = loadHist,
                lactateThreshold = ltModel,
                trainingReadiness = trModel,
                hrZonesBySport = hrZonesMap,
                powerZonesBySport = pwrZonesMap,
                racePredictions = rpModel,
                enduranceScore = esModel,
                hillScore = hsModel,
                fitnessAge = faModel,
                personalRecords = prs,
                gear = gearList,
                scheduledCalendar = calList
            )
        }.getOrNull()
    }

    private fun parseReadinessSnap(s: JSONObject?): ReadinessSnapshot? {
        if (s == null) return null
        return ReadinessSnapshot(
            score = s.optInt("score", 0),
            level = s.optString("level"),
            recoveryTimeHours = s.optDouble("recovery_time_hours", 0.0).toFloat(),
            sleepScore = s.optInt("sleep_score", 0),
            sleepScorePct = s.optInt("sleep_score_pct", 0),
            hrvStatus = s.optString("hrv_status"),
            hrvPct = s.optInt("hrv_pct", 0),
            hrvWeeklyAvg = s.optInt("hrv_weekly_avg", 0),
            acuteLoad = s.optInt("acute_load", 0),
            feedbackShort = s.optString("feedback_short")
        )
    }

    private fun parseLtSeries(arr: JSONArray?, isPace: Boolean): List<LtHistoryPoint> {
        if (arr == null) return emptyList()
        val out = mutableListOf<LtHistoryPoint>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val d = obj.optString("date")
            val rawVal = obj.opt("value")?.toString().orEmpty()
            val num = if (isPace) paceToSeconds(rawVal).toFloat() else rawVal.toFloatOrNull() ?: 0f
            out.add(LtHistoryPoint(date = d, valueText = rawVal, numericValue = num))
        }
        return out
    }

    fun paceToSeconds(pace: String): Int {
        val parts = pace.trim().split(":")
        if (parts.size != 2) return 0
        val m = parts[0].toIntOrNull() ?: return 0
        val s = parts[1].toIntOrNull() ?: return 0
        return m * 60 + s
    }

    fun parseActivities(rawJson: String): List<CompletedActivityItem> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val list = mutableListOf<CompletedActivityItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dyn = parseDynamics(obj.optJSONObject("dynamics"))
                val laps = parseLaps(obj.optJSONArray("laps"))
                val splits = parseSplitSummaries(obj.optJSONArray("split_summaries"))
                val sets = parseStrengthSets(obj.optJSONArray("strength_sets"))
                val timeline = parseStrengthTimeline(obj.optJSONArray("strength_timeline"))
                list.add(
                    CompletedActivityItem(
                        activityId = obj.optLong("activity_id", 0L),
                        name = obj.optString("name", "Allenamento"),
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
                        dynamics = dyn,
                        laps = laps,
                        splitSummaries = splits,
                        strengthSets = sets,
                        strengthTimeline = timeline
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun parseDynamics(d: JSONObject?): ActivityDynamicsModel {
        if (d == null) return ActivityDynamicsModel()
        val wObj = d.optJSONObject("weather")
        val weather = wObj?.let {
            ActivityWeatherModel(
                tempC = if (it.has("temp_c")) it.optDouble("temp_c").toFloat() else null,
                apparentTempC = if (it.has("apparent_temp_c")) it.optDouble("apparent_temp_c").toFloat() else null,
                humidityPct = if (it.has("humidity_pct")) it.optInt("humidity_pct") else null,
                windKmh = if (it.has("wind_kmh")) it.optDouble("wind_kmh").toFloat() else null,
                condition = it.optString("condition")
            )
        }
        val hrZ = mutableMapOf<String, Float>()
        d.optJSONObject("hr_zones_min")?.let { z ->
            z.keys().forEach { k -> hrZ[k] = z.optDouble(k, 0.0).toFloat() }
        }
        val hrB = mutableMapOf<String, Int>()
        d.optJSONObject("hr_zone_bounds")?.let { z ->
            z.keys().forEach { k -> hrB[k] = z.optInt(k, 0) }
        }
        val pwrZ = mutableMapOf<String, Float>()
        d.optJSONObject("power_zones_min")?.let { z ->
            z.keys().forEach { k -> pwrZ[k] = z.optDouble(k, 0.0).toFloat() }
        }
        val pwrB = mutableMapOf<String, Int>()
        d.optJSONObject("power_zone_bounds")?.let { z ->
            z.keys().forEach { k -> pwrB[k] = z.optInt(k, 0) }
        }
        val gear = mutableListOf<String>()
        d.optJSONArray("gear")?.let { arr ->
            for (i in 0 until arr.length()) gear.add(arr.optString(i))
        }
        return ActivityDynamicsModel(
            avgPace = d.optString("avg_pace_min_km", d.optString("avg_pace", "")),
            gapPace = d.optString("avg_gap_min_km", d.optString("gap_pace", "")),
            avgSpeedKmh = d.optDouble("avg_speed_kmh", 0.0).toFloat(),
            cadenceSpm = d.optDouble("avg_cadence_spm", d.optDouble("avg_cadence", 0.0)).toFloat(),
            strideLengthCm = d.optDouble("avg_stride_length_cm", 0.0).toFloat(),
            groundContactTimeMs = d.optDouble("avg_ground_contact_time_ms", 0.0).toFloat(),
            verticalOscillationCm = d.optDouble("avg_vertical_oscillation_cm", 0.0).toFloat(),
            verticalRatioPct = d.optDouble("avg_vertical_ratio_pct", 0.0).toFloat(),
            avgPowerW = d.optInt("avg_power_w", 0),
            normPowerW = d.optInt("norm_power_w", 0),
            elevationGainM = d.optInt("elevation_gain_m", 0),
            elevationLossM = d.optInt("elevation_loss_m", 0),
            executionScore = if (d.has("workout_execution_score")) d.optInt("workout_execution_score") else null,
            rpe = if (d.has("rpe")) d.optInt("rpe") else null,
            workoutFeel = d.optString("workout_feel", ""),
            trainingEffectLabel = d.optString("training_effect_label", ""),
            vo2MaxActivity = d.optDouble("vo2_max", 0.0).toFloat(),
            avgRespiration = d.optDouble("avg_respiration", 0.0).toFloat(),
            sweatLossMl = d.optInt("sweat_loss_ml", 0),
            hrZoneMinutes = hrZ,
            hrZoneBounds = hrB,
            powerZoneMinutes = pwrZ,
            powerZoneBounds = pwrB,
            weather = weather,
            gearNames = gear
        )
    }

    private fun parseLaps(arr: JSONArray?): List<ActivityLapItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ActivityLapItem>()
        for (i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            out.add(
                ActivityLapItem(
                    lapIndex = l.optInt("lap", i + 1),
                    label = l.optString("intensity_type", ""),
                    distanceMeters = l.optDouble("distance_m", 0.0).toFloat(),
                    durationSec = l.optDouble("duration_s", 0.0).toFloat(),
                    pace = l.optString("pace_min_km", l.optString("pace", "")),
                    speedMps = l.optDouble("avg_speed_mps", 0.0).toFloat(),
                    avgHr = l.optInt("avg_hr", 0),
                    maxHr = l.optInt("max_hr", 0),
                    cadence = l.optInt("avg_cadence", 0),
                    powerW = l.optInt("avg_power_w", 0),
                    elevationGainM = l.optInt("elevation_gain_m", 0),
                    elevationLossM = l.optInt("elevation_loss_m", 0)
                )
            )
        }
        return out
    }

    private fun parseSplitSummaries(arr: JSONArray?): List<ActivitySplitSummaryItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ActivitySplitSummaryItem>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            out.add(
                ActivitySplitSummaryItem(
                    splitType = s.optString("split_type", s.optString("type", "")),
                    distanceMeters = s.optDouble("distance_m", 0.0).toFloat(),
                    durationSec = s.optDouble("duration_s", 0.0).toFloat(),
                    pace = s.optString("pace_min_km", ""),
                    avgHr = s.optInt("avg_hr", 0)
                )
            )
        }
        return out
    }

    private fun parseStrengthSets(arr: JSONArray?): List<StrengthSetItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<StrengthSetItem>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val w = s.optDouble("weight_kg", s.optDouble("max_weight_kg", 0.0)).toFloat()
            val reps = s.optInt("total_reps", s.optInt("reps", 0))
            val sets = s.optInt("sets", 0)
            val vol = s.optDouble("volume_kg", (w * reps).toDouble()).toFloat()
            out.add(
                StrengthSetItem(
                    exerciseName = s.optString("exercise", s.optString("name", "Esercizio")),
                    sets = sets,
                    reps = reps,
                    weightKg = w,
                    volumeKg = vol
                )
            )
        }
        return out
    }

    private fun parseStrengthTimeline(arr: JSONArray?): List<StrengthTimelineItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<StrengthTimelineItem>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            out.add(
                StrengthTimelineItem(
                    index = i + 1,
                    exerciseName = s.optString("exercise", s.optString("name", "Set ${i + 1}")),
                    setType = s.optString("set_type", "ACTIVE"),
                    reps = s.optInt("reps", 0),
                    weightKg = s.optDouble("weight_kg", 0.0).toFloat(),
                    durationSec = s.optInt("duration_s", 0)
                )
            )
        }
        return out
    }

    fun parseActivityCharts(rawJson: String): Map<Long, ActivityChartModel> {
        if (rawJson.isBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("activities") ?: return@runCatching emptyMap()
            val map = mutableMapOf<Long, ActivityChartModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optLong("activity_id", 0L)
                if (id == 0L) continue
                val statsObj = obj.optJSONObject("summary_stats")
                val perfObj = statsObj?.optJSONObject("perf_condition")
                val stats = ChartSummaryStats(
                    perfStart = if (perfObj?.has("start") == true) perfObj.optInt("start") else null,
                    perfMin = if (perfObj?.has("min") == true) perfObj.optInt("min") else null,
                    perfMax = if (perfObj?.has("max") == true) perfObj.optInt("max") else null,
                    perfEnd = if (perfObj?.has("end") == true) perfObj.optInt("end") else null,
                    hrFirstHalfAvg = if (statsObj?.has("hr_first_half_avg") == true) statsObj.optInt("hr_first_half_avg") else null,
                    hrSecondHalfAvg = if (statsObj?.has("hr_second_half_avg") == true) statsObj.optInt("hr_second_half_avg") else null,
                    cardiacDriftBpm = if (statsObj?.has("cardiac_drift_bpm") == true) statsObj.optDouble("cardiac_drift_bpm").toFloat() else null,
                    paceFirstHalf = statsObj?.optString("pace_first_half").orEmpty(),
                    paceSecondHalf = statsObj?.optString("pace_second_half").orEmpty()
                )
                val seriesMap = mutableMapOf<String, List<Float?>>()
                obj.optJSONObject("series")?.let { sObj ->
                    sObj.keys().forEach { key ->
                        val sArr = sObj.optJSONArray(key) ?: return@forEach
                        val vals = ArrayList<Float?>(sArr.length())
                        for (j in 0 until sArr.length()) {
                            vals.add(if (sArr.isNull(j)) null else sArr.optDouble(j).toFloat())
                        }
                        seriesMap[key] = vals
                    }
                }
                map[id] = ActivityChartModel(
                    activityId = id,
                    date = obj.optString("date"),
                    name = obj.optString("name"),
                    sport = obj.optString("sport"),
                    points = obj.optInt("points", 0),
                    summaryStats = stats,
                    series = seriesMap
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun parsePlanOverview(rawJson: String): PlanOverviewModel? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val plans = mutableListOf<PlanSpecModel>()
            root.optJSONArray("plans")?.let { pArr ->
                for (i in 0 until pArr.length()) {
                    val pObj = pArr.optJSONObject(i) ?: continue
                    val weeks = mutableListOf<PlanWeekModel>()
                    pObj.optJSONArray("weeks")?.let { wArr ->
                        for (j in 0 until wArr.length()) {
                            val wObj = wArr.optJSONObject(j) ?: continue
                            val sessions = mutableListOf<PlannedSessionModel>()
                            wObj.optJSONArray("sessions")?.let { sArr ->
                                for (k in 0 until sArr.length()) {
                                    val sObj = sArr.optJSONObject(k) ?: continue
                                    val blocks = mutableListOf<StepBlockModel>()
                                    sObj.optJSONArray("step_blocks")?.let { bArr ->
                                        for (b in 0 until bArr.length()) {
                                            val bObj = bArr.optJSONObject(b) ?: continue
                                            blocks.add(
                                                StepBlockModel(
                                                    kind = bObj.optString("kind", "interval"),
                                                    durationMin = bObj.optInt("duration_min", 5),
                                                    intensity = bObj.optDouble("intensity", 0.5).toFloat(),
                                                    label = bObj.optString("label", "")
                                                )
                                            )
                                        }
                                    }
                                    sessions.add(
                                        PlannedSessionModel(
                                            plan = sObj.optString("plan"),
                                            week = sObj.optInt("week", 1),
                                            seduta = sObj.optString("seduta"),
                                            dayOfWeek = sObj.optString("day_of_week", "MON"),
                                            sportType = sObj.optString("sport_type", "running"),
                                            title = sObj.optString("title"),
                                            summary = sObj.optString("summary"),
                                            estDurationMin = sObj.optInt("est_duration_min", 30),
                                            stepBlocks = blocks
                                        )
                                    )
                                }
                            }
                            weeks.add(
                                PlanWeekModel(
                                    week = wObj.optInt("week", 1),
                                    phase = wObj.optString("phase"),
                                    label = wObj.optString("label"),
                                    short = wObj.optString("short"),
                                    isDeload = wObj.optBoolean("is_deload", false),
                                    sessions = sessions
                                )
                            )
                        }
                    }
                    plans.add(
                        PlanSpecModel(
                            plan = pObj.optString("plan"),
                            title = pObj.optString("title"),
                            totalWeeks = pObj.optInt("total_weeks", weeks.size),
                            goalPacePhase1 = pObj.optString("goal_pace_phase1"),
                            goalPacePhase2 = pObj.optString("goal_pace_phase2"),
                            weeks = weeks
                        )
                    )
                }
            }
            PlanOverviewModel(
                primaryPlan = root.optString("primary_plan", "CORSA_10K"),
                goalTitle = root.optString("goal_title", "10K Primavera"),
                goalTargetTime = root.optString("goal_target_time", "1:00:00"),
                goalTargetPace = root.optString("goal_target_pace", "6:00/km"),
                plans = plans
            )
        }.getOrNull()
    }

    fun computeDailyReadinessAdvice(
        profile: TrainingProfileModel?,
        wellness7d: List<GarminApiClient.DailyWellnessData>
    ): DailyReadinessAdvice {
        val current = profile?.trainingReadiness?.current ?: profile?.trainingReadiness?.morning
        val score = current?.score ?: 0
        val recHours = current?.recoveryTimeHours ?: 0f
        val acwr = profile?.trainingStatus?.acwr ?: 0f
        val latestSleepW = wellness7d.firstOrNull { it.sleepScore > 0 || it.sleepDurationSeconds > 0L } ?: wellness7d.firstOrNull()
        val latestHrvW = wellness7d.firstOrNull { it.hrvRmssd > 0.0 || it.hrvStatus.isNotBlank() || it.hrvWeeklyAvg > 0.0 } ?: wellness7d.firstOrNull()
        val sleepScore = if ((current?.sleepScore ?: 0) > 0) current!!.sleepScore else (latestSleepW?.sleepScore ?: 0)
        val sleepSec = latestSleepW?.sleepDurationSeconds ?: 0L
        val hrvStatus = current?.hrvStatus?.ifBlank { latestHrvW?.hrvStatus.orEmpty() }.orEmpty()

        val reasons = mutableListOf<String>()
        if (score > 0) reasons.add("Readiness $score/100")
        if (recHours > 0f) reasons.add("recupero ${recHours.roundToInt()}h")
        if (acwr > 0f) reasons.add("ACWR ${String.format("%.2f", acwr)}")
        if (sleepScore > 0) {
            reasons.add("sonno $sleepScore")
        } else if (sleepSec > 0L) {
            reasons.add("sonno ${formatSleepHoursMinutes(sleepSec)}")
        }
        if (hrvStatus.isNotBlank()) reasons.add("HRV $hrvStatus")

        val isHighAcwr = acwr >= 1.35f
        val isLowReadiness = score in 1..49
        val isUnbalancedHrv = hrvStatus.contains("UNBALANCED", true) || hrvStatus.contains("LOW", true) || hrvStatus.contains("POOR", true)

        val (level, title) = when {
            isHighAcwr || isLowReadiness || recHours >= 36f -> {
                AdviceLevel.CAUTION to "Giornata di scarico o tecnica"
            }
            score in 50..74 || isUnbalancedHrv || (acwr in 1.25f..1.34f) -> {
                AdviceLevel.MODERATE to "Procedi con controllo"
            }
            score >= 75 -> {
                AdviceLevel.OPTIMAL to "Pronto per la seduta piena"
            }
            else -> {
                AdviceLevel.MODERATE to "Ascolta le sensazioni"
            }
        }

        val reasonText = if (reasons.isNotEmpty()) {
            val base = reasons.joinToString(" · ")
            when (level) {
                AdviceLevel.CAUTION -> "$base. Riduci il volume o sposta la qualità."
                AdviceLevel.MODERATE -> "$base. Mantieni il target senza forzare gli ultimi km."
                AdviceLevel.OPTIMAL -> "$base. Ottime condizioni per spingere sul piano."
            }
        } else {
            "Sincronizza Garmin per ricevere il consiglio personalizzato su recupero e carico."
        }

        return DailyReadinessAdvice(
            level = level,
            title = title,
            reason = reasonText,
            readinessScore = score,
            recoveryHours = recHours,
            acwr = acwr
        )
    }

    private val NON_ENDURANCE_NAME_REGEX = Regex("""\b(sci|ski|skate|pattin\w*|snowboard)\b""", RegexOption.IGNORE_CASE)

    fun isRunningSport(sportType: String): Boolean = sportType.contains("run", ignoreCase = true)

    fun isCyclingSport(sportType: String): Boolean =
        sportType.contains("cycl", ignoreCase = true) || sportType.contains("bik", ignoreCase = true)

    fun isStrengthSport(sportType: String): Boolean =
        sportType.contains("strength", ignoreCase = true) || sportType.contains("fitness", ignoreCase = true)

    fun isSkiOrSkateSport(sportType: String, name: String = ""): Boolean {
        val st = sportType.lowercase()
        val isByType = st.contains("ski") ||
            st.contains("snowboard") ||
            st.contains("skate") ||
            st.contains("skating") ||
            st.contains("winter") ||
            st.contains("backcountry")
        if (isByType) return true
        return !isRunningSport(sportType) && !isCyclingSport(sportType) && NON_ENDURANCE_NAME_REGEX.containsMatchIn(name)
    }

    fun countsForEnduranceDistance(activity: CompletedActivityItem): Boolean =
        (isRunningSport(activity.sportType) || isCyclingSport(activity.sportType)) &&
            !isSkiOrSkateSport(activity.sportType, activity.name)

    fun computeSummaryDistanceKm(activities: List<CompletedActivityItem>, filter: String): Double {
        return if (filter.equals("ALTRO", ignoreCase = true)) {
            activities.sumOf { it.distanceMeters } / 1000.0
        } else {
            activities.filter { countsForEnduranceDistance(it) }.sumOf { it.distanceMeters } / 1000.0
        }
    }

    fun formatSleepHoursMinutes(seconds: Long): String {
        if (seconds <= 0L) return "--"
        val totalMin = (seconds / 60L).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return if (m == 0) "${h}h" else String.format("%dh %02dm", h, m)
    }

    fun formatHrvStatusIt(rawStatus: String): String {
        val s = rawStatus.trim()
        if (s.isBlank()) return ""
        return when (s.uppercase()) {
            "BALANCED" -> "Bilanciata"
            "UNBALANCED" -> "Sbilanciata"
            "LOW" -> "Bassa"
            "POOR" -> "Scarsa"
            "VERY_GOOD" -> "Ottima"
            "GOOD" -> "Buona"
            "MODERATE" -> "Moderata"
            "HIGH" -> "Alta"
            else -> s.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
        }
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return "--"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    fun formatSpeedAsPace(mps: Float): String {
        if (mps <= 0.4f) return "--"
        val secPerKm = (1000f / mps).roundToInt()
        val m = secPerKm / 60
        val s = secPerKm % 60
        return String.format("%d:%02d", m, s)
    }
}
