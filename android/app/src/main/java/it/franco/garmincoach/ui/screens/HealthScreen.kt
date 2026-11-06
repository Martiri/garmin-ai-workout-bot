package it.franco.garmincoach.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.HealthConnectManager
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

@Composable
fun HealthScreen(
    garminClient: GarminApiClient,
    healthConnectManager: HealthConnectManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isSyncing by remember { mutableStateOf(false) }
    var syncResultText by remember { mutableStateOf("") }
    var lastSyncDateStr by remember { mutableStateOf("Mai eseguito") }
    var hasPermissions by remember { mutableStateOf(false) }

    val prefs = remember { context.getSharedPreferences("garmin_coach_sync", Context.MODE_PRIVATE) }
    val lastSyncTime = prefs.getLong("last_sync_time", 0L)
    if (lastSyncTime > 0) {
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        lastSyncDateStr = sdf.format(Date(lastSyncTime))
    }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { grantedPermissions ->
        coroutineScope.launch {
            hasPermissions = healthConnectManager.hasAllPermissions()
        }
    }

    LaunchedEffect(Unit) {
        hasPermissions = healthConnectManager.hasAllPermissions()
    }

    suspend fun injectWellnessDay(data: GarminApiClient.DailyWellnessData) {
        // 1. Sincronizza Sonno con Fasi Reali (Deep, Light, REM, Awake)
        if (data.sleepStartEpoch > 0 && data.sleepEndEpoch > data.sleepStartEpoch) {
            val startInst = Instant.ofEpochSecond(data.sleepStartEpoch)
            val endInst = Instant.ofEpochSecond(data.sleepEndEpoch)

            val stages = mutableListOf<HealthConnectManager.SleepStageItem>()
            if (data.sleepLevels.isNotEmpty()) {
                for (lvl in data.sleepLevels) {
                    if (lvl.startEpoch > 0 && lvl.endEpoch > lvl.startEpoch) {
                        stages.add(
                            HealthConnectManager.SleepStageItem(
                                stage = lvl.stage,
                                startTime = Instant.ofEpochSecond(lvl.startEpoch),
                                endTime = Instant.ofEpochSecond(lvl.endEpoch)
                            )
                        )
                    }
                }
            } else {
                var curr = startInst
                if (data.lightSleepSeconds > 0) {
                    val next = curr.plusSeconds(data.lightSleepSeconds)
                    stages.add(HealthConnectManager.SleepStageItem("light", curr, next))
                    curr = next
                }
                if (data.deepSleepSeconds > 0) {
                    val next = curr.plusSeconds(data.deepSleepSeconds)
                    stages.add(HealthConnectManager.SleepStageItem("deep", curr, next))
                    curr = next
                }
                if (data.remSleepSeconds > 0) {
                    val next = curr.plusSeconds(data.remSleepSeconds)
                    stages.add(HealthConnectManager.SleepStageItem("rem", curr, next))
                    curr = next
                }
                if (data.awakeSeconds > 0) {
                    val next = curr.plusSeconds(data.awakeSeconds)
                    stages.add(HealthConnectManager.SleepStageItem("awake", curr, next))
                }
            }

            healthConnectManager.syncSleepSession(
                startTime = startInst,
                endTime = endInst,
                stages = stages,
                avgRespiration = if (data.avgRespiration > 0) data.avgRespiration else null
            )
        }

        // 2. Frequenza Cardiaca Notturna Continua (250 campioni) + Resting HR
        val hrSamples = data.heartRateSamples.map {
            Instant.ofEpochSecond(it.epoch) to it.bpm.toLong()
        }
        val hrStart = if (data.sleepStartEpoch > 0) Instant.ofEpochSecond(data.sleepStartEpoch) else Instant.now()
        val hrEnd = if (data.sleepEndEpoch > 0) Instant.ofEpochSecond(data.sleepEndEpoch) else Instant.now()

        healthConnectManager.syncHeartRate(
            startTime = hrStart,
            endTime = hrEnd,
            samples = hrSamples,
            restingHrBpm = if (data.restingHrBpm > 0) data.restingHrBpm else null
        )

        // 3. HRV (RMSSD)
        if (data.hrvRmssd > 0) {
            val hrvTime = if (data.sleepEndEpoch > 0) Instant.ofEpochSecond(data.sleepEndEpoch) else Instant.now()
            healthConnectManager.syncHrv(data.hrvRmssd, hrvTime)
        }

        // 4. VO2 Max
        if (data.vo2Max > 0) {
            healthConnectManager.syncVo2Max(data.vo2Max, Instant.now())
        }

        // 5. Attività Giornaliera (Passi, Calorie, Distanza)
        if (data.steps > 0 || data.activeCalories > 0) {
            val refDate = runCatching { LocalDate.parse(data.date) }.getOrDefault(LocalDate.now())
            val dayStart = refDate.atStartOfDay(ZoneId.systemDefault()).toInstant()
            val dayEnd = dayStart.plusSeconds(86399)
            healthConnectManager.syncDailyActivity(
                startTime = dayStart,
                endTime = dayEnd,
                steps = data.steps,
                caloriesKcal = data.activeCalories,
                distanceMeters = data.distanceMeters
            )
        }
    }

    fun triggerSync() {
        if (!hasPermissions) {
            requestPermissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS)
            syncResultText = "⚠️ Concedi i permessi Health Connect per consentire la sincronizzazione."
            return
        }
        isSyncing = true
        syncResultText = "Recupero metriche odierne con battiti notturni continui..."
        coroutineScope.launch {
            val wellnessRes = garminClient.fetchDailyWellness()
            if (wellnessRes.isSuccess) {
                val data = wellnessRes.getOrThrow()
                try {
                    injectWellnessDay(data)

                    val nowTime = System.currentTimeMillis()
                    prefs.edit().putLong("last_sync_time", nowTime).apply()
                    val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                    lastSyncDateStr = sdf.format(Date(nowTime))

                    val hrCount = data.heartRateSamples.size
                    val levelsCount = data.sleepLevels.size
                    syncResultText = "✅ Sincronizzazione completata! Inserite $levelsCount fasi e $hrCount battiti notturni per sbloccare il Punteggio Sonno."
                } catch (e: Exception) {
                    syncResultText = "❌ Errore iniezione Health Connect: ${e.localizedMessage}"
                }
            } else {
                syncResultText = "⚠️ Errore lettura Garmin: ${wellnessRes.exceptionOrNull()?.localizedMessage}"
            }
            isSyncing = false
        }
    }

    fun trigger7DaysSync() {
        if (!hasPermissions) {
            requestPermissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS)
            syncResultText = "⚠️ Concedi i permessi Health Connect per consentire la sincronizzazione."
            return
        }
        isSyncing = true
        syncResultText = "Recupero storico 7 giorni per calibrazione Prontezza..."
        coroutineScope.launch {
            val historyRes = garminClient.fetchWellnessHistory(days = 7)
            if (historyRes.isSuccess) {
                val list = historyRes.getOrThrow()
                var successCount = 0
                for (dayData in list) {
                    runCatching {
                        injectWellnessDay(dayData)
                        successCount++
                    }
                }
                val nowTime = System.currentTimeMillis()
                prefs.edit().putLong("last_sync_time", nowTime).apply()
                val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                lastSyncDateStr = sdf.format(Date(nowTime))

                syncResultText = "✅ Sincronizzati $successCount giorni completi! Baseline 7 giorni iniettata per calibrare Prontezza e Punteggio Sonno."
            } else {
                syncResultText = "⚠️ Errore recupero storico 7 giorni: ${historyRes.exceptionOrNull()?.localizedMessage}"
            }
            isSyncing = false
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Salute & Google Sync",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Bridge Garmin ➔ Health Connect",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = GarminRed,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Badge Attribuzione Google Watch
        item {
            Surface(
                color = DarkCard,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, GarminCyan.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Watch, contentDescription = null, tint = GarminCyan, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Profilo Hardware: Google Pixel Watch 3",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Simulazione attiva: Google Health calcola il Punteggio Sonno e la Prontezza sui dati Garmin.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Controllo Permessi Health Connect se mancanti
        if (!hasPermissions) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GarminOrange)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "⚠️ Permessi Health Connect Richiesti",
                            color = GarminOrange,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Per consentire all'app di scrivere le sessioni di sonno, battiti e HRV in Google Health, è necessario abilitare i permessi di scrittura.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                requestPermissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = GarminOrange),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(text = "Abilita Permessi Health Connect", color = DarkBackground, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Tasto di Sincronizzazione Manuale
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(text = "Sincronizzazione Automatica", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(text = "Ogni 30 min in background via WorkManager", color = TextMuted, fontSize = 12.sp)
                        }
                        Text(text = "30m", color = GarminGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(text = "Ultima sincronizzazione: $lastSyncDateStr", color = TextSecondary, fontSize = 13.sp)

                    if (syncResultText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = syncResultText,
                            color = if (syncResultText.startsWith("✅")) GarminGreen else GarminOrange,
                            fontSize = 13.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = { triggerSync() },
                        enabled = !isSyncing,
                        colors = ButtonDefaults.buttonColors(containerColor = GarminCyan),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(color = DarkBackground, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Sincronizzazione in corso...", color = DarkBackground, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = null, tint = DarkBackground)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Sincronizza Ora su Google Health", color = DarkBackground, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { trigger7DaysSync() },
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, tint = GarminOrange)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "⚡ Sincronizza Storico 7 Giorni (Calibra Prontezza)", color = GarminOrange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }

        // Metriche Sonno & Recupero
        item {
            Text(
                text = "Metriche Trasferite a Google Health",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Card Sonno
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bedtime, contentDescription = null, tint = GarminCyan, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Sonno Fasi", color = TextSecondary, fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "REM, Deep, Light", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(text = "+ Freq. Respiratoria", color = TextMuted, fontSize = 11.sp)
                    }
                }

                // Card HRV
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ShowChart, contentDescription = null, tint = GarminOrange, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "HRV Notturno", color = TextSecondary, fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "RMSSD (ms)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(text = "Per Daily Readiness", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Card RHR
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = GarminRed, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "FC a Riposo", color = TextSecondary, fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "RHR (BPM)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(text = "Battiti minimi notte", color = TextMuted, fontSize = 11.sp)
                    }
                }

                // Card VO2 Max
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = GarminGreen, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "VO2 Max", color = TextSecondary, fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "Fitness Aerobico", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(text = "Indice Garmin", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
