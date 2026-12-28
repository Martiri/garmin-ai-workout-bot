package it.franco.garmincoach.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ChatMessageItem
import it.franco.garmincoach.data.GarminApiClient
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.components.DockClearance
import it.franco.garmincoach.ui.components.GlassIconButton
import it.franco.garmincoach.ui.components.GlassPillChip
import it.franco.garmincoach.ui.components.GlassPrimaryButton
import it.franco.garmincoach.ui.components.GlassTier
import it.franco.garmincoach.ui.components.SkeletonBox
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SoftInnerShape
import it.franco.garmincoach.ui.components.SquircleIconBadge
import it.franco.garmincoach.ui.components.TypingIndicatorBubble
import it.franco.garmincoach.ui.components.softPressScale
import it.franco.garmincoach.ui.components.solidGlassSurface
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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
    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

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
            .background(Color.Transparent)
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
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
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
                GlassIconButton(
                    icon = Icons.Rounded.Key,
                    contentDescription = "Chiave API Gemini",
                    tint = if (effectiveApiKey.isNotBlank()) Accent else TextMuted,
                    size = 42.dp,
                    onClick = { showApiKeyDialog = true }
                )

                GlassIconButton(
                    icon = Icons.Rounded.Image,
                    contentDescription = "Galleria",
                    tint = Accent,
                    size = 42.dp,
                    onClick = { galleryLauncher.launch("image/*") }
                )

                GlassIconButton(
                    icon = Icons.Rounded.PhotoCamera,
                    contentDescription = "Scatta Foto",
                    tint = OnPrimary,
                    containerColor = Primary,
                    borderColor = Accent.copy(alpha = 0.45f),
                    size = 42.dp,
                    onClick = { cameraLauncher.launch() }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Anteprima Foto se selezionata
        AnimatedVisibility(
            visible = selectedBitmap != null,
            enter = fadeIn(tween(180)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(tween(120)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
        ) {
            selectedBitmap?.let { bmp ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .height(132.dp)
                        .solidGlassSurface(16.dp, tier = GlassTier.WELL),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Foto Scheda",
                        modifier = Modifier.fillMaxSize()
                    )
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Rimuovi",
                        tint = TextPrimary,
                        size = 34.dp,
                        onClick = { selectedBitmap = null },
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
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
                val bubbleShape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomStart = if (isUser) 20.dp else 6.dp,
                    bottomEnd = if (isUser) 6.dp else 20.dp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 330.dp)
                            .clip(bubbleShape)
                            .then(
                                if (isUser) {
                                    Modifier
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(ElectricBlue.copy(alpha = 0.28f), Primary.copy(alpha = 0.16f))
                                            ),
                                            bubbleShape
                                        )
                                        .border(
                                            1.dp,
                                            Brush.verticalGradient(
                                                listOf(Accent.copy(alpha = 0.52f), ElectricBlue.copy(alpha = 0.20f))
                                            ),
                                            bubbleShape
                                        )
                                } else {
                                    Modifier
                                        .background(
                                            Brush.verticalGradient(listOf(BgSurfaceTop, BgSurfaceBottom)),
                                            bubbleShape
                                        )
                                        .border(
                                            1.dp,
                                            Brush.verticalGradient(listOf(GlassBevelTop, GlassBevelBottom)),
                                            bubbleShape
                                        )
                                }
                            )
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

                                AnimatedContent(
                                    targetState = uploadSuccessMessage,
                                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                                    label = "upload_proposal_state"
                                ) { resultMsg ->
                                    if (resultMsg != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (uploadError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = if (uploadError) Danger else Success,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = resultMsg,
                                                color = if (uploadError) Danger else Success,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TabularTextStyle
                                            )
                                        }
                                    } else {
                                        GlassPrimaryButton(
                                            text = "Carica subito su Garmin Connect",
                                            icon = Icons.Rounded.CloudUpload,
                                            isLoading = isUploadingProposal,
                                            loadingText = "Invio a Garmin...",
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
                                            modifier = Modifier.fillMaxWidth()
                                        )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        TypingIndicatorBubble()
                    }
                }
            }
        }

        // Comandi Rapidi '/'
        AnimatedVisibility(
            visible = showQuickCommands || inputText.startsWith("/"),
            enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
            exit = fadeOut(tween(120)) + shrinkVertically(spring(stiffness = 420f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassPillChip(
                    label = "/seleziona_e_modifica",
                    selected = false,
                    icon = Icons.Rounded.Edit,
                    accentColor = Accent,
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
                    }
                )
                GlassPillChip(
                    label = "/lap_riscaldamento",
                    selected = false,
                    icon = Icons.Rounded.Timer,
                    accentColor = Accent,
                    onClick = {
                        inputText = "Imposta il tasto LAP come completamento per la mobilità nel riscaldamento in palestra, e dopo il riscaldamento nella corsa per tecnica e preparazione prima delle ripetute."
                        showQuickCommands = false
                    }
                )
                GlassPillChip(
                    label = "/recupero_90s",
                    selected = false,
                    icon = Icons.Rounded.HourglassBottom,
                    accentColor = Warning,
                    onClick = {
                        inputText = "Modifica il tempo di recupero tra le serie impostandolo a 90 secondi."
                        showQuickCommands = false
                    }
                )
                GlassPillChip(
                    label = "/aggiungi_serie",
                    selected = false,
                    icon = Icons.Rounded.Add,
                    accentColor = Success,
                    onClick = {
                        inputText = "Aggiungi 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    }
                )
                GlassPillChip(
                    label = "/togli_serie",
                    selected = false,
                    icon = Icons.Rounded.Remove,
                    accentColor = Danger,
                    onClick = {
                        inputText = "Togli 1 serie a tutti gli esercizi di questo allenamento."
                        showQuickCommands = false
                    }
                )
            }
        }

        // Barra Composer Glass Pill unificata
        val canSend = inputText.isNotBlank() && !isAnalyzing
        val sendBg by animateColorAsState(
            targetValue = if (canSend) Primary else BgElevated,
            animationSpec = tween(200),
            label = "composer_send_bg"
        )
        val sendTint by animateColorAsState(
            targetValue = if (canSend) OnPrimary else TextSubtle,
            animationSpec = tween(200),
            label = "composer_send_tint"
        )
        val sendScale by animateFloatAsState(
            targetValue = if (canSend) 1f else 0.92f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
            label = "composer_send_scale"
        )
        val slashRotation by animateFloatAsState(
            targetValue = if (showQuickCommands) 45f else 0f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
            label = "composer_slash_rotation"
        )
        val slashBg by animateColorAsState(
            targetValue = if (showQuickCommands) Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f),
            animationSpec = tween(180),
            label = "composer_slash_bg"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = if (isImeVisible) 8.dp else DockClearance)
                .solidGlassSurface(26.dp, tier = GlassTier.STANDARD)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val slashInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .softPressScale(slashInteraction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .background(slashBg, CircleShape)
                    .clickable(
                        interactionSource = slashInteraction,
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showQuickCommands = !showQuickCommands
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Comandi rapidi",
                    tint = if (showQuickCommands) Accent else TextMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = slashRotation }
                )
            }

            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        "Scrivi o usa comandi rapidi...",
                        color = TextSubtle,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = Accent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )

            val sendInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = sendScale
                        scaleY = sendScale
                    }
                    .softPressScale(sendInteraction, pressedScale = 0.90f)
                    .clip(CircleShape)
                    .background(sendBg, CircleShape)
                    .clickable(
                        interactionSource = sendInteraction,
                        indication = null,
                        enabled = canSend,
                        onClick = { sendMessage(inputText, selectedBitmap) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Invia",
                    tint = sendTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    // ModalBottomSheet Selezione Allenamento (Solid Glass opaco)
    if (showWorkoutPicker) {
        ModalBottomSheet(
            onDismissRequest = { showWorkoutPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = BgSheet,
            contentColor = TextPrimary,
            scrimColor = Color(0x99000000)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Seleziona Allenamento",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = TextMuted,
                        size = 36.dp,
                        onClick = { showWorkoutPicker = false }
                    )
                }

                if (isLoadingPicker) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                        SkeletonBox(modifier = Modifier.fillMaxWidth().height(56.dp))
                    }
                } else if (workoutsForPicker.isEmpty()) {
                    Text("Nessun allenamento trovato su Garmin Connect.", color = TextMuted)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = workoutsForPicker,
                            key = { it.workoutId },
                            contentType = { "picker_workout" }
                        ) { w ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .solidGlassSurface(16.dp, tier = GlassTier.WELL)
                                    .clickable {
                                        showWorkoutPicker = false
                                        inputText = "Voglio modificare l'allenamento '${w.workoutName}' (ID: ${w.workoutId}). Ecco cosa vorrei cambiare: "
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SquircleIconBadge(
                                    icon = Icons.Rounded.FitnessCenter,
                                    tint = Accent,
                                    size = 38.dp,
                                    iconSize = 19.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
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
                                        style = MonoTabularTextStyle,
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

    // Dialog Configurazione Chiave API Gemini
    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = BgSheet,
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
                GlassPrimaryButton(
                    text = "Salva",
                    onClick = {
                        effectiveApiKey = apiKeyInput.trim()
                        prefs.edit().putString("gemini_api_key", effectiveApiKey).apply()
                        showApiKeyDialog = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Annulla", color = TextMuted)
                }
            }
        )
    }
}
