package it.franco.garmincoach.sync

import it.franco.garmincoach.data.GarminApiClient
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Aggregatore puro Kotlin (testabile su JVM) che combina:
 * - dati wellness Garmin (7gg) + fallback/integrazione Health Connect
 * - allenamenti svolti negli ultimi 7 giorni
 * - stato settimana attiva + schede programmate
 * in un JSON compatto (`garmin_coach_briefing.json`) ottimizzato per AI/Gemini.
 */
object BriefingAggregator {

    private val WEEK_REGEX = Regex("""\bW(1[0-3]|[1-9])\b""", RegexOption.IGNORE_CASE)

    data class BriefingInput(
        val trigger: String,
        val generatedAt: ZonedDateTime = ZonedDateTime.now(),
        val wellnessDays: List<GarminApiClient.DailyWellnessData> = emptyList(),
        val wellnessOk: Boolean = false,
        val healthConnectResult: HealthConnectReader.HealthConnectReadResult =
            HealthConnectReader.HealthConnectReadResult("unavailable", emptyMap()),
        val recentActivities: List<GarminApiClient.RecentActivityModel> = emptyList(),
        val activitiesOk: Boolean = false,
        val plannedWorkouts: List<GarminApiClient.WorkoutItemModel> = emptyList(),
        val workoutsOk: Boolean = false,
        val weeklyPlanState: SyncStateStore.WeeklyPlanState,
        val trainingProfileJson: String = "",
        val trainingProfileOk: Boolean = false,
        val activityChartsJson: String = "",
        val activityChartsOk: Boolean = false
    )

