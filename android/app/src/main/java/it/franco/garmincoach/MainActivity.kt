package it.franco.garmincoach

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import it.franco.garmincoach.ui.components.SolidGlassBackground
import it.franco.garmincoach.ui.components.UpdateAvailableSheet
import it.franco.garmincoach.ui.components.softPressScale
import it.franco.garmincoach.ui.screens.CoachScreen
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
        mutableStateListOf(
            ChatMessageItem(
                role = "assistant",
                text = "Ciao Francesco! Sono il tuo assistente Garmin.\n\nPuoi scrivermi qualsiasi modifica (es. recuperi, serie, pesi), caricare foto di nuove schede, oppure usare i comandi rapidi '/'."
            )
        )
    }

    val tabAmbientColor = when (selectedTab) {
        0 -> AmbientEmeraldGlow
        1 -> AmbientBlueGlow
        2 -> AmbientCyanGlow
        else -> AmbientEmeraldGlow
    }

    SolidGlassBackground(
        accentColor = tabAmbientColor,
        secondaryColor = if (selectedTab == 3) AmbientBlueGlow else AmbientEmeraldGlow
    ) {
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                val forward = targetState > initialState
                val enterSlide = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f)
                ) { width -> if (forward) width / 10 else -width / 10 }
                val exitSlide = slideOutHorizontally(
                    animationSpec = tween(durationMillis = 150)
                ) { width -> if (forward) -width / 12 else width / 12 }
                (enterSlide + fadeIn(tween(220)) + scaleIn(initialScale = 0.985f, animationSpec = tween(220)))
                    .togetherWith(exitSlide + fadeOut(tween(150)))
            },
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .statusBarsPadding(),
            label = "main_tab_animated_content"
        ) { tab ->
            when (tab) {
                0 -> CoachScreen(
                    garminClient = garminClient,
                    onAdaptWithAi = { prompt ->
                        chatInitialPrompt = prompt
                        selectedTab = 2
                    }
                )
                1 -> WorkoutScreen(
                    garminClient = garminClient,
                    cachedWorkouts = cachedWorkouts,
                    hasLoadedInitial = hasLoadedWorkouts,
                    onWorkoutsLoaded = { loaded ->
                        cachedWorkouts = loaded
                        hasLoadedWorkouts = true
                    },
                    onEditWithAi = { workoutName, workoutId ->
                        chatInitialPrompt = "Voglio modificare l'allenamento: '$workoutName' (ID: $workoutId). Ecco cosa vorrei cambiare: "
                        selectedTab = 2
                    }
                )
                2 -> ScannerScreen(
                    geminiClient = geminiClient,
                    garminClient = garminClient,
                    messages = chatMessages,
                    initialPrompt = chatInitialPrompt,
                    onInitialPromptConsumed = { chatInitialPrompt = null }
                )
                3 -> DriveSyncScreen()
            }
        }

        AnimatedVisibility(
            visible = !isImeVisible,
            enter = fadeIn(tween(160)) + slideInVertically(
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f)
            ) { it / 2 },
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
    val tabItems = remember {
        listOf(
            Icons.AutoMirrored.Rounded.DirectionsRun to "Coach",
            Icons.Rounded.FitnessCenter to "Schede",
            Icons.Rounded.Psychology to "AI",
            Icons.Rounded.CloudSync to "Sync"
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 388.dp)
            .clip(PillShape)
            .hazeEffect(state = hazeState) {
                style = HazeStyle(
                    backgroundColor = BgGlass,
                    tint = HazeTint(BgGlass),
                    blurRadius = 24.dp
                )
            }
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.08f), BgGlass, BgSurfaceLow.copy(alpha = 0.94f))
                ),
                PillShape
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(listOf(GlassBevelTop, GlassBevelBottom)),
                shape = PillShape
            )
            .padding(6.dp)
    ) {
        val tabWidth = maxWidth / tabItems.size
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedTab,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
            label = "dock_sliding_indicator"
        )

        // Pillola glass scorrevole dietro al tab attivo
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(54.dp)
                .padding(horizontal = 2.dp)
                .clip(PillShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Accent.copy(alpha = 0.28f), Accent.copy(alpha = 0.14f))
                    ),
                    PillShape
                )
                .border(1.dp, Accent.copy(alpha = 0.52f), PillShape)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabItems.forEachIndexed { index, (icon, label) ->
                DockTabItem(
                    selected = selectedTab == index,
                    icon = icon,
                    label = label,
                    onClick = { onSelectTab(index) },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                )
            }
        }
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
    val iconColor by animateColorAsState(
        targetValue = if (selected) Accent else TextMuted,
        animationSpec = tween(durationMillis = 180),
        label = "dock_icon_color"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) TextPrimary else TextMuted,
        animationSpec = tween(durationMillis = 180),
        label = "dock_label_color"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 450f),
        label = "dock_icon_scale"
    )

    Column(
        modifier = modifier
            .softPressScale(interactionSource, pressedScale = 0.94f)
            .clip(PillShape)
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
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconColor,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = labelColor,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
