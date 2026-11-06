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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ChatMessageItem
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun ScannerScreen(
    geminiClient: GeminiApiClient,
    garminClient: GarminApiClient,
    messages: SnapshotStateList<ChatMessageItem>,
    initialPrompt: String? = null,
    onInitialPromptConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("garmin_coach_prefs", Context.MODE_PRIVATE) }
    var effectiveApiKey by remember { mutableStateOf(prefs.getString("gemini_api_key", "").orEmpty()) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(effectiveApiKey) }

    val coroutineScope = rememberCoroutineScope()
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var inputText by remember { mutableStateOf("") }
    var isAnalyzing by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    var showQuickCommands by remember { mutableStateOf(false) }
    var showWorkoutPicker by remember { mutableStateOf(false) }
    var workoutsForPicker by remember { mutableStateOf<List<GarminApiClient.WorkoutItemModel>>(emptyList()) }
    var isLoadingPicker by remember { mutableStateOf(false) }

    // Gestione prompt iniziale passato dall'elenco allenamenti
    LaunchedEffect(initialPrompt) {
        if (!initialPrompt.isNullOrBlank()) {
            inputText = initialPrompt
            onInitialPromptConsumed?.invoke()
        }
    }

    // Auto-scroll verso il fondo quando arrivano nuovi messaggi
    LaunchedEffect(messages.size, isAnalyzing) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun sendMessage(text: String, bitmap: Bitmap? = null) {
        val userMsg = text.trim()
        if (userMsg.isBlank() && bitmap == null) return

        messages.add(
            ChatMessageItem(
                role = "user",
                text = if (userMsg.isNotBlank()) userMsg else "📸 Analizza questa foto della scheda d'allenamento"
            )
        )
        inputText = ""
        showQuickCommands = false
        isAnalyzing = true

        coroutineScope.launch {
            val historyPairs = messages.map { it.role to it.text }
            val res = geminiClient.analyzeWorkout(
                apiKey = effectiveApiKey,
                imageBitmap = bitmap,
                userText = userMsg,
                chatHistory = historyPairs
            )
            if (res.isSuccess) {
                val aiResp = res.getOrThrow()
                messages.add(
                    ChatMessageItem(
                        role = "assistant",
                        text = aiResp.message,
                        proposalJson = aiResp.proposalJson
                    )
                )
                selectedBitmap = null
            } else {
                messages.add(
                    ChatMessageItem(
                        role = "assistant",
                        text = "❌ Errore durante l'elaborazione: ${res.exceptionOrNull()?.localizedMessage ?: "Errore di connessione"}"
                    )
                )
            }
            isAnalyzing = false
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            selectedBitmap = bitmap
            sendMessage("Analizza questa scheda ed estrai tutti gli esercizi per Garmin Connect.", bitmap)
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
                    sendMessage("Analizza questa scheda ed estrai tutti gli esercizi per Garmin Connect.", bitmap)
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
                    text = "Assistente Allenamenti AI",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Chat rapida & Scanner Schede Garmin",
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
                        tint = if (effectiveApiKey.isNotBlank()) GarminCyan else TextSecondary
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

        Spacer(modifier = Modifier.height(10.dp))

        // Anteprima Foto se selezionata
        selectedBitmap?.let { bmp ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp),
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

        // Cronologia Messaggi Chat
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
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
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isUser) GarminCyan.copy(alpha = 0.4f) else DarkBorder
                        ),
                        modifier = Modifier.widthIn(max = 330.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = msg.text,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )

                            // Se l'assistente ha generato una proposta, mostra pulsante per caricarla su Garmin Connect
                            if (!isUser && !msg.proposalJson.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                var isUploadingProposal by remember { mutableStateOf(false) }
                                var uploadSuccessMessage by remember { mutableStateOf<String?>(null) }

                                if (uploadSuccessMessage != null) {
                                    Text(
                                        text = uploadSuccessMessage.orEmpty(),
                                        color = GarminGreen,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Button(
                                        onClick = {
                                            isUploadingProposal = true
                                            coroutineScope.launch {
                                                val upRes = garminClient.uploadWorkout(msg.proposalJson)
                                                if (upRes.isSuccess) {
                                                    uploadSuccessMessage = "🎉 Caricato con successo su Garmin Connect! (ID: ${upRes.getOrThrow()})"
                                                } else {
                                                    uploadSuccessMessage = "❌ Errore caricamento: ${upRes.exceptionOrNull()?.localizedMessage}"
                                                }
                                                isUploadingProposal = false
                                            }
                                        },
                                        enabled = !isUploadingProposal,
                                        colors = ButtonDefaults.buttonColors(containerColor = GarminCyan),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isUploadingProposal) {
                                            CircularProgressIndicator(
                                                color = DarkBackground,
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Invio a Garmin...", color = DarkBackground, fontSize = 12.sp)
                                        } else {
                                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = DarkBackground, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Carica subito su Garmin Connect",
                                                color = DarkBackground,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isAnalyzing) {
                item {
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = GarminCyan,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "L'assistente sta elaborando la richiesta...",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // Comandi Rapidi '/' (solo comandi conversazionali/modifica utili, nessun doppione della schermata Allenamenti)
        if (showQuickCommands || inputText.startsWith("/")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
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
                    label = { Text("✏️ /seleziona_e_modifica", fontSize = 12.sp, color = GarminCyan) }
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
                        inputText = "Modifica il tempo di recupero tra le serie impostandolo a 90 secondi."
                        showQuickCommands = false
                    },
                    label = { Text("⏳ /recupero_90s", fontSize = 12.sp, color = GarminOrange) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Aggiungi 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    },
                    label = { Text("➕ /aggiungi_serie", fontSize = 12.sp, color = GarminGreen) }
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Togli 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    },
                    label = { Text("➖ /togli_serie", fontSize = 12.sp, color = TextPrimary) }
                )
            }
        }

        // Barra Input con Tasto '/'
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
                placeholder = { Text("Scrivi o tocca '/'...", color = TextMuted, fontSize = 14.sp) },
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
                        sendMessage(inputText, selectedBitmap)
                    }
                },
                modifier = Modifier.background(GarminCyan, RoundedCornerShape(24.dp))
            ) {
                Icon(Icons.Default.Send, contentDescription = "Invia", tint = DarkBackground)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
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
                            Card(
                                onClick = {
                                    showWorkoutPicker = false
                                    inputText = "Voglio modificare l'allenamento '${w.workoutName}' (ID: ${w.workoutId}). Ecco cosa vorrei cambiare: "
                                },
                                colors = CardDefaults.cardColors(containerColor = DarkCard),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.FitnessCenter,
                                        contentDescription = null,
                                        tint = GarminCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = w.workoutName,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "ID: ${w.workoutId} • ${w.sportType}",
                                            color = TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWorkoutPicker = false }) {
                    Text("Chiudi", color = GarminCyan)
                }
            }
        )
    }

    // Dialog Configurazione Chiave API Gemini
    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Chiave API Google Gemini",
                    color = GarminCyan,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Inserisci la tua chiave API personale di Google AI Studio (opzionale, se lasci vuoto viene usato il serverless del bot gratuito).",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        placeholder = { Text("AIzaSy...", color = TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GarminCyan,
                            unfocusedBorderColor = DarkBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        effectiveApiKey = apiKeyInput.trim()
                        prefs.edit().putString("gemini_api_key", effectiveApiKey).apply()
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