    fun buildBriefingJson(input: BriefingInput): String {
        val root = JSONObject()
        root.put("schema_version", 2)
        root.put("generated_at", input.generatedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        root.put("timezone", input.generatedAt.zone.id)
        root.put("trigger", input.trigger)
        root.put("charts_file", GoogleDriveApiClient.CHARTS_FILE_NAME)

        val chartsSource = when {
            input.activityChartsOk && input.activityChartsJson.isNotBlank() -> "ok"
            input.activityChartsJson.isBlank() && !input.activityChartsOk -> "skipped"
            else -> "error"
        }
        val sources = JSONObject()
            .put("garmin_wellness", if (input.wellnessOk) "ok" else "error")
            .put("garmin_training_profile", if (input.trainingProfileOk) "ok" else "error")
            .put("garmin_activities", if (input.activitiesOk) "ok" else "error")
            .put("garmin_activity_charts", chartsSource)
            .put("garmin_workouts", if (input.workoutsOk) "ok" else "error")
            .put("health_connect", input.healthConnectResult.status)
        root.put("sources", sources)

        val profileObj = if (input.trainingProfileJson.isNotBlank()) {
            runCatching { JSONObject(input.trainingProfileJson) }.getOrNull()
        } else {
            null
        }
        val scheduledCalendar = profileObj?.optJSONArray("scheduled_calendar")

        val weeklyObj = buildWeeklyPlanJson(input.weeklyPlanState, input.plannedWorkouts)
        if (scheduledCalendar != null && scheduledCalendar.length() > 0) {
            weeklyObj.put("scheduled_calendar", scheduledCalendar)
        }
        root.put("weekly_plan_state", weeklyObj)

        if (profileObj != null && profileObj.length() > 0) {
            val physiologyObj = JSONObject(profileObj.toString())
            physiologyObj.remove("scheduled_calendar")
            root.put("athlete_physiology", physiologyObj)
        }

        val readinessByDate = mutableMapOf<String, JSONObject>()
        profileObj?.optJSONObject("training_readiness")?.optJSONArray("daily_7d")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val d = obj.optString("date", "")
                if (d.isNotBlank()) readinessByDate[d] = obj
            }
        }
        val loadByDate = mutableMapOf<String, JSONObject>()
        profileObj?.optJSONArray("training_load_history_28d")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val d = obj.optString("date", "")
                if (d.isNotBlank()) loadByDate[d] = obj
            }
        }

        root.put(
            "recovery_7d",
            buildRecoveryJson(
                garminDays = input.wellnessDays,
                hcByDate = input.healthConnectResult.dailyByDate,
                readinessByDate = readinessByDate,
                loadByDate = loadByDate
            )
        )
        root.put("recent_activities_14d", buildActivitiesJson(input.recentActivities))

        return root.toString()
    }

    fun buildActivityChartsJson(input: BriefingInput): String? {
        if (input.activityChartsJson.isBlank()) return null
        val rawObj = runCatching { JSONObject(input.activityChartsJson) }.getOrNull() ?: return null
        val actsArr = rawObj.optJSONArray("activities") ?: JSONArray()
        val intradayArr = rawObj.optJSONArray("intraday_wellness") ?: JSONArray()
        if (actsArr.length() == 0 && intradayArr.length() == 0) return null

        val out = JSONObject()
            .put("schema_version", 1)
            .put("generated_at", input.generatedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            .put("timezone", input.generatedAt.zone.id)
            .put("trigger", input.trigger)
            .put("briefing_file", GoogleDriveApiClient.FILE_NAME)

        rawObj.optJSONObject("channels_legend")?.let { legend ->
            out.put("channels_legend", legend)
        }
        out.put("activities", actsArr)
        if (intradayArr.length() > 0) {
            out.put("intraday_wellness", intradayArr)
        }
        return out.toString()
    }

    private fun buildWeeklyPlanJson(
        state: SyncStateStore.WeeklyPlanState,
        plannedWorkouts: List<GarminApiClient.WorkoutItemModel>
    ): JSONObject {
        val inferredWeekNumbers = plannedWorkouts
            .mapNotNull { w ->
                WEEK_REGEX.find(w.workoutName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            .distinct()

        val resolvedWeek = when {
            inferredWeekNumbers.size == 1 -> inferredWeekNumbers.first()
            state.appliedAtIso.isBlank() && inferredWeekNumbers.isNotEmpty() -> inferredWeekNumbers.max()
            else -> state.week
        }

        val resolvedPlan = if (state.appliedAtIso.isBlank() && plannedWorkouts.isNotEmpty()) {
            val hasCorsa10k = plannedWorkouts.any {
                it.workoutName.contains("corsa 10k", ignoreCase = true) ||
                    it.workoutName.contains("lungo 10k", ignoreCase = true)
            }
            val hasVolpe2 = plannedWorkouts.any {
                it.workoutName.contains("volpe 2", ignoreCase = true) ||
                    it.workoutName.contains("volpe_2", ignoreCase = true)
            }
            val hasVolpe = plannedWorkouts.any {
                it.workoutName.contains("volpe", ignoreCase = true) &&
                    !it.workoutName.contains("volpe 2", ignoreCase = true) &&
                    !it.workoutName.contains("volpe_2", ignoreCase = true)
            }
            val hasStrength = plannedWorkouts.any {
                val isVolpe = it.workoutName.contains("volpe", ignoreCase = true)
                !isVolpe && (
                    it.sportType.equals("strength_training", ignoreCase = true) ||
                        it.workoutName.contains("seduta", ignoreCase = true) ||
                        it.workoutName.contains("coach", ignoreCase = true)
                    )
            }
            when {
                hasVolpe2 && !hasStrength && !hasVolpe && !hasCorsa10k -> "VOLPE_2"
                hasCorsa10k && !hasStrength && !hasVolpe && !hasVolpe2 -> "CORSA_10K"
                hasVolpe && !hasStrength && !hasCorsa10k && !hasVolpe2 -> "VOLPE"
                hasStrength && !hasVolpe && !hasCorsa10k && !hasVolpe2 -> "PALESTRA"
                else -> state.plan
            }
        } else {
            state.plan
        }

        val workoutsArr = JSONArray()
        for (w in plannedWorkouts) {
            workoutsArr.put(
                JSONObject()
                    .put("id", w.workoutId)
                    .put("name", w.workoutName)
                    .put("sport", w.sportType)
                    .put("updated_date", w.updatedDate.take(10))
            )
        }

        val inferredArr = JSONArray()
        inferredWeekNumbers.forEach { inferredArr.put("W$it") }

        val resolvedSeduta = when (resolvedPlan.uppercase()) {
            "PALESTRA", "CORSA_10K", "VOLPE_2" -> state.seduta
            else -> "VOLPE"
        }

        return JSONObject()
            .put("active_plan", resolvedPlan)
            .put("active_week", resolvedWeek)
            .put("week_label", describeWeekLabel(resolvedPlan, resolvedWeek))
            .put("active_seduta", resolvedSeduta)
            .put("last_applied_at", state.appliedAtIso)
            .put("inferred_weeks_from_garmin", inferredArr)
            .put("planned_workouts", workoutsArr)
    }

    private fun buildRecoveryJson(
        garminDays: List<GarminApiClient.DailyWellnessData>,
        hcByDate: Map<String, HealthConnectReader.DailyHealthConnectRecovery>,
        readinessByDate: Map<String, JSONObject> = emptyMap(),
        loadByDate: Map<String, JSONObject> = emptyMap()
    ): JSONObject {
        val garminByDate = garminDays
            .filter { it.date.isNotBlank() }
            .associateBy { it.date }

        val allDates = (garminByDate.keys + hcByDate.keys)
            .toSortedSet(reverseOrder())
            .take(7)

        val dailyArr = JSONArray()
        val sleepHoursVals = mutableListOf<Double>()
        val sleepScores = mutableListOf<Int>()
        val hrvVals = mutableListOf<Double>()
        val rhrVals = mutableListOf<Long>()
        val stepsVals = mutableListOf<Long>()
        val bbHighVals = mutableListOf<Int>()
        val stressVals = mutableListOf<Int>()
        val hydrationVals = mutableListOf<Int>()
        val stressHighVals = mutableListOf<Int>()

        for (date in allDates) {
            val g = garminByDate[date]
            val hc = hcByDate[date]

            val hasGarminData = g != null && (
                g.sleepDurationSeconds > 0L ||
                    g.hrvRmssd > 0.0 ||
                    g.restingHrBpm > 0L ||
                    g.steps > 0L ||
                    g.bodyBatteryHigh > 0
                )
            val hasHcData = hc != null && (
                hc.sleepDurationSeconds > 0L ||
                    hc.hrvRmssdMs > 0.0 ||
                    hc.restingHrBpm > 0L
                )

            val sourceTag = when {
                hasGarminData && hasHcData -> "garmin+hc"
                hasGarminData -> "garmin"
                hasHcData -> "health_connect"
                else -> "none"
            }

            val sleepSec = when {
                (g?.sleepDurationSeconds ?: 0L) > 0L -> g!!.sleepDurationSeconds
                (hc?.sleepDurationSeconds ?: 0L) > 0L -> hc!!.sleepDurationSeconds
                else -> 0L
            }
            val deepSec = if ((g?.deepSleepSeconds ?: 0L) > 0L) g!!.deepSleepSeconds else (hc?.deepSleepSeconds ?: 0L)
            val lightSec = if ((g?.lightSleepSeconds ?: 0L) > 0L) g!!.lightSleepSeconds else (hc?.lightSleepSeconds ?: 0L)
            val remSec = if ((g?.remSleepSeconds ?: 0L) > 0L) g!!.remSleepSeconds else (hc?.remSleepSeconds ?: 0L)
            val awakeSec = if ((g?.awakeSeconds ?: 0L) > 0L) g!!.awakeSeconds else (hc?.awakeSeconds ?: 0L)

            val hrvMs = when {
                (g?.hrvRmssd ?: 0.0) > 0.0 -> g!!.hrvRmssd
                (hc?.hrvRmssdMs ?: 0.0) > 0.0 -> hc!!.hrvRmssdMs
                else -> 0.0
            }
            val rhr = when {
                (g?.restingHrBpm ?: 0L) > 0L -> g!!.restingHrBpm
                (hc?.restingHrBpm ?: 0L) > 0L -> hc!!.restingHrBpm
                else -> 0L
            }

            val sleepHours = round2(sleepSec / 3600.0)
            val sleepScore = g?.sleepScore ?: 0
            val steps = g?.steps ?: 0L
            val bbHigh = g?.bodyBatteryHigh ?: 0
            val avgStress = g?.avgStress ?: 0

            if (sleepSec > 0L) sleepHoursVals.add(sleepSec / 3600.0)
            if (sleepScore > 0) sleepScores.add(sleepScore)
            if (hrvMs > 0.0) hrvVals.add(hrvMs)
            if (rhr > 0L) rhrVals.add(rhr)
            if (steps > 0L) stepsVals.add(steps)
            if (bbHigh > 0) bbHighVals.add(bbHigh)
            if (avgStress > 0) stressVals.add(avgStress)
            if ((g?.hydrationMl ?: 0) > 0) hydrationVals.add(g!!.hydrationMl)
            if ((g?.stressHighMin ?: 0) > 0) stressHighVals.add(g!!.stressHighMin)

            val dayObj = JSONObject()
                .put("date", date)
                .put("source", sourceTag)
                .put("sleep_hours", sleepHours)
                .put("sleep_score", sleepScore)
                .put("deep_min", (deepSec / 60L))
                .put("light_min", (lightSec / 60L))
                .put("rem_min", (remSec / 60L))
                .put("awake_min", (awakeSec / 60L))
                .put("hrv_rmssd_ms", round1(hrvMs))
                .put("hrv_status", g?.hrvStatus.orEmpty())
                .put("resting_hr_bpm", rhr)
                .put("body_battery_high", bbHigh)
                .put("body_battery_low", g?.bodyBatteryLow ?: 0)
                .put("body_battery_current", g?.bodyBatteryCurrent ?: 0)
                .put("avg_stress", avgStress)
                .put("max_stress", g?.maxStress ?: 0)
                .put("steps", steps)
                .put("active_kcal", round1(g?.activeCalories ?: 0.0))
                .put("moderate_min", g?.moderateIntensityMin ?: 0)
                .put("vigorous_min", g?.vigorousIntensityMin ?: 0)
                .put("avg_respiration", round1(g?.avgRespiration ?: 0.0))

            if (g != null) {
                if (g.hrvWeeklyAvg > 0.0) dayObj.put("hrv_weekly_avg_ms", round1(g.hrvWeeklyAvg))
                if (g.hrv5MinHigh > 0) dayObj.put("hrv_5min_high_ms", g.hrv5MinHigh)
                if (g.hrvBaselineLow > 0) dayObj.put("hrv_baseline_low", g.hrvBaselineLow)
                if (g.hrvBaselineUpper > 0) dayObj.put("hrv_baseline_upper", g.hrvBaselineUpper)
                if (g.hrvFeedback.isNotBlank()) dayObj.put("hrv_feedback", g.hrvFeedback)

                if (g.sleepScoreFeedback.isNotBlank()) dayObj.put("sleep_score_feedback", g.sleepScoreFeedback)
                if (g.sleepScoreInsight.isNotBlank()) dayObj.put("sleep_score_insight", g.sleepScoreInsight)
                if (g.sleepNeedMin > 0) dayObj.put("sleep_need_min", g.sleepNeedMin)
                if (g.nextSleepNeedMin > 0) dayObj.put("next_sleep_need_min", g.nextSleepNeedMin)
                if (g.awakeCount > 0) dayObj.put("awake_count", g.awakeCount)
                if (g.restlessMoments > 0) dayObj.put("restless_moments", g.restlessMoments)
                if (g.avgSleepStress > 0.0) dayObj.put("avg_sleep_stress", round1(g.avgSleepStress))
                if (g.avgSleepHr > 0) dayObj.put("avg_sleep_hr", g.avgSleepHr)
                if (g.sleepBbChange != 0) dayObj.put("sleep_bb_change", g.sleepBbChange)
                if (g.napMin > 0) dayObj.put("nap_min", g.napMin)

                if (g.hydrationMl > 0) dayObj.put("hydration_ml", g.hydrationMl)
                if (g.hydrationGoalMl > 0) dayObj.put("hydration_goal_ml", g.hydrationGoalMl)
                if (g.sweatLossMl > 0) dayObj.put("sweat_loss_ml", g.sweatLossMl)

                if (g.stepGoal > 0) dayObj.put("step_goal", g.stepGoal)
                if (g.floorsAscended > 0.0) dayObj.put("floors_ascended", round1(g.floorsAscended))
                if (g.floorsDescended > 0.0) dayObj.put("floors_descended", round1(g.floorsDescended))
                if (g.activeMin > 0) dayObj.put("active_min", g.activeMin)
                if (g.highlyActiveMin > 0) dayObj.put("highly_active_min", g.highlyActiveMin)
                if (g.sedentaryMin > 0) dayObj.put("sedentary_min", g.sedentaryMin)

                if (g.stressQualifier.isNotBlank()) dayObj.put("stress_qualifier", g.stressQualifier)
                if (g.stressRestMin > 0) dayObj.put("stress_rest_min", g.stressRestMin)
                if (g.stressLowMin > 0) dayObj.put("stress_low_min", g.stressLowMin)
                if (g.stressMediumMin > 0) dayObj.put("stress_medium_min", g.stressMediumMin)
                if (g.stressHighMin > 0) dayObj.put("stress_high_min", g.stressHighMin)
                if (g.stressActivityMin > 0) dayObj.put("stress_activity_min", g.stressActivityMin)
                if (g.stressPct > 0.0) dayObj.put("stress_pct", round1(g.stressPct))

                if (g.bodyBatteryAtWake > 0) dayObj.put("body_battery_at_wake", g.bodyBatteryAtWake)
                if (g.bodyBatteryCharged > 0) dayObj.put("body_battery_charged", g.bodyBatteryCharged)
                if (g.bodyBatteryDrained > 0) dayObj.put("body_battery_drained", g.bodyBatteryDrained)
                if (g.bodyBatteryFeedback.isNotBlank()) dayObj.put("body_battery_feedback", g.bodyBatteryFeedback)
            }

            readinessByDate[date]?.let { rd ->
                val ms = rd.optInt("morning_score", 0)
                if (ms > 0) dayObj.put("readiness_morning", ms)
                val rh = rd.optDouble("recovery_time_hours", 0.0)
                if (rh > 0.0) dayObj.put("recovery_time_h", round1(rh))
            }
            loadByDate[date]?.let { ld ->
                val ac = ld.optInt("acute", 0)
                val ch = ld.optInt("chronic", 0)
                val acwr = ld.optDouble("acwr", 0.0)
                val st = ld.optString("status", "")
                if (ac > 0) dayObj.put("acute_load", ac)
                if (ch > 0) dayObj.put("chronic_load", ch)
                if (acwr > 0.0) dayObj.put("acwr", round2(acwr))
                if (st.isNotBlank()) dayObj.put("training_status", st)
            }

            dailyArr.put(dayObj)
        }

        val averages = JSONObject()
            .put("days_evaluated", dailyArr.length())
            .put("sleep_hours", if (sleepHoursVals.isNotEmpty()) round2(sleepHoursVals.average()) else 0.0)
            .put("sleep_score", if (sleepScores.isNotEmpty()) sleepScores.average().roundToInt() else 0)
            .put("hrv_rmssd_ms", if (hrvVals.isNotEmpty()) round1(hrvVals.average()) else 0.0)
            .put("resting_hr_bpm", if (rhrVals.isNotEmpty()) rhrVals.average().roundToLong() else 0L)
            .put("steps", if (stepsVals.isNotEmpty()) stepsVals.average().roundToLong() else 0L)
            .put("body_battery_high", if (bbHighVals.isNotEmpty()) bbHighVals.average().roundToInt() else 0)
            .put("avg_stress", if (stressVals.isNotEmpty()) stressVals.average().roundToInt() else 0)
        if (hydrationVals.isNotEmpty()) {
            averages.put("hydration_ml", hydrationVals.average().roundToInt())
        }
        if (stressHighVals.isNotEmpty()) {
            averages.put("stress_high_min", stressHighVals.average().roundToInt())
        }

        return JSONObject()
            .put("averages", averages)
            .put("daily", dailyArr)
    }

    private fun buildActivitiesJson(activities: List<GarminApiClient.RecentActivityModel>): JSONArray {
        val arr = JSONArray()
        for (act in activities) {
            val obj = JSONObject()
                .put("activity_id", act.activityId)
                .put("date", act.date)
                .put("start_local", act.startLocal)
                .put("name", act.name)
                .put("sport", act.sportType)
                .put("duration_min", round1(act.durationSeconds / 60.0))
                .put("distance_km", round2(act.distanceMeters / 1000.0))
                .put("avg_hr", act.avgHr)
                .put("max_hr", act.maxHr)
                .put("calories", act.calories.roundToInt())
                .put("aerobic_te", round1(act.aerobicTe))
                .put("anaerobic_te", round1(act.anaerobicTe))
                .put("training_load", round1(act.trainingLoad))

            if (act.dynamicsJson.isNotBlank()) {
                runCatching { JSONObject(act.dynamicsJson) }.getOrNull()?.let { dynObj ->
                    if (dynObj.length() > 0) {
                        obj.put("dynamics", dynObj)
                    }
                }
            }
            if (act.strengthSetsJson.isNotBlank()) {
                runCatching { JSONArray(act.strengthSetsJson) }.getOrNull()?.let { setsArr ->
                    if (setsArr.length() > 0) {
                        obj.put("strength_sets", setsArr)
                    }
                }
            }
            if (act.splitSummariesJson.isNotBlank()) {
                runCatching { JSONArray(act.splitSummariesJson) }.getOrNull()?.let { ssArr ->
                    if (ssArr.length() > 0) {
                        obj.put("split_summaries", ssArr)
                    }
                }
            }
            if (act.lapsJson.isNotBlank()) {
                runCatching { JSONArray(act.lapsJson) }.getOrNull()?.let { lapsArr ->
                    if (lapsArr.length() > 0) {
                        obj.put("laps", lapsArr)
                    }
                }
            }
            if (act.strengthTimelineJson.isNotBlank()) {
                runCatching { JSONArray(act.strengthTimelineJson) }.getOrNull()?.let { tlArr ->
                    if (tlArr.length() > 0) {
                        obj.put("strength_timeline", tlArr)
                    }
                }
            }
            arr.put(obj)
        }
        return arr
    }

    fun describeWeekLabel(plan: String, week: Int): String {
        return when {
            plan.equals("VOLPE_2", ignoreCase = true) -> when (week) {
                1 -> "W1 - CARICO (A: Salita 3x4x50m | B: 4x200+4x150m)"
                2 -> "W2 - SCARICO (A: Traino 3x15m + Sprint 3x30m | B: 2x200+4x150m)"
                3 -> "W3 - CARICO (A: Salita 3x5x50m | B: 4x200+5x150m)"
                4 -> "W4 - SCARICO (A: Traino 3x15m + Sprint 3x30m | B: 4x200+2x150m)"
                5 -> "W5 - CARICO (A: Salita 4x4x50m | B: 6x200+3x150m)"
                6 -> "W6 - SCARICO (A: Traino 3x15m + Sprint 3x30m | B: 2x200+5x150m)"
                7 -> "W7 - CARICO (A: Salita 4x5x50m | B: 5x200+5x150m)"
                else -> "W8 - SCARICO finale (A: Traino 2x15m + Sprint 2x30m | B: 3x200+4x150m)"
            }
            plan.equals("CORSA_10K", ignoreCase = true) -> when (week) {
                1 -> "W1 - Base Aerobica (Mar 35'+4x60m | Dom 40' Z2 | Volpe 1 W9)"
                2 -> "W2 - Base Aerobica (Dom 45' Z2 | Volpe 2 W1)"
                3 -> "W3 - Base Aerobica (Dom 50' Z2 | Volpe 2 W2)"
                4 -> "W4 - Base Aerobica (Dom 55' Z2 | Volpe 2 W3)"
                5 -> "W5 - Scarico 1 + CP1 (Dom 40' Z2 | Volpe 2 W4)"
                6 -> "W6 - Volume Aerobico (Dom 60' Z2 | Volpe 2 W5)"
                7 -> "W7 - Vol/Econ (Dom 50' Z2+10' Z3 | Volpe 2 W6)"
                8 -> "W8 - Volume Controllato (Dom 60' Z2 | Volpe 2 W7)"
                9 -> "W9 - Scarico 2 + CP2 (Dom 45' Z2 | Volpe 2 W8)"
                10 -> "W10 - Spec 10K (Dom 35' Z2+2x10' @6:15-6:25)"
                11 -> "W11 - Picco 10K (Dom 30' Z2+2x15' @6:10-6:20)"
                12 -> "W12 - Tapering (Dom 30' Z2+2x5' @6:10-6:20)"
                else -> "W13 - Test / Checkpoint 10K (Dom 10 km @6:10-6:25)"
            }
            plan.equals("VOLPE", ignoreCase = true) -> when (week) {
                1 -> "W1 - 4x400m rec 90s (Aerobico)"
                2 -> "W2 - 3x600m rec 90s (Aerobico)"
                3 -> "W3 - 4x400m rec 90s (Mantenimento)"
                4 -> "W4 - 5x400m rec 90s (Volume Max)"
                5 -> "W5 - 4x400m rec 90s (Transizione)"
                6 -> "W6 - Traino Slitta 30% PC (4x15m, 22.5 kg)"
                7 -> "W7 - 4x400m rec 90s (Scarico attivo)"
                8 -> "W8 - Traino Slitta 35% PC (4x15m, 26.5 kg)"
                else -> "W9 - 4x400m rec 90s (Scarico finale)"
            }
            else -> when (week) {
                1 -> "W1 - Carico Introduttivo (2x12-15 RPE 5)"
                2 -> "W2 - Scarico (-30/40%, 1-2x12-15 RPE 4-5)"
                3 -> "W3 - Carico Consolidamento (2x12-15 RPE 5-6)"
                4 -> "W4 - Scarico (Dissipare fatica, RPE 4-5)"
                5 -> "W5 - Carico Progressivo (3x12 RPE 6)"
                6 -> "W6 - Settimana Intermedia (2x12-15 RPE 5-6)"
                7 -> "W7 - Carico Principale (3x10-12 RPE 6-7)"
                else -> "W8 - Scarico e Rivalutazione (1-2x12-15)"
            }
        }
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToLong() / 10.0
    private fun round2(v: Double): Double = (v * 100.0).roundToLong() / 100.0
}
