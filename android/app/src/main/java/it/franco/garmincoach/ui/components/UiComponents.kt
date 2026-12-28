package it.franco.garmincoach.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.ui.theme.Accent
import it.franco.garmincoach.ui.theme.AmbientBlueGlow
import it.franco.garmincoach.ui.theme.AmbientEmeraldGlow
import it.franco.garmincoach.ui.theme.BgBase
import it.franco.garmincoach.ui.theme.BgElevated
import it.franco.garmincoach.ui.theme.BgSurface
import it.franco.garmincoach.ui.theme.BgSurfaceBottom
import it.franco.garmincoach.ui.theme.BgSurfaceLow
import it.franco.garmincoach.ui.theme.BgSurfaceTop
import it.franco.garmincoach.ui.theme.Danger
import it.franco.garmincoach.ui.theme.GlassBevelBottom
import it.franco.garmincoach.ui.theme.GlassBevelTop
import it.franco.garmincoach.ui.theme.GlassInnerSheen
import it.franco.garmincoach.ui.theme.OnPrimary
import it.franco.garmincoach.ui.theme.Primary
import it.franco.garmincoach.ui.theme.Success
import it.franco.garmincoach.ui.theme.TextMuted
import it.franco.garmincoach.ui.theme.TextPrimary
import it.franco.garmincoach.ui.theme.Warning

val SoftCardShape: Shape = RoundedCornerShape(22.dp)
val SoftInnerShape: Shape = RoundedCornerShape(14.dp)
val SoftDialogShape: Shape = RoundedCornerShape(26.dp)
val PillShape: Shape = RoundedCornerShape(9999.dp)
val DockClearance: Dp = 112.dp

@Immutable
enum class GlassTier {
    HERO,
    STANDARD,
    TINTED,
    WELL
}

@Immutable
enum class BannerKind { INFO, SUCCESS, WARNING, ERROR }

@Immutable
data class BannerState(
    val message: String,
    val kind: BannerKind = BannerKind.INFO
)

fun Modifier.softPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "soft_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

fun Modifier.solidGlassSurface(
    cornerRadius: Dp,
    tier: GlassTier = GlassTier.STANDARD,
    tintColor: Color? = null
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val bgBrush = when (tier) {
        GlassTier.HERO -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.11f), BgSurfaceTop, BgSurfaceBottom)
        )
        GlassTier.STANDARD -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.055f), BgSurfaceTop, BgSurfaceBottom)
        )
        GlassTier.TINTED -> {
            val tint = tintColor ?: Accent
            Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.20f), BgSurfaceLow.copy(alpha = 0.90f))
            )
        }
        GlassTier.WELL -> Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = 0.34f), BgSurfaceLow.copy(alpha = 0.86f))
        )
    }
    val borderBrush = when (tier) {
        GlassTier.HERO -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.08f))
        )
        GlassTier.STANDARD -> Brush.verticalGradient(
            listOf(GlassBevelTop, GlassBevelBottom)
        )
        GlassTier.TINTED -> {
            val tint = tintColor ?: Accent
            Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.56f), tint.copy(alpha = 0.20f))
            )
        }
        GlassTier.WELL -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.04f))
        )
    }
    return this
        .clip(shape)
        .background(bgBrush, shape)
        .border(width = 1.dp, brush = borderBrush, shape = shape)
}

@Composable
fun SolidGlassBackground(
    accentColor: Color = AmbientBlueGlow,
    secondaryColor: Color = AmbientEmeraldGlow,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val animatedPrimary by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "ambient_primary_color"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = secondaryColor,
        animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
        label = "ambient_secondary_color"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "ambient_orbs_drift")
    val drift1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb1_drift"
    )
    val drift2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb2_drift"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BgBase)
            .drawBehind {
                val c1 = Offset(
                    x = size.width * (0.14f + 0.14f * drift1),
                    y = size.height * (0.07f + 0.06f * drift1)
                )
                val r1 = size.width * (0.90f + 0.08f * drift1)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(animatedPrimary, Color.Transparent),
                        center = c1,
                        radius = r1
                    ),
                    center = c1,
                    radius = r1
                )

                val c2 = Offset(
                    x = size.width * (0.92f - 0.14f * drift2),
                    y = size.height * (0.76f - 0.12f * drift2)
                )
                val r2 = size.width * (0.82f + 0.08f * drift2)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(animatedSecondary, Color.Transparent),
                        center = c2,
                        radius = r2
                    ),
                    center = c2,
                    radius = r2
                )
            },
        content = content
    )
}

