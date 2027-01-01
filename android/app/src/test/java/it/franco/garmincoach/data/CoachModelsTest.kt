package it.franco.garmincoach.data

import org.junit.Assert.assertEquals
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
                "current": { "score": 82, "level": "HIGH", "recovery_time_hours": 14.0, "sleep_score": 86, "hrv_status": "BALANCED" }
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
}
