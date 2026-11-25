package it.franco.garmincoach.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ChatMessageItem
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.SkeletonBox
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SoftInnerShape
import it.franco.garmincoach.ui.components.softPressScale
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
    val haptic = LocalHapticFeedback.current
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

    LaunchedEffect(initialPrompt) {
        if (!initialPrompt.isNullOrBlank()) {
            inputText = initialPrompt
            onInitialPromptConsumed?.invoke()
        }
    }

    LaunchedEffect(messages.size, isAnalyzing) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun sendMessage(text: String, bitmap: Bitmap? = null) {
        val userMsg = text.trim()
        if (userMsg.isBlank() && bitmap == null) return

        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        messages.add(
            ChatMessageItem(
                role = "user",
                text = if (userMsg.isNotBlank()) userMsg else "Analizza questa foto della scheda d'allenamento"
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
                        text = "Errore durante l'elaborazione: ${res.exceptionOrNull()?.localizedMessage ?: "Errore di connessione"}"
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
            .background(BgBase)
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Assistente AI",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Chat rapida & Scanner Schede",
                    color = TextMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = { showApiKeyDialog = true },
                    modifier = Modifier
                        .size(48.dp)
                        .background(BgSurface, SoftInnerShape)
                ) {
                    Icon(
                        Icons.Default.Key,
                        contentDescription = "Chiave API Gemini",
                        tint = if (effectiveApiKey.isNotBlank()) Accent else TextMuted
                    )
                }

                IconButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    modifier = Modifier
                        .size(48.dp)
                        .background(BgSurface, SoftInnerShape)
                ) {
                    Icon(Icons.Default.Image, contentDescription = "Galleria", tint = Accent)
                }

                IconButton(
                    onClick = { cameraLauncher.launch() },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Accent, SoftInnerShape)
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = "Scatta Foto", tint = OnAccent)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Anteprima Foto se selezionata
        selectedBitmap?.let { bmp ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp),
                shape = SoftInnerShape,
                color = BgHover,
                border = BorderStroke(1.dp, BorderGlass)
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Foto Scheda",
                        modifier = Modifier.fillMaxSize()
                    )
                    IconButton(
                        onClick = { selectedBitmap = null },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Rimuovi", tint = TextPrimary)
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
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                items = messages,
                key = { it.id },
                contentType = { if (it.role == "user") "user_msg" else "assistant_msg" }
            ) { msg ->
                val isUser = msg.role == "user"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (isUser) BgHover else BgSurface,
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (isUser) 18.dp else 6.dp,
                            bottomEnd = if (isUser) 6.dp else 18.dp
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isUser) Accent.copy(alpha = 0.4f) else BorderGlass
                        ),
                        modifier = Modifier.widthIn(max = 330.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = msg.text,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )

                            if (!isUser && !msg.proposalJson.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                var isUploadingProposal by remember { mutableStateOf(false) }
                                var uploadSuccessMessage by remember { mutableStateOf<String?>(null) }
                                var uploadError by remember { mutableStateOf(false) }

                                if (uploadSuccessMessage != null) {
                                    Text(
                                        text = uploadSuccessMessage.orEmpty(),
                                        color = if (uploadError) Danger else Success,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TabularTextStyle
                                    )
                                } else {
                                    val uploadInteraction = remember { MutableInteractionSource() }
                                    Button(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            isUploadingProposal = true
                                            coroutineScope.launch {
                                                val upRes = garminClient.uploadWorkout(msg.proposalJson)
                                                if (upRes.isSuccess) {
                                                    uploadError = false
                                                    uploadSuccessMessage = "Caricato su Garmin Connect (ID: ${upRes.getOrThrow()})"
                                                } else {
                                                    uploadError = true
                                                    uploadSuccessMessage = "Errore caricamento: ${upRes.exceptionOrNull()?.localizedMessage}"
                                                }
                                                isUploadingProposal = false
                                            }
                                        },
                                        interactionSource = uploadInteraction,
                                        enabled = !isUploadingProposal,
                                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                                        shape = PillShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .softPressScale(uploadInteraction)
                                    ) {
                                        if (isUploadingProposal) {
                                            CircularProgressIndicator(
                                                color = OnAccent,
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Invio a Garmin...", color = OnAccent, fontSize = 12.sp)
                                        } else {
                                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = OnAccent, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Carica subito su Garmin Connect",
                                                color = OnAccent,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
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
                item(key = "analyzing_indicator", contentType = "analyzing") {
                    Row(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = Accent,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Elaborazione in corso...",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // Comandi Rapidi '/'
        if (showQuickCommands || inputText.startsWith("/")) {
            val chipColors = SuggestionChipDefaults.suggestionChipColors(
                containerColor = BgSurface,
                labelColor = TextPrimary,
                iconContentColor = Accent
            )
            val chipBorder = SuggestionChipDefaults.suggestionChipBorder(
                enabled = true,
                borderColor = BorderSubtle
            )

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
                    shape = PillShape,
                    icon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("/seleziona_e_modifica", fontSize = 12.sp) },
                    colors = chipColors,
                    border = chipBorder
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Imposta il tasto LAP come completamento per la mobilità nel riscaldamento in palestra, e dopo il riscaldamento nella corsa per tecnica e preparazione prima delle ripetute."
                        showQuickCommands = false
                    },
                    shape = PillShape,
                    icon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("/lap_riscaldamento", fontSize = 12.sp) },
                    colors = chipColors,
                    border = chipBorder
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Modifica il tempo di recupero tra le serie impostandolo a 90 secondi."
                        showQuickCommands = false
                    },
                    shape = PillShape,
                    icon = { Icon(Icons.Default.HourglassBottom, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("/recupero_90s", fontSize = 12.sp) },
                    colors = chipColors,
                    border = chipBorder
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Aggiungi 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    },
                    shape = PillShape,
                    icon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("/aggiungi_serie", fontSize = 12.sp) },
                    colors = chipColors,
                    border = chipBorder
                )
                SuggestionChip(
                    onClick = {
                        inputText = "Togli 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    },
                    shape = PillShape,
                    icon = { Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("/togli_serie", fontSize = 12.sp) },
                    colors = chipColors,
                    border = chipBorder
                )
            }
        }

        // Barra Input con Tasto '/'
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = { showQuickCommands = !showQuickCommands },
                modifier = Modifier
                    .size(48.dp)
                    .background(if (showQuickCommands) Accent else BgSurface, SoftInnerShape)
            ) {
                Text(
                    text = "/",
                    color = if (showQuickCommands) OnAccent else Accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        "Scrivi o tocca '/'...",
                        color = TextSubtle,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = BgSurface,
                    unfocusedContainerColor = BgSurface,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = Accent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = SoftInnerShape,
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = {
                    if (inputText.isNotBlank() && !isAnalyzing) {
                        sendMessage(inputText, selectedBitmap)
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(Accent, SoftInnerShape)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Invia", tint = OnAccent)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }

    // Dialog Selezione Allenamento per Modifica con AI
    if (showWorkoutPicker) {
        AlertDialog(
            onDismissRequest = { showWorkoutPicker = false },
            containerColor = BgSurface,
            shape = SoftDialogShape,
            title = {
                Text(
                    text = "Seleziona Allenamento da Modificare",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp
                )
            },
            text = {
                if (isLoadingPicker) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(48.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(48.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(48.dp))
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
                        items(
                            items = workoutsForPicker,
                            key = { it.workoutId },
                            contentType = { "picker_workout" }
                        ) { w ->
                            Card(
                                onClick = {
                                    showWorkoutPicker = false
                                    inputText = "Voglio modificare l'allenamento '${w.workoutName}' (ID: ${w.workoutId}). Ecco cosa vorrei cambiare: "
                                },
                                colors = CardDefaults.cardColors(containerColor = BgHover),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = SoftInnerShape,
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
                                        tint = Accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = w.workoutName,
                                            color = TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "ID: ${w.workoutId} • ${w.sportType}",
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            style = TabularTextStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
                    Text("Chiudi", color = Accent)
                }
            }
        )
    }

    // Dialog Configurazione Chiave API Gemini
    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = BgSurface,
            shape = SoftDialogShape,
            title = {
                Text(
                    text = "Chiave API Google Gemini",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Inserisci la tua chiave API personale di Google AI Studio (opzionale, se lasci vuoto viene usato il serverless del bot gratuito).",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        placeholder = { Text("AIzaSy...", color = TextSubtle) },
                        shape = SoftInnerShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = BorderSubtle,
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
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text("Salva", color = OnAccent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Annulla", color = TextMuted)
                }
            }
        )
    }
}
