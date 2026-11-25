package it.franco.garmincoach

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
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
    val haptic = LocalHapticFeedback.current
    val hazeState = rememberHazeState()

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

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = BgBase,
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hazeEffect(state = hazeState) {
                        style = HazeStyle(
                            backgroundColor = BgGlass,
                            tint = HazeTint(BgGlass),
                            blurRadius = 20.dp
                        )
                    }
            ) {
                HorizontalDivider(thickness = 1.dp, color = BorderGlass)
                NavigationBar(
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp
                ) {
                    val navColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Accent,
                        selectedTextColor = TextPrimary,
                        indicatorColor = Accent.copy(alpha = 0.16f),
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = {
                            if (selectedTab != 0) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 0
                            }
                        },
                        icon = { Icon(Icons.Default.FitnessCenter, contentDescription = "Allenamenti") },
                        label = {
                            Text(
                                "Allenamenti",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            if (selectedTab != 1) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 1
                            }
                        },
                        icon = { Icon(Icons.Default.Chat, contentDescription = "Assistente AI") },
                        label = {
                            Text(
                                "Assistente AI",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = {
                            if (selectedTab != 2) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 2
                            }
                        },
                        icon = { Icon(Icons.Default.CloudSync, contentDescription = "Drive Sync") },
                        label = {
                            Text(
                                "Drive Sync",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = navColors
                    )
                }
            }
        }
    ) { innerPadding ->
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = 160),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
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
    }
}
