package it.franco.garmincoach.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.AppUpdateInfo
import it.franco.garmincoach.ui.theme.Accent
import it.franco.garmincoach.ui.theme.BgSheet
import it.franco.garmincoach.ui.theme.OnAccent
import it.franco.garmincoach.ui.theme.TextMuted
import it.franco.garmincoach.ui.theme.TextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateAvailableSheet(
    currentVersion: String,
    update: AppUpdateInfo,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SquircleIconBadge(
                    icon = Icons.Rounded.SystemUpdate,
                    tint = Accent,
                    size = 44.dp,
                    iconSize = 22.dp
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Aggiornamento disponibile",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "v$currentVersion → v${update.latestVersion}",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        color = Accent
                    )
                }
            }

            if (update.releaseNotes.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .solidGlassSurface(16.dp, tier = GlassTier.WELL)
                        .padding(14.dp)
                ) {
                    Text(
                        text = update.releaseNotes,
                        color = TextMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassSecondaryButton(
                    text = "Più tardi",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )

                GlassPrimaryButton(
                    text = "Scarica",
                    icon = Icons.Rounded.Download,
                    containerColor = Accent,
                    contentColor = OnAccent,
                    onClick = onDownload,
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}
