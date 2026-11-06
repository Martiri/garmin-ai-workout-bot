package it.franco.garmincoach.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.GeminiApiClient
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun ScannerScreen(
    geminiClient: GeminiApiClient,
    apiKey: String,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var inputText by remember { mutableStateOf("") }
    var isAnalyzing by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<Pair<String, String>>() }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            selectedBitmap = bitmap
            messages.add("user" to "📸 Foto della scheda scattata. Avvio analisi...")
            isAnalyzing = true
            coroutineScope.launch {
                val res = geminiClient.analyzeWorkoutSheet(
                    apiKey = apiKey,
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

            IconButton(
                onClick = { cameraLauncher.launch() },
                modifier = Modifier.background(GarminCyan, RoundedCornerShape(12.dp))
            ) {
                Icon(Icons.Default.PhotoCamera, contentDescription = "Scatta Foto", tint = DarkBackground)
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

        // Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Scrivi una modifica o un comando...", color = TextMuted, fontSize = 14.sp) },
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
                        messages.add("user" to textToSend)
                        isAnalyzing = true
                        coroutineScope.launch {
                            val res = geminiClient.analyzeWorkoutSheet(
                                apiKey = apiKey,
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
}
