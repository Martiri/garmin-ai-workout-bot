package it.franco.garmincoach.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun ScannerScreen(
    geminiClient: GeminiApiClient,
    garminClient: GarminApiClient,
    apiKey: String,
    initialPrompt: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("garmin_coach_prefs", Context.MODE_PRIVATE) }
    var effectiveApiKey by remember { mutableStateOf(apiKey.ifBlank { prefs.getString("gemini_api_key", "").orEmpty() }) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(effectiveApiKey) }

    val coroutineScope = rememberCoroutineScope()
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var inputText by remember { mutableStateOf("") }
    var isAnalyzing by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<Pair<String, String>>() }

    var showQuickCommands by remember { mutableStateOf(false) }
    var showWorkoutPicker by remember { mutableStateOf(false) }
    var workoutsForPicker by remember { mutableStateOf<List<GarminApiClient.WorkoutItemModel>>(emptyList()) }
    var isLoadingPicker by remember { mutableStateOf(false) }

    LaunchedEffect(initialPrompt) {
        if (!initialPrompt.isNullOrBlank()) {
            inputText = initialPrompt
            messages.add("assistant" to "Pronto a modificare l'allenamento! Scrivi i dettagli della modifica da apportare oppure usa i comandi rapidi sotto.")
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            selectedBitmap = bitmap
            messages.add("user" to "📸 Foto della scheda scattata. Avvio analisi...")
            isAnalyzing = true
            coroutineScope.launch {
                val res = geminiClient.analyzeWorkoutSheet(
                    apiKey = effectiveApiKey,
                    imageBitmap = bitmap,
                    userText = "Analizza questa scheda ed estrai tutti gli esercizi per Garmin Connect.",
                    chatHistory = messages
                )
                if (res.isSuccess) {
                    messages.add("assistant" to res.getOrThrow())
                } else {
                    messages.add("assistant" to "❌ Errore durante l'analisi: ${res.exceptionOrNull()?.localizedMessage}")
                }
                isAnalyzing = false
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val inputStream = context.contentResolver.openInputStream(uri)
                val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                inputStream?.close()
                if (bitmap != null) {
                    selectedBitmap = bitmap
                    messages.add("user" to "🖼️ Immagine scheda caricata. Avvio analisi...")
                    isAnalyzing = true
                    coroutineScope.launch {
                        val res = geminiClient.analyzeWorkoutSheet(
                            apiKey = effectiveApiKey,
                            imageBitmap = bitmap,
                            userText = "Analizza questa scheda ed estrai tutti gli esercizi per Garmin Connect.",
                            chatHistory = messages
                        )
                        if (res.isSuccess) {
                            messages.add("assistant" to res.getOrThrow())
                        } else {
                            messages.add("assistant" to "❌ Errore durante l'analisi: ${res.exceptionOrNull()?.localizedMessage}")
                        }
                        isAnalyzing = false
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Scanner Schede & AI",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Gemini 3.8 Flash Multimodale",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = { showApiKeyDialog = true },
                    modifier = Modifier.background(DarkSurface, RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        Icons.Default.Key,
                        contentDescription = "Chiave API Gemini",
                        tint = if (effectiveApiKey.isNotBlank()) GarminCyan else GarminOrange
                    )
                }

                IconButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    modifier = Modifier.background(DarkSurface, RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.Image, contentDescription = "Galleria", tint = GarminCyan)
                }

                IconButton(
                    onClick = { cameraLauncher.launch() },
                    modifier = Modifier.background(GarminCyan, RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = "Scatta Foto", tint = DarkBackground)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Box Anteprima Foto se presente
        selectedBitmap?.let { bmp ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                shape = RoundedCornerShape(12.dp),
                color = DarkCard
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Foto Scheda",
                        modifier = Modifier.fillMaxSize()
                    )
                    IconButton(onClick = { selectedBitmap = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Rimuovi", tint = Color.White)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Area Messaggi / Chat
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.DocumentScanner,
                                contentDescription = null,
                                tint = GarminCyan,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Scatta una foto della scheda d'allenamento",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Oppure scrivi le modifiche direttamente qui sotto",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                items(messages) { (role, text) ->
                    val isUser = role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (isUser) DarkCard else DarkSurface,
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (isUser) 16.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 16.dp
                            ),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (isUser) GarminCyan.copy(alpha = 0.4f) else DarkBorder),
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            Text(
                                text = text,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }

            if (isAnalyzing) {
                item {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = GarminCyan,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(text = "Gemini sta elaborando la scheda...", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }

        // Barra Comandi Rapidi '/' (visibile con pulsante '/' o digitando '/')
        if (showQuickCommands || inputText.startsWith("/")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SuggestionChip(
                    onClick = {
                        isLoadingPicker = true
                        showWorkoutPicker = true
                        showQuickCommands = false
                        coroutineScope.launch {
                            val res = garminClient.getWorkouts()
                            if (res.isSuccess) {
                                workoutsForPicker = res.getOrThrow()
                            }
                            isLoadingPicker = false
                        }
                    },
                    label = { Text("✏️ /modifica_allenamento", fontSize = 12.sp, color = GarminCyan) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Imposta il tasto LAP come completamento per la mobilità nel riscaldamento in palestra, e dopo il riscaldamento nella corsa per tecnica e preparazione prima delle ripetute."
                        showQuickCommands = false
                    },
                    label = { Text("⏱️ /lap_riscaldamento", fontSize = 12.sp, color = GarminCyan) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Applica automaticamente i carichi registrati durante l'ultimo allenamento alle rispettive serie e ripetute."
                        showQuickCommands = false
                    },
                    label = { Text("⚖️ /pesi_automatici", fontSize = 12.sp, color = GarminCyan) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Imposta la scheda palestra per la Settimana W"
                        showQuickCommands = false
                    },
                    label = { Text("📅 /settimana_palestra", fontSize = 12.sp, color = TextPrimary) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Imposta la tabella di corsa e traino Volpe per la Settimana W"
                        showQuickCommands = false
                    },
                    label = { Text("🏃 /volpe_corsa", fontSize = 12.sp, color = TextPrimary) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Modifica il tempo di recupero tra le serie impostandolo a 90 secondi."
                        showQuickCommands = false
                    },
                    label = { Text("⏳ /recupero", fontSize = 12.sp, color = GarminOrange) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Ricalcola e rigenera l'intera proposta JSON della scheda secondo le nuove indicazioni."
                        showQuickCommands = false
                    },
                    label = { Text("🔄 /rigenera_scheda", fontSize = 12.sp, color = GarminGreen) }
                )
            }
        }

        // Input Bar con tasto '/'
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { showQuickCommands = !showQuickCommands },
                modifier = Modifier
                    .background(if (showQuickCommands) GarminCyan else DarkSurface, RoundedCornerShape(20.dp))
                    .size(42.dp)
            ) {
                Text(
                    text = "/",
                    color = if (showQuickCommands) DarkBackground else GarminCyan,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Scrivi una modifica o tocca '/'...", color = TextMuted, fontSize = 14.sp) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = DarkSurface,
                    unfocusedContainerColor = DarkSurface,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = GarminCyan,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = {
                    if (inputText.isNotBlank() && !isAnalyzing) {
                        val textToSend = inputText
                        inputText = ""
                        showQuickCommands = false
                        messages.add("user" to textToSend)
                        isAnalyzing = true
                        coroutineScope.launch {
                            val res = geminiClient.analyzeWorkoutSheet(
                                apiKey = effectiveApiKey,
                                imageBitmap = selectedBitmap,
                                userText = textToSend,
                                chatHistory = messages
                            )
                            if (res.isSuccess) {
                                messages.add("assistant" to res.getOrThrow())
                            } else {
                                messages.add("assistant" to "❌ Errore: ${res.exceptionOrNull()?.localizedMessage}")
                            }
                            isAnalyzing = false
                        }
                    }
                },
                modifier = Modifier.background(GarminCyan, RoundedCornerShape(24.dp))
            ) {
                Icon(Icons.Default.Send, contentDescription = "Invia", tint = DarkBackground)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }

    // Dialog Selezione Allenamento per Modifica con AI
    if (showWorkoutPicker) {
        AlertDialog(
            onDismissRequest = { showWorkoutPicker = false },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Seleziona Allenamento da Modificare",
                    color = GarminCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                if (isLoadingPicker) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = GarminCyan)
                    }
                } else if (workoutsForPicker.isEmpty()) {
                    Text("Nessun allenamento trovato su Garmin Connect.", color = TextMuted)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 350.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(workoutsForPicker) { w ->
                            Surface(
                                color = DarkCard,
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    showWorkoutPicker = false
                                    inputText = "Voglio modificare l'allenamento '${w.workoutName}' (ID: ${w.workoutId}). Modifica: "
                                    messages.add("assistant" to "Selezionato '${w.workoutName}'. Indicami cosa vuoi cambiare (esercizi, pesi, recuperi o riscaldamento con tasto LAP)!")
                                }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(text = w.workoutName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(text = "Tipo: ${w.sportType} | ID: ${w.workoutId}", color = TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showWorkoutPicker = false }) {
                    Text("Annulla", color = TextSecondary)
                }
            }
        )
    }

    // Dialog Configurazione Chiave Gemini API
    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Chiave API Gemini",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Inserisci la tua Gemini API Key gratuita (da Google AI Studio) per abilitare la scansione delle schede e la chat con Gemini 3.8 Flash:",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        placeholder = { Text("AIzaSy...", color = TextMuted) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val key = apiKeyInput.trim()
                        effectiveApiKey = key
                        prefs.edit().putString("gemini_api_key", key).apply()
                        showApiKeyDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GarminCyan)
                ) {
                    Text("Salva", color = DarkBackground, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Annulla", color = TextSecondary)
                }
            }
        )
    }
}
