package it.franco.garmincoach.data

import it.franco.garmincoach.sync.SyncStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachModelsTest {

    @Test
    fun parseTrainingProfile_readsAllCoreSections() {
        val raw = """
            {
              "device": "Forerunner 265",
              "vo2_max": {
                "running_precise": 48.3,
                "running": 48,
                "history_90d": [{"date": "2026-11-01", "vo2": 47.0}, {"date": "2026-12-20", "vo2": 48.3}]
              },
              "training_status": {
                "phrase": "PRODUCTIVE_2",
                "acute_load": 380,
                "chronic_load": 340,
                "acwr": 1.12,
                "acwr_status": "OPTIMAL"
              },
              "load_focus_4w": {
                "aerobic_low": 610.0,
                "aerobic_low_target": [500, 900],
                "aerobic_high": 420.0,
                "aerobic_high_target": [300, 600],
                "anaerobic": 150.0,
                "anaerobic_target": [100, 300]
              },
              "race_predictions": {
                "5k": "26:40",
                "10k": "58:15",
                "10k_sec": 3495,
                "delta_30d_10k_sec": -45,
                "delta_90d_10k_sec": -120
              },
              "training_readiness": {
                "current": { "score": 82, "level": "HIGH", "recovery_time_hours": 14.0, "sleep_score": 86, "sleep_score_pct": 78, "hrv_status": "BALANCED", "hrv_pct": 95, "hrv_weekly_avg": 38 }
              },
              "hr_zones_by_sport": {
                "RUNNING": { "max_hr": 192, "z1_floor": 115, "z2_floor": 134, "z3_floor": 152, "z4_floor": 168, "z5_floor": 180 }
              },
              "scheduled_calendar": [
                { "date": "2027-01-03", "workout_id": 1001, "name": "Corsa 10K W1 DOM", "sport": "running" }
              ]
            }
        """.trimIndent()

        val p = CoachParsers.parseTrainingProfile(raw)
        assertNotNull(p)
        assertEquals(48.3f, p!!.vo2Max!!.runningPrecise, 0.01f)
        assertEquals(2, p.vo2Max!!.history90d.size)
        assertEquals(380, p.trainingStatus!!.acuteLoad)
        assertEquals(1.12f, p.trainingStatus!!.acwr, 0.01f)
        assertEquals(610f, p.loadFocus4w!!.aerobicLow, 0.1f)
        assertEquals("58:15", p.racePredictions!!.time10k)
        assertEquals(-45, p.racePredictions!!.delta30d10kSec)
        assertEquals(82, p.trainingReadiness!!.current!!.score)
        assertEquals(86, p.trainingReadiness!!.current!!.sleepScore)
        assertEquals(78, p.trainingReadiness!!.current!!.sleepScorePct)
        assertEquals("BALANCED", p.trainingReadiness!!.current!!.hrvStatus)
        assertEquals(95, p.trainingReadiness!!.current!!.hrvPct)
        assertEquals(38, p.trainingReadiness!!.current!!.hrvWeeklyAvg)
        assertEquals(134, p.hrZonesBySport["RUNNING"]!!.z2Floor)
        assertEquals(1, p.scheduledCalendar.size)
    }

    @Test
    fun parseActivityCharts_handlesNullsAndSummaryStats() {
        val raw = """
            {
              "activities": [{
                "activity_id": 777,
                "name": "Lungo Z2",
                "sport": "running",
                "points": 4,
                "summary_stats": {
                  "cardiac_drift_bpm": 5.5,
                  "pace_first_half": "6:22",
                  "pace_second_half": "6:28",
                  "perf_condition": { "start": 2, "min": -1, "max": 2, "end": 0 }
                },
                "series": {
                  "hr": [138, null, 144, 149],
                  "spd": [2.6, 2.62, 2.58, 2.55]
                }
              }]
            }
        """.trimIndent()

        val map = CoachParsers.parseActivityCharts(raw)
        val c = map[777L]
        assertNotNull(c)
        assertEquals(5.5f, c!!.summaryStats.cardiacDriftBpm!!, 0.01f)
        assertEquals(4, c.series["hr"]!!.size)
        assertEquals(null, c.series["hr"]!![1])
        assertEquals(144f, c.series["hr"]!![2]!!, 0.01f)
    }

    @Test
    fun dailyReadinessAdvice_detectsOptimalAndCaution() {
        val optimalProfile = TrainingProfileModel(
            trainingReadiness = TrainingReadinessModel(
                current = ReadinessSnapshot(score = 84, level = "HIGH", recoveryTimeHours = 8f, sleepScore = 88, hrvStatus = "BALANCED")
            ),
            trainingStatus = TrainingStatusModel(acwr = 1.05f)
        )
        val optAdvice = CoachParsers.computeDailyReadinessAdvice(optimalProfile, emptyList())
        assertEquals(AdviceLevel.OPTIMAL, optAdvice.level)
        assertTrue(optAdvice.reason.contains("Readiness 84/100"))

        val cautionProfile = TrainingProfileModel(
            trainingReadiness = TrainingReadinessModel(
                current = ReadinessSnapshot(score = 38, level = "LOW", recoveryTimeHours = 42f, sleepScore = 54, hrvStatus = "LOW")
            ),
            trainingStatus = TrainingStatusModel(acwr = 1.48f)
        )
        val cauAdvice = CoachParsers.computeDailyReadinessAdvice(cautionProfile, emptyList())
        assertEquals(AdviceLevel.CAUTION, cauAdvice.level)
        assertTrue(cauAdvice.reason.contains("ACWR"))
    }

    @Test
    fun enduranceDistance_excludesSkiSkateAndStrengthFromTotals() {
        fun act(id: Long, sport: String, name: String, distM: Double) = CompletedActivityItem(
            activityId = id, name = name, sportType = sport, startLocal = "2026-12-26T10:00:00",
            date = "2026-12-26", durationSeconds = 1800, distanceMeters = distM,
            calories = 300.0, avgHr = 140, maxHr = 170, aerobicTe = 2.0, anaerobicTe = 0.0, trainingLoad = 40.0
        )

        val run = act(1L, "running", "Corsa Z2", 8000.0)
        val bike = act(2L, "cycling", "Uscita Bici", 12000.0)
        val ski = act(3L, "resort_skiing", "Arabba/Marmolada Sci", 65000.0)
        val snowboard = act(4L, "snowboarding", "Snowboard", 22000.0)
        val inline = act(5L, "inline_skating", "Inline Skate", 10000.0)
        val skate = act(6L, "skateboarding", "Skate session", 3000.0)
        val gym = act(7L, "strength_training", "Seduta A", 0.0)

        assertTrue(CoachParsers.countsForEnduranceDistance(run))
        assertTrue(CoachParsers.countsForEnduranceDistance(bike))
        assertFalse(CoachParsers.countsForEnduranceDistance(ski))
        assertFalse(CoachParsers.countsForEnduranceDistance(snowboard))
        assertFalse(CoachParsers.countsForEnduranceDistance(inline))
        assertFalse(CoachParsers.countsForEnduranceDistance(skate))
        assertFalse(CoachParsers.countsForEnduranceDistance(gym))

        val all = listOf(run, bike, ski, snowboard, inline, skate, gym)
        assertEquals(20.0, CoachParsers.computeSummaryDistanceKm(all, "TUTTI"), 0.01)
        assertEquals(100.0, CoachParsers.computeSummaryDistanceKm(listOf(ski, snowboard, inline, skate), "ALTRO"), 0.01)
    }

    @Test
    fun sleepAndHrvFormatting_handlesValidAndMissingValues() {
        assertEquals("--", CoachParsers.formatSleepHoursMinutes(0L))
        assertEquals("7h 45m", CoachParsers.formatSleepHoursMinutes(27900L))
        assertEquals("8h", CoachParsers.formatSleepHoursMinutes(28800L))
        assertEquals("Bilanciata", CoachParsers.formatHrvStatusIt("BALANCED"))
        assertEquals("Sbilanciata", CoachParsers.formatHrvStatusIt("UNBALANCED"))
        assertEquals("Ottima", CoachParsers.formatHrvStatusIt("VERY_GOOD"))
        assertEquals("", CoachParsers.formatHrvStatusIt(""))
    }

    @Test
    fun syncStateStore_normalizesLegacyVolpeAndPlanConstraints() {
        assertEquals("PALESTRA", SyncStateStore.normalizeActivePlan("VOLPE"))
        assertEquals("PALESTRA", SyncStateStore.normalizeActivePlan(""))
        assertEquals("VOLPE_2", SyncStateStore.normalizeActivePlan("volpe_2"))
        assertEquals("CORSA_10K", SyncStateStore.normalizeActivePlan("CORSA_10K"))
        assertEquals(8, SyncStateStore.maxWeekForPlan("PALESTRA"))
        assertEquals(8, SyncStateStore.maxWeekForPlan("VOLPE_2"))
        assertEquals(13, SyncStateStore.maxWeekForPlan("CORSA_10K"))
        assertEquals("DOM", SyncStateStore.normalizeSedutaForPlan("CORSA_10K", 2, "ALL"))
        assertEquals("MAR", SyncStateStore.normalizeSedutaForPlan("CORSA_10K", 1, "MAR"))
        assertEquals("ALL", SyncStateStore.normalizeSedutaForPlan("PALESTRA", 3, "INVALID"))
        assertEquals("A", SyncStateStore.normalizeSedutaForPlan("VOLPE_2", 4, "A"))
    }
}
