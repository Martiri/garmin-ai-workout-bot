package it.franco.garmincoach.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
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
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.components.*
import it.franco.garmincoach.ui.theme.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val TabularNum = TextStyle(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoachPlanTab(
    state: CoachDashboardState,
    planWeeks: Map<String, Int> = emptyMap(),
    activePlanWeek: Int = 1,
    onPlanWeekChanged: (plan: String, week: Int) -> Unit = { _, _ -> },
    onRescheduleWorkout: (workoutId: Long, isoDate: String) -> Unit,
    onAdaptWithAi: (prompt: String) -> Unit,
    onOpenActivity: (CompletedActivityItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val weekByPlan = remember(planWeeks, activePlanWeek) {
        mutableStateMapOf(
            "CORSA_10K" to (planWeeks["CORSA_10K"] ?: activePlanWeek).coerceIn(1, 13),
            "PALESTRA" to (planWeeks["PALESTRA"] ?: activePlanWeek).coerceIn(1, 8),
            "VOLPE_2" to (planWeeks["VOLPE_2"] ?: activePlanWeek).coerceIn(1, 8)
        )
    }
    var selectedDiscipline by remember { mutableStateOf("TUTTI") } // TUTTI | CORSA | PALESTRA | VOLPE | CYCLETTE
    var sheetSession by remember { mutableStateOf<PlannedSessionModel?>(null) }
    var showDatePickerFor by remember { mutableStateOf<Pair<Long, String>?>(null) }

    val activeDisciplinePlan = when (selectedDiscipline) {
        "PALESTRA" -> "PALESTRA"
        "VOLPE" -> "VOLPE_2"
        else -> "CORSA_10K"
    }
    val activeMaxWeek = SyncStateStore.maxWeekForPlan(activeDisciplinePlan)
    val corsaWeek = (weekByPlan["CORSA_10K"] ?: 1).coerceIn(1, 13)
    val palestraWeek = (weekByPlan["PALESTRA"] ?: 1).coerceIn(1, 8)
    val volpe2Week = (weekByPlan["VOLPE_2"] ?: 1).coerceIn(1, 8)
    val selectedWeek = (weekByPlan[activeDisciplinePlan] ?: 1).coerceIn(1, activeMaxWeek)

    val overview = state.planOverview
    val primaryPlan = overview?.plans?.firstOrNull { it.plan == overview.primaryPlan }
        ?: overview?.plans?.firstOrNull()
    val currentWeekSpec = primaryPlan?.weeks?.firstOrNull { it.week == corsaWeek }
    val advice = remember(state.profile, state.wellness7d) {
        CoachParsers.computeDailyReadinessAdvice(state.profile, state.wellness7d)
    }

    // Collect unified weekly sessions across all plans using each plan's own saved week
    val allWeekSessions = remember(overview, corsaWeek, palestraWeek, volpe2Week) {
        val list = mutableListOf<PlannedSessionModel>()
        overview?.plans?.forEach { p ->
            val targetWeek = when (p.plan) {
                "PALESTRA" -> palestraWeek
                "VOLPE_2" -> volpe2Week
                else -> corsaWeek
            }
            val w = p.weeks.firstOrNull { it.week == targetWeek }
            if (w != null) list.addAll(w.sessions)
        }
        val order = mapOf("MON" to 1, "TUE" to 2, "WED" to 3, "THU" to 4, "FRI" to 5, "SAT" to 6, "SUN" to 7)
        list.sortedBy { order[it.dayOfWeek] ?: 8 }
    }

    val filteredSessions = remember(allWeekSessions, selectedDiscipline) {
        when (selectedDiscipline) {
            "CORSA" -> allWeekSessions.filter { it.plan == "CORSA_10K" }
            "PALESTRA" -> allWeekSessions.filter { it.plan == "PALESTRA" }
            "VOLPE" -> allWeekSessions.filter { it.plan == "VOLPE_2" }
            "CYCLETTE" -> allWeekSessions.filter { it.plan == "CYCLETTE_Z2" }
            else -> allWeekSessions
        }
    }

    val nextSession = remember(allWeekSessions) {
        val todayDow = LocalDate.now().dayOfWeek
        val map = mapOf(
            "MON" to DayOfWeek.MONDAY, "TUE" to DayOfWeek.TUESDAY, "WED" to DayOfWeek.WEDNESDAY,
            "THU" to DayOfWeek.THURSDAY, "FRI" to DayOfWeek.FRIDAY, "SAT" to DayOfWeek.SATURDAY,
            "SUN" to DayOfWeek.SUNDAY
        )
        allWeekSessions.firstOrNull { (map[it.dayOfWeek]?.value ?: 1) >= todayDow.value }
            ?: allWeekSessions.firstOrNull()
    }

    val dayStatuses = remember(allWeekSessions, state.activities) {
        val dows = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        val weekMon = LocalDate.now().with(DayOfWeek.MONDAY)
        dows.mapIndexed { idx, dow ->
            val date = weekMon.plusDays(idx.toLong())
            val dateStr = date.toString()
            val planned = allWeekSessions.filter { it.dayOfWeek == dow }
            val completed = state.activities.any { it.date == dateStr }
            Triple(dow, planned, completed)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Header Piano (Garmin Run Coach Progress Ring + Goal)
        item(key = "plan_hero") {
            SolidGlassCard(tier = GlassTier.HERO) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    PlanProgressRing(
                        currentWeek = corsaWeek,
                        totalWeeks = primaryPlan?.totalWeeks ?: 13,
                        phaseLabel = currentWeekSpec?.phase ?: "M1 BASE",
                        accentColor = Success,
                        size = 104.dp
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = overview?.goalTitle ?: "Corsa 10K · Piano Adattivo",
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Obiettivo: ${overview?.goalTargetTime ?: "1:00:00"} (${overview?.goalTargetPace ?: "6:00/km"})",
                            style = TabularNum,
                            color = TextMuted,
                            fontSize = 12.5.sp
                        )
                        val rp = state.profile?.racePredictions
                        if (rp != null && rp.time10k.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Stima 10K:",
                                    color = TextSubtle,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = rp.time10k,
                                    style = TabularNum,
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (rp.delta30d10kSec != 0) {
                                    val sign = if (rp.delta30d10kSec < 0) "" else "+"
                                    val deltaColor = if (rp.delta30d10kSec < 0) Success else Warning
                                    Text(
                                        text = "(${sign}${rp.delta30d10kSec}s / 30g)",
                                        style = TabularNum,
                                        color = deltaColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        if (currentWeekSpec?.isDeload == true) {
                            StatusPill(text = "Settimana di scarico", color = Warning)
                        }
                    }
                }
            }
        }

        // 2. Banner "Prontezza & Consiglio del Giorno" (supera opacità Garmin)
        item(key = "readiness_advice") {
            val adviceColor = when (advice.level) {
                AdviceLevel.OPTIMAL -> Success
                AdviceLevel.MODERATE -> Warning
                AdviceLevel.CAUTION -> Danger
            }
            SolidGlassCard(tier = GlassTier.TINTED, accentTint = adviceColor) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    SquircleIconBadge(
                        icon = when (advice.level) {
                            AdviceLevel.OPTIMAL -> Icons.Rounded.VerifiedUser
                            AdviceLevel.MODERATE -> Icons.Rounded.Tune
                            AdviceLevel.CAUTION -> Icons.Rounded.HealthAndSafety
                        },
                        tint = adviceColor,
                        size = 40.dp
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = advice.title,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (advice.readinessScore > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(PillShape)
                                        .background(BgBase.copy(alpha = 0.48f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "${advice.readinessScore}",
                                        style = TabularNum,
                                        color = TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                        Text(
                            text = advice.reason,
                            color = TextMuted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }

        // 3. Hero Card Prossimo Allenamento
        if (nextSession != null) {
            item(key = "next_workout") {
                val sportColor = sportAccentColor(nextSession.sportType, nextSession.plan)
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = sportIcon(nextSession.sportType),
                                    contentDescription = null,
                                    tint = sportColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "PROSSIMO · ${dayLabelIt(nextSession.dayOfWeek)}",
                                    color = sportColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp
                                )
                            }
                            Text(
                                text = "~${nextSession.estDurationMin} min",
                                style = TabularNum,
                                color = TextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            text = nextSession.title,
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (nextSession.summary.isNotBlank()) {
                            Text(
                                text = nextSession.summary,
                                color = TextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                        WorkoutStepProfileBar(blocks = nextSession.stepBlocks, height = 42.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassSecondaryButton(
                                text = "Ripianifica",
                                icon = Icons.Rounded.EventRepeat,
                                onClick = {
                                    val matchingWorkoutId = findMatchingWorkoutId(nextSession, state.plannedWorkouts, state.profile?.scheduledCalendar.orEmpty())
                                    if (matchingWorkoutId > 0L) {
                                        showDatePickerFor = matchingWorkoutId to nextSession.title
                                    } else {
                                        sheetSession = nextSession
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            GlassPrimaryButton(
                                text = "Adatta con AI",
                                icon = Icons.Rounded.Psychology,
                                onClick = {
                                    val prompt = "Adatta la seduta '${nextSession.title}' (${nextSession.summary}). " +
                                        "Stato attuale: ${advice.reason}"
                                    onAdaptWithAi(prompt)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 4. Selettore Settimana + Strip 7gg + Filtri Disciplina
        item(key = "calendar_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionLabel("CALENDARIO SETTIMANA", modifier = Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassIconButton(
                            icon = Icons.Rounded.ChevronLeft,
                            contentDescription = "Settimana precedente",
                            onClick = {
                                if (selectedWeek > 1) {
                                    val nextW = selectedWeek - 1
                                    weekByPlan[activeDisciplinePlan] = nextW
                                    onPlanWeekChanged(activeDisciplinePlan, nextW)
                                }
                            },
                            size = 34.dp
                        )
                        Text(
                            text = "W$selectedWeek",
                            style = TabularNum,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        GlassIconButton(
                            icon = Icons.Rounded.ChevronRight,
                            contentDescription = "Settimana successiva",
                            onClick = {
                                if (selectedWeek < activeMaxWeek) {
                                    val nextW = selectedWeek + 1
                                    weekByPlan[activeDisciplinePlan] = nextW
                                    onPlanWeekChanged(activeDisciplinePlan, nextW)
                                }
                            },
                            size = 34.dp
                        )
                    }
                }

                // Strip Lun..Dom
                SolidGlassCard(tier = GlassTier.STANDARD) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        dayStatuses.forEach { (dow, planned, completed) ->
                            val isToday = LocalDate.now().dayOfWeek.name.startsWith(dow)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isToday) Accent.copy(alpha = 0.16f) else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (isToday) Accent.copy(alpha = 0.45f) else Color.Transparent,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = dayShortIt(dow),
                                    color = if (isToday) Accent else TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium
                                )
                                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                    if (completed) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Completato",
                                            tint = Success,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    } else if (planned.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            planned.take(2).forEach { s ->
                                                Box(
                                                    Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(sportAccentColor(s.sportType, s.plan))
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            Modifier
                                                .size(4.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.15f))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Discipline filter chips
                val chips = remember {
                    listOf(
                        "TUTTI" to "Tutti",
                        "CORSA" to "Corsa 10K",
                        "PALESTRA" to "Palestra",
                        "VOLPE" to "Volpe 2",
                        "CYCLETTE" to "Cyclette"
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips, key = { it.first }) { (key, label) ->
                        GlassPillChip(
                            label = label,
                            selected = selectedDiscipline == key,
                            accentColor = when (key) {
                                "CORSA" -> Success
                                "PALESTRA" -> ElectricBlue
                                "VOLPE" -> Warning
                                "CYCLETTE" -> Accent
                                else -> Accent
                            },
                            onClick = { selectedDiscipline = key }
                        )
                    }
                }
            }
        }

        // 5. Lista unificata sedute della settimana
        if (filteredSessions.isEmpty()) {
            item(key = "empty_week") {
                SolidGlassCard(tier = GlassTier.WELL) {
                    Text(
                        text = "Nessuna seduta prevista per questo filtro nella settimana W$selectedWeek.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(
                items = filteredSessions,
                key = { "${it.plan}_${it.week}_${it.seduta}_${it.dayOfWeek}" }
            ) { session ->
                val color = sportAccentColor(session.sportType, session.plan)
                SolidGlassCard(
                    tier = GlassTier.STANDARD,
                    modifier = Modifier.clickable { sheetSession = session }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleIconBadge(icon = sportIcon(session.sportType), tint = color, size = 40.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${dayLabelIt(session.dayOfWeek)} · ${session.plan}",
                                    color = color,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.4.sp
                                )
                                Text(
                                    text = "${session.estDurationMin} min",
                                    style = TabularNum,
                                    color = TextSubtle,
                                    fontSize = 11.5.sp
                                )
                            }
                            Text(
                                text = session.title,
                                color = TextPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = session.summary,
                                color = TextMuted,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = TextSubtle,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 6. Eventuali allenamenti recenti collegati alla settimana
        val recentToday = state.activities.take(2)
        if (recentToday.isNotEmpty()) {
            item(key = "recent_done_header") {
                SectionLabel("ULTIME COMPLETATE", modifier = Modifier.padding(top = 6.dp))
            }
            items(recentToday, key = { "recent_${it.activityId}" }) { act ->
                SolidGlassCard(
                    tier = GlassTier.WELL,
                    modifier = Modifier.clickable { onOpenActivity(act) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = Success, modifier = Modifier.size(18.dp))
                            Column {
                                Text(
                                    text = act.name,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${act.date} · ${CoachParsers.formatDuration(act.durationSeconds)}",
                                    style = TabularNum,
                                    color = TextSubtle,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        if (act.trainingLoad > 0) {
                            Text(
                                text = "Carico ${act.trainingLoad.roundToInt()}",
                                style = TabularNum,
                                color = Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    // Bottom sheet dettaglio seduta pianificata
    sheetSession?.let { session ->
        ModalBottomSheet(
            onDismissRequest = { sheetSession = null },
            containerColor = BgSheet,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(session.title, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "${dayLabelIt(session.dayOfWeek)} · Settimana W${session.week} · ~${session.estDurationMin} min",
                    color = TextMuted,
                    fontSize = 13.sp
                )
                WorkoutStepProfileBar(blocks = session.stepBlocks, height = 54.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    session.stepBlocks.forEach { b ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(b.label.ifBlank { b.kind }, color = TextPrimary, fontSize = 13.sp)
                            Text("${b.durationMin} min", style = TabularNum, color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassSecondaryButton(
                        text = "Ripianifica",
                        icon = Icons.Rounded.EventRepeat,
                        onClick = {
                            val wId = findMatchingWorkoutId(session, state.plannedWorkouts, state.profile?.scheduledCalendar.orEmpty())
                            sheetSession = null
                            if (wId > 0L) showDatePickerFor = wId to session.title
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GlassPrimaryButton(
                        text = "Adatta con AI",
                        icon = Icons.Rounded.Psychology,
                        onClick = {
                            sheetSession = null
                            onAdaptWithAi("Adatta '${session.title}' (${session.summary}). ${advice.reason}")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // Dialog selezione rapida data (Prossimi 7 giorni) per ripianificazione su Garmin Connect
    showDatePickerFor?.let { (workoutId, title) ->
        AlertDialog(
            onDismissRequest = { showDatePickerFor = null },
            containerColor = BgSheet,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Ripianifica '$title'", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scegli la nuova data sul calendario Garmin Connect:", fontSize = 12.5.sp)
                    val today = LocalDate.now()
                    val fmt = DateTimeFormatter.ofPattern("EEE dd/MM")
                    (0..6).forEach { offset ->
                        val d = today.plusDays(offset.toLong())
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    showDatePickerFor = null
                                    onRescheduleWorkout(workoutId, d.toString())
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(d.format(fmt), color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            Text(if (offset == 0) "Oggi" else d.toString(), style = TabularNum, color = Accent, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDatePickerFor = null }) {
                    Text("Annulla", color = TextMuted)
                }
            }
        )
    }
}

private fun findMatchingWorkoutId(
    session: PlannedSessionModel,
    workouts: List<GarminApiClient.WorkoutItemModel>,
    calendar: List<ScheduledCalendarItem>
): Long {
    val wTag = "W${session.week}"
    val byCal = calendar.firstOrNull {
        it.name.contains(wTag, true) && it.name.contains(session.seduta, true) && it.workoutId > 0L
    }
    if (byCal != null) return byCal.workoutId
    return workouts.firstOrNull {
        it.workoutName.contains(wTag, true) &&
            (it.sportType.equals(session.sportType, true) || it.workoutName.contains(session.seduta, true))
    }?.workoutId ?: workouts.firstOrNull()?.workoutId ?: 0L
}

private fun sportIcon(sportType: String) = when {
    sportType.contains("run", true) -> Icons.AutoMirrored.Rounded.DirectionsRun
    sportType.contains("cycl", true) || sportType.contains("bik", true) -> Icons.AutoMirrored.Rounded.DirectionsBike
    else -> Icons.Rounded.FitnessCenter
}

private fun sportAccentColor(sportType: String, plan: String): Color = when {
    plan == "VOLPE_2" || plan == "VOLPE" -> Warning
    plan == "CYCLETTE_Z2" || sportType.contains("cycl", true) -> Accent
    sportType.contains("run", true) -> Success
    else -> ElectricBlue
}

private fun dayLabelIt(dow: String): String = when (dow.uppercase()) {
    "MON" -> "Lunedì"
    "TUE" -> "Martedì"
    "WED" -> "Mercoledì"
    "THU" -> "Giovedì"
    "FRI" -> "Venerdì"
    "SAT" -> "Sabato"
    "SUN" -> "Domenica"
    else -> dow
}

private fun dayShortIt(dow: String): String = when (dow.uppercase()) {
    "MON" -> "Lun"
    "TUE" -> "Mar"
    "WED" -> "Mer"
    "THU" -> "Gio"
    "FRI" -> "Ven"
    "SAT" -> "Sab"
    "SUN" -> "Dom"
    else -> dow.take(3)
}
