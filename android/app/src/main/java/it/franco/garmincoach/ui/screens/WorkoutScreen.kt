package it.franco.garmincoach.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.sync.BriefingAggregator
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.components.BannerKind
import it.franco.garmincoach.ui.components.BannerState
import it.franco.garmincoach.ui.components.DockClearance
import it.franco.garmincoach.ui.components.GlassIconBadge
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.SkeletonBox
import it.franco.garmincoach.ui.components.SoftCardShape
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SoftInnerShape
import it.franco.garmincoach.ui.components.SolidGlassCard
import it.franco.garmincoach.ui.components.StatusBanner
import it.franco.garmincoach.ui.components.WorkoutListSkeleton
import it.franco.garmincoach.ui.components.softPressScale
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutScreen(
    garminClient: GarminApiClient,
    cachedWorkouts: List<GarminApiClient.WorkoutItemModel> = emptyList(),
    hasLoadedInitial: Boolean = false,
    onWorkoutsLoaded: ((List<GarminApiClient.WorkoutItemModel>) -> Unit)? = null,
    onEditWithAi: ((workoutName: String, workoutId: Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val syncStore = remember { SyncStateStore(context) }
    val initialPlanState = remember { syncStore.getWeeklyPlanState() }

    val coroutineScope = rememberCoroutineScope()
    var workouts by remember(cachedWorkouts) { mutableStateOf(cachedWorkouts) }
    var isLoading by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<BannerState?>(null) }
    var selectedWeek by remember { mutableIntStateOf(initialPlanState.week) }
    var selectedPlan by remember { mutableStateOf(initialPlanState.plan) } // PALESTRA, VOLPE, VOLPE_2 o CORSA_10K
    var selectedSeduta by remember { mutableStateOf(initialPlanState.seduta) } // ALL, A, B, C, MAR, DOM
    var isApplyingWeek by remember { mutableStateOf(false) }

    val maxWeekForPlan = when (selectedPlan) {
        "PALESTRA", "VOLPE_2" -> 8
        "VOLPE" -> 9
        else -> 13
    }

    LaunchedEffect(selectedPlan, selectedWeek, selectedSeduta) {
        val clampedWeek = selectedWeek.coerceIn(1, maxWeekForPlan)
        if (clampedWeek != selectedWeek) {
            selectedWeek = clampedWeek
        }
        val normalizedSeduta = when (selectedPlan) {
            "PALESTRA" -> if (selectedSeduta in setOf("ALL", "A", "B", "C", "CYCLETTE")) selectedSeduta else "ALL"
            "VOLPE_2" -> if (selectedSeduta in setOf("ALL", "A", "B")) selectedSeduta else "ALL"
            "CORSA_10K" -> if (clampedWeek == 1) {
                if (selectedSeduta in setOf("ALL", "MAR", "DOM")) selectedSeduta else "ALL"
            } else {
                "DOM"
            }
            else -> "VOLPE"
        }
        if (normalizedSeduta != selectedSeduta) {
            selectedSeduta = normalizedSeduta
        }
        syncStore.saveWeeklyPlanSelection(selectedPlan, clampedWeek, normalizedSeduta)
    }

    var workoutToDelete by remember { mutableStateOf<GarminApiClient.WorkoutItemModel?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    var selectedDetailWorkout by remember { mutableStateOf<GarminApiClient.WorkoutDetailModel?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    val weekRegex = remember { Regex("""\bW(1[0-3]|[1-9])\b""", RegexOption.IGNORE_CASE) }

    fun refreshWorkouts(showBannerOnSuccess: Boolean = true) {
        isLoading = true
        coroutineScope.launch {
            val res = garminClient.getWorkouts()
            if (res.isSuccess) {
                val loaded = res.getOrThrow()
                workouts = loaded
                onWorkoutsLoaded?.invoke(loaded)
                val inferredWeeks = loaded
                    .mapNotNull { weekRegex.find(it.workoutName)?.groupValues?.getOrNull(1)?.toIntOrNull() }
                    .distinct()
                if (inferredWeeks.size == 1 && inferredWeeks.first() != selectedWeek) {
                    selectedWeek = inferredWeeks.first()
                }
                if (showBannerOnSuccess) {
                    statusBanner = BannerState("Aggiornato da Garmin Connect", BannerKind.SUCCESS)
                }
            } else {
                statusBanner = BannerState(
                    res.exceptionOrNull()?.localizedMessage ?: "Errore connessione",
                    BannerKind.WARNING
                )
            }
            isLoading = false
        }
    }

    LaunchedEffect(hasLoadedInitial) {
        if (!hasLoadedInitial) {
            refreshWorkouts(showBannerOnSuccess = false)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(BgBase),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "I Tuoi Allenamenti",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Sincronizzati con Garmin Connect",
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GlassIconBadge(
                    icon = Icons.Default.Refresh,
                    contentDescription = "Aggiorna",
                    tint = Accent,
                    onClick = { refreshWorkouts(showBannerOnSuccess = true) }
                )
            }
        }

        statusBanner?.let { banner ->
            item(key = "banner", contentType = "banner") {
                StatusBanner(banner = banner)
            }
        }

        // Selettore Rapido Settimane
        item(key = "week_selector", contentType = "week_selector") {
            SolidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CalendarToday,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Cambio Rapido Settimana",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedPlan == "PALESTRA",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedPlan = "PALESTRA"
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.FitnessCenter,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    "Palestra (W1-W8)",
                                    style = TabularTextStyle,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgGlassPill,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Primary,
                                selectedLabelColor = OnPrimary,
                                selectedLeadingIconColor = OnPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "PALESTRA",
                                borderColor = BorderGlass,
                                selectedBorderColor = Accent.copy(alpha = 0.4f)
                            )
                        )
                        FilterChip(
                            selected = selectedPlan == "VOLPE",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedPlan = "VOLPE"
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DirectionsRun,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    "Volpe 1 (W1-W9)",
                                    style = TabularTextStyle,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgGlassPill,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Primary,
                                selectedLabelColor = OnPrimary,
                                selectedLeadingIconColor = OnPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "VOLPE",
                                borderColor = BorderGlass,
                                selectedBorderColor = Accent.copy(alpha = 0.4f)
                            )
                        )
                        FilterChip(
                            selected = selectedPlan == "VOLPE_2",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedPlan = "VOLPE_2"
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    "Volpe 2 (W1-W8)",
                                    style = TabularTextStyle,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgGlassPill,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Primary,
                                selectedLabelColor = OnPrimary,
                                selectedLeadingIconColor = OnPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "VOLPE_2",
                                borderColor = BorderGlass,
                                selectedBorderColor = Accent.copy(alpha = 0.4f)
                            )
                        )
                        FilterChip(
                            selected = selectedPlan == "CORSA_10K",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedPlan = "CORSA_10K"
                            },
                            shape = PillShape,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Timer,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    "Corsa 10K (W1-W13)",
                                    style = TabularTextStyle,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgGlassPill,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Primary,
                                selectedLabelColor = OnPrimary,
                                selectedLeadingIconColor = OnPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "CORSA_10K",
                                borderColor = BorderGlass,
                                selectedBorderColor = Accent.copy(alpha = 0.4f)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    val displayWeek = selectedWeek.coerceIn(1, maxWeekForPlan)
                    val weekInfoText = BriefingAggregator.describeWeekLabel(selectedPlan, displayWeek)

                    Text(
                        text = weekInfoText,
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularTextStyle
                    )

                    Slider(
                        value = displayWeek.toFloat(),
                        onValueChange = { selectedWeek = it.toInt() },
                        valueRange = 1f..maxWeekForPlan.toFloat(),
                        steps = maxWeekForPlan - 2,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Primary,
                            inactiveTrackColor = BgElevated
                        )
                    )

                    if (selectedPlan == "PALESTRA" || selectedPlan == "VOLPE_2" || (selectedPlan == "CORSA_10K" && displayWeek == 1)) {
                        Text(
                            text = "Seduta:",
                            color = TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val sedute = when (selectedPlan) {
                                "PALESTRA" -> listOf(
                                    "ALL" to "Tutte (A+B+C)",
                                    "A" to "Lun A",
                                    "B" to "Mer B",
                                    "C" to "Ven C",
                                    "CYCLETTE" to "Cyclette Z2"
                                )
                                "VOLPE_2" -> listOf(
                                    "ALL" to "Tutte (A+B)",
                                    "A" to if (displayWeek % 2 == 1) "Mar A (Salita)" else "Mar A (Traino+Sprint)",
                                    "B" to "Gio B (200/150m)"
                                )
                                else -> listOf(
                                    "ALL" to "Tutte (Mar+Dom)",
                                    "MAR" to "Mar (40-50')",
                                    "DOM" to "Dom Lungo"
                                )
                            }
                            sedute.forEach { (code, label) ->
                                val isSel = selectedSeduta == code
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedSeduta = code
                                    },
                                    shape = PillShape,
                                    label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = BgGlassPill,
                                        labelColor = TextMuted,
                                        selectedContainerColor = Primary.copy(alpha = 0.28f),
                                        selectedLabelColor = Accent
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSel,
                                        borderColor = BorderGlass,
                                        selectedBorderColor = Accent.copy(alpha = 0.5f)
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    } else if (selectedPlan == "CORSA_10K" && displayWeek >= 2) {
                        Text(
                            text = "Da W2: 1 corsa/sett (Domenica) — Mar/Gio riservati a Volpe 2 (W2–W9)",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    val applyInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            if (!isApplyingWeek) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isApplyingWeek = true
                                statusBanner = BannerState(
                                    "Caricamento W$displayWeek su Garmin Connect in corso...",
                                    BannerKind.INFO
                                )
                                coroutineScope.launch {
                                    val sedutaArg = when (selectedPlan) {
                                        "VOLPE" -> "VOLPE"
                                        "CORSA_10K" -> if (displayWeek >= 2) "DOM" else selectedSeduta
                                        else -> selectedSeduta
                                    }
                                    val res = garminClient.applyPlanWeek(
                                        plan = selectedPlan,
                                        week = displayWeek,
                                        seduta = sedutaArg
                                    )
                                    if (res.isSuccess) {
                                        val info = res.getOrThrow()
                                        statusBanner = BannerState(info.message, BannerKind.SUCCESS)
                                        syncStore.markWeeklyPlanAppliedNow(
                                            plan = selectedPlan,
                                            week = displayWeek,
                                            seduta = sedutaArg,
                                            isoTimestamp = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                                        )
                                        refreshWorkouts(showBannerOnSuccess = false)
                                    } else {
                                        statusBanner = BannerState(
                                            res.exceptionOrNull()?.localizedMessage ?: "Connessione fallita",
                                            BannerKind.ERROR
                                        )
                                    }
                                    isApplyingWeek = false
                                }
                            }
                        },
                        interactionSource = applyInteraction,
                        enabled = !isApplyingWeek,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Primary,
                            disabledContainerColor = Primary.copy(alpha = 0.45f)
                        ),
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .softPressScale(applyInteraction)
                    ) {
                        if (isApplyingWeek) {
                            CircularProgressIndicator(
                                color = OnPrimary,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Invio in corso a Garmin...",
                                color = OnPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(Icons.Default.Upload, contentDescription = null, tint = OnPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            val btnLabel = when (selectedPlan) {
                                "PALESTRA" -> when (selectedSeduta) {
                                    "ALL" -> "Carica Tutte e 3 le Sedute W$displayWeek"
                                    "CYCLETTE" -> "Carica Cyclette Z2 W$displayWeek"
                                    else -> "Carica Seduta $selectedSeduta W$displayWeek"
                                }
                                "VOLPE_2" -> when (selectedSeduta) {
                                    "A" -> "Carica Volpe 2 Martedì A W$displayWeek"
                                    "B" -> "Carica Volpe 2 Giovedì B W$displayWeek"
                                    else -> "Carica Volpe 2 W$displayWeek (A+B)"
                                }
                                "CORSA_10K" -> when {
                                    displayWeek >= 2 || selectedSeduta == "DOM" -> "Carica Lungo Domenica W$displayWeek"
                                    selectedSeduta == "MAR" -> "Carica Corsa Martedì W$displayWeek"
                                    else -> "Carica Corsa 10K W$displayWeek (Mar+Dom)"
                                }
                                else -> "Carica Tabella Volpe W$displayWeek"
                            }
                            Text(
                                text = btnLabel,
                                color = OnPrimary,
                                fontWeight = FontWeight.SemiBold,
                                style = TabularTextStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Lista Allenamenti su Garmin
        item(key = "section_title", contentType = "section_title") {
            Text(
                text = "Schede Attive su Garmin Connect",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (isLoading && workouts.isEmpty()) {
            item(key = "skeleton", contentType = "skeleton") {
                WorkoutListSkeleton(count = 3)
            }
        } else if (workouts.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Surface(
                    color = BgSurface,
                    shape = SoftCardShape,
                    border = BorderStroke(1.dp, BorderGlass),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Icon(
                            Icons.Default.FitnessCenter,
                            contentDescription = null,
                            tint = TextSubtle,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Nessun allenamento trovato su Garmin Connect.",
                            color = TextMuted,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { refreshWorkouts(showBannerOnSuccess = true) },
                            shape = PillShape,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text("Ricarica da Garmin", color = Accent, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            items(
                items = workouts,
                key = { it.workoutId },
                contentType = { "workout_card" }
            ) { item ->
                val cardInteraction = remember { MutableInteractionSource() }
                SolidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .softPressScale(cardInteraction, pressedScale = 0.99f)
                        .clickable(interactionSource = cardInteraction, indication = null) {
                            isLoadingDetail = true
                            coroutineScope.launch {
                                val res = garminClient.getWorkoutDetail(item.workoutId)
                                if (res.isSuccess) {
                                    selectedDetailWorkout = res.getOrThrow()
                                } else {
                                    statusBanner = BannerState(
                                        "Errore lettura dettagli: ${res.exceptionOrNull()?.localizedMessage}",
                                        BannerKind.ERROR
                                    )
                                }
                                isLoadingDetail = false
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sportIcon = when {
                                    item.sportType.contains("run", ignoreCase = true) -> Icons.Default.DirectionsRun
                                    item.sportType.contains("cycl", ignoreCase = true) -> Icons.Default.PedalBike
                                    else -> Icons.Default.FitnessCenter
                                }
                                Surface(
                                    color = BgGlassPill,
                                    shape = SoftInnerShape,
                                    border = BorderStroke(1.dp, BorderGlass),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = sportIcon,
                                            contentDescription = null,
                                            tint = Accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.workoutName,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "${item.sportType} • ID ${item.workoutId}",
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                        style = MonoTabularTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    isLoadingDetail = true
                                    coroutineScope.launch {
                                        val res = garminClient.getWorkoutDetail(item.workoutId)
                                        if (res.isSuccess) {
                                            selectedDetailWorkout = res.getOrThrow()
                                        } else {
                                            statusBanner = BannerState(
                                                "Errore lettura dettagli: ${res.exceptionOrNull()?.localizedMessage}",
                                                BannerKind.ERROR
                                            )
                                        }
                                        isLoadingDetail = false
                                    }
                                },
                                shape = PillShape,
                                border = BorderStroke(1.dp, BorderGlass),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = BgGlassPill),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Dettagli",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onEditWithAi?.invoke(item.workoutName, item.workoutId)
                                },
                                shape = PillShape,
                                colors = ButtonDefaults.buttonColors(containerColor = Accent.copy(alpha = 0.14f)),
                                border = BorderStroke(1.dp, Accent.copy(alpha = 0.30f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1.15f)
                                    .heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Modifica AI",
                                    color = Accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = { workoutToDelete = item },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = Danger.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Dialog Conferma Eliminazione
    if (workoutToDelete != null) {
        val item = workoutToDelete!!
        AlertDialog(
            onDismissRequest = { if (!isDeleting) workoutToDelete = null },
            containerColor = BgSurface,
            shape = SoftDialogShape,
            title = {
                Text(
                    text = "Elimina Allenamento",
                    color = Warning,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "Sei sicuro di voler eliminare \"${item.workoutName}\" (ID: ${item.workoutId}) da Garmin Connect?\n\nL'operazione è definitiva.",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    style = TabularTextStyle
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isDeleting = true
                        coroutineScope.launch {
                            val res = garminClient.deleteWorkout(item.workoutId)
                            if (res.isSuccess) {
                                statusBanner = BannerState(
                                    "Allenamento \"${item.workoutName}\" eliminato con successo.",
                                    BannerKind.SUCCESS
                                )
                                refreshWorkouts(showBannerOnSuccess = false)
                            } else {
                                statusBanner = BannerState(
                                    "Errore eliminazione: ${res.exceptionOrNull()?.localizedMessage}",
                                    BannerKind.ERROR
                                )
                            }
                            isDeleting = false
                            workoutToDelete = null
                        }
                    },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Danger),
                    enabled = !isDeleting
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(color = TextPrimary, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Elimina", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { workoutToDelete = null },
                    enabled = !isDeleting
                ) {
                    Text("Annulla", color = TextMuted)
                }
            }
        )
    }

    // Dialog Dettagli Allenamento
    if (selectedDetailWorkout != null || isLoadingDetail) {
        AlertDialog(
            onDismissRequest = {
                selectedDetailWorkout = null
                isLoadingDetail = false
            },
            containerColor = BgSurface,
            shape = SoftDialogShape,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedDetailWorkout?.workoutName ?: "Caricamento...",
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    IconButton(
                        onClick = {
                            selectedDetailWorkout = null
                            isLoadingDetail = false
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi", tint = TextMuted)
                    }
                }
            },
            text = {
                if (isLoadingDetail) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(52.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(52.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(52.dp))
                    }
                } else if (selectedDetailWorkout != null) {
                    val detail = selectedDetailWorkout!!
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (detail.description.isNotBlank()) {
                            item(key = "detail_desc", contentType = "desc") {
                                Text(
                                    text = detail.description,
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                        }
                        if (detail.steps.isEmpty()) {
                            item(key = "detail_empty", contentType = "empty") {
                                Text(
                                    text = "Nessun passo strutturato trovato per questo allenamento.",
                                    color = TextSubtle,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            items(
                                items = detail.steps,
                                key = { "${it.stepOrder}_${it.exerciseName}_${it.stepType}" },
                                contentType = { "step_item" }
                            ) { step ->
                                Surface(
                                    color = BgHover,
                                    shape = SoftInnerShape,
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = when (step.stepType) {
                                                    "warmup" -> "Riscaldamento #${step.stepOrder}"
                                                    "cooldown" -> "Defaticamento #${step.stepOrder}"
                                                    "recovery" -> "Recupero #${step.stepOrder}"
                                                    else -> "Passo #${step.stepOrder}"
                                                },
                                                color = if (step.stepType == "recovery") Warning else Accent,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                style = TabularTextStyle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                                            )
                                            val condText = when {
                                                step.endCondition.contains("lap") -> "Tasto LAP"
                                                step.endCondition.contains("time") -> "${step.endConditionValue.toInt()}s"
                                                step.endCondition.contains("reps") || step.endCondition.contains("iteration") -> "${step.endConditionValue.toInt()} reps"
                                                else -> step.endCondition
                                            }
                                            Text(
                                                text = condText,
                                                color = TextSubtle,
                                                fontSize = 12.sp,
                                                style = TabularTextStyle,
                                                maxLines = 1
                                            )
                                        }
                                        if (step.exerciseName.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = step.exerciseName,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 14.sp
                                            )
                                        }
                                        if (step.weightKg != null && step.weightKg > 0) {
                                            Text(
                                                text = "Carico: ${step.weightKg} kg",
                                                color = Success,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TabularTextStyle
                                            )
                                        }
                                        if (step.notes.isNotBlank()) {
                                            Text(text = step.notes, color = TextMuted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (selectedDetailWorkout != null) {
                    Button(
                        onClick = {
                            val detail = selectedDetailWorkout!!
                            selectedDetailWorkout = null
                            onEditWithAi?.invoke(detail.workoutName, detail.workoutId)
                        },
                        shape = PillShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Primary)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = OnPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modifica con AI", color = OnPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    selectedDetailWorkout = null
                    isLoadingDetail = false
                }) {
                    Text("Chiudi", color = TextMuted)
                }
            }
        )
    }
}
