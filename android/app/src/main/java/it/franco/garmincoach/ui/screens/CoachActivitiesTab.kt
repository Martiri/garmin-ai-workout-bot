package it.franco.garmincoach.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.CoachDashboardState
import it.franco.garmincoach.data.CoachParsers
import it.franco.garmincoach.data.CompletedActivityItem
import it.franco.garmincoach.ui.components.*
import it.franco.garmincoach.ui.theme.*
import kotlin.math.roundToInt

private val TabularStyleAct = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun CoachActivitiesTab(
    state: CoachDashboardState,
    onOpenActivity: (CompletedActivityItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf("TUTTI") } // TUTTI | CORSA | BICI | PALESTRA | ALTRO

    val filtered = remember(state.activities, selectedFilter) {
        when (selectedFilter) {
            "CORSA" -> state.activities.filter { CoachParsers.isRunningSport(it.sportType) }
            "BICI" -> state.activities.filter { CoachParsers.isCyclingSport(it.sportType) }
            "PALESTRA" -> state.activities.filter { CoachParsers.isStrengthSport(it.sportType) }
            "ALTRO" -> state.activities.filter {
                !CoachParsers.isRunningSport(it.sportType) &&
                    !CoachParsers.isCyclingSport(it.sportType) &&
                    !CoachParsers.isStrengthSport(it.sportType)
            }
            else -> state.activities
        }
    }

    val totalKm = remember(filtered, selectedFilter) {
        CoachParsers.computeSummaryDistanceKm(filtered, selectedFilter)
    }
    val excludedDistanceKm = remember(filtered, selectedFilter) {
        if (selectedFilter == "TUTTI") {
            filtered
                .filter { !CoachParsers.countsForEnduranceDistance(it) && it.distanceMeters > 0.0 }
                .sumOf { it.distanceMeters } / 1000.0
        } else {
            0.0
        }
    }
    val totalSec = remember(filtered) { filtered.sumOf { it.durationSeconds } }
    val totalLoad = remember(filtered) { filtered.sumOf { it.trainingLoad } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Summary KPI card
        item(key = "volume_summary") {
            SolidGlassCard(tier = GlassTier.HERO) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionLabel("RIEPILOGO ATTIVITÀ")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SummaryKpi("Sedute", "${filtered.size}", TextPrimary)
                        SummaryKpi(
                            "Distanza",
                            if (selectedFilter == "PALESTRA" && totalKm == 0.0) "--" else String.format("%.1f km", totalKm),
                            Success
                        )
                        SummaryKpi("Tempo", CoachParsers.formatDuration(totalSec), Accent)
                        SummaryKpi("Carico", "${totalLoad.roundToInt()}", ElectricBlue)
                    }
                    if (selectedFilter == "TUTTI" && excludedDistanceKm >= 0.5) {
                        Text(
                            text = String.format(
                                "Km calcolati solo su corsa e bici (esclusi %.1f km di altri sport)",
                                excludedDistanceKm
                            ),
                            style = TabularStyleAct,
                            color = TextSubtle,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 2. Filter chips
        item(key = "activity_filters") {
            val filters = remember {
                listOf(
                    "TUTTI" to "Tutti",
                    "CORSA" to "Corsa",
                    "BICI" to "Bici",
                    "PALESTRA" to "Palestra",
                    "ALTRO" to "Altro"
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters, key = { it.first }) { (key, label) ->
                    GlassPillChip(
                        label = label,
                        selected = selectedFilter == key,
                        accentColor = Accent,
                        onClick = { selectedFilter = key }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty_activities") {
                SolidGlassCard(tier = GlassTier.WELL) {
                    Text(
                        text = "Nessuna attività trovata per questo filtro.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(filtered, key = { it.activityId }) { act ->
                val isRun = CoachParsers.isRunningSport(act.sportType)
                val isBike = CoachParsers.isCyclingSport(act.sportType)
                val isGym = CoachParsers.isStrengthSport(act.sportType)
                val isSki = act.sportType.contains("ski", true) || act.sportType.contains("snowboard", true)
                val isSkate = act.sportType.contains("skate", true)
                val accent = when {
                    isRun -> Success
                    isBike -> Accent
                    isGym -> ElectricBlue
                    else -> Warning
                }
                val icon = when {
                    isRun -> Icons.AutoMirrored.Rounded.DirectionsRun
                    isBike -> Icons.AutoMirrored.Rounded.DirectionsBike
                    isGym -> Icons.Rounded.FitnessCenter
                    isSki -> Icons.Rounded.DownhillSkiing
                    isSkate -> Icons.Rounded.Skateboarding
                    else -> Icons.Rounded.Sports
                }

                SolidGlassCard(
                    tier = GlassTier.STANDARD,
                    modifier = Modifier.clickable { onOpenActivity(act) }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquircleIconBadge(icon = icon, tint = accent, size = 40.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = act.name,
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = act.startLocal.take(16).replace("T", " "),
                                    style = TabularStyleAct,
                                    color = TextSubtle,
                                    fontSize = 11.5.sp
                                )
                            }
                            act.dynamics.executionScore?.let { score ->
                                val scoreColor = when {
                                    score >= 67 -> Success
                                    score >= 34 -> Warning
                                    else -> Danger
                                }
                                StatusPill(text = "$score%", color = scoreColor)
                            } ?: Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = TextSubtle,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (isRun) {
                                ActMetric("Distanza", String.format("%.2f km", act.distanceMeters / 1000.0))
                                ActMetric("Passo", act.dynamics.avgPace.ifBlank { "--" } + "/km")
                            } else if (isGym) {
                                val vol = act.strengthSets.sumOf { it.volumeKg.toDouble() }.roundToInt()
                                ActMetric("Durata", CoachParsers.formatDuration(act.durationSeconds))
                                ActMetric("Volume", if (vol > 0) "$vol kg" else "${act.strengthSets.size} es.")
                            } else {
                                ActMetric("Distanza", String.format("%.1f km", act.distanceMeters / 1000.0))
                                ActMetric("Durata", CoachParsers.formatDuration(act.durationSeconds))
                            }
                            ActMetric("FC media", if (act.avgHr > 0) "${act.avgHr} bpm" else "--")
                            ActMetric("Carico", if (act.trainingLoad > 0) "${act.trainingLoad.roundToInt()}" else "--")
                        }

                        if (act.aerobicTe > 0 || act.anaerobicTe > 0 || act.dynamics.weather?.tempC != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (act.aerobicTe > 0) {
                                    Text(
                                        text = "TE Aer ${String.format("%.1f", act.aerobicTe)}",
                                        style = TabularStyleAct,
                                        color = Accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (act.anaerobicTe > 0) {
                                    Text(
                                        text = "Anaer ${String.format("%.1f", act.anaerobicTe)}",
                                        style = TabularStyleAct,
                                        color = Warning,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                act.dynamics.weather?.tempC?.let { temp ->
                                    Text(
                                        text = "${temp.roundToInt()}°C",
                                        style = TabularStyleAct,
                                        color = TextSubtle,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryKpi(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, color = TextSubtle, fontSize = 11.sp)
        Text(value, style = TabularStyleAct, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ActMetric(label: String, value: String) {
    Column {
        Text(label, color = TextSubtle, fontSize = 10.5.sp)
        Text(value, style = TabularStyleAct, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
