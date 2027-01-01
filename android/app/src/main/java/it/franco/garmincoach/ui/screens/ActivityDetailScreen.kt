package it.franco.garmincoach.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.*
import it.franco.garmincoach.ui.components.*
import it.franco.garmincoach.ui.theme.*
import kotlin.math.roundToInt

private val TabularDetail = TextStyle(fontFeatureSettings = "tnum")

private data class ChannelSpec(
    val key: String,
    val label: String,
    val unit: String,
    val color: Color,
    val invertY: Boolean = false,
    val isPace: Boolean = false
)

private val AllChartChannels = listOf(
    ChannelSpec("spd", "Passo", "/km", ElectricBlue, invertY = true, isPace = true),
    ChannelSpec("gap", "GAP", "/km", Accent, invertY = true, isPace = true),
    ChannelSpec("hr", "FC", "bpm", Danger),
    ChannelSpec("cad", "Cadenza", "spm", Warning),
    ChannelSpec("pwr", "Potenza", "W", Color(0xFFA855F7)),
    ChannelSpec("elev", "Quota", "m", Success),
    ChannelSpec("gct", "GCT", "ms", Warning),
    ChannelSpec("vo", "Osc. Vert.", "cm", Accent),
    ChannelSpec("vr", "Rapp. Vert.", "%", Warning),
    ChannelSpec("stride", "Falcata", "cm", Success),
    ChannelSpec("stamina", "Stamina", "%", Success),
    ChannelSpec("perf", "Perf. Cond.", "", Accent),
    ChannelSpec("resp", "Respiro", "brpm", Accent),
    ChannelSpec("bb", "Body Battery", "%", Success),
    ChannelSpec("temp", "Temp", "°C", Warning)
)

