package it.franco.garmincoach.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import it.franco.garmincoach.data.*
import it.franco.garmincoach.ui.components.SolidGlassBackground
import it.franco.garmincoach.ui.theme.AmbientEmeraldGlow
import it.franco.garmincoach.ui.theme.GarminCoachTheme

private fun sampleCoachState(): CoachDashboardState {
    val hrZones = mapOf(
        "RUNNING" to HrZoneFloors(
            sport = "RUNNING", maxHr = 192, restingHr = 52, lthr = 171,
            z1Floor = 115, z2Floor = 135, z3Floor = 152, z4Floor = 167, z5Floor = 180
        )
    )
    val profile = TrainingProfileModel(
        device = "Forerunner 265",
        vo2Max = Vo2MaxModel(
            runningPrecise = 48.6f, running = 49, date = "2027-01-01",
            history90d = listOf(
                Vo2Point("2026-10-10", 46.8f), Vo2Point("2026-10-28", 47.1f),
                Vo2Point("2026-11-12", 47.6f), Vo2Point("2026-11-29", 47.9f),
                Vo2Point("2026-12-15", 48.3f), Vo2Point("2027-01-01", 48.6f)
            )
        ),
        trainingStatus = TrainingStatusModel(
            date = "2027-01-01", phrase = "PRODUCTIVE_2",
            acuteLoad = 365, chronicLoad = 328, optimalMin = 262f, optimalMax = 426f,
            acwr = 1.11f, acwrStatus = "OPTIMAL"
        ),
        loadFocus4w = LoadFocus4wModel(
            aerobicLow = 680f, aerobicLowTargetMin = 520, aerobicLowTargetMax = 920,
            aerobicHigh = 410f, aerobicHighTargetMin = 300, aerobicHighTargetMax = 620,
            anaerobic = 140f, anaerobicTargetMin = 100, anaerobicTargetMax = 280
        ),
        loadHistory28d = List(14) { idx ->
            val chronic = 300 + idx * 2
            val acute = 290 + ((idx * 17) % 85)
            LoadHistoryPoint(
                date = "2026-12-${(18 + idx).coerceAtMost(31)}",
                acute = acute, chronic = chronic,
                minOpt = chronic * 0.8f, maxOpt = chronic * 1.3f,
                acwr = acute.toFloat() / chronic.toFloat()
            )
        },
        lactateThreshold = LactateThresholdModel(
            hrBpm = 171, paceMinKm = "5:24", powerW = 285, updatedDate = "2026-12-26",
            paceHistory180d = listOf(
                LtHistoryPoint("2026-08-01", "5:42", 342f),
                LtHistoryPoint("2026-09-15", "5:36", 336f),
                LtHistoryPoint("2026-11-01", "5:30", 330f),
                LtHistoryPoint("2026-12-26", "5:24", 324f)
            )
        ),
        trainingReadiness = TrainingReadinessModel(
            current = ReadinessSnapshot(
                score = 81, level = "HIGH", recoveryTimeHours = 12f,
                sleepScore = 84, hrvStatus = "BALANCED", acuteLoad = 365
            ),
            daily7d = listOf(
                ReadinessDailyPoint("2027-01-01", 81, 81, "HIGH", 12f, 365),
                ReadinessDailyPoint("2026-12-31", 72, 74, "MODERATE", 18f, 355),
                ReadinessDailyPoint("2026-12-30", 64, 68, "MODERATE", 24f, 380),
                ReadinessDailyPoint("2026-12-29", 78, 79, "HIGH", 14f, 340),
                ReadinessDailyPoint("2026-12-28", 85, 86, "PRIME", 6f, 320),
                ReadinessDailyPoint("2026-12-27", 70, 72, "MODERATE", 20f, 330),
                ReadinessDailyPoint("2026-12-26", 76, 78, "HIGH", 15f, 315)
            )
        ),
        hrZonesBySport = hrZones,
        racePredictions = RacePredictionsModel(
            date = "2027-01-01",
            time5k = "26:52", time10k = "57:40", time10kSec = 3460,
            timeHalfMarathon = "2:08:15", timeMarathon = "4:34:20",
            delta30d10kSec = -52, delta90d10kSec = -138
        ),
        enduranceScore = ScoreModel(current = 5420, avg30d = 5310, max30d = 5500),
        hillScore = ScoreModel(current = 42, avg30d = 39, max30d = 45),
        fitnessAge = FitnessAgeModel(fitnessAge = 20, chronologicalAge = 21, achievableFitnessAge = 19),
        personalRecords = listOf(
            PersonalRecordItem("5k_run", "running", "26:12", "2026-11-20"),
            PersonalRecordItem("10k_run", "running", "58:04", "2026-12-10"),
            PersonalRecordItem("longest_run", "running", "12.4 km", "2026-12-22")
        ),
        gear = listOf(
            GearItemModel("Saucony Ride 17", "SHOES", 248f, 650f, 38),
            GearItemModel("Nike Pegasus 41", "SHOES", 560f, 650f, 84)
        )
    )

    val runAct = CompletedActivityItem(
        activityId = 9001L,
        name = "Corsa 10K · Lungo Z2",
        sportType = "running",
        startLocal = "2026-12-30T08:15:00",
        date = "2026-12-30",
        durationSeconds = 3042,
        distanceMeters = 8050.0,
        calories = 512.0,
        avgHr = 147,
        maxHr = 166,
        aerobicTe = 3.4,
        anaerobicTe = 0.2,
        trainingLoad = 78.0,
        dynamics = ActivityDynamicsModel(
            avgPace = "6:18",
            gapPace = "6:12",
            cadenceSpm = 171f,
            strideLengthCm = 94f,
            groundContactTimeMs = 264f,
            verticalOscillationCm = 8.4f,
            verticalRatioPct = 8.9f,
            avgPowerW = 238,
            normPowerW = 244,
            elevationGainM = 64,
            elevationLossM = 62,
            executionScore = 88,
            rpe = 5,
            workoutFeel = "STRONG",
            trainingEffectLabel = "AEROBIC_BASE",
            avgRespiration = 32.4f,
            sweatLossMl = 620,
            hrZoneMinutes = mapOf("z1" to 4.2f, "z2" to 38.5f, "z3" to 6.8f, "z4" to 1.2f),
            hrZoneBounds = mapOf("z1" to 115, "z2" to 135, "z3" to 152, "z4" to 167, "z5" to 180),
            weather = ActivityWeatherModel(tempC = 9f, humidityPct = 64, windKmh = 11f),
            gearNames = listOf("Saucony Ride 17")
        ),
        laps = (1..8).map { km ->
            ActivityLapItem(
                lapIndex = km,
                distanceMeters = 1000f,
                durationSec = 370f + ((km * 7) % 18),
                pace = "6:${String.format("%02d", 10 + ((km * 7) % 18))}",
                speedMps = 2.65f - (km % 3) * 0.04f,
                avgHr = 138 + km * 2,
                cadence = 169 + (km % 4)
            )
        }
    )

    val gymAct = CompletedActivityItem(
        activityId = 9002L,
        name = "Palestra · Seduta B (W4)",
        sportType = "strength_training",
        startLocal = "2026-12-28T17:30:00",
        date = "2026-12-28",
        durationSeconds = 3120,
        distanceMeters = 0.0,
        calories = 285.0,
        avgHr = 112,
        maxHr = 148,
        aerobicTe = 1.1,
        anaerobicTe = 0.8,
        trainingLoad = 32.0,
        strengthSets = listOf(
            StrengthSetItem("Rematore Manubrio", 3, 30, 24f, 720f),
            StrengthSetItem("Lat Machine", 3, 36, 55f, 1980f),
            StrengthSetItem("Curl Bilanciere", 3, 30, 25f, 750f)
        )
    )

    val charts = mapOf(
        9001L to ActivityChartModel(
            activityId = 9001L,
            date = "2026-12-30",
            name = "Corsa 10K · Lungo Z2",
            sport = "running",
            points = 30,
            summaryStats = ChartSummaryStats(
                perfStart = 2, perfMin = -1, perfMax = 3, perfEnd = 1,
                hrFirstHalfAvg = 144, hrSecondHalfAvg = 150, cardiacDriftBpm = 6.0f,
                paceFirstHalf = "6:15", paceSecondHalf = "6:21"
            ),
            series = mapOf(
                "hr" to List(30) { i -> 128f + i * 0.9f + ((i * 5) % 7) },
                "spd" to List(30) { i -> 2.58f + ((i * 3) % 5) * 0.04f - i * 0.002f },
                "cad" to List(30) { i -> 168f + ((i * 2) % 6) },
                "elev" to List(30) { i -> 42f + kotlin.math.sin(i / 4.0).toFloat() * 14f },
                "pwr" to List(30) { i -> 228f + ((i * 7) % 24) }
            )
        )
    )

    val plan = PlanOverviewModel(
        primaryPlan = "CORSA_10K",
        goalTitle = "10K Primavera",
        goalTargetTime = "1:00:00",
        goalTargetPace = "6:00/km",
        plans = listOf(
            PlanSpecModel(
                plan = "CORSA_10K", title = "Corsa 10K", totalWeeks = 13,
                weeks = listOf(
                    PlanWeekModel(
                        week = 4, phase = "M1 BASE", label = "W4 - Base", short = "50' Z2", isDeload = false,
                        sessions = listOf(
                            PlannedSessionModel(
                                plan = "CORSA_10K", week = 4, seduta = "DOM", dayOfWeek = "SUN",
                                sportType = "running", title = "Lungo 10K W4 · Domenica",
                                summary = "50' Z2 rigorosa + 4×60m allunghi fluidi", estDurationMin = 62,
                                stepBlocks = listOf(
                                    StepBlockModel("warmup", 8, 0.35f, "Risc"),
                                    StepBlockModel("interval", 44, 0.65f, "Z2"),
                                    StepBlockModel("interval", 4, 0.88f, "Allunghi"),
                                    StepBlockModel("cooldown", 6, 0.25f, "Defat")
                                )
                            )
                        )
                    )
                )
            ),
            PlanSpecModel(
                plan = "PALESTRA", title = "Palestra Forza", totalWeeks = 8,
                weeks = listOf(
                    PlanWeekModel(
                        week = 4, phase = "SCARICO", label = "W4 - Scarico", short = "2×10 RPE 5", isDeload = true,
                        sessions = listOf(
                            PlannedSessionModel(
                                plan = "PALESTRA", week = 4, seduta = "A", dayOfWeek = "MON",
                                sportType = "strength_training", title = "Seduta A · Spinta/Lower (W4)",
                                summary = "2×10–12 | RPE 5 (scarico)", estDurationMin = 48,
                                stepBlocks = listOf(
                                    StepBlockModel("warmup", 8, 0.35f, "Mobilità"),
                                    StepBlockModel("interval", 22, 0.62f, "Forza"),
                                    StepBlockModel("recovery", 8, 0.30f, "Rec"),
                                    StepBlockModel("cooldown", 5, 0.25f, "Defat")
                                )
                            )
                        )
                    )
                )
            ),
            PlanSpecModel(
                plan = "VOLPE_2", title = "Team Volpe 2", totalWeeks = 8,
                weeks = listOf(
                    PlanWeekModel(
                        week = 4, phase = "SCARICO", label = "W4 - Scarico", short = "Traino + Sprint", isDeload = true,
                        sessions = listOf(
                            PlannedSessionModel(
                                plan = "VOLPE_2", week = 4, seduta = "A", dayOfWeek = "TUE",
                                sportType = "strength_training", title = "Team Volpe 2 · A (W4)",
                                summary = "3×15m traino + 3×30m sprint libero", estDurationMin = 42,
                                stepBlocks = listOf(
                                    StepBlockModel("warmup", 12, 0.35f, "Risc"),
                                    StepBlockModel("interval", 18, 0.88f, "Traino"),
                                    StepBlockModel("recovery", 6, 0.30f, "Rec"),
                                    StepBlockModel("cooldown", 6, 0.25f, "Defat")
                                )
                            )
                        )
                    )
                )
            )
        )
    )

    val wellness = listOf(
        GarminApiClient.DailyWellnessData(
            date = "2027-01-01", sleepScore = 84, sleepDurationSeconds = 27900L,
            sleepStartEpoch = 0L, sleepEndEpoch = 0L, deepSleepSeconds = 5400L,
            lightSleepSeconds = 16200L, remSleepSeconds = 6300L, awakeSeconds = 900L,
            avgRespiration = 14.5, hrvRmssd = 64.0, hrvStatus = "BALANCED",
            restingHrBpm = 52L, vo2Max = 48.6, steps = 8420L,
            activeCalories = 420.0, distanceMeters = 6500.0, avgStress = 26
        )
    )

    return CoachDashboardState(
        profile = profile,
        activities = listOf(runAct, gymAct),
        chartsByActivityId = charts,
        wellness7d = wellness,
        planOverview = plan,
        lastUpdatedEpochMs = System.currentTimeMillis(),
        hasCacheLoaded = true
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun CoachPlanTabPreview() {
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            CoachPlanTab(
                state = sampleCoachState(),
                planWeeks = mapOf("CORSA_10K" to 4, "PALESTRA" to 4, "VOLPE_2" to 4),
                activePlanWeek = 4,
                onRescheduleWorkout = { _, _ -> },
                onAdaptWithAi = {},
                onOpenActivity = {}
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun CoachActivitiesTabPreview() {
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            CoachActivitiesTab(
                state = sampleCoachState(),
                onOpenActivity = {}
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun ActivityDetailOverviewPreview() {
    val s = sampleCoachState()
    val act = s.activities.first()
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            ActivityDetailScreen(
                activity = act,
                chart = s.chartsByActivityId[act.activityId],
                profileHrZones = s.profile?.hrZonesBySport?.get("RUNNING"),
                onBack = {},
                initialSubTab = 0
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun ActivityDetailChartsPreview() {
    val s = sampleCoachState()
    val act = s.activities.first()
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            ActivityDetailScreen(
                activity = act,
                chart = s.chartsByActivityId[act.activityId],
                profileHrZones = s.profile?.hrZonesBySport?.get("RUNNING"),
                onBack = {},
                initialSubTab = 1
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun ActivityDetailLapsMetricsPreview() {
    val s = sampleCoachState()
    val act = s.activities.first()
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            Box(Modifier.fillMaxSize()) {
                ActivityDetailScreen(
                    activity = act,
                    chart = s.chartsByActivityId[act.activityId],
                    profileHrZones = s.profile?.hrZonesBySport?.get("RUNNING"),
                    onBack = {},
                    initialSubTab = 2
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun ActivityDetailMetricsPreview() {
    val s = sampleCoachState()
    val act = s.activities.first()
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            ActivityDetailScreen(
                activity = act,
                chart = s.chartsByActivityId[act.activityId],
                profileHrZones = s.profile?.hrZonesBySport?.get("RUNNING"),
                onBack = {},
                initialSubTab = 3
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF09090B, widthDp = 412, heightDp = 915)
@Composable
fun CoachStatusTabPreview() {
    GarminCoachTheme {
        SolidGlassBackground(accentColor = AmbientEmeraldGlow) {
            CoachStatusTab(state = sampleCoachState())
        }
    }
}