@Composable
fun SolidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = SoftCardShape,
    tier: GlassTier = GlassTier.STANDARD,
    accentTint: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = when (tier) {
        GlassTier.HERO -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.08f))
        )
        GlassTier.STANDARD -> Brush.verticalGradient(
            listOf(GlassBevelTop, GlassBevelBottom)
        )
        GlassTier.TINTED -> {
            val tint = accentTint ?: Accent
            Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.56f), tint.copy(alpha = 0.18f))
            )
        }
        GlassTier.WELL -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.04f))
        )
    }
    val bgBrush = when (tier) {
        GlassTier.HERO -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.11f), BgSurfaceTop, BgSurfaceBottom)
        )
        GlassTier.STANDARD -> Brush.verticalGradient(
            listOf(BgSurfaceTop, BgSurfaceBottom)
        )
        GlassTier.TINTED -> {
            val tint = accentTint ?: Accent
            Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.18f), BgSurfaceLow.copy(alpha = 0.90f))
            )
        }
        GlassTier.WELL -> Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = 0.34f), BgSurfaceLow.copy(alpha = 0.86f))
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgBrush)
                .then(
                    if (accentTint != null && tier != GlassTier.WELL) {
                        Modifier.drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(accentTint, Color.Transparent),
                                    center = Offset(size.width * 0.86f, 0f),
                                    radius = size.width * 0.78f
                                ),
                                center = Offset(size.width * 0.86f, 0f),
                                radius = size.width * 0.78f
                            )
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            // Subtle top inner glass sheen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                GlassInnerSheen,
                                Color.Transparent
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

@Composable
fun SquircleIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(tint.copy(alpha = 0.16f))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(tint.copy(alpha = 0.36f), tint.copy(alpha = 0.08f))
                ),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TextPrimary,
    containerColor: Color? = null,
    borderColor: Color? = null,
    isSpinning: Boolean = false,
    size: Dp = 44.dp
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val spinRotation = if (isSpinning) {
        val infinite = rememberInfiniteTransition(label = "icon_spin")
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "icon_spin_angle"
        )
        angle
    } else {
        0f
    }

    val shape = CircleShape
    Box(
        modifier = modifier
            .size(size)
            .softPressScale(interactionSource, pressedScale = 0.92f)
            .then(
                if (containerColor != null) {
                    Modifier
                        .clip(shape)
                        .background(
                            Brush.verticalGradient(
                                listOf(containerColor, containerColor.copy(alpha = 0.84f))
                            ),
                            shape
                        )
                        .border(
                            width = 1.dp,
                            color = borderColor ?: Color.White.copy(alpha = 0.22f),
                            shape = shape
                        )
                } else {
                    Modifier.solidGlassSurface(999.dp, tier = GlassTier.STANDARD)
                }
            )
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
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer { rotationZ = spinRotation }
        )
    }
}

@Composable
fun GlassPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accentColor: Color = Accent
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val bgTop by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(200),
        label = "chip_bg_top"
    )
    val bgBottom by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.14f) else BgSurfaceLow.copy(alpha = 0.80f),
        animationSpec = tween(200),
        label = "chip_bg_bottom"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.13f),
        animationSpec = tween(200),
        label = "chip_border"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) TextPrimary else TextMuted,
        animationSpec = tween(200),
        label = "chip_text"
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) accentColor else TextMuted,
        animationSpec = tween(200),
        label = "chip_icon"
    )

    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
            .softPressScale(interactionSource, pressedScale = 0.95f)
            .clip(PillShape)
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)), PillShape)
            .border(1.dp, borderColor, PillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "glass_switch_offset"
    )
    val trackTop by animateColorAsState(
        targetValue = if (checked) Accent.copy(alpha = 0.62f) else Color.Black.copy(alpha = 0.36f),
        animationSpec = tween(200),
        label = "glass_switch_top"
    )
    val trackBottom by animateColorAsState(
        targetValue = if (checked) Primary.copy(alpha = 0.48f) else BgSurfaceLow.copy(alpha = 0.88f),
        animationSpec = tween(200),
        label = "glass_switch_bottom"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) Accent.copy(alpha = 0.74f) else Color.White.copy(alpha = 0.14f),
        animationSpec = tween(200),
        label = "glass_switch_border"
    )

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(PillShape)
            .background(Brush.horizontalGradient(listOf(trackTop, trackBottom)))
            .border(1.dp, borderColor, PillShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFCBD5E1))))
        )
    }
}

