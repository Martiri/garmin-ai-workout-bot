package it.franco.garmincoach.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.work.WorkInfo
import androidx.work.WorkManager
import it.franco.garmincoach.sync.DriveSyncScheduler
import it.franco.garmincoach.sync.GoogleDriveApiClient
import it.franco.garmincoach.sync.GoogleDriveAuthManager
import it.franco.garmincoach.sync.HealthConnectReader
import it.franco.garmincoach.sync.SyncStateStore
import it.franco.garmincoach.ui.theme.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
fun DriveSyncScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val store = remember { SyncStateStore(context) }
    val authManager = remember { GoogleDriveAuthManager(context, store) }
    val hcReader = remember { HealthConnectReader(context) }
    val workManager = remember { WorkManager.getInstance(context.applicationContext) }
    val coroutineScope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(store.getSnapshot()) }
    var hcState by remember { mutableStateOf(HealthConnectReader.PermissionState.UNAVAILABLE) }
    var authBusy by remember { mutableStateOf(false) }
    var uiFeedback by remember { mutableStateOf("") }
    var showPreview by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var clientIdDraft by remember { mutableStateOf(snapshot.customWebClientId) }

    val manualWorkInfos by workManager
        .getWorkInfosForUniqueWorkFlow(DriveSyncScheduler.UNIQUE_MANUAL_WORK_NAME)
        .collectAsState(initial = emptyList())
    val periodicWorkInfos by workManager
        .getWorkInfosForUniqueWorkFlow(DriveSyncScheduler.UNIQUE_PERIODIC_WORK_NAME)
        .collectAsState(initial = emptyList())
    val wakePollWorkInfos by workManager
        .getWorkInfosForUniqueWorkFlow(DriveSyncScheduler.UNIQUE_WAKE_POLL_WORK_NAME)
        .collectAsState(initial = emptyList())

    val manualWorkState = manualWorkInfos.firstOrNull()?.state
    val wakePollWorkState = wakePollWorkInfos.firstOrNull()?.state
    val isManualRunning = manualWorkState == WorkInfo.State.RUNNING ||
        manualWorkState == WorkInfo.State.ENQUEUED ||
        snapshot.status == SyncStateStore.SyncStatus.RUNNING

    fun refreshLocalState() {
        snapshot = store.getSnapshot()
        coroutineScope.launch {
            hcState = hcReader.getPermissionState()
        }
    }

    LaunchedEffect(Unit) {
        refreshLocalState()
    }

    LaunchedEffect(manualWorkState, wakePollWorkState) {
        if (manualWorkState != null || wakePollWorkState != null) {
            snapshot = store.getSnapshot()
        }
    }

    val googleConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && activity != null) {
            authBusy = true
            coroutineScope.launch {
                val res = authManager.handleAuthorizationIntent(activity, result.data)
                if (res.isSuccess) {
                    val email = res.getOrThrow()
                    uiFeedback = "✅ Google Drive collegato${if (email.isNotBlank()) " ($email)" else ""}"
                } else {
                    uiFeedback = "❌ Errore consenso Google: ${res.exceptionOrNull()?.localizedMessage}"
                }
                authBusy = false
                refreshLocalState()
            }
        } else {
            uiFeedback = "ℹ️ Autorizzazione Google Drive annullata."
            authBusy = false
        }
    }

    val hcPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) {
        coroutineScope.launch {
            hcState = hcReader.getPermissionState()
            uiFeedback = when (hcState) {
                HealthConnectReader.PermissionState.GRANTED_WITH_BACKGROUND ->
                    "✅ Health Connect autorizzato anche in background (06:00)!"
                HealthConnectReader.PermissionState.GRANTED_FOREGROUND_ONLY ->
                    "⚠️ Health Connect autorizzato solo in primo piano (attiva l'accesso in background per il sync alle 06:00)."
                else -> "ℹ️ Permessi Health Connect non concessi: verrà usato il backend Garmin."
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Briefing & Google Drive",
                        color = TextPrimary,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Dalle 06:00 al risveglio (ogni 20m) + ogni ora tutto il giorno",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
                IconButton(
                    onClick = {
                        clientIdDraft = snapshot.customWebClientId
                        showConfigDialog = true
                    },
                    modifier = Modifier.background(DarkCard, RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Configura Web Client ID",
                        tint = GarminCyan
                    )
                }
            }
        }

        if (uiFeedback.isNotBlank()) {
            item {
                val feedbackColor = when {
                    uiFeedback.startsWith("✅") -> GarminGreen
                    uiFeedback.startsWith("❌") -> GarminRed
                    else -> GarminOrange
                }
                Surface(
                    color = DarkCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, feedbackColor.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiFeedback,
                        color = feedbackColor,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Card 1: Account Google Drive (`drive.file`)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (snapshot.isDriveConnected) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = if (snapshot.isDriveConnected) GarminGreen else GarminOrange
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Google Drive (drive.file)",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Surface(
                            color = (if (snapshot.isDriveConnected) GarminGreen else GarminOrange).copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (snapshot.isDriveConnected) "Collegato" else "Non collegato",
                                color = if (snapshot.isDriveConnected) GarminGreen else GarminOrange,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    if (snapshot.isDriveConnected) {
                        Text(
                            text = "Account: ${snapshot.googleEmail.ifBlank { "Account Google autorizzato" }}",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                    } else {
                        Text(
                            text = "Collega il tuo account Google per caricare e sovrascrivere automaticamente il briefing in background.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Destinazione: ${GoogleDriveApiClient.FOLDER_NAME}/${GoogleDriveApiClient.FILE_NAME}",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    if (snapshot.effectiveWebClientId.isBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "⚠️ Web Client ID OAuth mancante: premi l'ingranaggio in alto per inserirlo oppure configuralo nei secret di build.",
                            color = GarminOrange,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (activity == null) {
                                    uiFeedback = "❌ Activity non disponibile per il consenso Google."
                                    return@Button
                                }
                                authBusy = true
                                coroutineScope.launch {
                                    when (val out = authManager.startAuthorization(activity)) {
                                        is GoogleDriveAuthManager.AuthStartOutcome.NeedsResolution -> {
                                            val req = IntentSenderRequest.Builder(out.pendingIntent.intentSender).build()
                                            googleConsentLauncher.launch(req)
                                        }
                                        is GoogleDriveAuthManager.AuthStartOutcome.Authorized -> {
                                            uiFeedback = "✅ Google Drive collegato (${out.email.ifBlank { "OK" }})"
                                            authBusy = false
                                            refreshLocalState()
                                        }
                                        is GoogleDriveAuthManager.AuthStartOutcome.Error -> {
                                            uiFeedback = "❌ ${out.message}"
                                            authBusy = false
                                        }
                                    }
                                }
                            },
                            enabled = !authBusy && snapshot.effectiveWebClientId.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = GarminCyan),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (authBusy) {
                                CircularProgressIndicator(
                                    color = DarkBackground,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Autorizzazione...", color = DarkBackground, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.AccountCircle, contentDescription = null, tint = DarkBackground, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (snapshot.isDriveConnected) "Ricollega Google" else "Collega Google Drive",
                                    color = DarkBackground,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        if (snapshot.isDriveConnected) {
                            OutlinedButton(
                                onClick = {
                                    authBusy = true
                                    coroutineScope.launch {
                                        authManager.disconnect()
                                        uiFeedback = "ℹ️ Account Google scollegato."
                                        authBusy = false
                                        refreshLocalState()
                                    }
                                },
                                enabled = !authBusy,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.LinkOff, contentDescription = "Disconnetti", tint = GarminRed, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Card 2: Schedulazione 06:00 & Pulsante Manuale "Sincronizza ora su Drive"
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "⏰ Sync Automatico (Risveglio + Ogni Ora)",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val periodicLabel = when {
                                wakePollWorkState == WorkInfo.State.ENQUEUED ->
                                    "In attesa del risveglio • controllo ogni 20 min"
                                wakePollWorkState == WorkInfo.State.RUNNING ||
                                    periodicWorkInfos.firstOrNull()?.state == WorkInfo.State.RUNNING ->
                                    "Controllo / sync in corso..."
                                periodicWorkInfos.firstOrNull()?.state == WorkInfo.State.ENQUEUED ||
                                    snapshot.dailySyncEnabled ->
                                    "Attivo • ogni 20 min al risveglio, poi ogni ora (06:00–24:00)"
                                else -> "Disattivato"
                            }
                            Text(
                                text = periodicLabel,
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = snapshot.dailySyncEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    DriveSyncScheduler.scheduleDailyMorningSync(context, forceUpdate = true, store = store)
                                    uiFeedback = "✅ Sync automatico delle 06:00 attivato."
                                } else {
                                    DriveSyncScheduler.cancelDailyMorningSync(context, store = store)
                                    uiFeedback = "ℹ️ Sync automatico delle 06:00 disattivato."
                                }
                                refreshLocalState()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = DarkBackground,
                                checkedTrackColor = GarminCyan
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Suggerimento HyperOS (POCO F7): imposta Risparmio batteria dell'app su 'Nessuna restrizione' per garantire l'avvio puntuale alle 06:00.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            if (!isManualRunning) {
                                store.markSyncRunning(DriveSyncScheduler.TRIGGER_MANUAL)
                                snapshot = store.getSnapshot()
                                DriveSyncScheduler.enqueueImmediateManualSync(context)
                            }
                        },
                        enabled = !isManualRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GarminCyan,
                            disabledContainerColor = GarminCyan.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isManualRunning) {
                            CircularProgressIndicator(
                                color = DarkBackground,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sincronizzazione su Drive in corso...",
                                color = DarkBackground,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = DarkBackground)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sincronizza ora su Drive",
                                color = DarkBackground,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Box Esito Ultimo Caricamento
                    val statusColor = when (snapshot.status) {
                        SyncStateStore.SyncStatus.SUCCESS -> GarminGreen
                        SyncStateStore.SyncStatus.RUNNING -> GarminCyan
                        SyncStateStore.SyncStatus.WAITING_WAKEUP -> GarminOrange
                        SyncStateStore.SyncStatus.NEVER -> TextSecondary
                        SyncStateStore.SyncStatus.ERROR_AUTH,
                        SyncStateStore.SyncStatus.ERROR_PERMISSIONS,
                        SyncStateStore.SyncStatus.ERROR_NETWORK,
                        SyncStateStore.SyncStatus.ERROR_UNKNOWN -> GarminRed
                    }

                    Surface(
                        color = DarkCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (snapshot.status) {
                                        SyncStateStore.SyncStatus.SUCCESS -> Icons.Default.CheckCircle
                                        SyncStateStore.SyncStatus.RUNNING -> Icons.Default.Sync
                                        SyncStateStore.SyncStatus.WAITING_WAKEUP,
                                        SyncStateStore.SyncStatus.NEVER -> Icons.Default.Schedule
                                        else -> Icons.Default.ErrorOutline
                                    },
                                    contentDescription = null,
                                    tint = statusColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = snapshot.status.label,
                                    color = statusColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (snapshot.lastSuccessEpochMs > 0L) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Ultimo caricamento riuscito: ${formatEpochIt(snapshot.lastSuccessEpochMs)}",
                                    color = TextPrimary,
                                    fontSize = 12.sp
                                )
                            } else if (snapshot.lastSyncEpochMs > 0L) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Ultimo tentativo: ${formatEpochIt(snapshot.lastSyncEpochMs)}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            if (snapshot.lastTrigger.isNotBlank()) {
                                val trigLabel = when (snapshot.lastTrigger) {
                                    DriveSyncScheduler.TRIGGER_MANUAL -> "Manuale"
                                    DriveSyncScheduler.TRIGGER_AUTO_WAKE_POLL -> "Automatico (controllo risveglio 20 min)"
                                    DriveSyncScheduler.TRIGGER_AUTO_HOURLY -> "Automatico (orario)"
                                    else -> "Automatico 06:00"
                                }
                                Text(
                                    text = "Origine: $trigLabel",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            if (snapshot.lastMessage.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = snapshot.lastMessage,
                                    color = if (snapshot.status == SyncStateStore.SyncStatus.SUCCESS) TextSecondary else statusColor,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Card 3: Health Connect (Opzionale in sola lettura + background)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = null, tint = GarminCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Health Connect (Opzionale)",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Stato: ${hcState.label}",
                        color = when (hcState) {
                            HealthConnectReader.PermissionState.GRANTED_WITH_BACKGROUND -> GarminGreen
                            HealthConnectReader.PermissionState.GRANTED_FOREGROUND_ONLY -> GarminOrange
                            else -> TextSecondary
                        },
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Legge sonno, HRV e FC a riposo in sola lettura per integrare eventuali giorni mancanti dal backend Garmin.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    if (hcState != HealthConnectReader.PermissionState.UNAVAILABLE &&
                        hcState != HealthConnectReader.PermissionState.GRANTED_WITH_BACKGROUND
                    ) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                hcPermissionLauncher.launch(hcReader.getRequiredPermissionsForRequest())
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = GarminCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Autorizza Health Connect",
                                color = GarminCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Card 4: Anteprima JSON Briefing
        if (snapshot.lastBriefingPreview.isNotBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPreview = !showPreview },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "📄 Anteprima garmin_coach_briefing.json",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = if (showPreview) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = GarminCyan
                            )
                        }

                        AnimatedVisibility(visible = showPreview) {
                            val prettyText = remember(snapshot.lastBriefingPreview) {
                                runCatching { JSONObject(snapshot.lastBriefingPreview).toString(2) }
                                    .getOrElse { snapshot.lastBriefingPreview }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .background(DarkCard, RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = prettyText,
                                    color = GarminCyanGlow,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showConfigDialog) {
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Configurazione Google OAuth",
                    color = GarminCyan,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Inserisci il Google Web Client ID (opzionale se già incluso nella build CI). Lascia vuoto per usare quello di default.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = clientIdDraft,
                        onValueChange = { clientIdDraft = it },
                        placeholder = { Text("123456-abc.apps.googleusercontent.com", color = TextMuted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GarminCyan,
                            unfocusedBorderColor = DarkBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        store.setCustomWebClientId(clientIdDraft)
                        showConfigDialog = false
                        refreshLocalState()
                        uiFeedback = "✅ Web Client ID aggiornato."
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GarminCyan)
                ) {
                    Text("Salva", color = DarkBackground, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfigDialog = false }) {
                    Text("Annulla", color = TextSecondary)
                }
            }
        )
    }
}

private fun formatEpochIt(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault())
    return zdt.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
