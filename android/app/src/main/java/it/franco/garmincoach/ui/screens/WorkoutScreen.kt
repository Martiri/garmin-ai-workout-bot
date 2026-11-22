package it.franco.garmincoach.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

@Composable
fun WorkoutScreen(
    garminClient: GarminApiClient,
    onEditWithAi: ((workoutName: String, workoutId: Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val syncStore = remember { SyncStateStore(context) }
    val initialPlanState = remember { syncStore.getWeeklyPlanState() }

    val coroutineScope = rememberCoroutineScope()
    var workouts by remember { mutableStateOf<List<GarminApiClient.WorkoutItemModel>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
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

    var weightsList by remember { mutableStateOf<List<GarminApiClient.WeightItemModel>>(emptyList()) }
    var selectedWeightFilter by remember { mutableStateOf("ALL") } // ALL, A, B, C
    var isSyncingWeights by remember { mutableStateOf(false) }
    var isApplyingWeights by remember { mutableStateOf(false) }
    var weightsLastSyncText by remember { mutableStateOf("") }

    fun refreshWorkouts() {
        isLoading = true
        coroutineScope.launch {
            val res = garminClient.getWorkouts()
            if (res.isSuccess) {
                workouts = res.getOrThrow()
                statusMessage = "✅ Aggiornato con successo da Garmin Connect"
            } else {
                statusMessage = "⚠️ ${res.exceptionOrNull()?.localizedMessage ?: "Errore connessione"}"
            }
            isLoading = false
        }
        coroutineScope.launch {
            val wRes = garminClient.getWeights()
            if (wRes.isSuccess) {
                val wData = wRes.getOrThrow()
                weightsList = wData.items
                if (!wData.lastSyncedAt.isNullOrBlank()) {
                    weightsLastSyncText = "Aggiornato: ${wData.lastSyncedAt.take(10)}"
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshWorkouts()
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
                        text = "I Tuoi Allenamenti",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Sincronizzati con Garmin Connect",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
                IconButton(
                    onClick = { refreshWorkouts() },
                    modifier = Modifier.background(DarkCard, RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Aggiorna", tint = GarminCyan)
                }
            }
        }

        if (statusMessage.isNotBlank()) {
            item {
                Surface(
                    color = DarkCard,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder)
                ) {
                    Text(
                        text = statusMessage,
                        color = if (statusMessage.startsWith("✅")) GarminGreen else GarminOrange,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Selettore Rapido Settimane
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "📅 Cambio Rapido Settimana",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedPlan == "PALESTRA",
                            onClick = { selectedPlan = "PALESTRA" },
                            label = { Text("🏋️ Palestra (W1–W8)") }
                        )
                        FilterChip(
                            selected = selectedPlan == "VOLPE",
                            onClick = { selectedPlan = "VOLPE" },
                            label = { Text("🏃 Corsa Volpe (W1–W9)") }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    val weekInfoText = if (selectedPlan == "PALESTRA") {
                        when (selectedWeek) {
                            1 -> "W1 - Carico Introduttivo (2×12–15 RPE 5)"
                            2 -> "W2 - Scarico (-30/40%, 1–2×12–15 RPE 4–5)"
                            3 -> "W3 - Carico Consolidamento (2×12–15 RPE 5–6)"
                            4 -> "W4 - Scarico (Dissipare fatica, RPE 4–5)"
                            5 -> "W5 - Carico Progressivo (3×12 RPE 6)"
                            6 -> "W6 - Settimana Intermedia (2×12–15 RPE 5–6)"
                            7 -> "W7 - Carico Principale (3×10–12 RPE 6–7)"
                            else -> "W8 - Scarico e Rivalutazione (1–2×12–15)"
                        }
                    } else {
                        when (selectedWeek) {
                            1 -> "W1 - 4×400m rec 90s (Aerobico)"
                            2 -> "W2 - 3×600m rec 90s (Aerobico)"
                            3 -> "W3 - 4×400m rec 90s (Mantenimento)"
                            4 -> "W4 - 5×400m rec 90s (Volume Max)"
                            5 -> "W5 - 4×400m rec 90s (Transizione)"
                            6 -> "W6 - 🛷 Traino Slitta 30% PC (4×15m, 22.5 kg)"
                            7 -> "W7 - 4×400m rec 90s (Scarico attivo)"
                            8 -> "W8 - 🛷 Traino Slitta 35% PC (4×15m, 26.5 kg)"
                            else -> "W9 - 4×400m rec 90s (Scarico finale)"
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = weekInfoText,
                        color = GarminCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )

                    Slider(
                        value = selectedWeek.toFloat(),
                        onValueChange = { selectedWeek = it.toInt() },
                        valueRange = 1f..(if (selectedPlan == "PALESTRA") 8f else 9f),
                        steps = if (selectedPlan == "PALESTRA") 6 else 7,
                        colors = SliderDefaults.colors(
                            thumbColor = GarminCyan,
                            activeTrackColor = GarminCyan
                        )
                    )

                    if (selectedPlan == "PALESTRA") {
                        Text(
                            text = "Seduta:",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedSeduta == "ALL",
                                onClick = { selectedSeduta = "ALL" },
                                label = { Text("Tutte (A+B+C)", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = selectedSeduta == "A",
                                onClick = { selectedSeduta = "A" },
                                label = { Text("Lun A", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = selectedSeduta == "B",
                                onClick = { selectedSeduta = "B" },
                                label = { Text("Mer B", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = selectedSeduta == "C",
                                onClick = { selectedSeduta = "C" },
                                label = { Text("Ven C", fontSize = 11.sp) }
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Button(
                        onClick = {
                            if (!isApplyingWeek) {
                                isApplyingWeek = true
                                statusMessage = "🚀 Caricamento W$selectedWeek su Garmin Connect in corso..."
                                coroutineScope.launch {
                                    val res = garminClient.applyPlanWeek(
                                        plan = selectedPlan,
                                        week = selectedWeek,
                                        seduta = if (selectedPlan == "PALESTRA") selectedSeduta else "VOLPE"
                                    )
                                    if (res.isSuccess) {
                                        val info = res.getOrThrow()
                                        statusMessage = info.message
                                        syncStore.markWeeklyPlanAppliedNow(
                                            plan = selectedPlan,
                                            week = selectedWeek,
                                            seduta = if (selectedPlan == "PALESTRA") selectedSeduta else "VOLPE",
                                            isoTimestamp = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                                        )
                                        refreshWorkouts()
                                    } else {
                                        statusMessage = "❌ Errore: ${res.exceptionOrNull()?.localizedMessage ?: "Connessione fallita"}"
                                    }
                                    isApplyingWeek = false
                                }
                            }
                        },
                        enabled = !isApplyingWeek,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GarminCyan,
                            disabledContainerColor = GarminCyan.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isApplyingWeek) {
                            CircularProgressIndicator(
                                color = DarkBackground,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Invio in corso a Garmin...",
                                color = DarkBackground,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.Default.Upload, contentDescription = null, tint = DarkBackground)
                            Spacer(modifier = Modifier.width(8.dp))
                            val btnLabel = if (selectedPlan == "PALESTRA") {
                                if (selectedSeduta == "ALL") "Carica Tutte e 3 le Sedute W$selectedWeek su Garmin"
                                else "Carica Seduta $selectedSeduta W$selectedWeek su Garmin"
                            } else {
                                "Carica Tabella Volpe W$selectedWeek su Garmin"
                            }
                            Text(
                                text = btnLabel,
                                color = DarkBackground,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Sezione Pesi Registrati
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Text(
                                text = "⚖️ Ultimi Carichi Registrati",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (weightsLastSyncText.isNotBlank()) {
                                Text(text = weightsLastSyncText, color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                        Surface(
                            color = GarminCyan.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${weightsList.size} Esercizi",
                                color = GarminCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    // Chip Filtro per Seduta
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedWeightFilter == "ALL",
                            onClick = { selectedWeightFilter = "ALL" },
                            label = { Text("Tutti", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selectedWeightFilter == "A",
                            onClick = { selectedWeightFilter = "A" },
                            label = { Text("Seduta A", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selectedWeightFilter == "B",
                            onClick = { selectedWeightFilter = "B" },
                            label = { Text("Seduta B", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selectedWeightFilter == "C",
                            onClick = { selectedWeightFilter = "C" },
                            label = { Text("Seduta C", fontSize = 11.sp) }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val filteredWeights = if (selectedWeightFilter == "ALL") {
                        weightsList
                    } else {
                        weightsList.filter { it.seduta == null || it.seduta == selectedWeightFilter }
                    }

                    if (filteredWeights.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Nessun carico registrato per questo filtro.\nTocca 'Sincronizza Nuovi Pesi da Garmin' per scansionare le ultime sessioni svolte.",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    } else {
                        for (w in filteredWeights) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!w.seduta.isNullOrBlank()) {
                                        Surface(
                                            color = DarkCard,
                                            shape = RoundedCornerShape(4.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, GarminCyan.copy(alpha = 0.3f))
                                        ) {
                                            Text(
                                                text = w.seduta,
                                                color = GarminCyan,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = w.exercise,
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (w.weightKg > 0) "${w.weightKg.toInt()} kg" else "Corpo libero",
                                    color = GarminCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 1. Tasto Sincronizza Nuovi Pesi da Garmin
                    Button(
                        onClick = {
                            if (!isSyncingWeights) {
                                isSyncingWeights = true
                                statusMessage = "🔄 Scansione attività recenti su Garmin Connect in corso..."
                                coroutineScope.launch {
                                    val sRes = garminClient.syncWeights()
                                    if (sRes.isSuccess) {
                                        val (msg, newItems) = sRes.getOrThrow()
                                        if (newItems.isNotEmpty()) {
                                            weightsList = newItems
                                        }
                                        statusMessage = msg
                                        refreshWorkouts()
                                    } else {
                                        statusMessage = "❌ Errore sync pesi: ${sRes.exceptionOrNull()?.localizedMessage ?: "Errore connessione"}"
                                    }
                                    isSyncingWeights = false
                                }
                            }
                        },
                        enabled = !isSyncingWeights,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DarkCard,
                            disabledContainerColor = DarkCard.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSyncingWeights) {
                            CircularProgressIndicator(
                                color = GarminCyan,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scansione nuove attività...", color = GarminCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = null, tint = GarminCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("🔄 Sincronizza Nuovi Pesi da Garmin", color = GarminCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 2. Tasto Applica Nuovi Pesi alle Schede Garmin
                    Button(
                        onClick = {
                            if (!isApplyingWeights) {
                                isApplyingWeights = true
                                statusMessage = "⏳ Applicazione carichi registrati alle schede Garmin in corso..."
                                coroutineScope.launch {
                                    val aRes = garminClient.applyWeights(seduta = selectedWeightFilter)
                                    if (aRes.isSuccess) {
                                        statusMessage = aRes.getOrThrow()
                                        refreshWorkouts()
                                    } else {
                                        statusMessage = "❌ Errore: ${aRes.exceptionOrNull()?.localizedMessage ?: "Errore applicazione"}"
                                    }
                                    isApplyingWeights = false
                                }
                            }
                        },
                        enabled = !isApplyingWeights && weightsList.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GarminCyan,
                            disabledContainerColor = GarminCyan.copy(alpha = 0.4f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isApplyingWeights) {
                            CircularProgressIndicator(
                                color = DarkBackground,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Applicazione su Garmin...", color = DarkBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Default.Save, contentDescription = null, tint = DarkBackground, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            val applyLabel = if (selectedWeightFilter == "ALL") "Carica Nuovi Pesi su Tutte le Schede (A, B, C)"
                                             else "Carica Nuovi Pesi su Seduta $selectedWeightFilter"
                            Text(applyLabel, color = DarkBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Lista Allenamenti su Garmin
        item {
            Text(
                text = "Schede Attive su Garmin Connect",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (isLoading) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GarminCyan)
                }
            }
        } else if (workouts.isEmpty()) {
            item {
                Text(
                    text = "Nessun allenamento trovato o carica da Garmin.",
                    color = TextMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(workouts) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            isLoadingDetail = true
                            coroutineScope.launch {
                                val res = garminClient.getWorkoutDetail(item.workoutId)
                                if (res.isSuccess) {
                                    selectedDetailWorkout = res.getOrThrow()
                                } else {
                                    statusMessage = "❌ Errore lettura dettagli: ${res.exceptionOrNull()?.localizedMessage}"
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.workoutName,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Tipo: ${item.sportType} | ID: ${item.workoutId}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Icon(
                                imageVector = if (item.sportType.contains("run", ignoreCase = true)) Icons.Default.DirectionsRun else Icons.Default.FitnessCenter,
                                contentDescription = null,
                                tint = GarminCyan
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Riga Azioni: Dettagli, Modifica con AI, Elimina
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
                                            statusMessage = "❌ Errore lettura dettagli: ${res.exceptionOrNull()?.localizedMessage}"
                                        }
                                        isLoadingDetail = false
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = GarminCyan, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Dettagli", color = GarminCyan, fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    onEditWithAi?.invoke(item.workoutName, item.workoutId)
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = DarkSurface),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = GarminOrange, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Modifica AI", color = GarminOrange, fontSize = 12.sp)
                            }

                            IconButton(
                                onClick = { workoutToDelete = item },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = GarminRed.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Dialog Conferma Eliminazione
    if (workoutToDelete != null) {
        val item = workoutToDelete!!
        AlertDialog(
            onDismissRequest = { if (!isDeleting) workoutToDelete = null },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Elimina Allenamento",
                    color = GarminOrange,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Sei sicuro di voler eliminare \"${item.workoutName}\" (ID: ${item.workoutId}) da Garmin Connect?\n\nL'operazione è definitiva.",
                    color = TextPrimary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDeleting = true
                        coroutineScope.launch {
                            val res = garminClient.deleteWorkout(item.workoutId)
                            if (res.isSuccess) {
                                statusMessage = "✅ Allenamento \"${item.workoutName}\" eliminato con successo!"
                                refreshWorkouts()
                            } else {
                                statusMessage = "❌ Errore eliminazione: ${res.exceptionOrNull()?.localizedMessage}"
                            }
                            isDeleting = false
                            workoutToDelete = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GarminRed),
                    enabled = !isDeleting
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                    } else {
                        Text("Elimina", color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { workoutToDelete = null },
                    enabled = !isDeleting
                ) {
                    Text("Annulla", color = TextSecondary)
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
            containerColor = DarkSurface,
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
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        selectedDetailWorkout = null
                        isLoadingDetail = false
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Chiudi", tint = TextSecondary)
                    }
                }
            },
            text = {
                if (isLoadingDetail) {
                    Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = GarminCyan)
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
                            item {
                                Text(
                                    text = detail.description,
                                    color = TextSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                        }
                        if (detail.steps.isEmpty()) {
                            item {
                                Text(
                                    text = "Nessun passo strutturato trovato per questo allenamento.",
                                    color = TextMuted,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            items(detail.steps) { step ->
                                Surface(
                                    color = DarkCard,
                                    shape = RoundedCornerShape(8.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = when (step.stepType) {
                                                    "warmup" -> "🔥 Riscaldamento #${step.stepOrder}"
                                                    "cooldown" -> "🧊 Defaticamento #${step.stepOrder}"
                                                    "recovery" -> "⏳ Recupero #${step.stepOrder}"
                                                    else -> "🏋️ Passo #${step.stepOrder}"
                                                },
                                                color = if (step.stepType == "recovery") GarminOrange else GarminCyan,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp
                                            )
                                            val condText = when {
                                                step.endCondition.contains("lap") -> "Tasto LAP"
                                                step.endCondition.contains("time") -> "${step.endConditionValue.toInt()}s"
                                                step.endCondition.contains("reps") || step.endCondition.contains("iteration") -> "${step.endConditionValue.toInt()} reps"
                                                else -> step.endCondition
                                            }
                                            Text(text = condText, color = TextMuted, fontSize = 12.sp)
                                        }
                                        if (step.exerciseName.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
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
                                                color = GarminGreen,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        if (step.notes.isNotBlank()) {
                                            Text(text = step.notes, color = TextSecondary, fontSize = 11.sp)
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
                        colors = ButtonDefaults.buttonColors(containerColor = GarminCyan)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = DarkBackground, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modifica con AI", color = DarkBackground, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    selectedDetailWorkout = null
                    isLoadingDetail = false
                }) {
                    Text("Chiudi", color = TextSecondary)
                }
            }
        )
    }
}