@Composable
fun GlassPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isLoading: Boolean = false,
    loadingText: String = "Caricamento...",
    enabled: Boolean = true,
    containerColor: Color = Primary,
    contentColor: Color = OnPrimary
) {
    val interactionSource = remember { MutableInteractionSource() }
    val actualEnabled = enabled && !isLoading
    val bgTop by animateColorAsState(
        targetValue = if (actualEnabled || isLoading) containerColor else containerColor.copy(alpha = 0.42f),
        animationSpec = tween(220),
        label = "primary_btn_top"
    )
    val bgBottom by animateColorAsState(
        targetValue = if (actualEnabled || isLoading) containerColor.copy(alpha = 0.80f) else containerColor.copy(alpha = 0.30f),
        animationSpec = tween(220),
        label = "primary_btn_bottom"
    )

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .softPressScale(interactionSource, pressedScale = 0.96f)
            .clip(PillShape)
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)), PillShape)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))
                ),
                shape = PillShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = actualEnabled,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isLoading,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "primary_btn_content"
        ) { loading ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = contentColor,
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = loadingText,
                        color = contentColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = text,
                        color = contentColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GlassSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = TextPrimary,
    accentBorder: Color? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val tier = if (accentBorder != null) GlassTier.TINTED else GlassTier.STANDARD
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .softPressScale(interactionSource, pressedScale = 0.96f)
            .solidGlassSurface(999.dp, tier = tier, tintColor = accentBorder)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = tint,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PulsingStatusDot(
    color: Color = Success,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "status_dot_pulse")
    val pulseScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "status_dot_scale"
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "status_dot_alpha"
    )
    Box(
        modifier = modifier.size(size * 2f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = pulseScale
                    scaleY = pulseScale
                    alpha = pulseAlpha
                }
                .clip(CircleShape)
                .background(color)
        )
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun TypingIndicatorBubble(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "typing_dots")
    val dotOffsets = (0..2).map { index ->
        val progress by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 620, delayMillis = index * 140, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "typing_dot_$index"
        )
        progress
    }

    Row(
        modifier = modifier
            .solidGlassSurface(18.dp, tier = GlassTier.STANDARD)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        dotOffsets.forEach { p ->
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer {
                        translationY = -4f * p
                        alpha = 0.40f + 0.60f * p
                    }
                    .clip(CircleShape)
                    .background(Accent)
            )
        }
    }
}

@Composable
fun SectionLabel(
    title: String,
    icon: ImageVector? = null,
    tint: Color = TextMuted,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    showDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(color.copy(alpha = 0.14f), PillShape)
            .border(1.dp, color.copy(alpha = 0.34f), PillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showDot) {
            PulsingStatusDot(color = color, size = 6.dp)
        }
        Text(
            text = text,
            color = color,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun StatusBanner(
    banner: BannerState,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val (tint, icon) = when (banner.kind) {
        BannerKind.SUCCESS -> Success to Icons.Rounded.CheckCircle
        BannerKind.WARNING -> Warning to Icons.Rounded.WarningAmber
        BannerKind.ERROR -> Danger to Icons.Rounded.ErrorOutline
        BannerKind.INFO -> Accent to Icons.Rounded.Info
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .solidGlassSurface(16.dp, tier = GlassTier.TINTED, tintColor = tint)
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
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
        if (onDismiss != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Chiudi",
                tint = TextMuted,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onDismiss)
            )
        }
    }
}

@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp)
) {
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val translate by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton_translate"
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            BgElevated.copy(alpha = 0.50f),
            Color.White.copy(alpha = 0.12f),
            BgElevated.copy(alpha = 0.50f)
        ),
        start = Offset(translate, 0f),
        end = Offset(translate + 260f, 120f)
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(shimmerBrush)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SkeletonBox(modifier = Modifier.size(40.dp), shape = SoftInnerShape)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            SkeletonBox(modifier = Modifier.fillMaxWidth(0.68f).height(15.dp))
                            Spacer(modifier = Modifier.height(7.dp))
                            SkeletonBox(modifier = Modifier.fillMaxWidth(0.42f).height(11.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkeletonBox(modifier = Modifier.weight(1f).height(42.dp), shape = PillShape)
                        SkeletonBox(modifier = Modifier.weight(1.1f).height(42.dp), shape = PillShape)
                    }
                }
            }
        }
    }
}
