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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun WorkoutScreen(
    garminClient: GarminApiClient,
    onEditWithAi: ((workoutName: String, workoutId: Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var workouts by remember { mutableStateOf<List<GarminApiClient.WorkoutItemModel>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var selectedWeek by remember { mutableIntStateOf(1) }
    var selectedPlan by remember { mutableStateOf("PALESTRA") } // PALESTRA o VOLPE

    var workoutToDelete by remember { mutableStateOf<GarminApiClient.WorkoutItemModel?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    var selectedDetailWorkout by remember { mutableStateOf<GarminApiClient.WorkoutDetailModel?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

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
                    Text(
                        text = "Settimana Selezionata: W$selectedWeek",
                        color = GarminCyan,
                        fontSize = 14.sp,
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

                    Button(
                        onClick = {
                            coroutineScope.launch {
                                statusMessage = "🚀 Aggiorno scheda W$selectedWeek su Garmin Connect..."
                                // Invio tramite API
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GarminCyan),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, tint = DarkBackground)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Aggiorna Scheda W$selectedWeek su Garmin",
                            color = DarkBackground,
                            fontWeight = FontWeight.Bold
                        )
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
                        Text(
                            text = "⚖️ Ultimi Carichi Registrati",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(text = "Seduta B (W1)", color = TextSecondary, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    val weights = listOf(
                        "Leg Extension" to "30 kg",
                        "Lat Machine" to "40 kg",
                        "Leg Curl Seduto" to "35 kg",
                        "Chest Press Presa Neutra" to "35 kg",
                        "Adduzioni Anca" to "40 kg"
                    )

                    for ((ex, kg) in weights) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = ex, color = TextSecondary, fontSize = 14.sp)
                            Text(text = kg, color = GarminCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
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
