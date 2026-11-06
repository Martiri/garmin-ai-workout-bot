package it.franco.garmincoach

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.*
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.data.HealthConnectManager
import it.franco.garmincoach.data.SyncWorker
import it.franco.garmincoach.ui.screens.HealthScreen
import it.franco.garmincoach.ui.screens.ScannerScreen
import it.franco.garmincoach.ui.screens.WorkoutScreen
import it.franco.garmincoach.ui.theme.*
import java.util.concurrent.TimeUnit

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

        // 3. Schedulazione background WorkManager ogni 30 minuti (a costo zero)
        schedulePeriodicHealthSync()

        // 4. Inizializzazione Client
        val garminClient = GarminApiClient(applicationContext)
        val geminiClient = GeminiApiClient(applicationContext)
        val healthConnectManager = HealthConnectManager(applicationContext)

        // Chiave API Gemini (configurabile o salvata in Preferences)
        val geminiApiKey = "" // L'utente può inserire la sua chiave nelle impostazioni o dal .env

        setContent {
            GarminCoachTheme {
                MainAppScaffold(
                    garminClient = garminClient,
                    geminiClient = geminiClient,
                    healthConnectManager = healthConnectManager,
                    geminiApiKey = geminiApiKey
                )
            }
        }
    }

    private fun schedulePeriodicHealthSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val syncRequest = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "GarminHealthSyncWorker",
            ExistingPeriodicWorkPolicy.KEEP,
            syncRequest
        )
    }
}

@Composable
fun MainAppScaffold(
    garminClient: GarminApiClient,
    geminiClient: GeminiApiClient,
    healthConnectManager: HealthConnectManager,
    geminiApiKey: String
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var chatInitialPrompt by remember { mutableStateOf<String?>(null) }

    // contentWindowInsets = WindowInsets.safeDrawing protegge da qualsiasi sovrapposizione con le icone HyperOS 3
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = DarkBackground,
        bottomBar = {
            NavigationBar(
                containerColor = DarkSurface,
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.FitnessCenter, contentDescription = "Allenamenti") },
                    label = { Text("Allenamenti", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = DarkBackground,
                        selectedTextColor = GarminCyan,
                        indicatorColor = GarminCyan,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.DocumentScanner, contentDescription = "Scanner") },
                    label = { Text("Scanner AI", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = DarkBackground,
                        selectedTextColor = GarminCyan,
                        indicatorColor = GarminCyan,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Favorite, contentDescription = "Salute") },
                    label = { Text("Salute & Sync", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = DarkBackground,
                        selectedTextColor = GarminCyan,
                        indicatorColor = GarminCyan,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> WorkoutScreen(
                    garminClient = garminClient,
                    onEditWithAi = { workoutName, workoutId ->
                        chatInitialPrompt = "Voglio modificare l'allenamento: '$workoutName' (ID: $workoutId). Ecco cosa vorrei cambiare: "
                        selectedTab = 1
                    }
                )
                1 -> ScannerScreen(
                    geminiClient = geminiClient,
                    garminClient = garminClient,
                    apiKey = geminiApiKey,
                    initialPrompt = chatInitialPrompt
                )
                2 -> HealthScreen(
                    garminClient = garminClient,
                    healthConnectManager = healthConnectManager
                )
            }
        }
    }
}
