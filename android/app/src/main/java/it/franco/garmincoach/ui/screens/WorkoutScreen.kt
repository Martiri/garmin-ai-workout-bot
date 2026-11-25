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
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.components.BannerKind
import it.franco.garmincoach.ui.components.BannerState
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.SkeletonBox
import it.franco.garmincoach.ui.components.SoftCardShape
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SoftInnerShape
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
    var selectedPlan by remember { mutableStateOf(initialPlanState.plan) } // PALESTRA o VOLPE
    var selectedSeduta by remember { mutableStateOf(initialPlanState.seduta) } // ALL, A, B, C
    var isApplyingWeek by remember { mutableStateOf(false) }

    LaunchedEffect(selectedPlan, selectedWeek, selectedSeduta) {
        val clampedWeek = if (selectedPlan == "PALESTRA") selectedWeek.coerceIn(1, 8) else selectedWeek.coerceIn(1, 9)
        if (clampedWeek != selectedWeek) {
            selectedWeek = clampedWeek
        }
        syncStore.saveWeeklyPlanSelection(selectedPlan, clampedWeek, selectedSeduta)
    }

    var workoutToDelete by remember { mutableStateOf<GarminApiClient.WorkoutItemModel?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    var selectedDetailWorkout by remember { mutableStateOf<GarminApiClient.WorkoutDetailModel?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    val weekRegex = remember { Regex("""\bW([1-9])\b""", RegexOption.IGNORE_CASE) }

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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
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
                        fontWeight = FontWeight.SemiBold,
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
                val refreshInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        refreshWorkouts(showBannerOnSuccess = true)
                    },
                    interactionSource = refreshInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .softPressScale(refreshInteraction)
                        .background(BgSurface, SoftInnerShape)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Aggiorna", tint = Accent)
                }
            }
        }

        statusBanner?.let { banner ->
            item(key = "banner", contentType = "banner") {
                StatusBanner(banner = banner)
            }
        }

        // Selettore Rapido Settimane
        item(key = "week_selector", contentType = "week_selector") {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                shape = SoftCardShape,
                border = BorderStroke(1.dp, BorderGlass),
                modifier = Modifier.fillMaxWidth()
            ) {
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
                                containerColor = BgHover,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Accent.copy(alpha = 0.16f),
                                selectedLabelColor = Accent,
                                selectedLeadingIconColor = Accent
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "PALESTRA",
                                borderColor = BorderSubtle,
                                selectedBorderColor = Accent.copy(alpha = 0.5f)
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
                                    "Corsa Volpe (W1-W9)",
                                    style = TabularTextStyle,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgHover,
                                labelColor = TextMuted,
                                iconColor = TextMuted,
                                selectedContainerColor = Accent.copy(alpha = 0.16f),
                                selectedLabelColor = Accent,
                                selectedLeadingIconColor = Accent
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedPlan == "VOLPE",
                                borderColor = BorderSubtle,
                                selectedBorderColor = Accent.copy(alpha = 0.5f)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    val weekInfoText = if (selectedPlan == "PALESTRA") {
                        when (selectedWeek) {
                            1 -> "W1 - Carico Introduttivo (2x12-15 RPE 5)"
                            2 -> "W2 - Scarico (-30/40%, 1-2x12-15 RPE 4-5)"
                            3 -> "W3 - Carico Consolidamento (2x12-15 RPE 5-6)"
                            4 -> "W4 - Scarico (Dissipare fatica, RPE 4-5)"
                            5 -> "W5 - Carico Progressivo (3x12 RPE 6)"
                            6 -> "W6 - Settimana Intermedia (2x12-15 RPE 5-6)"
                            7 -> "W7 - Carico Principale (3x10-12 RPE 6-7)"
                            else -> "W8 - Scarico e Rivalutazione (1-2x12-15)"
                        }
                    } else {
                        when (selectedWeek) {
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
                    }

                    Text(
                        text = weekInfoText,
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularTextStyle
                    )

                    Slider(
                        value = selectedWeek.toFloat(),
                        onValueChange = { selectedWeek = it.toInt() },
                        valueRange = 1f..(if (selectedPlan == "PALESTRA") 8f else 9f),
                        steps = if (selectedPlan == "PALESTRA") 6 else 7,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = BgElevated
                        )
                    )

                    if (selectedPlan == "PALESTRA") {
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
                            val sedute = listOf(
                                "ALL" to "Tutte (A+B+C)",
                                "A" to "Lun A",
                                "B" to "Mer B",
                                "C" to "Ven C"
                            )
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
                                        containerColor = BgHover,
                                        labelColor = TextMuted,
                                        selectedContainerColor = Accent.copy(alpha = 0.16f),
                                        selectedLabelColor = Accent
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSel,
                                        borderColor = BorderSubtle,
                                        selectedBorderColor = Accent.copy(alpha = 0.5f)
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    val applyInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            if (!isApplyingWeek) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isApplyingWeek = true
                                statusBanner = BannerState(
                                    "Caricamento W$selectedWeek su Garmin Connect in corso...",
                                    BannerKind.INFO
                                )
                                coroutineScope.launch {
                                    val res = garminClient.applyPlanWeek(
                                        plan = selectedPlan,
                                        week = selectedWeek,
                                        seduta = if (selectedPlan == "PALESTRA") selectedSeduta else "VOLPE"
                                    )
                                    if (res.isSuccess) {
                                        val info = res.getOrThrow()
                                        statusBanner = BannerState(info.message, BannerKind.SUCCESS)
                                        syncStore.markWeeklyPlanAppliedNow(
                                            plan = selectedPlan,
                                            week = selectedWeek,
                                            seduta = if (selectedPlan == "PALESTRA") selectedSeduta else "VOLPE",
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
                            containerColor = Accent,
                            disabledContainerColor = Accent.copy(alpha = 0.45f)
                        ),
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .softPressScale(applyInteraction)
                    ) {
                        if (isApplyingWeek) {
                            CircularProgressIndicator(
                                color = OnAccent,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Invio in corso a Garmin...",
                                color = OnAccent,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(Icons.Default.Upload, contentDescription = null, tint = OnAccent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            val btnLabel = if (selectedPlan == "PALESTRA") {
                                if (selectedSeduta == "ALL") "Carica Tutte e 3 le Sedute W$selectedWeek"
                                else "Carica Seduta $selectedSeduta W$selectedWeek"
                            } else {
                                "Carica Tabella Volpe W$selectedWeek"
                            }
                            Text(
                                text = btnLabel,
                                color = OnAccent,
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
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    shape = SoftCardShape,
                    border = BorderStroke(1.dp, BorderGlass),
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
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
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
                                    text = "Tipo: ${item.sportType} | ID: ${item.workoutId}",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    style = TabularTextStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (item.sportType.contains("run", ignoreCase = true)) {
                                    Icons.Default.DirectionsRun
                                } else {
                                    Icons.Default.FitnessCenter
                                },
                                contentDescription = null,
                                tint = Accent
                            )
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
                                border = BorderStroke(1.dp, BorderSubtle),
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
                                colors = ButtonDefaults.buttonColors(containerColor = BgHover),
                                border = BorderStroke(1.dp, BorderSubtle),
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = { workoutToDelete = item },
                                modifier = Modifier.size(48.dp)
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
                        colors = ButtonDefaults.buttonColors(containerColor = Accent)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = OnAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modifica con AI", color = OnAccent, fontWeight = FontWeight.SemiBold)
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
