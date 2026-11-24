package it.franco.garmincoach.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ui.theme.Accent
import it.franco.garmincoach.ui.theme.BgElevated
import it.franco.garmincoach.ui.theme.BgSurface
import it.franco.garmincoach.ui.theme.BorderSubtle
import it.franco.garmincoach.ui.theme.Danger
import it.franco.garmincoach.ui.theme.Success
import it.franco.garmincoach.ui.theme.TextPrimary
import it.franco.garmincoach.ui.theme.Warning

@Immutable
enum class BannerKind { INFO, SUCCESS, WARNING, ERROR }

@Immutable
data class BannerState(
    val message: String,
    val kind: BannerKind = BannerKind.INFO
)

@Composable
fun StatusBanner(
    banner: BannerState,
    modifier: Modifier = Modifier
) {
    val (tint, icon) = when (banner.kind) {
        BannerKind.SUCCESS -> Success to Icons.Default.CheckCircle
        BannerKind.WARNING -> Warning to Icons.Default.WarningAmber
        BannerKind.ERROR -> Danger to Icons.Default.ErrorOutline
        BannerKind.INFO -> Accent to Icons.Default.Info
    }

    Surface(
        color = BgSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = banner.message,
                color = TextPrimary,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton_alpha")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_pulse"
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .graphicsLayer { this.alpha = alpha }
            .background(BgElevated)
    )
}

@Composable
fun WorkoutListSkeleton(
    count: Int = 3,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(count) {
            Surface(
                color = BgSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    SkeletonBox(modifier = Modifier.fillMaxWidth(0.62f).height(16.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    SkeletonBox(modifier = Modifier.fillMaxWidth(0.42f).height(12.dp))
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkeletonBox(modifier = Modifier.weight(1f).height(34.dp))
                        SkeletonBox(modifier = Modifier.weight(1f).height(34.dp))
                    }
                }
            }
        }
    }
}
