package it.franco.garmincoach.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ui.theme.Accent
import it.franco.garmincoach.ui.theme.BgElevated
import it.franco.garmincoach.ui.theme.BgGlassPill
import it.franco.garmincoach.ui.theme.BgSurface
import it.franco.garmincoach.ui.theme.BgSurfaceBottom
import it.franco.garmincoach.ui.theme.BgSurfaceTop
import it.franco.garmincoach.ui.theme.BorderGlass
import it.franco.garmincoach.ui.theme.BorderSpecularTop
import it.franco.garmincoach.ui.theme.Danger
import it.franco.garmincoach.ui.theme.Success
import it.franco.garmincoach.ui.theme.TextPrimary
import it.franco.garmincoach.ui.theme.Warning

val SoftCardShape: Shape = RoundedCornerShape(20.dp)
val SoftInnerShape: Shape = RoundedCornerShape(14.dp)
val SoftDialogShape: Shape = RoundedCornerShape(24.dp)
val PillShape: Shape = RoundedCornerShape(9999.dp)
val DockClearance: Dp = 108.dp

private val SolidGlassBrush = Brush.verticalGradient(
    colors = listOf(BgSurfaceTop, BgSurfaceBottom)
)

@Immutable
enum class BannerKind { INFO, SUCCESS, WARNING, ERROR }

@Immutable
data class BannerState(
    val message: String,
    val kind: BannerKind = BannerKind.INFO
)

fun Modifier.softPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.98f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "soft_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun SolidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = SoftCardShape,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(SolidGlassBrush, shape)
            .border(width = 1.dp, color = BorderGlass, shape = shape)
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                val inset = 20.dp.toPx().coerceAtMost(size.width * 0.15f)
                drawLine(
                    color = BorderSpecularTop,
                    start = Offset(inset, stroke * 0.5f),
                    end = Offset(size.width - inset, stroke * 0.5f),
                    strokeWidth = stroke
                )
            },
        content = content
    )
}

@Composable
fun GlassIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Accent,
    containerColor: Color = BgGlassPill,
    borderColor: Color = BorderGlass
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(44.dp)
            .softPressScale(interactionSource, pressedScale = 0.94f)
            .clip(SoftInnerShape)
            .background(containerColor, SoftInnerShape)
            .border(width = 1.dp, color = borderColor, shape = SoftInnerShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = PillShape,
        border = BorderStroke(1.dp, color.copy(alpha = 0.30f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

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
        shape = SoftInnerShape,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp)
) {
    val transition = rememberInfiniteTransition(label = "skeleton_alpha")
    val alpha by transition.animateFloat(
        initialValue = 0.32f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_pulse"
    )
    Box(
        modifier = modifier
            .clip(shape)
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(count) {
            SolidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SkeletonBox(modifier = Modifier.fillMaxWidth(0.62f).height(16.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    SkeletonBox(modifier = Modifier.fillMaxWidth(0.42f).height(12.dp))
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkeletonBox(modifier = Modifier.weight(1f).height(40.dp), shape = PillShape)
                        SkeletonBox(modifier = Modifier.weight(1f).height(40.dp), shape = PillShape)
                    }
                }
            }
        }
    }
}
