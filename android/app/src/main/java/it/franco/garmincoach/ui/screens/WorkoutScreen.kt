package it.franco.garmincoach.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import it.franco.garmincoach.ui.components.GlassIconButton
import it.franco.garmincoach.ui.components.GlassPillChip
import it.franco.garmincoach.ui.components.GlassPrimaryButton
import it.franco.garmincoach.ui.components.GlassSecondaryButton
import it.franco.garmincoach.ui.components.GlassSwitch
import it.franco.garmincoach.ui.components.GlassTier
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.SectionLabel
import it.franco.garmincoach.ui.components.SkeletonBox
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SolidGlassCard
import it.franco.garmincoach.ui.components.SquircleIconBadge
import it.franco.garmincoach.ui.components.StatusBanner
import it.franco.garmincoach.ui.components.StatusPill
import it.franco.garmincoach.ui.components.WorkoutListSkeleton
import it.franco.garmincoach.ui.components.softPressScale
import it.franco.garmincoach.ui.components.solidGlassSurface
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    var selectedPlan by remember { mutableStateOf(SyncStateStore.normalizeActivePlan(initialPlanState.plan)) } // PALESTRA, VOLPE_2 o CORSA_10K
    val weekByPlan = remember {
        mutableStateMapOf(
            "PALESTRA" to syncStore.getWeekForPlan("PALESTRA"),
            "VOLPE_2" to syncStore.getWeekForPlan("VOLPE_2"),
            "CORSA_10K" to syncStore.getWeekForPlan("CORSA_10K")
        )
    }
    val sedutaByPlan = remember {
        mutableStateMapOf(
            "PALESTRA" to syncStore.getSedutaForPlan("PALESTRA"),
            "VOLPE_2" to syncStore.getSedutaForPlan("VOLPE_2"),
            "CORSA_10K" to syncStore.getSedutaForPlan("CORSA_10K")
        )
    }
    var scheduleOnCalendar by remember { mutableStateOf(true) }
    var isApplyingWeek by remember { mutableStateOf(false) }

    val maxWeekForPlan = SyncStateStore.maxWeekForPlan(selectedPlan)
    val displayWeek = (weekByPlan[selectedPlan] ?: 1).coerceIn(1, maxWeekForPlan)
    val currentSeduta = SyncStateStore.normalizeSedutaForPlan(selectedPlan, displayWeek, sedutaByPlan[selectedPlan])

    fun selectPlan(planKey: String) {
        val norm = SyncStateStore.normalizeActivePlan(planKey)
        selectedPlan = norm
        val wk = (weekByPlan[norm] ?: 1).coerceIn(1, SyncStateStore.maxWeekForPlan(norm))
        val sed = SyncStateStore.normalizeSedutaForPlan(norm, wk, sedutaByPlan[norm])
        weekByPlan[norm] = wk
        sedutaByPlan[norm] = sed
        syncStore.saveWeeklyPlanSelection(norm, wk, sed)
    }

    fun updatePlanWeek(planKey: String, newWeek: Int) {
        val norm = SyncStateStore.normalizeActivePlan(planKey)
        val clamped = newWeek.coerceIn(1, SyncStateStore.maxWeekForPlan(norm))
        val normSed = SyncStateStore.normalizeSedutaForPlan(norm, clamped, sedutaByPlan[norm])
        weekByPlan[norm] = clamped
        sedutaByPlan[norm] = normSed
        syncStore.saveWeeklyPlanSelection(norm, clamped, normSed)
    }

    fun updatePlanSeduta(planKey: String, newSeduta: String) {
        val norm = SyncStateStore.normalizeActivePlan(planKey)
        val wk = (weekByPlan[norm] ?: 1).coerceIn(1, SyncStateStore.maxWeekForPlan(norm))
        val normSed = SyncStateStore.normalizeSedutaForPlan(norm, wk, newSeduta)
        sedutaByPlan[norm] = normSed
        syncStore.saveWeeklyPlanSelection(norm, wk, normSed)
    }

    val targetPlanAccent = when (selectedPlan) {
        "PALESTRA" -> ElectricBlue
        "VOLPE_2" -> Warning
        else -> Success
    }
    val planAccent by animateColorAsState(
        targetValue = targetPlanAccent,
        animationSpec = tween(durationMillis = 320),
        label = "plan_accent_color"
    )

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
                val inferredByPlan = mutableMapOf<String, MutableSet<Int>>()
                loaded.forEach { wk ->
                    val name = wk.workoutName
                    val weekNum = weekRegex.find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return@forEach
                    val inferredPlan = when {
                        name.contains("volpe 2", ignoreCase = true) || name.contains("volpe_2", ignoreCase = true) -> "VOLPE_2"
                        name.contains("corsa 10k", ignoreCase = true) || name.contains("lungo 10k", ignoreCase = true) -> "CORSA_10K"
                        !name.contains("volpe", ignoreCase = true) && (
                            wk.sportType.equals("strength_training", ignoreCase = true) ||
                                name.contains("seduta", ignoreCase = true)
                            ) -> "PALESTRA"
                        else -> null
                    } ?: return@forEach
                    inferredByPlan.getOrPut(inferredPlan) { mutableSetOf() }.add(weekNum)
                }
                inferredByPlan.forEach { (planKey, weeksSet) ->
                    if (weeksSet.size == 1 && !syncStore.hasSavedWeekForPlan(planKey)) {
                        val inferredWk = weeksSet.first().coerceIn(1, SyncStateStore.maxWeekForPlan(planKey))
                        val normSed = SyncStateStore.normalizeSedutaForPlan(planKey, inferredWk, sedutaByPlan[planKey])
                        weekByPlan[planKey] = inferredWk
                        sedutaByPlan[planKey] = normSed
                        syncStore.saveWeekForPlan(planKey, inferredWk)
                    }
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
            .background(Color.Transparent),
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
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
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
                GlassIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Aggiorna",
                    tint = Accent,
                    isSpinning = isLoading,
                    onClick = { refreshWorkouts(showBannerOnSuccess = true) }
                )
            }
        }

        item(key = "banner_container", contentType = "banner") {
            AnimatedVisibility(
                visible = statusBanner != null,
                enter = fadeIn(tween(180)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(140)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                statusBanner?.let { banner ->
                    StatusBanner(
                        banner = banner,
                        onDismiss = { statusBanner = null }
                    )
                }
            }
        }

        // Hero Card Selettore Rapido Settimane
        item(key = "week_selector", contentType = "week_selector") {
            SolidGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f)),
                tier = GlassTier.HERO,
                accentTint = planAccent.copy(alpha = 0.22f)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SquircleIconBadge(
                                icon = Icons.Rounded.CalendarToday,
                                tint = planAccent,
                                size = 34.dp,
                                iconSize = 17.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Cambio Rapido Settimana",
                                    color = TextPrimary,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Seleziona piano e invia a Garmin",
                                    color = TextMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassPillChip(
                            label = "Palestra (W1-W8)",
                            selected = selectedPlan == "PALESTRA",
                            icon = Icons.Rounded.FitnessCenter,
                            accentColor = ElectricBlue,
                            onClick = { selectPlan("PALESTRA") }
                        )
                        GlassPillChip(
                            label = "Volpe 2 (W1-W8)",
                            selected = selectedPlan == "VOLPE_2",
                            icon = Icons.Rounded.Bolt,
                            accentColor = Warning,
                            onClick = { selectPlan("VOLPE_2") }
                        )
                        GlassPillChip(
                            label = "Corsa 10K (W1-W13)",
                            selected = selectedPlan == "CORSA_10K",
                            icon = Icons.Rounded.Timer,
                            accentColor = Success,
                            onClick = { selectPlan("CORSA_10K") }
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val weekInfoText = BriefingAggregator.describeWeekLabel(selectedPlan, displayWeek)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .solidGlassSurface(16.dp, tier = GlassTier.WELL)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Odometer ticker pill per la settimana
                            Box(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(planAccent.copy(alpha = 0.20f), PillShape)
                                    .border(1.dp, planAccent.copy(alpha = 0.50f), PillShape)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = displayWeek,
                                    transitionSpec = {
                                        val up = targetState > initialState
                                        (slideInVertically(tween(180)) { if (up) it else -it } + fadeIn(tween(160)))
                                            .togetherWith(slideOutVertically(tween(150)) { if (up) -it else it } + fadeOut(tween(120)))
                                    },
                                    label = "week_odometer"
                                ) { weekNum ->
                                    Text(
                                        text = "W$weekNum",
                                        color = planAccent,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = MonoTabularTextStyle
                                    )
                                }
                            }

                            Text(
                                text = weekInfoText,
                                color = TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                style = TabularTextStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassIconButton(
                                icon = Icons.Rounded.Remove,
                                contentDescription = "Settimana precedente",
                                tint = if (displayWeek > 1) TextPrimary else TextSubtle,
                                size = 34.dp,
                                onClick = {
                                    if (displayWeek > 1) updatePlanWeek(selectedPlan, displayWeek - 1)
                                }
                            )
                            GlassIconButton(
                                icon = Icons.Rounded.Add,
                                contentDescription = "Settimana successiva",
                                tint = if (displayWeek < maxWeekForPlan) TextPrimary else TextSubtle,
                                size = 34.dp,
                                onClick = {
                                    if (displayWeek < maxWeekForPlan) updatePlanWeek(selectedPlan, displayWeek + 1)
                                }
                            )
                        }
                    }

                    Slider(
                        value = displayWeek.toFloat(),
                        onValueChange = { updatePlanWeek(selectedPlan, it.toInt()) },
                        valueRange = 1f..maxWeekForPlan.toFloat(),
                        steps = (maxWeekForPlan - 2).coerceAtLeast(0),
                        colors = SliderDefaults.colors(
                            thumbColor = planAccent,
                            activeTrackColor = planAccent,
                            inactiveTrackColor = BgElevated
                        )
                    )

                    val showSedute = selectedPlan == "PALESTRA" ||
                        selectedPlan == "VOLPE_2" ||
                        (selectedPlan == "CORSA_10K" && displayWeek == 1)

                    AnimatedVisibility(
                        visible = showSedute,
                        enter = fadeIn(tween(180)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = fadeOut(tween(120)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
                    ) {
                        Column(modifier = Modifier.padding(bottom = 12.dp)) {
                            Text(
                                text = "SEDUTA",
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp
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
                                    GlassPillChip(
                                        label = label,
                                        selected = currentSeduta == code,
                                        accentColor = planAccent,
                                        onClick = { updatePlanSeduta(selectedPlan, code) }
                                    )
                                }
                            }
                        }
                    }

                    if (selectedPlan == "CORSA_10K" && displayWeek >= 2) {
                        Text(
                            text = "Da W2: 1 corsa/sett (Domenica) — Mar/Gio riservati a Volpe 2 (W2–W9)",
                            color = TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }

                    val btnLabel = when (selectedPlan) {
                        "PALESTRA" -> when (currentSeduta) {
                            "ALL" -> "Carica Tutte e 3 le Sedute W$displayWeek"
                            "CYCLETTE" -> "Carica Cyclette Z2 W$displayWeek"
                            else -> "Carica Seduta $currentSeduta W$displayWeek"
                        }
                        "VOLPE_2" -> when (currentSeduta) {
                            "A" -> "Carica Volpe 2 Martedì A W$displayWeek"
                            "B" -> "Carica Volpe 2 Giovedì B W$displayWeek"
                            else -> "Carica Volpe 2 W$displayWeek (A+B)"
                        }
                        else -> when {
                            displayWeek >= 2 || currentSeduta == "DOM" -> "Carica Lungo Domenica W$displayWeek"
                            currentSeduta == "MAR" -> "Carica Corsa Martedì W$displayWeek"
                            else -> "Carica Corsa 10K W$displayWeek (Mar+Dom)"
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .solidGlassSurface(16.dp, tier = GlassTier.WELL)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).padding(end = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EventAvailable,
                                contentDescription = null,
                                tint = if (scheduleOnCalendar) planAccent else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Pianifica nel calendario Garmin",
                                color = TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        GlassSwitch(
                            checked = scheduleOnCalendar,
                            onCheckedChange = { scheduleOnCalendar = it }
                        )
                    }

                    GlassPrimaryButton(
                        text = btnLabel,
                        icon = Icons.Rounded.Upload,
                        isLoading = isApplyingWeek,
                        loadingText = "Invio in corso a Garmin...",
                        containerColor = if (selectedPlan == "CORSA_10K") Success else if (selectedPlan == "PALESTRA") Primary else Warning,
                        contentColor = if (selectedPlan == "PALESTRA") OnPrimary else OnAccent,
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
                                        "CORSA_10K" -> if (displayWeek >= 2) "DOM" else currentSeduta
                                        else -> currentSeduta
                                    }
                                    val res = garminClient.applyPlanWeek(
                                        plan = selectedPlan,
                                        week = displayWeek,
                                        seduta = sedutaArg,
                                        scheduleCalendar = scheduleOnCalendar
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
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Intestazione Lista Allenamenti su Garmin
        item(key = "section_title", contentType = "section_title") {
            SectionLabel(
                title = "SCHEDE ATTIVE SU GARMIN",
                icon = Icons.Rounded.FitnessCenter,
                trailing = {
                    if (workouts.isNotEmpty()) {
                        StatusPill(
                            text = "${workouts.size} schede",
                            color = Accent
                        )
                    }
                },
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (isLoading && workouts.isEmpty()) {
            item(key = "skeleton", contentType = "skeleton") {
                WorkoutListSkeleton(count = 3)
            }
        } else if (workouts.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                SolidGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SquircleIconBadge(
                            icon = Icons.Rounded.FitnessCenter,
                            tint = TextMuted,
                            size = 44.dp,
                            iconSize = 22.dp
                        )
                        Text(
                            text = "Nessun allenamento trovato su Garmin Connect.",
                            color = TextMuted,
                            fontSize = 14.sp
                        )
                        GlassSecondaryButton(
                            text = "Ricarica da Garmin",
                            icon = Icons.Rounded.Refresh,
                            tint = Accent,
                            accentBorder = Accent,
                            onClick = { refreshWorkouts(showBannerOnSuccess = true) }
                        )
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
                val (sportIcon, sportColor) = when {
                    item.sportType.contains("run", ignoreCase = true) -> Icons.AutoMirrored.Rounded.DirectionsRun to Success
                    item.sportType.contains("cycl", ignoreCase = true) -> Icons.Rounded.PedalBike to Accent
                    else -> Icons.Rounded.FitnessCenter to ElectricBlue
                }

                SolidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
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
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquircleIconBadge(
                                icon = sportIcon,
                                tint = sportColor,
                                size = 42.dp,
                                iconSize = 20.dp
                            )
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

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassSecondaryButton(
                                text = "Dettagli",
                                icon = Icons.Rounded.Info,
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
                                modifier = Modifier.weight(1f)
                            )

                            GlassSecondaryButton(
                                text = "Modifica AI",
                                icon = Icons.Rounded.Edit,
                                tint = Accent,
                                accentBorder = Accent,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onEditWithAi?.invoke(item.workoutName, item.workoutId)
                                },
                                modifier = Modifier.weight(1.12f)
                            )

                            GlassIconButton(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "Elimina",
                                tint = Danger,
                                size = 44.dp,
                                onClick = { workoutToDelete = item }
                            )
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
            containerColor = BgSheet,
            shape = SoftDialogShape,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SquircleIconBadge(
                        icon = Icons.Rounded.WarningAmber,
                        tint = Warning,
                        size = 34.dp,
                        iconSize = 18.dp
                    )
                    Text(
                        text = "Elimina Allenamento",
                        color = Warning,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                }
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
                GlassPrimaryButton(
                    text = "Elimina",
                    icon = Icons.Rounded.DeleteOutline,
                    isLoading = isDeleting,
                    loadingText = "Elimino...",
                    containerColor = Danger,
                    contentColor = OnAccent,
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
                    }
                )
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

    // ModalBottomSheet Dettagli Allenamento (Solid Glass opaco)
    if (selectedDetailWorkout != null || isLoadingDetail) {
        ModalBottomSheet(
            onDismissRequest = {
                selectedDetailWorkout = null
                isLoadingDetail = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = BgSheet,
            contentColor = TextPrimary,
            scrimColor = Color(0x99000000)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SquircleIconBadge(
                            icon = Icons.Rounded.FitnessCenter,
                            tint = Accent,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        Column {
                            Text(
                                text = selectedDetailWorkout?.workoutName ?: "Caricamento...",
                                color = TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            selectedDetailWorkout?.let { detail ->
                                Text(
                                    text = "ID ${detail.workoutId} • ${detail.steps.size} passi",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    style = MonoTabularTextStyle
                                )
                            }
                        }
                    }
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = TextMuted,
                        size = 38.dp,
                        onClick = {
                            selectedDetailWorkout = null
                            isLoadingDetail = false
                        }
                    )
                }

                if (isLoadingDetail) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                    }
                } else if (selectedDetailWorkout != null) {
                    val detail = selectedDetailWorkout!!
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (detail.description.isNotBlank()) {
                            item(key = "detail_desc", contentType = "desc") {
                                Text(
                                    text = detail.description,
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(bottom = 4.dp)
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
                                val stepColor = when (step.stepType) {
                                    "recovery" -> Warning
                                    "warmup" -> Success
                                    "cooldown" -> ElectricBlue
                                    else -> Accent
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .solidGlassSurface(16.dp, tier = GlassTier.WELL)
                                        .padding(12.dp)
                                ) {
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
                                            color = stepColor,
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
                                            style = MonoTabularTextStyle,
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
                                            style = MonoTabularTextStyle
                                        )
                                    }
                                    if (step.notes.isNotBlank()) {
                                        Text(text = step.notes, color = TextMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassSecondaryButton(
                            text = "Chiudi",
                            onClick = {
                                selectedDetailWorkout = null
                                isLoadingDetail = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                        GlassPrimaryButton(
                            text = "Modifica con AI",
                            icon = Icons.Rounded.Edit,
                            onClick = {
                                val d = selectedDetailWorkout!!
                                selectedDetailWorkout = null
                                onEditWithAi?.invoke(d.workoutName, d.workoutId)
                            },
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }
            }
        }
    }
}
