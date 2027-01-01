package it.franco.garmincoach.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.franco.garmincoach.data.LoadHistoryPoint
import it.franco.garmincoach.data.StepBlockModel
import it.franco.garmincoach.ui.theme.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val TabularStyle = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")

// ---------------------------------------------------------------------------
// 1. PlanProgressRing (Garmin Run Coach header ring)
// ---------------------------------------------------------------------------
@Composable
fun PlanProgressRing(
    currentWeek: Int,
    totalWeeks: Int,
    phaseLabel: String,
    accentColor: Color = Success,
    size: Dp = 112.dp,
    modifier: Modifier = Modifier
) {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    val targetProgress = (currentWeek.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val progress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 260f),
        label = "plan_ring_progress"
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 9.dp.toPx()
            val inset = strokeW / 2f + 2.dp.toPx()
            val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = Color.White.copy(alpha = 0.08f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(accentColor.copy(alpha = 0.65f), accentColor, Accent)
                ),
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "W$currentWeek/$safeTotal",
                style = TabularStyle,
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = phaseLabel.ifBlank { "PIANO" }.take(10),
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 2. InteractiveTimeSeriesChart (120Hz scrubbing + HR zone bands + dual overlay)
// ---------------------------------------------------------------------------
@Composable
fun InteractiveTimeSeriesChart(
    primaryValues: List<Float?>,
    primaryLabel: String,
    primaryColor: Color,
    primaryUnit: String = "",
    invertPrimaryY: Boolean = false,
    secondaryValues: List<Float?>? = null,
    secondaryLabel: String? = null,
    secondaryColor: Color = Danger,
    secondaryUnit: String = "",
    invertSecondaryY: Boolean = false,
    hrZoneFloors: List<Int>? = null, // [z1, z2, z3, z4, z5]
    primaryFormatter: (Float) -> String = { String.format("%.1f", it) },
    secondaryFormatter: (Float) -> String = { String.format("%.0f", it) },
    chartHeight: Dp = 176.dp,
    modifier: Modifier = Modifier
) {
    val cleanPrimary = remember(primaryValues) { primaryValues.filterNotNull() }
    if (cleanPrimary.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(chartHeight)
                .solidGlassSurface(16.dp, GlassTier.WELL),
            contentAlignment = Alignment.Center
        ) {
            Text("Dati serie insufficienti", color = TextSubtle, fontSize = 12.sp)
        }
        return
    }

    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    val pMinRaw = cleanPrimary.minOrNull() ?: 0f
    val pMaxRaw = cleanPrimary.maxOrNull() ?: 1f
    val pSpan = (pMaxRaw - pMinRaw).let { if (it < 0.001f) 1f else it }
    val pMin = pMinRaw - pSpan * 0.08f
    val pMax = pMaxRaw + pSpan * 0.08f

    val cleanSecondary = remember(secondaryValues) { secondaryValues?.filterNotNull().orEmpty() }
    val hasSecondary = secondaryValues != null && cleanSecondary.size >= 2
    val sMinRaw = cleanSecondary.minOrNull() ?: 0f
    val sMaxRaw = cleanSecondary.maxOrNull() ?: 1f
    val sSpan = (sMaxRaw - sMinRaw).let { if (it < 0.001f) 1f else it }
    val sMin = sMinRaw - sSpan * 0.08f
    val sMax = sMaxRaw + sSpan * 0.08f

    val zoneColors = remember {
        listOf(
            Color(0xFF71717A).copy(alpha = 0.14f), // Z1
            Color(0xFF3B82F6).copy(alpha = 0.16f), // Z2
            Color(0xFF34D399).copy(alpha = 0.16f), // Z3
            Color(0xFFF59E0B).copy(alpha = 0.16f), // Z4
            Color(0xFFFB7185).copy(alpha = 0.18f)  // Z5
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Readout / legend row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(primaryColor)
                )
                Spacer(Modifier.width(6.dp))
                val activeP = scrubIndex?.let { primaryValues.getOrNull(it) }
                Text(
                    text = if (activeP != null) {
                        "$primaryLabel: ${primaryFormatter(activeP)} $primaryUnit".trim()
                    } else {
                        primaryLabel
                    },
                    style = TabularStyle,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (hasSecondary && !secondaryLabel.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val activeS = scrubIndex?.let { secondaryValues?.getOrNull(it) }
                    Text(
                        text = if (activeS != null) {
                            "$secondaryLabel: ${secondaryFormatter(activeS)} $secondaryUnit".trim()
                        } else {
                            secondaryLabel
                        },
                        style = TabularStyle,
                        color = secondaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(secondaryColor)
                    )
                }
            } else {
                Text(
                    text = "${primaryFormatter(pMinRaw)} – ${primaryFormatter(pMaxRaw)}",
                    style = TabularStyle,
                    color = TextSubtle,
                    fontSize = 11.sp
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .solidGlassSurface(16.dp, GlassTier.WELL)
                .padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(primaryValues.size) {
                        detectTapGestures(
                            onPress = { offset ->
                                val idx = ((offset.x / size.width.coerceAtLeast(1)) * (primaryValues.size - 1))
                                    .roundToInt()
                                    .coerceIn(0, primaryValues.lastIndex)
                                scrubIndex = idx
                                tryAwaitRelease()
                                scrubIndex = null
                            }
                        )
                    }
                    .pointerInput(primaryValues.size) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scrubIndex = null },
                            onDragCancel = { scrubIndex = null },
                            onHorizontalDrag = { change, _ ->
                                val idx = ((change.position.x / size.width.coerceAtLeast(1)) * (primaryValues.size - 1))
                                    .roundToInt()
                                    .coerceIn(0, primaryValues.lastIndex)
                                scrubIndex = idx
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height

                fun mapY(v: Float, vMin: Float, vMax: Float, invert: Boolean): Float {
                    val norm = ((v - vMin) / (vMax - vMin)).coerceIn(0f, 1f)
                    return if (invert) norm * h else (1f - norm) * h
                }

                // HR Zone background bands (when provided)
                if (hrZoneFloors != null && hrZoneFloors.size == 5) {
                    val bounds = hrZoneFloors + listOf((hrZoneFloors.last() + 25).coerceAtLeast(pMax.toInt()))
                    for (z in 0 until 5) {
                        val low = bounds[z].toFloat()
                        val high = bounds[z + 1].toFloat()
                        if (high <= pMin || low >= pMax) continue
                        val yTop = mapY(min(high, pMax), pMin, pMax, false)
                        val yBot = mapY(max(low, pMin), pMin, pMax, false)
                        drawRect(
                            color = zoneColors[z],
                            topLeft = Offset(0f, yTop),
                            size = Size(w, (yBot - yTop).coerceAtLeast(0f))
                        )
                    }
                } else {
                    // Subtle grid lines
                    for (g in 1..3) {
                        val gy = h * g / 4f
                        drawLine(
                            color = Color.White.copy(alpha = 0.06f),
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }

                val stepX = if (primaryValues.size > 1) w / (primaryValues.size - 1) else w

                // Primary series path + gradient fill
                val pPath = Path()
                val pFill = Path()
                var started = false
                var lastX = 0f
                var firstX = 0f
                primaryValues.forEachIndexed { i, v ->
                    if (v != null) {
                        val x = i * stepX
                        val y = mapY(v, pMin, pMax, invertPrimaryY)
                        if (!started) {
                            pPath.moveTo(x, y)
                            pFill.moveTo(x, h)
                            pFill.lineTo(x, y)
                            firstX = x
                            started = true
                        } else {
                            pPath.lineTo(x, y)
                            pFill.lineTo(x, y)
                        }
                        lastX = x
                    }
                }
                if (started) {
                    pFill.lineTo(lastX, h)
                    pFill.lineTo(firstX, h)
                    pFill.close()
                    drawPath(
                        path = pFill,
                        brush = Brush.verticalGradient(
                            listOf(primaryColor.copy(alpha = 0.24f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = pPath,
                        color = primaryColor,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Secondary overlay series path
                if (hasSecondary && secondaryValues != null) {
                    val sStepX = if (secondaryValues.size > 1) w / (secondaryValues.size - 1) else w
                    val sPath = Path()
                    var sStarted = false
                    secondaryValues.forEachIndexed { i, v ->
                        if (v != null) {
                            val x = i * sStepX
                            val y = mapY(v, sMin, sMax, invertSecondaryY)
                            if (!sStarted) {
                                sPath.moveTo(x, y)
                                sStarted = true
                            } else {
                                sPath.lineTo(x, y)
                            }
                        }
                    }
                    if (sStarted) {
                        drawPath(
                            path = sPath,
                            color = secondaryColor,
                            style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                // Scrub cursor
                scrubIndex?.let { idx ->
                    val cx = idx * stepX
                    drawLine(
                        color = Color.White.copy(alpha = 0.45f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, h),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                    primaryValues.getOrNull(idx)?.let { v ->
                        val cy = mapY(v, pMin, pMax, invertPrimaryY)
                        drawCircle(color = BgBase, radius = 6.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = Offset(cx, cy))
                    }
                    if (hasSecondary && secondaryValues != null) {
                        secondaryValues.getOrNull(idx)?.let { v ->
                            val cy = mapY(v, sMin, sMax, invertSecondaryY)
                            drawCircle(color = BgBase, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(color = secondaryColor, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 3. WorkoutStepProfileBar (Garmin-style structured workout step blocks)
// ---------------------------------------------------------------------------
@Composable
fun WorkoutStepProfileBar(
    blocks: List<StepBlockModel>,
    height: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    if (blocks.isEmpty()) return
    val totalMin = blocks.sumOf { it.durationMin.coerceAtLeast(1) }.toFloat()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        blocks.forEach { block ->
            val weight = (block.durationMin.coerceAtLeast(1) / totalMin).coerceAtLeast(0.05f)
            val color = when (block.kind.lowercase()) {
                "warmup" -> Warning
                "cooldown" -> Accent
                "recovery" -> Color(0xFF52525B)
                else -> if (block.intensity >= 0.8f) Danger else if (block.intensity >= 0.65f) ElectricBlue else Success
            }
            val barFraction = block.intensity.coerceIn(0.28f, 1.0f)
            Box(
                modifier = Modifier
                    .weight(weight)
                    .fillMaxHeight(barFraction)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color.copy(alpha = 0.88f))
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 4. HorizontalZoneBars (HR zones, Power zones, 4w Load Focus)
// ---------------------------------------------------------------------------
@Immutable
data class ZoneBarEntry(
    val label: String,
    val value: Float,
    val valueText: String,
    val color: Color,
    val rangeHint: String = "",
    val targetMin: Float? = null,
    val targetMax: Float? = null
)

@Composable
fun HorizontalZoneBars(
    entries: List<ZoneBarEntry>,
    maxValueOverride: Float? = null,
    modifier: Modifier = Modifier
) {
    val computedMax = maxValueOverride ?: max(
        entries.maxOfOrNull { max(it.value, it.targetMax ?: 0f) } ?: 1f,
        1f
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        entries.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = entry.label,
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (entry.rangeHint.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = entry.rangeHint,
                                style = TabularStyle,
                                color = TextSubtle,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Text(
                        text = entry.valueText,
                        style = TabularStyle,
                        color = entry.color,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(PillShape)
                        .background(Color.White.copy(alpha = 0.07f))
                ) {
                    val barW = maxWidth * (entry.value / computedMax).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(barW)
                            .clip(PillShape)
                            .background(entry.color)
                    )
                    if (entry.targetMin != null && entry.targetMax != null && entry.targetMax > entry.targetMin) {
                        val tStart = maxWidth * (entry.targetMin / computedMax).coerceIn(0f, 1f)
                        val tWidth = maxWidth * ((entry.targetMax - entry.targetMin) / computedMax).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .offset(x = tStart)
                                .width(tWidth)
                                .fillMaxHeight()
                                .border(1.dp, Color.White.copy(alpha = 0.45f), PillShape)
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 5. AcwrLoadTrendChart (28-day Acute vs Chronic load + optimal zone)
// ---------------------------------------------------------------------------
@Composable
fun AcwrLoadTrendChart(
    history: List<LoadHistoryPoint>,
    height: Dp = 150.dp,
    modifier: Modifier = Modifier
) {
    val valid = remember(history) { history.filter { it.acute > 0 || it.chronic > 0 } }
    if (valid.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .solidGlassSurface(16.dp, GlassTier.WELL),
            contentAlignment = Alignment.Center
        ) {
            Text("Storico carico 28gg non disponibile", color = TextSubtle, fontSize = 12.sp)
        }
        return
    }

    val maxVal = remember(valid) {
        (valid.maxOfOrNull { max(it.acute.toFloat(), max(it.chronic.toFloat(), it.maxOpt)) } ?: 100f) * 1.12f
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .solidGlassSurface(16.dp, GlassTier.WELL)
                .padding(horizontal = 10.dp, vertical = 12.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val stepX = w / (valid.size - 1).coerceAtLeast(1)

                fun yOf(v: Float): Float = (1f - (v / maxVal).coerceIn(0f, 1f)) * h

                // Optimal shaded tunnel
                val tunnel = Path()
                valid.forEachIndexed { i, pt ->
                    val x = i * stepX
                    val y = yOf(if (pt.maxOpt > 0f) pt.maxOpt else pt.chronic * 1.3f)
                    if (i == 0) tunnel.moveTo(x, y) else tunnel.lineTo(x, y)
                }
                for (i in valid.lastIndex downTo 0) {
                    val pt = valid[i]
                    val x = i * stepX
                    val y = yOf(if (pt.minOpt > 0f) pt.minOpt else pt.chronic * 0.8f)
                    tunnel.lineTo(x, y)
                }
                tunnel.close()
                drawPath(tunnel, color = Success.copy(alpha = 0.14f))

                // Chronic line
                val cPath = Path()
                valid.forEachIndexed { i, pt ->
                    val x = i * stepX
                    val y = yOf(pt.chronic.toFloat())
                    if (i == 0) cPath.moveTo(x, y) else cPath.lineTo(x, y)
                }
                drawPath(
                    cPath,
                    color = Accent.copy(alpha = 0.85f),
                    style = Stroke(width = 1.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                )

                // Acute line
                val aPath = Path()
                valid.forEachIndexed { i, pt ->
                    val x = i * stepX
                    val y = yOf(pt.acute.toFloat())
                    if (i == 0) aPath.moveTo(x, y) else aPath.lineTo(x, y)
                }
                drawPath(
                    aPath,
                    color = ElectricBlue,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LegendDot("Acute (7g)", ElectricBlue)
            LegendDot("Chronic (28g)", Accent)
            LegendDot("Fascia ottimale", Success)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, color = TextMuted, fontSize = 11.sp)
    }
}

// ---------------------------------------------------------------------------
// 6. RunningDynamicsGauge (5-band Garmin percentile bar)
// ---------------------------------------------------------------------------
@Composable
fun RunningDynamicsGauge(
    label: String,
    valueText: String,
    percentile: Float, // 0f..1f
    zoneHint: String = "",
    modifier: Modifier = Modifier
) {
    val clamped = percentile.coerceIn(0.03f, 0.97f)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (zoneHint.isNotBlank()) {
                    Text(zoneHint, color = TextSubtle, fontSize = 11.sp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(valueText, style = TabularStyle, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(PillShape),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Danger.copy(alpha = 0.78f)))       // <5
                Box(Modifier.weight(1.2f).fillMaxHeight().background(Warning.copy(alpha = 0.78f)))    // 5-29
                Box(Modifier.weight(1.6f).fillMaxHeight().background(Success.copy(alpha = 0.78f)))    // 30-69
                Box(Modifier.weight(1.2f).fillMaxHeight().background(ElectricBlue.copy(alpha = 0.85f))) // 70-95
                Box(Modifier.weight(0.8f).fillMaxHeight().background(Color(0xFFA855F7).copy(alpha = 0.85f))) // >95
            }
            val markerX = maxWidth * clamped - 4.dp
            Box(
                modifier = Modifier
                    .offset(x = markerX.coerceIn(0.dp, maxWidth - 8.dp))
                    .size(8.dp, 14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White)
                    .border(1.dp, BgBase, RoundedCornerShape(4.dp))
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 7. RaceProjectionCardChart (Garmin Run Coach Progress Report cone style)
// ---------------------------------------------------------------------------
@Composable
fun RaceProjectionCardChart(
    current10kSec: Int,
    goal10kSec: Int,
    delta30dSec: Int,
    height: Dp = 84.dp,
    modifier: Modifier = Modifier
) {
    if (current10kSec <= 0 || goal10kSec <= 0) return
    val minSec = min(current10kSec, goal10kSec) - 120f
    val maxSec = max(current10kSec, goal10kSec) + 120f
    val span = (maxSec - minSec).coerceAtLeast(60f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .solidGlassSurface(14.dp, GlassTier.WELL)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun yOf(sec: Float): Float = ((sec - minSec) / span).coerceIn(0.05f, 0.95f) * h

            val yGoal = yOf(goal10kSec.toFloat())
            val yCur = yOf(current10kSec.toFloat())
            val projected = (current10kSec + (delta30dSec * 2.2f)).coerceIn(minSec + 20f, maxSec - 20f)
            val yProj = yOf(projected)

            // Goal dashed line
            drawLine(
                color = Success.copy(alpha = 0.85f),
                start = Offset(0f, yGoal),
                end = Offset(w, yGoal),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )

            // Projection cone
            val cone = Path().apply {
                moveTo(w * 0.12f, yCur)
                lineTo(w * 0.94f, (yProj - h * 0.18f).coerceAtLeast(2f))
                lineTo(w * 0.94f, (yProj + h * 0.18f).coerceAtMost(h - 2f))
                close()
            }
            drawPath(cone, color = ElectricBlue.copy(alpha = 0.22f))

            // Projected center line
            drawLine(
                color = ElectricBlue,
                start = Offset(w * 0.12f, yCur),
                end = Offset(w * 0.94f, yProj),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Current point
            drawCircle(color = BgBase, radius = 6.dp.toPx(), center = Offset(w * 0.12f, yCur))
            drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(w * 0.12f, yCur))
        }
    }
}

// ---------------------------------------------------------------------------
// 8. MiniTrendSparkline (7d Readiness, 90d VO2, 180d LT, 7d HRV/Sleep)
// ---------------------------------------------------------------------------
@Composable
fun MiniTrendSparkline(
    values: List<Float>,
    color: Color = Accent,
    height: Dp = 44.dp,
    invertY: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (values.size < 2) {
        Box(modifier = modifier.height(height))
        return
    }
    val vMin = values.minOrNull() ?: 0f
    val vMax = values.maxOrNull() ?: 1f
    val span = (vMax - vMin).let { if (it < 0.001f) 1f else it }

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        val pad = 4.dp.toPx()
        val usableH = (h - pad * 2f).coerceAtLeast(1f)
        val stepX = w / (values.size - 1).coerceAtLeast(1)

        val line = Path()
        val fill = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val norm = ((v - vMin) / span).coerceIn(0f, 1f)
            val y = pad + if (invertY) norm * usableH else (1f - norm) * usableH
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(w, h)
        fill.close()
        drawPath(
            fill,
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent))
        )
        drawPath(
            line,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val lastNorm = ((values.last() - vMin) / span).coerceIn(0f, 1f)
        val lastY = pad + if (invertY) lastNorm * usableH else (1f - lastNorm) * usableH
        drawCircle(color = BgBase, radius = 4.dp.toPx(), center = Offset(w, lastY))
        drawCircle(color = color, radius = 2.6.dp.toPx(), center = Offset(w, lastY))
    }
}
