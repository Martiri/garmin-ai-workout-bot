package it.franco.garmincoach.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import it.franco.garmincoach.ui.components.BannerKind
import it.franco.garmincoach.ui.components.BannerState
import it.franco.garmincoach.ui.components.PillShape
import it.franco.garmincoach.ui.components.SoftCardShape
import it.franco.garmincoach.ui.components.SoftDialogShape
import it.franco.garmincoach.ui.components.SoftInnerShape
import it.franco.garmincoach.ui.components.StatusBanner
import it.franco.garmincoach.ui.components.softPressScale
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
    val haptic = LocalHapticFeedback.current
    val activity = remember(context) { context.findActivity() }
    val store = remember { SyncStateStore(context) }
    val authManager = remember { GoogleDriveAuthManager(context, store) }
    val hcReader = remember { HealthConnectReader(context) }
    val workManager = remember { WorkManager.getInstance(context.applicationContext) }
    val coroutineScope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(store.getSnapshot()) }
    var hcState by remember { mutableStateOf(HealthConnectReader.PermissionState.UNAVAILABLE) }
    var authBusy by remember { mutableStateOf(false) }
    var uiFeedback by remember { mutableStateOf<BannerState?>(null) }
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
                    uiFeedback = BannerState(
                        "Google Drive collegato${if (email.isNotBlank()) " ($email)" else ""}",
                        BannerKind.SUCCESS
                    )
                } else {
                    uiFeedback = BannerState(
                        "Errore consenso Google: ${res.exceptionOrNull()?.localizedMessage}",
                        BannerKind.ERROR
                    )
                }
                authBusy = false
                refreshLocalState()
            }
        } else {
            uiFeedback = BannerState("Autorizzazione Google Drive annullata.", BannerKind.INFO)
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
                    BannerState("Health Connect autorizzato anche in background (06:00).", BannerKind.SUCCESS)
                HealthConnectReader.PermissionState.GRANTED_FOREGROUND_ONLY ->
                    BannerState(
                        "Health Connect autorizzato solo in primo piano (attiva l'accesso in background per il sync alle 06:00).",
                        BannerKind.WARNING
                    )
                else ->
                    BannerState("Permessi Health Connect non concessi: verrà usato il backend Garmin.", BannerKind.INFO)
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(BgBase),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "drive_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Briefing & Google Drive",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Dalle 06:00 al risveglio (ogni 20m) + ogni ora",
                        color = TextMuted,
                        fontSize = 13.sp,
                        style = TabularTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        clientIdDraft = snapshot.customWebClientId
                        showConfigDialog = true
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .background(BgSurface, SoftInnerShape)
                ) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Configura Web Client ID",
                        tint = Accent
                    )
                }
            }
        }

        uiFeedback?.let { banner ->
            item(key = "drive_banner", contentType = "banner") {
                StatusBanner(banner = banner)
            }
        }

        // Card 1: Account Google Drive (`drive.file`)
        item(key = "drive_account_card", contentType = "card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                shape = SoftCardShape,
                border = BorderStroke(1.dp, BorderGlass),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (snapshot.isDriveConnected) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = if (snapshot.isDriveConnected) Success else Warning
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Google Drive (drive.file)",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = (if (snapshot.isDriveConnected) Success else Warning).copy(alpha = 0.15f),
                            shape = PillShape
                        ) {
                            Text(
                                text = if (snapshot.isDriveConnected) "Collegato" else "Non collegato",
                                color = if (snapshot.isDriveConnected) Success else Warning,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    if (snapshot.isDriveConnected) {
                        Text(
                            text = "Account: ${snapshot.googleEmail.ifBlank { "Account Google autorizzato" }}",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "Collega il tuo account Google per caricare e sovrascrivere automaticamente il briefing in background.",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Destinazione: ${GoogleDriveApiClient.FOLDER_NAME}/${GoogleDriveApiClient.FILE_NAME}",
                        color = TextSubtle,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (snapshot.effectiveWebClientId.isBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = Warning,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Web Client ID OAuth mancante: premi l'ingranaggio in alto per inserirlo oppure configuralo nei secret di build.",
                                color = Warning,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val connectInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                if (activity == null) {
                                    uiFeedback = BannerState("Activity non disponibile per il consenso Google.", BannerKind.ERROR)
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
                                            uiFeedback = BannerState(
                                                "Google Drive collegato (${out.email.ifBlank { "OK" }})",
                                                BannerKind.SUCCESS
                                            )
                                            authBusy = false
                                            refreshLocalState()
                                        }
                                        is GoogleDriveAuthManager.AuthStartOutcome.Error -> {
                                            uiFeedback = BannerState(out.message, BannerKind.ERROR)
                                            authBusy = false
                                        }
                                    }
                                }
                            },
                            interactionSource = connectInteraction,
                            enabled = !authBusy && snapshot.effectiveWebClientId.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent),
                            shape = PillShape,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .softPressScale(connectInteraction)
                        ) {
                            if (authBusy) {
                                CircularProgressIndicator(
                                    color = OnAccent,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Autorizzazione...", color = OnAccent, fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(Icons.Default.AccountCircle, contentDescription = null, tint = OnAccent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (snapshot.isDriveConnected) "Ricollega Google" else "Collega Google Drive",
                                    color = OnAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (snapshot.isDriveConnected) {
                            OutlinedButton(
                                onClick = {
                                    authBusy = true
                                    coroutineScope.launch {
                                        authManager.disconnect()
                                        uiFeedback = BannerState("Account Google scollegato.", BannerKind.INFO)
                                        authBusy = false
                                        refreshLocalState()
                                    }
                                },
                                enabled = !authBusy,
                                shape = PillShape,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.size(48.dp),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Icon(Icons.Default.LinkOff, contentDescription = "Disconnetti", tint = Danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Card 2: Schedulazione 06:00 & Pulsante Manuale "Sincronizza ora su Drive"
        item(key = "drive_schedule_card", contentType = "card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                shape = SoftCardShape,
                border = BorderStroke(1.dp, BorderGlass),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Sync Automatico",
                                    color = TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val periodicLabel = when {
                                wakePollWorkState == WorkInfo.State.ENQUEUED ->
                                    "In attesa del risveglio • controllo ogni 20 min"
                                wakePollWorkState == WorkInfo.State.RUNNING ||
                                    periodicWorkInfos.firstOrNull()?.state == WorkInfo.State.RUNNING ->
                                    "Controllo / sync in corso..."
                                periodicWorkInfos.firstOrNull()?.state == WorkInfo.State.ENQUEUED ||
                                    snapshot.dailySyncEnabled ->
                                    "Attivo • ogni 20m al risveglio, poi ogni ora (06:00-24:00)"
                                else -> "Disattivato"
                            }
                            Text(
                                text = periodicLabel,
                                color = TextMuted,
                                fontSize = 12.sp,
                                style = TabularTextStyle
                            )
                        }
                        Switch(
                            checked = snapshot.dailySyncEnabled,
                            onCheckedChange = { enabled ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (enabled) {
                                    DriveSyncScheduler.scheduleDailyMorningSync(context, forceUpdate = true, store = store)
                                    uiFeedback = BannerState("Sync automatico delle 06:00 attivato.", BannerKind.SUCCESS)
                                } else {
                                    DriveSyncScheduler.cancelDailyMorningSync(context, store = store)
                                    uiFeedback = BannerState("Sync automatico delle 06:00 disattivato.", BannerKind.INFO)
                                }
                                refreshLocalState()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnAccent,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = BgHover,
                                uncheckedBorderColor = BorderSubtle
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Suggerimento HyperOS (POCO F7): imposta Risparmio batteria dell'app su 'Nessuna restrizione' per garantire l'avvio puntuale alle 06:00.",
                        color = TextSubtle,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        style = TabularTextStyle
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    val syncInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            if (!isManualRunning) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                store.markSyncRunning(DriveSyncScheduler.TRIGGER_MANUAL)
                                snapshot = store.getSnapshot()
                                DriveSyncScheduler.enqueueImmediateManualSync(context)
                            }
                        },
                        interactionSource = syncInteraction,
                        enabled = !isManualRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            disabledContainerColor = Accent.copy(alpha = 0.45f)
                        ),
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .softPressScale(syncInteraction)
                    ) {
                        if (isManualRunning) {
                            CircularProgressIndicator(
                                color = OnAccent,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sincronizzazione su Drive in corso...",
                                color = OnAccent,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = OnAccent)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sincronizza ora su Drive",
                                color = OnAccent,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Box Esito Ultimo Caricamento (Inset Grouped)
                    val statusColor = when (snapshot.status) {
                        SyncStateStore.SyncStatus.SUCCESS -> Success
                        SyncStateStore.SyncStatus.RUNNING -> Accent
                        SyncStateStore.SyncStatus.WAITING_WAKEUP -> Warning
                        SyncStateStore.SyncStatus.NEVER -> TextMuted
                        SyncStateStore.SyncStatus.ERROR_AUTH,
                        SyncStateStore.SyncStatus.ERROR_PERMISSIONS,
                        SyncStateStore.SyncStatus.ERROR_NETWORK,
                        SyncStateStore.SyncStatus.ERROR_UNKNOWN -> Danger
                    }

                    Surface(
                        color = BgHover,
                        shape = SoftInnerShape,
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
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
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (snapshot.lastSuccessEpochMs > 0L) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Ultimo caricamento riuscito: ${formatEpochIt(snapshot.lastSuccessEpochMs)}",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    style = TabularTextStyle
                                )
                            } else if (snapshot.lastSyncEpochMs > 0L) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Ultimo tentativo: ${formatEpochIt(snapshot.lastSyncEpochMs)}",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    style = TabularTextStyle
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
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }

                            if (snapshot.lastMessage.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = snapshot.lastMessage,
                                    color = if (snapshot.status == SyncStateStore.SyncStatus.SUCCESS) TextMuted else statusColor,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Card 3: Health Connect (Opzionale in sola lettura + background)
        item(key = "drive_hc_card", contentType = "card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                shape = SoftCardShape,
                border = BorderStroke(1.dp, BorderGlass),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FavoriteBorder, contentDescription = null, tint = Accent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Health Connect (Opzionale)",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Stato: ${hcState.label}",
                        color = when (hcState) {
                            HealthConnectReader.PermissionState.GRANTED_WITH_BACKGROUND -> Success
                            HealthConnectReader.PermissionState.GRANTED_FOREGROUND_ONLY -> Warning
                            else -> TextMuted
                        },
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Legge sonno, HRV e FC a riposo in sola lettura per integrare eventuali giorni mancanti dal backend Garmin.",
                        color = TextSubtle,
                        fontSize = 12.sp
                    )
                    if (hcState != HealthConnectReader.PermissionState.UNAVAILABLE &&
                        hcState != HealthConnectReader.PermissionState.GRANTED_WITH_BACKGROUND
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                hcPermissionLauncher.launch(hcReader.getRequiredPermissionsForRequest())
                            },
                            shape = PillShape,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Autorizza Health Connect",
                                color = Accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Card 4: Anteprima JSON Briefing
        if (snapshot.lastBriefingPreview.isNotBlank()) {
            item(key = "drive_preview_card", contentType = "preview_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    shape = SoftCardShape,
                    border = BorderStroke(1.dp, BorderGlass),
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = null,
                                    tint = Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Anteprima garmin_coach_briefing.json",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (showPreview) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = Accent
                            )
                        }

                        AnimatedVisibility(
                            visible = showPreview,
                            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                                expandVertically(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
                            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                                shrinkVertically(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
                        ) {
                            val prettyText = remember(snapshot.lastBriefingPreview) {
                                runCatching { JSONObject(snapshot.lastBriefingPreview).toString(2) }
                                    .getOrElse { snapshot.lastBriefingPreview }
                            }
                            Surface(
                                color = BgBase,
                                shape = SoftInnerShape,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = prettyText,
                                        color = TextPrimary,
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
        }

        item(key = "drive_bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showConfigDialog) {
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            containerColor = BgSurface,
            shape = SoftDialogShape,
            title = {
                Text(
                    text = "Configurazione Google OAuth",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Inserisci il Google Web Client ID (opzionale se già incluso nella build CI). Lascia vuoto per usare quello di default.",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = clientIdDraft,
                        onValueChange = { clientIdDraft = it },
                        placeholder = { Text("123456-abc.apps.googleusercontent.com", color = TextSubtle) },
                        singleLine = true,
                        shape = SoftInnerShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = BorderSubtle,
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
                        uiFeedback = BannerState("Web Client ID aggiornato.", BannerKind.SUCCESS)
                    },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text("Salva", color = OnAccent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfigDialog = false }) {
                    Text("Annulla", color = TextMuted)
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