@Composable
fun ActivityDetailScreen(
    activity: CompletedActivityItem,
    chart: ActivityChartModel?,
    profileHrZones: HrZoneFloors?,
    onBack: () -> Unit,
    initialSubTab: Int = 0,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    val tabs = remember { listOf("Riepilogo", "Grafici", "Lap", "Metriche") }

    val availableChannels = remember(chart) {
        if (chart == null) emptyList()
        else AllChartChannels.filter { spec ->
            (chart.series[spec.key]?.filterNotNull()?.size ?: 0) >= 2
        }
    }

    var primaryChannelKey by remember(availableChannels) {
        mutableStateOf(availableChannels.firstOrNull()?.key ?: "hr")
    }
    var overlayChannelKey by remember(availableChannels) {
        mutableStateOf(availableChannels.getOrNull(1)?.key ?: "")
    }

    val hrZoneFloorsList = remember(profileHrZones, activity.dynamics.hrZoneBounds) {
        val fromBounds = (1..5).mapNotNull { activity.dynamics.hrZoneBounds["z$it"] }
        when {
            fromBounds.size == 5 -> fromBounds
            profileHrZones != null && profileHrZones.z1Floor > 0 -> profileHrZones.floorList()
            else -> null
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Indietro",
                onClick = onBack,
                size = 38.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activity.name,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = activity.startLocal.take(16).replace("T", " "),
                    style = TabularDetail,
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        // 4-tab pill switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(PillShape)
                .background(Color.White.copy(alpha = 0.05f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(PillShape)
                        .background(if (selected) Accent.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { subTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) Accent else TextMuted,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when (subTab) {
            0 -> DetailOverviewTab(activity, chart)
            1 -> DetailChartsTab(
                activity = activity,
                chart = chart,
                availableChannels = availableChannels,
                primaryKey = primaryChannelKey,
                overlayKey = overlayChannelKey,
                hrZoneFloors = hrZoneFloorsList,
                onSelectPrimary = { primaryChannelKey = it },
                onSelectOverlay = { overlayChannelKey = it }
            )
            2 -> DetailLapsTab(activity)
            3 -> DetailMetricsTab(activity)
        }
    }
}

@Composable
private fun DetailOverviewTab(activity: CompletedActivityItem, chart: ActivityChartModel?) {
    val dyn = activity.dynamics
    val isGym = activity.sportType.contains("strength", true) || activity.sportType.contains("fitness", true)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SolidGlassCard(tier = GlassTier.HERO) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (isGym) "Durata" else "Distanza",
                                color = TextSubtle,
                                fontSize = 12.sp
                            )
                            Text(
                                text = if (isGym) {
                                    CoachParsers.formatDuration(activity.durationSeconds)
                                } else {
                                    String.format("%.2f km", activity.distanceMeters / 1000.0)
                                },
                                style = TabularDetail,
                                color = TextPrimary,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        dyn.executionScore?.let { score ->
                            val c = if (score >= 67) Success else if (score >= 34) Warning else Danger
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Execution Score", color = TextSubtle, fontSize = 11.sp)
                                Text("$score%", style = TabularDetail, color = c, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DetailKpi("Tempo", CoachParsers.formatDuration(activity.durationSeconds))
                        DetailKpi("Passo", dyn.avgPace.ifBlank { "--" } + "/km")
                        DetailKpi("FC media", if (activity.avgHr > 0) "${activity.avgHr} bpm" else "--")
                        DetailKpi("FC max", if (activity.maxHr > 0) "${activity.maxHr} bpm" else "--")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DetailKpi("Calorie", "${activity.calories.roundToInt()} kcal")
                        DetailKpi("Dislivello +", "${dyn.elevationGainM} m")
                        DetailKpi("Carico", if (activity.trainingLoad > 0) "${activity.trainingLoad.roundToInt()}" else "--")
                        DetailKpi("GAP", dyn.gapPace.ifBlank { "--" })
                    }
                }
            }
        }

        // Training Effect & Effort
        item {
            SolidGlassCard(tier = GlassTier.STANDARD) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionLabel("EFFETTO ALLENANTE & PERCEZIONE")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DetailKpi("TE Aerobico", String.format("%.1f", activity.aerobicTe), Accent)
                        DetailKpi("TE Anaerobico", String.format("%.1f", activity.anaerobicTe), Warning)
                        DetailKpi("RPE", dyn.rpe?.toString() ?: "--")
                        DetailKpi("Sensazione", dyn.workoutFeel.ifBlank { "--" })
                    }
                    if (dyn.trainingEffectLabel.isNotBlank()) {
                        StatusPill(text = dyn.trainingEffectLabel.replace("_", " "), color = Success)
                    }
                }
            }
        }

        // Drift & Perf Condition (from chart summary_stats)
        chart?.summaryStats?.let { stats ->
            if (stats.cardiacDriftBpm != null || stats.perfStart != null) {
                item {
                    SolidGlassCard(tier = GlassTier.STANDARD) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SectionLabel("DERIVA & PERFORMANCE")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                DetailKpi(
                                    "Deriva FC",
                                    stats.cardiacDriftBpm?.let { "${if (it >= 0) "+" else ""}${String.format("%.1f", it)} bpm" } ?: "--",
                                    if ((stats.cardiacDriftBpm ?: 0f) > 8f) Warning else Success
                                )
                                DetailKpi("1ª metà", stats.paceFirstHalf.ifBlank { "--" })
                                DetailKpi("2ª metà", stats.paceSecondHalf.ifBlank { "--" })
                                DetailKpi(
                                    "Perf. Cond.",
                                    stats.perfStart?.let { "$it → ${stats.perfEnd ?: it}" } ?: "--"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Weather & Gear
        if (dyn.weather != null || dyn.gearNames.isNotEmpty()) {
            item {
                SolidGlassCard(tier = GlassTier.WELL) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dyn.weather?.let { w ->
                            Text(
                                text = "Meteo: ${w.tempC?.roundToInt() ?: "--"}°C · Umidità ${w.humidityPct ?: "--"}% · Vento ${w.windKmh?.roundToInt() ?: "--"} km/h",
                                style = TabularDetail,
                                color = TextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                        if (dyn.gearNames.isNotEmpty()) {
                            Text(
                                text = "Attrezzatura: ${dyn.gearNames.joinToString(", ")}",
                                color = TextPrimary,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailChartsTab(
    activity: CompletedActivityItem,
    chart: ActivityChartModel?,
    availableChannels: List<ChannelSpec>,
    primaryKey: String,
    overlayKey: String,
    hrZoneFloors: List<Int>?,
    onSelectPrimary: (String) -> Unit,
    onSelectOverlay: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (chart != null && availableChannels.isNotEmpty()) {
            val pSpec = availableChannels.firstOrNull { it.key == primaryKey } ?: availableChannels.first()
            val sSpec = availableChannels.firstOrNull { it.key == overlayKey && it.key != pSpec.key }

            // 1. Overlay Dual-Metric Interactive Chart
            item(key = "overlay_chart") {
                SolidGlassCard(tier = GlassTier.HERO) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SectionLabel("CONFRONTO OVERLAY (TOUCH SCRUB)")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(availableChannels, key = { "p_${it.key}" }) { spec ->
                                GlassPillChip(
                                    label = spec.label,
                                    selected = spec.key == pSpec.key,
                                    accentColor = spec.color,
                                    onClick = { onSelectPrimary(spec.key) }
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item(key = "ov_none") {
                                GlassPillChip(
                                    label = "+ Nessun overlay",
                                    selected = sSpec == null,
                                    accentColor = TextMuted,
                                    onClick = { onSelectOverlay("") }
                                )
                            }
                            items(availableChannels.filter { it.key != pSpec.key }, key = { "s_${it.key}" }) { spec ->
                                GlassPillChip(
                                    label = "+ ${spec.label}",
                                    selected = spec.key == sSpec?.key,
                                    accentColor = spec.color,
                                    onClick = { onSelectOverlay(spec.key) }
                                )
                            }
                        }

                        InteractiveTimeSeriesChart(
                            primaryValues = chart.series[pSpec.key].orEmpty(),
                            primaryLabel = pSpec.label,
                            primaryColor = pSpec.color,
                            primaryUnit = pSpec.unit,
                            invertPrimaryY = pSpec.invertY,
                            secondaryValues = sSpec?.let { chart.series[it.key] },
                            secondaryLabel = sSpec?.label,
                            secondaryColor = sSpec?.color ?: Danger,
                            secondaryUnit = sSpec?.unit.orEmpty(),
                            invertSecondaryY = sSpec?.invertY ?: false,
                            hrZoneFloors = if (pSpec.key == "hr") hrZoneFloors else null,
                            primaryFormatter = { v -> if (pSpec.isPace) CoachParsers.formatSpeedAsPace(v) else formatVal(v, pSpec.key) },
                            secondaryFormatter = { v -> if (sSpec?.isPace == true) CoachParsers.formatSpeedAsPace(v) else formatVal(v, sSpec?.key.orEmpty()) },
                            chartHeight = 200.dp
                        )
                    }
                }
            }

            // 2. HR Zones breakdown
            if (activity.dynamics.hrZoneMinutes.isNotEmpty()) {
                item(key = "hr_zones_bars") {
                    val zColors = listOf(Color(0xFF71717A), ElectricBlue, Success, Warning, Danger)
                    val entries = (1..5).mapNotNull { z ->
                        val minVal = activity.dynamics.hrZoneMinutes["z$z"] ?: return@mapNotNull null
                        val floor = activity.dynamics.hrZoneBounds["z$z"]
                        ZoneBarEntry(
                            label = "Z$z",
                            value = minVal,
                            valueText = "${String.format("%.1f", minVal)} min",
                            color = zColors[z - 1],
                            rangeHint = if (floor != null && floor > 0) "≥$floor bpm" else ""
                        )
                    }
                    SolidGlassCard(tier = GlassTier.STANDARD) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SectionLabel("TEMPO IN ZONA FC")
                            HorizontalZoneBars(entries = entries)
                        }
                    }
                }
            }

            // 3. Dedicated charts for all available channels
            items(availableChannels, key = { "single_${it.key}" }) { spec ->
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        InteractiveTimeSeriesChart(
                            primaryValues = chart.series[spec.key].orEmpty(),
                            primaryLabel = spec.label,
                            primaryColor = spec.color,
                            primaryUnit = spec.unit,
                            invertPrimaryY = spec.invertY,
                            hrZoneFloors = if (spec.key == "hr") hrZoneFloors else null,
                            primaryFormatter = { v -> if (spec.isPace) CoachParsers.formatSpeedAsPace(v) else formatVal(v, spec.key) },
                            chartHeight = 132.dp
                        )
                    }
                }
            }
        } else {
            item(key = "no_charts") {
                SolidGlassCard(tier = GlassTier.WELL) {
                    Text(
                        text = "Grafici temporali non disponibili per questa attività (es. palestra o attività senza traccia).",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailLapsTab(activity: CompletedActivityItem) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activity.laps.isEmpty()) {
            item {
                SolidGlassCard(tier = GlassTier.WELL) {
                    Text(
                        text = "Nessun lap registrato per questa attività.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            val fastestIdx = activity.laps
                .filter { it.speedMps > 0f }
                .maxByOrNull { it.speedMps }?.lapIndex ?: -1

            item {
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("#", color = TextSubtle, fontSize = 11.sp, modifier = Modifier.width(28.dp))
                            Text("Dist.", color = TextSubtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("Tempo", color = TextSubtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("Passo", color = TextSubtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("FC", color = TextSubtle, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                        }
                        activity.laps.forEach { lap ->
                            val isFast = lap.lapIndex == fastestIdx
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isFast) Success.copy(alpha = 0.08f) else Color.Transparent)
                                    .padding(vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${lap.lapIndex}",
                                    style = TabularDetail,
                                    color = if (isFast) Success else TextMuted,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(28.dp)
                                )
                                Text(
                                    String.format("%.2f", lap.distanceMeters / 1000f),
                                    style = TabularDetail,
                                    color = TextPrimary,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    CoachParsers.formatDuration(lap.durationSec.roundToInt()),
                                    style = TabularDetail,
                                    color = TextPrimary,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    lap.pace.ifBlank { "--" },
                                    style = TabularDetail,
                                    color = if (isFast) Success else Accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    if (lap.avgHr > 0) "${lap.avgHr}" else "--",
                                    style = TabularDetail,
                                    color = TextMuted,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.width(44.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetricsTab(activity: CompletedActivityItem) {
    val dyn = activity.dynamics
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (dyn.cadenceSpm > 0f || dyn.groundContactTimeMs > 0f || dyn.verticalOscillationCm > 0f) {
            item {
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SectionLabel("DINAMICHE DI CORSA (PERCENTILI)")
                        if (dyn.cadenceSpm > 0f) {
                            RunningDynamicsGauge(
                                label = "Cadenza",
                                valueText = "${dyn.cadenceSpm.roundToInt()} spm",
                                percentile = ((dyn.cadenceSpm - 150f) / 35f).coerceIn(0.05f, 0.95f)
                            )
                        }
                        if (dyn.groundContactTimeMs > 0f) {
                            RunningDynamicsGauge(
                                label = "Tempo Contatto Suolo",
                                valueText = "${dyn.groundContactTimeMs.roundToInt()} ms",
                                percentile = ((300f - dyn.groundContactTimeMs) / 90f).coerceIn(0.05f, 0.95f)
                            )
                        }
                        if (dyn.verticalOscillationCm > 0f) {
                            RunningDynamicsGauge(
                                label = "Oscillazione Verticale",
                                valueText = String.format("%.1f cm", dyn.verticalOscillationCm),
                                percentile = ((12f - dyn.verticalOscillationCm) / 5.5f).coerceIn(0.05f, 0.95f)
                            )
                        }
                        if (dyn.verticalRatioPct > 0f) {
                            RunningDynamicsGauge(
                                label = "Rapporto Verticale",
                                valueText = String.format("%.1f%%", dyn.verticalRatioPct),
                                percentile = ((12f - dyn.verticalRatioPct) / 6f).coerceIn(0.05f, 0.95f)
                            )
                        }
                        if (dyn.strideLengthCm > 0f) {
                            RunningDynamicsGauge(
                                label = "Lunghezza Falcata",
                                valueText = "${dyn.strideLengthCm.roundToInt()} cm",
                                percentile = ((dyn.strideLengthCm - 75f) / 45f).coerceIn(0.05f, 0.95f)
                            )
                        }
                    }
                }
            }
        }

        if (activity.strengthSets.isNotEmpty()) {
            item {
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SectionLabel("SERIE & VOLUMI PALESTRA")
                        activity.strengthSets.forEach { s ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(s.exerciseName, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text(
                                    "${s.sets}×${s.reps} · ${s.weightKg.roundToInt()}kg",
                                    style = TabularDetail,
                                    color = Accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            SolidGlassCard(tier = GlassTier.WELL) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionLabel("POTENZA & FISIOLOGIA")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DetailKpi("Pot. Media", if (dyn.avgPowerW > 0) "${dyn.avgPowerW} W" else "--")
                        DetailKpi("NP", if (dyn.normPowerW > 0) "${dyn.normPowerW} W" else "--")
                        DetailKpi("Respiro", if (dyn.avgRespiration > 0f) String.format("%.1f", dyn.avgRespiration) else "--")
                        DetailKpi("Sudore", if (dyn.sweatLossMl > 0) "${dyn.sweatLossMl} ml" else "--")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailKpi(label: String, value: String, color: Color = TextPrimary) {
    Column {
        Text(label, color = TextSubtle, fontSize = 10.5.sp)
        Text(value, style = TabularDetail, color = color, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatVal(v: Float, key: String): String = when (key) {
    "hr", "cad", "pwr", "gct", "stride", "stamina", "perf", "bb", "resp" -> "${v.roundToInt()}"
    else -> String.format("%.1f", v)
}
