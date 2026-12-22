package it.franco.garmincoach.sync

import it.franco.garmincoach.data.GarminApiClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class BriefingAggregatorTest {

    @Test
    fun `merges garmin primary with health connect fallback and keeps compact json`() {
        val garminDayToday = GarminApiClient.DailyWellnessData(
            date = "2026-11-22",
            sleepScore = 84,
            sleepDurationSeconds = 27000L, // 7.5h
            sleepStartEpoch = 1L,
            sleepEndEpoch = 2L,
            deepSleepSeconds = 5400L,
            lightSleepSeconds = 16200L,
            remSleepSeconds = 5400L,
            awakeSeconds = 300L,
            avgRespiration = 14.3,
            hrvRmssd = 0.0, // mancante su Garmin -> fallback su HC
            hrvStatus = "BALANCED",
            restingHrBpm = 49L,
            vo2Max = 0.0,
            steps = 9200L,
            activeCalories = 540.0,
            distanceMeters = 7100.0,
            bodyBatteryHigh = 91,
            bodyBatteryLow = 32,
            bodyBatteryCurrent = 77,
            avgStress = 23,
            maxStress = 64,
            sleepLevels = listOf(GarminApiClient.SleepLevelItem("deep", 1L, 2L)),
            heartRateSamples = listOf(GarminApiClient.HeartRateSample(1L, 52))
        )

        val hcToday = HealthConnectReader.DailyHealthConnectRecovery(
            date = "2026-11-22",
            sleepDurationSeconds = 25200L, // Garmin vince su sleepDurationSeconds
            hrvRmssdMs = 62.4, // HC colma HRV mancante
            restingHrBpm = 51L
        )
        val hcYesterday = HealthConnectReader.DailyHealthConnectRecovery(
            date = "2026-11-21",
            sleepDurationSeconds = 28800L, // 8.0h solo HC
            hrvRmssdMs = 58.0,
            restingHrBpm = 50L
        )

        val workouts = listOf(
            GarminApiClient.WorkoutItemModel(10L, "Seduta A W3 Forza", "strength_training", "2026-11-20T10:00:00"),
            GarminApiClient.WorkoutItemModel(11L, "Volpe W3 4x400m", "running", "2026-11-20T10:05:00")
        )
        val activities = listOf(
            GarminApiClient.RecentActivityModel(
                activityId = 501L,
                name = "Seduta A W3",
                sportType = "strength_training",
                startLocal = "2026-11-21 18:15:00",
                date = "2026-11-21",
                durationSeconds = 3600,
                distanceMeters = 0.0,
                calories = 420.0,
                avgHr = 124,
                maxHr = 156,
                aerobicTe = 2.4,
                anaerobicTe = 0.8,
                trainingLoad = 51.0
            )
        )

        val jsonStr = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_AUTO_0600,
                generatedAt = ZonedDateTime.of(2026, 11, 22, 6, 0, 5, 0, ZoneId.of("Europe/Rome")),
                wellnessDays = listOf(garminDayToday),
                wellnessOk = true,
                healthConnectResult = HealthConnectReader.HealthConnectReadResult(
                    status = "ok",
                    dailyByDate = mapOf("2026-11-22" to hcToday, "2026-11-21" to hcYesterday)
                ),
                recentActivities = activities,
                activitiesOk = true,
                plannedWorkouts = workouts,
                workoutsOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("PALESTRA", 3, "ALL", "2026-11-18T09:00:00+01:00")
            )
        )

        assertFalse(jsonStr.contains("sleep_levels"))
        assertFalse(jsonStr.contains("heart_rate_samples"))
        assertFalse(jsonStr.contains("strength_weights"))

        val root = JSONObject(jsonStr)
        assertEquals(1, root.getInt("schema_version"))
        assertEquals("AUTO_0600", root.getString("trigger"))

        val weekly = root.getJSONObject("weekly_plan_state")
        assertEquals("PALESTRA", weekly.getString("active_plan"))
        assertEquals(3, weekly.getInt("active_week"))
        assertEquals("W3", weekly.getJSONArray("inferred_weeks_from_garmin").getString(0))
        assertEquals(2, weekly.getJSONArray("planned_workouts").length())

        val recovery = root.getJSONObject("recovery_7d")
        val daily = recovery.getJSONArray("daily")
        assertEquals(2, daily.length())

        val todayObj = daily.getJSONObject(0)
        assertEquals("2026-11-22", todayObj.getString("date"))
        assertEquals("garmin+hc", todayObj.getString("source"))
        assertEquals(7.5, todayObj.getDouble("sleep_hours"), 0.01)
        assertEquals(62.4, todayObj.getDouble("hrv_rmssd_ms"), 0.01)
        assertEquals(49L, todayObj.getLong("resting_hr_bpm"))
        assertEquals(91, todayObj.getInt("body_battery_high"))

        val yestObj = daily.getJSONObject(1)
        assertEquals("2026-11-21", yestObj.getString("date"))
        assertEquals("health_connect", yestObj.getString("source"))
        assertEquals(8.0, yestObj.getDouble("sleep_hours"), 0.01)

        val avg = recovery.getJSONObject("averages")
        assertEquals(7.75, avg.getDouble("sleep_hours"), 0.01)
        assertEquals(60.2, avg.getDouble("hrv_rmssd_ms"), 0.01)

        val acts = root.getJSONArray("recent_activities_7d")
        assertEquals(1, acts.length())
        assertEquals(60.0, acts.getJSONObject(0).getDouble("duration_min"), 0.01)
    }

    @Test
    fun `reconciles active_week from garmin workouts when local store defaulted to week 1`() {
        val workouts = listOf(
            GarminApiClient.WorkoutItemModel(21L, "Coach Lunedì A (W3)", "strength_training", "2026-11-21T10:00:00"),
            GarminApiClient.WorkoutItemModel(22L, "Corsa e traino Volpe (W3)", "running", "2026-11-21T10:05:00")
        )

        val jsonStr = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_MANUAL,
                generatedAt = ZonedDateTime.of(2026, 11, 22, 18, 0, 0, 0, ZoneId.of("Europe/Rome")),
                plannedWorkouts = workouts,
                workoutsOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("PALESTRA", 1, "ALL", "")
            )
        )

        val root = JSONObject(jsonStr)
        val weekly = root.getJSONObject("weekly_plan_state")
        assertEquals(3, weekly.getInt("active_week"))
        assertEquals("W3 - Carico Consolidamento (2x12-15 RPE 5-6)", weekly.getString("week_label"))
    }

    @Test
    fun `includes sport dynamics and strength sets in recent activities`() {
        val runActivity = GarminApiClient.RecentActivityModel(
            activityId = 701L,
            name = "Corsa Z2",
            sportType = "running",
            startLocal = "2026-11-24 07:30:00",
            date = "2026-11-24",
            durationSeconds = 2400,
            distanceMeters = 6000.0,
            calories = 380.0,
            avgHr = 148,
            maxHr = 165,
            aerobicTe = 3.1,
            anaerobicTe = 0.2,
            trainingLoad = 68.0,
            dynamicsJson = """{"avg_cadence_spm":168.5,"stamina_start_pct":100.0,"stamina_end_pct":74.0,"hr_zones_min":{"z2":30.0}}"""
        )
        val strengthActivity = GarminApiClient.RecentActivityModel(
            activityId = 702L,
            name = "Seduta C W3",
            sportType = "strength_training",
            startLocal = "2026-11-23 20:05:00",
            date = "2026-11-23",
            durationSeconds = 1800,
            distanceMeters = 0.0,
            calories = 210.0,
            avgHr = 130,
            maxHr = 162,
            aerobicTe = 1.5,
            anaerobicTe = 0.1,
            trainingLoad = 18.0,
            dynamicsJson = """{"total_sets":6,"total_reps":50}""",
            strengthSetsJson = """[{"exercise":"LEG_CURL","category":"LEG_CURL","sets":2,"total_reps":23,"max_weight_kg":20.0,"volume_kg":460.0}]"""
        )

        val jsonStr = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_MANUAL,
                generatedAt = ZonedDateTime.of(2026, 11, 24, 9, 0, 0, 0, ZoneId.of("Europe/Rome")),
                recentActivities = listOf(runActivity, strengthActivity),
                activitiesOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("PALESTRA", 3, "ALL", "")
            )
        )

        val root = JSONObject(jsonStr)
        val acts = root.getJSONArray("recent_activities_7d")
        assertEquals(2, acts.length())
        assertEquals(168.5, acts.getJSONObject(0).getJSONObject("dynamics").getDouble("avg_cadence_spm"), 0.01)
        assertEquals(74.0, acts.getJSONObject(0).getJSONObject("dynamics").getDouble("stamina_end_pct"), 0.01)
        assertEquals(20.0, acts.getJSONObject(1).getJSONArray("strength_sets").getJSONObject(0).getDouble("max_weight_kg"), 0.01)
    }

    @Test
    fun `supports CORSA_10K plan with two-digit weeks W10 and W13`() {
        val workoutsW10 = listOf(
            GarminApiClient.WorkoutItemModel(802L, "Domenica - Lungo 10K (W10)", "running", "2027-03-01T08:05:00")
        )
        val jsonW10 = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_MANUAL,
                generatedAt = ZonedDateTime.of(2027, 3, 2, 6, 0, 0, 0, ZoneId.of("Europe/Rome")),
                plannedWorkouts = workoutsW10,
                workoutsOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("CORSA_10K", 1, "DOM", "")
            )
        )
        val weekly10 = JSONObject(jsonW10).getJSONObject("weekly_plan_state")
        assertEquals("CORSA_10K", weekly10.getString("active_plan"))
        assertEquals(10, weekly10.getInt("active_week"))
        assertEquals("DOM", weekly10.getString("active_seduta"))
        assertEquals("W10", weekly10.getJSONArray("inferred_weeks_from_garmin").getString(0))
        assertEquals("W10 - Spec 10K (Dom 35' Z2+2x10' @6:15-6:25)", weekly10.getString("week_label"))

        val workoutsW13 = listOf(
            GarminApiClient.WorkoutItemModel(803L, "Domenica - Lungo 10K (W13)", "running", "2027-03-22T08:00:00")
        )
        val jsonW13 = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_AUTO_0600,
                generatedAt = ZonedDateTime.of(2027, 3, 23, 6, 0, 0, 0, ZoneId.of("Europe/Rome")),
                plannedWorkouts = workoutsW13,
                workoutsOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("CORSA_10K", 13, "ALL", "2027-03-22T08:05:00+01:00")
            )
        )
        val weekly13 = JSONObject(jsonW13).getJSONObject("weekly_plan_state")
        assertEquals("CORSA_10K", weekly13.getString("active_plan"))
        assertEquals(13, weekly13.getInt("active_week"))
        assertEquals("ALL", weekly13.getString("active_seduta"))
        assertEquals("W13", weekly13.getJSONArray("inferred_weeks_from_garmin").getString(0))
        assertEquals("W13 - Test / Checkpoint 10K (Dom 10 km @6:10-6:25)", weekly13.getString("week_label"))

        assertEquals(
            "W1 - Base Aerobica (Mar 35'+4x60m | Dom 40' Z2 | Volpe 1 W9)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 1)
        )
        assertEquals(
            "W2 - Base Aerobica (Dom 45' Z2 | Volpe 2 W1)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 2)
        )
        assertEquals(
            "W5 - Scarico 1 + CP1 (Dom 40' Z2 | Volpe 2 W4)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 5)
        )
        assertEquals(
            "W7 - Vol/Econ (Dom 50' Z2+10' Z3 | Volpe 2 W6)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 7)
        )
        assertEquals(
            "W8 - Volume Controllato (Dom 60' Z2 | Volpe 2 W7)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 8)
        )
        assertEquals(
            "W9 - Scarico 2 + CP2 (Dom 45' Z2 | Volpe 2 W8)",
            BriefingAggregator.describeWeekLabel("CORSA_10K", 9)
        )
    }

    @Test
    fun `supports VOLPE_2 plan inference, seduta preservation and week labels`() {
        val workoutsW2 = listOf(
            GarminApiClient.WorkoutItemModel(901L, "Martedì - Volpe 2 Seduta A (W2)", "strength_training", "2027-01-18T08:00:00"),
            GarminApiClient.WorkoutItemModel(902L, "Giovedì - Volpe 2 Seduta B (W2)", "running", "2027-01-18T08:05:00")
        )
        val jsonW2 = BriefingAggregator.buildBriefingJson(
            BriefingAggregator.BriefingInput(
                trigger = DriveSyncScheduler.TRIGGER_MANUAL,
                generatedAt = ZonedDateTime.of(2027, 1, 19, 6, 0, 0, 0, ZoneId.of("Europe/Rome")),
                plannedWorkouts = workoutsW2,
                workoutsOk = true,
                weeklyPlanState = SyncStateStore.WeeklyPlanState("PALESTRA", 1, "ALL", "")
            )
        )
        val weekly2 = JSONObject(jsonW2).getJSONObject("weekly_plan_state")
        assertEquals("VOLPE_2", weekly2.getString("active_plan"))
        assertEquals(2, weekly2.getInt("active_week"))
        assertEquals("ALL", weekly2.getString("active_seduta"))
        assertEquals("W2", weekly2.getJSONArray("inferred_weeks_from_garmin").getString(0))
        assertEquals(
            "W2 - SCARICO (A: Traino 3x15m + Sprint 3x30m | B: 2x200+4x150m)",
            weekly2.getString("week_label")
        )

        assertEquals(
            "W1 - CARICO (A: Salita 3x4x50m | B: 4x200+4x150m)",
            BriefingAggregator.describeWeekLabel("VOLPE_2", 1)
        )
        assertEquals(
            "W7 - CARICO (A: Salita 4x5x50m | B: 5x200+5x150m)",
            BriefingAggregator.describeWeekLabel("VOLPE_2", 7)
        )
        assertEquals(
            "W8 - SCARICO finale (A: Traino 2x15m + Sprint 2x30m | B: 3x200+4x150m)",
            BriefingAggregator.describeWeekLabel("VOLPE_2", 8)
        )
    }
}
