package com.dissolvecrux.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.ui.RangeNumberEditDialog
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private enum class PanDragHandle {
    NONE,
    MIN_THUMB,
    MAX_THUMB,
    WINDOW_SHIFT,
}

/**
 * 3D Binaural Soundstage Pan Arc (-100% L .. +100% R).
 * Renders a luminous semicircular binaural stereo span with draggable L/R endpoints,
 * mid-arc window panning, and tap-to-edit exact numeric bounds.
 */
@Composable
fun BinauralPanArc(
    panMin: Float,
    panMax: Float,
    enabled: Boolean,
    onPanRangeChanged: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    arcHeight: Dp = 86.dp,
) {
    val palette = StudioTheme.colors
    var showEditDialog by remember { mutableStateOf(false) }

    val safeMin = panMin.coerceIn(-1f, 1f)
    val safeMax = panMax.coerceIn(safeMin, 1f)
    val formattedRange = if (enabled) {
        "${ParamMapping.formatPan(safeMin)} — ${ParamMapping.formatPan(safeMax)}"
    } else {
        tr(R.string.binaural_loop_fixed)
    }

    val latestMin by rememberUpdatedState(safeMin)
    val latestMax by rememberUpdatedState(safeMax)
    val latestOnChange by rememberUpdatedState(onPanRangeChanged)

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.52f)
            .semantics(mergeDescendants = true) {
                contentDescription = "3D Binaural Pan Range"
                stateDescription = formattedRange
                progressBarRangeInfo = ProgressBarRangeInfo((safeMin + safeMax) * 0.5f, -1f..1f)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = tr(R.string.binaural_pan_header),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(arcHeight),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        var handle = PanDragHandle.NONE
                        var dragStartPan = 0f
                        var initialMin = 0f
                        var initialMax = 0f

                        fun pointToPan(pos: Offset): Float {
                            val cx = size.width / 2f
                            val cy = size.height * 0.86f
                            val dx = pos.x - cx
                            val dy = (cy - pos.y).coerceAtLeast(0.001f)
                            val rad = atan2(dx, dy) // -pi/2 (left) .. +pi/2 (right)
                            return (rad / (PI / 2.0)).toFloat().coerceIn(-1f, 1f)
                        }

                        detectDragGestures(
                            onDragStart = { startOffset ->
                                initialMin = latestMin
                                initialMax = latestMax
                                val p = pointToPan(startOffset)
                                dragStartPan = p
                                val distMin = abs(p - initialMin)
                                val distMax = abs(p - initialMax)
                                handle = when {
                                    distMin < 0.24f && distMin <= distMax -> PanDragHandle.MIN_THUMB
                                    distMax < 0.24f -> PanDragHandle.MAX_THUMB
                                    p in initialMin..initialMax -> PanDragHandle.WINDOW_SHIFT
                                    p < initialMin -> PanDragHandle.MIN_THUMB
                                    else -> PanDragHandle.MAX_THUMB
                                }
                            },
                            onDragEnd = { handle = PanDragHandle.NONE },
                            onDragCancel = { handle = PanDragHandle.NONE },
                            onDrag = { change, _ ->
                                change.consume()
                                val p = pointToPan(change.position)
                                when (handle) {
                                    PanDragHandle.MIN_THUMB -> {
                                        val nextMin = p.coerceIn(-1f, latestMax)
                                        latestOnChange(nextMin, latestMax)
                                    }
                                    PanDragHandle.MAX_THUMB -> {
                                        val nextMax = p.coerceIn(latestMin, 1f)
                                        latestOnChange(latestMin, nextMax)
                                    }
                                    PanDragHandle.WINDOW_SHIFT -> {
                                        val delta = p - dragStartPan
                                        val span = initialMax - initialMin
                                        val nextMin = (initialMin + delta).coerceIn(-1f, 1f - span)
                                        val nextMax = (nextMin + span).coerceIn(nextMin, 1f)
                                        latestOnChange(nextMin, nextMax)
                                    }
                                    PanDragHandle.NONE -> Unit
                                }
                            },
                        )
                    }
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures(
                            onTap = { showEditDialog = true },
                        )
                    },
            ) {
                val padX = 18.dp.toPx()
                val baseY = size.height * 0.86f
                val maxR = minOf((size.width - padX * 2f) * 0.5f, baseY - 10.dp.toPx())
                    .coerceAtLeast(24.dp.toPx())
                val center = Offset(size.width / 2f, baseY)
                val arcRectTopLeft = Offset(center.x - maxR, center.y - maxR)
                val arcRectSize = Size(maxR * 2f, maxR * 2f)

                // Subtle inner binaural soundstage aura
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.cyanSpatial.copy(alpha = if (enabled) 0.16f else 0.06f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = maxR * 1.05f,
                    ),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = arcRectTopLeft,
                    size = arcRectSize,
                )

                // Inner dashed depth arc
                val innerR = maxR * 0.68f
                drawArc(
                    color = palette.cyanIce.copy(alpha = 0.25f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(center.x - innerR, center.y - innerR),
                    size = Size(innerR * 2f, innerR * 2f),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    ),
                )

                // Outer background track arc (-100% L to +100% R => 180deg .. 360deg)
                val strokeW = 4.dp.toPx()
                drawArc(
                    color = palette.borderHairline,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = arcRectTopLeft,
                    size = arcRectSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )

                // Active pan range arc
                val aMin = 180f + ((safeMin + 1f) * 0.5f) * 180f
                val aMax = 180f + ((safeMax + 1f) * 0.5f) * 180f
                val sweep = (aMax - aMin).coerceAtLeast(3f)

                if (enabled) {
                    // Glow halo
                    drawArc(
                        color = palette.goldPrimary.copy(alpha = 0.30f),
                        startAngle = aMin,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = arcRectTopLeft,
                        size = arcRectSize,
                        style = Stroke(width = strokeW * 2.5f, cap = StrokeCap.Round),
                    )
                    // Crisp gold-to-cyan binaural span arc
                    drawArc(
                        brush = Brush.horizontalGradient(
                            colors = listOf(palette.goldPrimary, palette.goldBright, palette.cyanIce),
                            startX = center.x - maxR,
                            endX = center.x + maxR,
                        ),
                        startAngle = aMin,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = arcRectTopLeft,
                        size = arcRectSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )

                    // Endpoint handles
                    for (angleDeg in listOf(aMin, aMax)) {
                        val rad = angleDeg * PI / 180.0
                        val pt = Offset(
                            center.x + (cos(rad) * maxR).toFloat(),
                            center.y + (sin(rad) * maxR).toFloat(),
                        )
                        drawCircle(
                            color = palette.bgCanvas,
                            radius = 6.dp.toPx(),
                            center = pt,
                        )
                        drawCircle(
                            color = palette.goldBright,
                            radius = 4.5.dp.toPx(),
                            center = pt,
                        )
                    }
                }

                // Center apex reference marker (0° Center)
                drawLine(
                    color = palette.cyanSpatial.copy(alpha = 0.7f),
                    start = Offset(center.x, center.y - maxR - 4.dp.toPx()),
                    end = Offset(center.x, center.y - maxR + 3.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Center label & tappable readout pill inside the arc dome
            Column(
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = enabled) { showEditDialog = true }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = formattedRange,
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) palette.goldBright else palette.textMuted,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = tr(R.string.binaural_pan_center_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = palette.cyanIce.copy(alpha = 0.88f),
                    textAlign = TextAlign.Center,
                )
            }

            // Bottom left/right scale tags
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "-100% L",
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 9.sp,
                    color = palette.textMuted,
                )
                Text(
                    text = "+100% R",
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 9.sp,
                    color = palette.textMuted,
                )
            }
        }
    }

    if (showEditDialog) {
        RangeNumberEditDialog(
            label = tr(R.string.param_pan),
            initialLow = safeMin * 100f,
            initialHigh = safeMax * 100f,
            minDisplay = -100f,
            maxDisplay = 100f,
            onDismiss = { showEditDialog = false },
            onConfirm = { loDisp, hiDisp ->
                val dLo = (loDisp / 100f).coerceIn(-1f, 1f)
                val dHi = (hiDisp / 100f).coerceIn(dLo, 1f)
                onPanRangeChanged(dLo, dHi)
                showEditDialog = false
            },
        )
    }
}
