package it.franco.garmincoach.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.CoachDashboardState
import it.franco.garmincoach.data.CoachRepository
import it.franco.garmincoach.data.CompletedActivityItem
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.components.*
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CoachScreen(
    garminClient: GarminApiClient,
    onAdaptWithAi: (prompt: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { CoachRepository(context, garminClient) }
    val syncStore = remember { SyncStateStore(context) }
    var planWeeks by remember { mutableStateOf(syncStore.getAllPlanWeeks()) }

    var state by remember { mutableStateOf(CoachDashboardState()) }
    var selectedSubTab by remember { mutableIntStateOf(0) } // 0=Piano, 1=Svolti, 2=Stato
    var selectedActivity by remember { mutableStateOf<CompletedActivityItem?>(null) }
    var banner by remember { mutableStateOf<BannerState?>(null) }

    fun refresh() {
        state = state.copy(isRefreshing = true, errorMessage = null)
        scope.launch {
            val res = repository.refreshFromNetwork()
            if (res.isSuccess) {
                state = res.getOrThrow()
                banner = BannerState("Dati Coach aggiornati", BannerKind.SUCCESS)
            } else {
                state = state.copy(isRefreshing = false, errorMessage = res.exceptionOrNull()?.localizedMessage)
                banner = BannerState(res.exceptionOrNull()?.localizedMessage ?: "Errore aggiornamento", BannerKind.WARNING)
            }
        }
    }

    LaunchedEffect(Unit) {
        val cached = repository.loadCachedSnapshot()
        state = cached
        if (cached.profile == null && cached.planOverview == null) {
            refresh()
        }
    }

    selectedActivity?.let { act ->
        ActivityDetailScreen(
            activity = act,
            chart = state.chartsByActivityId[act.activityId],
            profileHrZones = state.profile?.hrZonesBySport?.get("RUNNING"),
            onBack = { selectedActivity = null },
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Garmin Coach",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                val updatedText = remember(state.lastUpdatedEpochMs) {
                    if (state.lastUpdatedEpochMs > 0L) {
                        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                        "Aggiornato ${fmt.format(Date(state.lastUpdatedEpochMs))}"
                    } else {
                        "In attesa di sincronizzazione"
                    }
                }
                Text(text = updatedText, color = TextMuted, fontSize = 12.5.sp)
            }
            if (state.isRefreshing) {
                CircularProgressIndicator(
                    color = Accent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp).padding(4.dp)
                )
            } else {
                GlassIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Aggiorna dati Coach",
                    onClick = { refresh() },
                    size = 40.dp
                )
            }
        }

        banner?.let { b ->
            Box(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                StatusBanner(banner = b, onDismiss = { banner = null })
            }
        }

        // Segmented Pill Switcher (Piano | Svolti | Stato)
        val subTabs = remember { listOf("Piano", "Svolti", "Stato") }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(PillShape)
                .background(Color.White.copy(alpha = 0.06f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            subTabs.forEachIndexed { idx, label ->
                val selected = selectedSubTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(PillShape)
                        .background(if (selected) Accent.copy(alpha = 0.24f) else Color.Transparent)
                        .clickable { selectedSubTab = idx }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) Accent else TextMuted,
                        fontSize = 13.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (!state.hasCacheLoaded && state.isRefreshing) {
            WorkoutListSkeleton(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        } else {
            AnimatedContent(
                targetState = selectedSubTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "coach_subtab_content"
            ) { tab ->
                when (tab) {
                    0 -> CoachPlanTab(
                        state = state,
                        planWeeks = planWeeks,
                        activePlanWeek = planWeeks["CORSA_10K"] ?: 1,
                        onPlanWeekChanged = { plan, week ->
                            syncStore.saveWeekForPlan(plan, week)
                            planWeeks = syncStore.getAllPlanWeeks()
                        },
                        onRescheduleWorkout = { wId, isoDate ->
                            scope.launch {
                                val r = repository.rescheduleWorkout(wId, isoDate)
                                banner = if (r.isSuccess) {
                                    BannerState("Seduta spostata al $isoDate su Garmin", BannerKind.SUCCESS)
                                } else {
                                    BannerState(r.exceptionOrNull()?.localizedMessage ?: "Errore spostamento", BannerKind.ERROR)
                                }
                            }
                        },
                        onAdaptWithAi = onAdaptWithAi,
                        onOpenActivity = { selectedActivity = it }
                    )
                    1 -> CoachActivitiesTab(
                        state = state,
                        onOpenActivity = { selectedActivity = it }
                    )
                    2 -> CoachStatusTab(state = state)
                }
            }
        }
    }
}
