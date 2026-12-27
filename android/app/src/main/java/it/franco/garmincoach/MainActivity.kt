package it.franco.garmincoach

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import it.franco.garmincoach.data.AppUpdateClient
import it.franco.garmincoach.data.AppUpdateInfo
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.UpdateAvailableSheet
import it.franco.garmincoach.ui.components.softPressScale
import it.franco.garmincoach.ui.screens.DriveSyncScreen
import it.franco.garmincoach.ui.screens.ScannerScreen
import it.franco.garmincoach.ui.screens.WorkoutScreen
import it.franco.garmincoach.ui.theme.*
import java.util.UUID

@Immutable
data class ChatMessageItem(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // "user" | "assistant"
    val text: String,
    val proposalJson: String? = null
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Edge-to-Edge nativo per Android 16 / HyperOS 3
        enableEdgeToEdge()

        // 2. Lock 120Hz per display AMOLED Xiaomi POCO F7
        try {
            val wm = windowManager
            val curDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                wm.defaultDisplay
            }
            val modes = curDisplay?.supportedModes ?: emptyArray()
            val mode120 = modes.firstOrNull { it.refreshRate >= 119.0f }
            if (mode120 != null) {
                val lp = window.attributes
                lp.preferredDisplayModeId = mode120.modeId
                window.attributes = lp
            }
        } catch (_: Exception) {}

        // 3. Inizializzazione Client
        val garminClient = GarminApiClient(applicationContext)
        val geminiClient = GeminiApiClient(applicationContext)

        setContent {
            GarminCoachTheme {
                MainAppScaffold(
                    garminClient = garminClient,
                    geminiClient = geminiClient
                )
            }
        }
    }
}

@Composable
fun MainAppScaffold(
    garminClient: GarminApiClient,
    geminiClient: GeminiApiClient
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var chatInitialPrompt by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    val context = LocalContext.current
    val hazeState = remember { HazeState() }
    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(Unit) {
        availableUpdate = AppUpdateClient().checkLatestRelease()
    }

    // Cache in memoria degli allenamenti per rendere il cambio tab istantaneo (0ms)
    var cachedWorkouts by remember { mutableStateOf<List<GarminApiClient.WorkoutItemModel>>(emptyList()) }
    var hasLoadedWorkouts by remember { mutableStateOf(false) }

    // Cronologia persistente della chat: non sparisce MAI passando da una schermata all'altra!
    val chatMessages = remember {
        mutableStateListOf<ChatMessageItem>(
            ChatMessageItem(
                role = "assistant",
                text = "Ciao Francesco! Sono il tuo assistente Garmin.\n\nPuoi scrivermi qualsiasi modifica (es. recuperi, serie, pesi), caricare foto di nuove schede, oppure usare i comandi rapidi '/'."
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgBase)
    ) {
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = 160),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .statusBarsPadding(),
            label = "main_tab_crossfade"
        ) { tab ->
            when (tab) {
                0 -> WorkoutScreen(
                    garminClient = garminClient,
                    cachedWorkouts = cachedWorkouts,
                    hasLoadedInitial = hasLoadedWorkouts,
                    onWorkoutsLoaded = { loaded ->
                        cachedWorkouts = loaded
                        hasLoadedWorkouts = true
                    },
                    onEditWithAi = { workoutName, workoutId ->
                        chatInitialPrompt = "Voglio modificare l'allenamento: '$workoutName' (ID: $workoutId). Ecco cosa vorrei cambiare: "
                        selectedTab = 1
                    }
                )
                1 -> ScannerScreen(
                    geminiClient = geminiClient,
                    garminClient = garminClient,
                    messages = chatMessages,
                    initialPrompt = chatInitialPrompt,
                    onInitialPromptConsumed = { chatInitialPrompt = null }
                )
                2 -> DriveSyncScreen()
            }
        }

        AnimatedVisibility(
            visible = !isImeVisible,
            enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            FloatingSolidGlassDock(
                selectedTab = selectedTab,
                hazeState = hazeState,
                onSelectTab = { selectedTab = it }
            )
        }
    }

    availableUpdate?.let { update ->
        UpdateAvailableSheet(
            currentVersion = BuildConfig.VERSION_NAME,
            update = update,
            onDownload = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl))
                runCatching { context.startActivity(intent) }
                availableUpdate = null
            },
            onDismiss = { availableUpdate = null }
        )
    }
}

@Composable
private fun FloatingSolidGlassDock(
    selectedTab: Int,
    hazeState: HazeState,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .clip(PillShape)
            .hazeEffect(state = hazeState) {
                style = HazeStyle(
                    backgroundColor = BgGlass,
                    tint = HazeTint(BgGlass),
                    blurRadius = 24.dp
                )
            }
            .border(width = 1.dp, color = BorderDock, shape = PillShape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DockTabItem(
            selected = selectedTab == 0,
            icon = Icons.Default.FitnessCenter,
            label = "Allenamenti",
            onClick = { onSelectTab(0) },
            modifier = Modifier.weight(1f)
        )
        DockTabItem(
            selected = selectedTab == 1,
            icon = Icons.Default.Psychology,
            label = "Assistente AI",
            onClick = { onSelectTab(1) },
            modifier = Modifier.weight(1f)
        )
        DockTabItem(
            selected = selectedTab == 2,
            icon = Icons.Default.CloudSync,
            label = "Drive Sync",
            onClick = { onSelectTab(2) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DockTabItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = if (selected) Primary else Color.Transparent
    val contentColor = if (selected) OnPrimary else TextMuted

    Column(
        modifier = modifier
            .softPressScale(interactionSource, pressedScale = 0.96f)
            .clip(PillShape)
            .background(bgColor, PillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (!selected) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                }
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
