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
    val latestW = state.wellness7d.firstOrNull()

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
                    val cur = readiness?.current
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Recupero", if ((cur?.recoveryTimeHours ?: 0f) > 0f) "${cur!!.recoveryTimeHours.roundToInt()} h" else "0 h")
                        MiniStat("Sonno", if ((cur?.sleepScore ?: 0) > 0) "${cur!!.sleepScore}" else "--")
                        MiniStat("HRV", cur?.hrvStatus?.ifBlank { "--" } ?: "--")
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
                        val sleepH = (latestW?.sleepDurationSeconds ?: 0L) / 3600f
                        MiniStat("Sonno", if (sleepH > 0f) String.format("%.1f h", sleepH) else "--")
                        MiniStat("HRV", if ((latestW?.hrvRmssd ?: 0.0) > 0) "${latestW!!.hrvRmssd.roundToInt()} ms" else "--")
                        MiniStat("RHR", if ((latestW?.restingHrBpm ?: 0L) > 0) "${latestW!!.restingHrBpm} bpm" else "--")
                        MiniStat("Stress", if ((latestW?.avgStress ?: 0) > 0) "${latestW!!.avgStress}" else "--")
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
private fun MiniStat(label: String, value: String) {
    Column {
        Text(label, color = TextSubtle, fontSize = 10.5.sp)
        Text(value, style = TabularStyleStat, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
    }
}
