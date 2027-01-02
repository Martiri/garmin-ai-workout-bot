package it.franco.garmincoach.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.CoachDashboardState
import it.franco.garmincoach.data.CoachParsers
import it.franco.garmincoach.ui.components.*
import it.franco.garmincoach.ui.theme.*
import kotlin.math.roundToInt

private val TabularStyleStat = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun CoachStatusTab(
    state: CoachDashboardState,
    modifier: Modifier = Modifier
) {
    val profile = state.profile
    val readiness = profile?.trainingReadiness
    val ts = profile?.trainingStatus
    val lf = profile?.loadFocus4w
    val rp = profile?.racePredictions
    val vo2 = profile?.vo2Max
    val lt = profile?.lactateThreshold
    val latestSleepW = remember(state.wellness7d) {
        state.wellness7d.firstOrNull { it.sleepDurationSeconds > 0L || it.sleepScore > 0 } ?: state.wellness7d.firstOrNull()
    }
    val latestHrvW = remember(state.wellness7d) {
        state.wellness7d.firstOrNull { it.hrvRmssd > 0.0 || it.hrvStatus.isNotBlank() || it.hrvWeeklyAvg > 0.0 } ?: state.wellness7d.firstOrNull()
    }
    val latestRhrW = remember(state.wellness7d) {
        state.wellness7d.firstOrNull { it.restingHrBpm > 0L } ?: state.wellness7d.firstOrNull()
    }
    val latestStressW = remember(state.wellness7d) {
        state.wellness7d.firstOrNull { it.avgStress > 0 } ?: state.wellness7d.firstOrNull()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Readiness & Recovery Time (7gg)
        item(key = "stat_readiness") {
            SolidGlassCard(tier = GlassTier.HERO) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val cur = readiness?.current ?: readiness?.morning
                    val score = cur?.score ?: 0
                    val sColor = when {
                        score >= 75 -> Success
                        score >= 50 -> Warning
                        else -> Danger
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            SectionLabel("TRAINING READINESS")
                            Text(
                                text = cur?.level?.ifBlank { "Stato attuale" } ?: "N/D",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = if (score > 0) "$score" else "--",
                            style = TabularStyleStat,
                            color = sColor,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    val sleepSec = latestSleepW?.sleepDurationSeconds ?: 0L
                    val sleepScore = listOf(cur?.sleepScore ?: 0, latestSleepW?.sleepScore ?: 0).firstOrNull { it > 0 } ?: 0
                    val sleepValue = when {
                        sleepSec > 0L -> CoachParsers.formatSleepHoursMinutes(sleepSec)
                        sleepScore > 0 -> "$sleepScore"
                        (cur?.sleepScorePct ?: 0) > 0 -> "${cur!!.sleepScorePct}%"
                        else -> "--"
                    }
                    val sleepSub = if (sleepSec > 0L && sleepScore > 0) "Score $sleepScore" else null

                    val hrvMs = when {
                        (latestHrvW?.hrvRmssd ?: 0.0) > 0.0 -> latestHrvW!!.hrvRmssd.roundToInt()
                        (latestHrvW?.hrvWeeklyAvg ?: 0.0) > 0.0 -> latestHrvW!!.hrvWeeklyAvg.roundToInt()
                        (cur?.hrvWeeklyAvg ?: 0) > 0 -> cur!!.hrvWeeklyAvg
                        else -> 0
                    }
                    val hrvLabel = CoachParsers.formatHrvStatusIt(
                        latestHrvW?.hrvStatus?.ifBlank { cur?.hrvStatus.orEmpty() }.orEmpty()
                    )
                    val hrvValue = when {
                        hrvMs > 0 -> "$hrvMs ms"
                        hrvLabel.isNotBlank() -> hrvLabel
                        (cur?.hrvPct ?: 0) > 0 -> "${cur!!.hrvPct}%"
                        else -> "--"
                    }
                    val hrvSub = if (hrvMs > 0 && hrvLabel.isNotBlank()) hrvLabel else null

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Recupero", if ((cur?.recoveryTimeHours ?: 0f) > 0f) "${cur!!.recoveryTimeHours.roundToInt()} h" else "0 h")
                        MiniStat("Sonno", sleepValue, subtitle = sleepSub)
                        MiniStat("HRV", hrvValue, subtitle = hrvSub)
                    }
                    val rSeries = remember(readiness?.daily7d) {
                        readiness?.daily7d?.reversed()?.map { it.latestScore.toFloat() }?.filter { it > 0f }.orEmpty()
                    }
                    if (rSeries.size >= 2) {
                        MiniTrendSparkline(values = rSeries, color = sColor, height = 42.dp)
                    }
                }
            }
        }

        // 2. Carico & ACWR 28gg + Load Focus 4 sett.
        item(key = "stat_load") {
            SolidGlassCard(tier = GlassTier.STANDARD) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel("CARICO & ACWR (28GG)", modifier = Modifier.weight(1f))
                        if (!ts?.phrase.isNullOrBlank()) {
                            StatusPill(text = ts!!.phrase.replace("_", " "), color = ElectricBlue)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Acute (7g)", if ((ts?.acuteLoad ?: 0) > 0) "${ts!!.acuteLoad}" else "--")
                        MiniStat("Chronic (28g)", if ((ts?.chronicLoad ?: 0) > 0) "${ts!!.chronicLoad}" else "--")
                        MiniStat(
                            "ACWR",
                            if ((ts?.acwr ?: 0f) > 0f) String.format("%.2f", ts!!.acwr) else "--"
                        )
                    }
                    AcwrLoadTrendChart(history = profile?.loadHistory28d.orEmpty(), height = 148.dp)

                    if (lf != null) {
                        Spacer(Modifier.height(4.dp))
                        SectionLabel("LOAD FOCUS (4 SETTIMANE)")
                        HorizontalZoneBars(
                            entries = listOf(
                                ZoneBarEntry(
                                    label = "Aerobico Basso",
                                    value = lf.aerobicLow,
                                    valueText = "${lf.aerobicLow.roundToInt()}",
                                    color = Success,
                                    rangeHint = "${lf.aerobicLowTargetMin}–${lf.aerobicLowTargetMax}",
                                    targetMin = lf.aerobicLowTargetMin.toFloat(),
                                    targetMax = lf.aerobicLowTargetMax.toFloat()
                                ),
                                ZoneBarEntry(
                                    label = "Aerobico Alto",
                                    value = lf.aerobicHigh,
                                    valueText = "${lf.aerobicHigh.roundToInt()}",
                                    color = Warning,
                                    rangeHint = "${lf.aerobicHighTargetMin}–${lf.aerobicHighTargetMax}",
                                    targetMin = lf.aerobicHighTargetMin.toFloat(),
                                    targetMax = lf.aerobicHighTargetMax.toFloat()
                                ),
                                ZoneBarEntry(
                                    label = "Anaerobico",
                                    value = lf.anaerobic,
                                    valueText = "${lf.anaerobic.roundToInt()}",
                                    color = ElectricBlue,
                                    rangeHint = "${lf.anaerobicTargetMin}–${lf.anaerobicTargetMax}",
                                    targetMin = lf.anaerobicTargetMin.toFloat(),
                                    targetMax = lf.anaerobicTargetMax.toFloat()
                                )
                            )
                        )
                    }
                }
            }
        }

        // 3. Race Predictor & Proiezione Gara
        item(key = "stat_race_pred") {
            SolidGlassCard(tier = GlassTier.STANDARD) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionLabel("RACE PREDICTOR")
                    if (rp != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MiniStat("5K", rp.time5k.ifBlank { "--" })
                            MiniStat("10K", rp.time10k.ifBlank { "--" })
                            MiniStat("Mezza", rp.timeHalfMarathon.ifBlank { "--" })
                            MiniStat("Maratona", rp.timeMarathon.ifBlank { "--" })
                        }
                        val goalSec = CoachParsers.paceToSeconds(state.planOverview?.goalTargetPace?.removeSuffix("/km") ?: "6:00") * 10
                        RaceProjectionCardChart(
                            current10kSec = rp.time10kSec,
                            goal10kSec = if (goalSec > 0) goalSec else 3600,
                            delta30dSec = rp.delta30d10kSec,
                            height = 84.dp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val d30 = rp.delta30d10kSec
                            Text(
                                text = "Delta 30g: ${if (d30 <= 0) "" else "+"}${d30}s",
                                style = TabularStyleStat,
                                color = if (d30 <= 0) Success else Warning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val d90 = rp.delta90d10kSec
                            Text(
                                text = "Delta 90g: ${if (d90 <= 0) "" else "+"}${d90}s",
                                style = TabularStyleStat,
                                color = if (d90 <= 0) Success else Warning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Text("Previsioni gara non disponibili.", color = TextSubtle, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // 4. VO2 Max (90gg) & Soglia Anaerobica LT (180gg)
        item(key = "stat_vo2_lt") {
            SolidGlassCard(tier = GlassTier.STANDARD) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionLabel("VO2 MAX & SOGLIA LT")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .solidGlassSurface(16.dp, GlassTier.WELL)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("VO2 Max Corsa", color = TextSubtle, fontSize = 11.sp)
                            Text(
                                text = if ((vo2?.runningPrecise ?: 0f) > 0f) String.format("%.1f", vo2!!.runningPrecise) else "--",
                                style = TabularStyleStat,
                                color = Accent,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val vo2Vals = vo2?.history90d?.map { it.vo2 }.orEmpty()
                            if (vo2Vals.size >= 2) {
                                MiniTrendSparkline(values = vo2Vals, color = Accent, height = 34.dp)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .solidGlassSurface(16.dp, GlassTier.WELL)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Soglia LT", color = TextSubtle, fontSize = 11.sp)
                            Text(
                                text = lt?.paceMinKm?.ifBlank { "--" } ?: "--",
                                style = TabularStyleStat,
                                color = Warning,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if ((lt?.hrBpm ?: 0) > 0) "${lt!!.hrBpm} bpm" else "-- bpm",
                                style = TabularStyleStat,
                                color = TextMuted,
                                fontSize = 11.5.sp
                            )
                            val ltVals = lt?.paceHistory180d?.map { it.numericValue }?.filter { it > 0f }.orEmpty()
                            if (ltVals.size >= 2) {
                                MiniTrendSparkline(values = ltVals, color = Warning, height = 26.dp, invertY = true)
                            }
                        }
                    }
                }
            }
        }

        // 5. Recupero 7gg + Endurance/Hill Score + PR + Scarpe
        item(key = "stat_recovery_profile") {
            SolidGlassCard(tier = GlassTier.STANDARD) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionLabel("RECUPERO 7GG & PROFILO")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val sleepSec7 = latestSleepW?.sleepDurationSeconds ?: 0L
                        val hrvMs7 = when {
                            (latestHrvW?.hrvRmssd ?: 0.0) > 0.0 -> latestHrvW!!.hrvRmssd.roundToInt()
                            (latestHrvW?.hrvWeeklyAvg ?: 0.0) > 0.0 -> latestHrvW!!.hrvWeeklyAvg.roundToInt()
                            else -> 0
                        }
                        MiniStat("Sonno", if (sleepSec7 > 0L) CoachParsers.formatSleepHoursMinutes(sleepSec7) else "--")
                        MiniStat("HRV", if (hrvMs7 > 0) "$hrvMs7 ms" else "--")
                        MiniStat("RHR", if ((latestRhrW?.restingHrBpm ?: 0L) > 0L) "${latestRhrW!!.restingHrBpm} bpm" else "--")
                        MiniStat("Stress", if ((latestStressW?.avgStress ?: 0) > 0) "${latestStressW!!.avgStress}" else "--")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Endurance", profile?.enduranceScore?.current?.takeIf { it > 0 }?.toString() ?: "--")
                        MiniStat("Hill Score", profile?.hillScore?.current?.takeIf { it > 0 }?.toString() ?: "--")
                        MiniStat("Fitness Age", profile?.fitnessAge?.fitnessAge?.takeIf { it > 0 }?.toString() ?: "--")
                    }

                    if (!profile?.gear.isNullOrEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        SectionLabel("ATTREZZATURA (SCARPE)")
                        profile!!.gear.forEach { g ->
                            val maxKm = if (g.maxDistanceKm > 0f) g.maxDistanceKm else 600f
                            val pct = (g.distanceKm / maxKm).coerceIn(0f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(g.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = "${g.distanceKm.roundToInt()} / ${maxKm.roundToInt()} km",
                                        style = TabularStyleStat,
                                        color = if (pct > 0.85f) Warning else TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                BoxWithConstraints(
                                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(PillShape).background(Color.White.copy(alpha = 0.08f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .width(maxWidth * pct)
                                            .clip(PillShape)
                                            .background(if (pct > 0.85f) Warning else Success)
                                    )
                                }
                            }
                        }
                    }

                    if (!profile?.personalRecords.isNullOrEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        SectionLabel("RECORD PERSONALI")
                        profile!!.personalRecords.take(6).forEach { pr ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(pr.record.replace("_", " ").uppercase(), color = TextMuted, fontSize = 12.sp)
                                Text(pr.value, style = TabularStyleStat, color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, subtitle: String? = null) {
    Column {
        Text(label, color = TextSubtle, fontSize = 10.5.sp)
        Text(value, style = TabularStyleStat, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = TextSubtle, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
