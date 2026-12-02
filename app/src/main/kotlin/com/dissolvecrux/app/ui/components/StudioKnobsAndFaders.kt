package com.dissolvecrux.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.ui.RangeNumberEditDialog
import com.dissolvecrux.app.ui.SingleNumberEditDialog
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.tabularNums
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile vertical-drag pro-audio rotary knob with glowing arc sweep, double-tap reset,
 * tap-readout precision dialog, and full accessibility slider semantics.
 */
@Composable
fun RotaryArcKnob(
    label: String,
    formattedValue: String,
    domainValue: Float,
    domainMin: Float,
    domainMax: Float,
    toSliderSpace: (Float) -> Float,
    fromSliderSpace: (Float) -> Float,
    onValueChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    accentColor: Color = StudioTheme.colors.goldPrimary,
    knobSize: Dp = 56.dp,
    displayMultiplier: Float = 1f,
    enabled: Boolean = true,
    onDoubleTapReset: (() -> Unit)? = null,
) {
    val palette = StudioTheme.colors
    var showEditDialog by remember { mutableStateOf(false) }

    val sliderMin = remember(domainMin, domainMax) { toSliderSpace(domainMin) }
    val sliderMax = remember(domainMin, domainMax) { toSliderSpace(domainMax) }
    val span = (sliderMax - sliderMin).takeIf { it > 1e-6f } ?: 1f
    val currentSlider = toSliderSpace(domainValue.coerceIn(domainMin, domainMax))
    val normalized = ((currentSlider - sliderMin) / span).coerceIn(0f, 1f)

    val latestNorm by rememberUpdatedState(normalized)
    val latestOnChange by rememberUpdatedState(onValueChanged)
    val latestReset by rememberUpdatedState(onDoubleTapReset)

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics(mergeDescendants = true) {
                contentDescription = if (subLabel != null) "$label $subLabel" else label
                stateDescription = formattedValue
                progressBarRangeInfo = ProgressBarRangeInfo(normalized, 0f..1f)
                if (enabled) {
                    setProgress { targetFraction ->
                        val f = targetFraction.coerceIn(0f, 1f)
                        val mapped = fromSliderSpace(sliderMin + f * span).coerceIn(domainMin, domainMax)
                        latestOnChange(mapped)
                        true
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(knobSize.coerceAtLeast(48.dp))
                .pointerInput(enabled, domainMin, domainMax) {
                    if (!enabled) return@pointerInput
                    var dragNorm = latestNorm
                    detectVerticalDragGestures(
                        onDragStart = { dragNorm = latestNorm },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val sensitivityPx = 170.dp.toPx().coerceAtLeast(100f)
                            dragNorm = (dragNorm - dragAmount / sensitivityPx).coerceIn(0f, 1f)
                            val domain = fromSliderSpace(sliderMin + dragNorm * span)
                                .coerceIn(domainMin, domainMax)
                            latestOnChange(domain)
                        },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onTap = { showEditDialog = true },
                        onDoubleTap = { latestReset?.invoke() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(knobSize)) {
                val strokeW = (size.minDimension * 0.085f).coerceAtLeast(3.dp.toPx())
                val inset = strokeW * 1.35f
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val arcTopLeft = Offset(inset, inset)
                val startAngle = 135f
                val maxSweep = 270f
                val activeSweep = maxSweep * normalized

                // Track groove
                drawArc(
                    color = palette.borderHairline,
                    startAngle = startAngle,
                    sweepAngle = maxSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )

                // Soft outer glow under active arc
                if (activeSweep > 1f) {
                    drawArc(
                        color = accentColor.copy(alpha = 0.28f),
                        startAngle = startAngle,
                        sweepAngle = activeSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW * 2.1f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accentColor,
                        startAngle = startAngle,
                        sweepAngle = activeSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                }

                // Brushed dark metallic knob cap
                val capRadius = (size.minDimension * 0.34f)
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(palette.surfaceElevated, palette.bgCanvas),
                        start = Offset(center.x - capRadius, center.y - capRadius),
                        end = Offset(center.x + capRadius, center.y + capRadius),
                    ),
                    radius = capRadius,
                    center = center,
                )
                drawCircle(
                    color = palette.borderHairline,
                    radius = capRadius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Indicator tick on cap
                val angleRad = ((startAngle + activeSweep) * PI / 180.0)
                val innerR = capRadius * 0.32f
                val outerR = capRadius * 0.86f
                drawLine(
                    color = accentColor,
                    start = Offset(
                        center.x + (cos(angleRad) * innerR).toFloat(),
                        center.y + (sin(angleRad) * innerR).toFloat(),
                    ),
                    end = Offset(
                        center.x + (cos(angleRad) * outerR).toFloat(),
                        center.y + (sin(angleRad) * outerR).toFloat(),
                    ),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        // Value readout badge (tappable for exact numeric entry)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surfaceCard)
                .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled) { showEditDialog = true }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (showEditDialog) {
        SingleNumberEditDialog(
            label = label,
            initialDisplayValue = domainValue * displayMultiplier,
            minDisplay = domainMin * displayMultiplier,
            maxDisplay = domainMax * displayMultiplier,
            onDismiss = { showEditDialog = false },
            onConfirm = { entered ->
                val domain = (entered / displayMultiplier).coerceIn(domainMin, domainMax)
                onValueChanged(domain)
                showEditDialog = false
            },
        )
    }
}

/**
 * Dual-bound rotary span knob for Interval [min, max] ranges:
 * vertical drag shifts the entire random window smoothly; tapping opens exact Min/Max numeric dialog.
 */
@Composable
fun DualRangeRotaryKnob(
    label: String,
    formattedRange: String,
    domainLow: Float,
    domainHigh: Float,
    domainMin: Float,
    domainMax: Float,
    toSliderSpace: (Float) -> Float,
    fromSliderSpace: (Float) -> Float,
    onRangeChanged: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    accentColor: Color = StudioTheme.colors.goldPrimary,
    knobSize: Dp = 56.dp,
    displayMultiplier: Float = 1f,
    enabled: Boolean = true,
) {
    val palette = StudioTheme.colors
    var showEditDialog by remember { mutableStateOf(false) }

    val sliderMin = remember(domainMin, domainMax) { toSliderSpace(domainMin) }
    val sliderMax = remember(domainMin, domainMax) { toSliderSpace(domainMax) }
    val totalSpan = (sliderMax - sliderMin).takeIf { it > 1e-6f } ?: 1f

    val normLow = ((toSliderSpace(domainLow.coerceIn(domainMin, domainMax)) - sliderMin) / totalSpan)
        .coerceIn(0f, 1f)
    val normHigh = ((toSliderSpace(domainHigh.coerceIn(domainLow, domainMax)) - sliderMin) / totalSpan)
        .coerceIn(normLow, 1f)

    val latestLow by rememberUpdatedState(normLow)
    val latestHigh by rememberUpdatedState(normHigh)
    val latestOnRange by rememberUpdatedState(onRangeChanged)

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics(mergeDescendants = true) {
                contentDescription = if (subLabel != null) "$label $subLabel" else label
                stateDescription = formattedRange
                progressBarRangeInfo = ProgressBarRangeInfo((normLow + normHigh) * 0.5f, 0f..1f)
                if (enabled) {
                    setProgress { targetCenter ->
                        val half = ((latestHigh - latestLow) * 0.5f).coerceAtLeast(0.02f)
                        val c = targetCenter.coerceIn(half, 1f - half)
                        val lo = fromSliderSpace(sliderMin + (c - half) * totalSpan).coerceIn(domainMin, domainMax)
                        val hi = fromSliderSpace(sliderMin + (c + half) * totalSpan).coerceIn(lo, domainMax)
                        latestOnRange(lo, hi)
                        true
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(knobSize.coerceAtLeast(48.dp))
                .pointerInput(enabled, domainMin, domainMax) {
                    if (!enabled) return@pointerInput
                    var dragLo = latestLow
                    var dragHi = latestHigh
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragLo = latestLow
                            dragHi = latestHigh
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val sensitivityPx = 175.dp.toPx().coerceAtLeast(100f)
                            val delta = -dragAmount / sensitivityPx
                            val width = (dragHi - dragLo).coerceAtLeast(0f)
                            val nextLo = (dragLo + delta).coerceIn(0f, 1f - width)
                            val nextHi = (nextLo + width).coerceIn(nextLo, 1f)
                            dragLo = nextLo
                            dragHi = nextHi
                            val dLo = fromSliderSpace(sliderMin + dragLo * totalSpan).coerceIn(domainMin, domainMax)
                            val dHi = fromSliderSpace(sliderMin + dragHi * totalSpan).coerceIn(dLo, domainMax)
                            latestOnRange(dLo, dHi)
                        },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(onTap = { showEditDialog = true })
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(knobSize)) {
                val strokeW = (size.minDimension * 0.085f).coerceAtLeast(3.dp.toPx())
                val inset = strokeW * 1.35f
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val arcTopLeft = Offset(inset, inset)
                val startBase = 135f
                val maxSweep = 270f

                // Track groove
                drawArc(
                    color = palette.borderHairline,
                    startAngle = startBase,
                    sweepAngle = maxSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )

                val spanStart = startBase + maxSweep * normLow
                val spanSweep = (maxSweep * (normHigh - normLow)).coerceAtLeast(6f)

                drawArc(
                    color = accentColor.copy(alpha = 0.28f),
                    startAngle = spanStart,
                    sweepAngle = spanSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW * 2.1f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = accentColor,
                    startAngle = spanStart,
                    sweepAngle = spanSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )

                val capRadius = size.minDimension * 0.34f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(palette.surfaceElevated, palette.bgCanvas),
                        start = Offset(center.x - capRadius, center.y - capRadius),
                        end = Offset(center.x + capRadius, center.y + capRadius),
                    ),
                    radius = capRadius,
                    center = center,
                )
                drawCircle(
                    color = palette.borderHairline,
                    radius = capRadius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Center pointer toward midpoint of random range
                val midAngle = (spanStart + spanSweep * 0.5f) * PI / 180.0
                drawLine(
                    color = accentColor,
                    start = Offset(
                        center.x + (cos(midAngle) * capRadius * 0.28f).toFloat(),
                        center.y + (sin(midAngle) * capRadius * 0.28f).toFloat(),
                    ),
                    end = Offset(
                        center.x + (cos(midAngle) * capRadius * 0.86f).toFloat(),
                        center.y + (sin(midAngle) * capRadius * 0.86f).toFloat(),
                    ),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surfaceCard)
                .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled) { showEditDialog = true }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formattedRange,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (showEditDialog) {
        RangeNumberEditDialog(
            label = label,
            initialLow = domainLow * displayMultiplier,
            initialHigh = domainHigh * displayMultiplier,
            minDisplay = domainMin * displayMultiplier,
            maxDisplay = domainMax * displayMultiplier,
            onDismiss = { showEditDialog = false },
            onConfirm = { loDisp, hiDisp ->
                val dLo = (loDisp / displayMultiplier).coerceIn(domainMin, domainMax)
                val dHi = (hiDisp / displayMultiplier).coerceIn(dLo, domainMax)
                onRangeChanged(dLo, dHi)
                showEditDialog = false
            },
        )
    }
}

/**
 * Horizontal brushed-metal console fader with calibrated scale ticks, champagne-gold active track,
 * 48dp minimum vertical hit height, and tap-readout precision dialog.
 */
@Composable
fun StudioTickFader(
    label: String,
    value: Float,
    formattedValue: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    accentColor: Color = StudioTheme.colors.goldPrimary,
    showTicks: Boolean = true,
    compactInline: Boolean = false,
    displayMultiplier: Float = 100f,
    enabled: Boolean = true,
) {
    val palette = StudioTheme.colors
    var showEditDialog by remember { mutableStateOf(false) }

    val minV = valueRange.start
    val maxV = valueRange.endInclusive
    val span = (maxV - minV).takeIf { it > 1e-6f } ?: 1f
    val fraction = ((value - minV) / span).coerceIn(0f, 1f)
    val latestOnChange by rememberUpdatedState(onValueChange)

    val trackComposable: @Composable (Modifier) -> Unit = { trackMod ->
        Box(
            modifier = trackMod
                .heightIn(min = 38.dp)
                .pointerInput(enabled, minV, maxV) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val f = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnChange((minV + f * span).coerceIn(minV, maxV))
                    }
                }
                .pointerInput(enabled, minV, maxV) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val f = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnChange((minV + f * span).coerceIn(minV, maxV))
                    }
                }
                .semantics {
                    contentDescription = label
                    stateDescription = formattedValue
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (enabled) {
                        setProgress { f ->
                            latestOnChange((minV + f.coerceIn(0f, 1f) * span).coerceIn(minV, maxV))
                            true
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            ) {
                val padX = 8.dp.toPx()
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val centerY = size.height * 0.56f
                val trackH = 4.dp.toPx()

                // Calibrated studio ruler ticks above track
                if (showTicks) {
                    val ticks = 10
                    for (i in 0..ticks) {
                        val x = padX + usableW * (i.toFloat() / ticks)
                        val isMajor = i % 5 == 0
                        val tickH = if (isMajor) 5.dp.toPx() else 3.dp.toPx()
                        drawLine(
                            color = if (isMajor) palette.textSecondary.copy(alpha = 0.65f) else palette.textMuted.copy(alpha = 0.45f),
                            start = Offset(x, centerY - trackH - 2.dp.toPx() - tickH),
                            end = Offset(x, centerY - trackH - 2.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }

                // Recessed groove
                drawRoundRect(
                    color = palette.bgCanvas,
                    topLeft = Offset(padX, centerY - trackH / 2f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                drawRoundRect(
                    color = palette.borderHairline,
                    topLeft = Offset(padX, centerY - trackH / 2f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    style = Stroke(width = 0.75.dp.toPx()),
                )

                // Active champagne-gold fill
                val thumbX = padX + usableW * fraction
                if (thumbX > padX + 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.72f), accentColor),
                            startX = padX,
                            endX = thumbX,
                        ),
                        topLeft = Offset(padX, centerY - trackH / 2f),
                        size = Size((thumbX - padX).coerceAtLeast(0f), trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                }

                // Brushed metallic fader cap
                val capW = 12.dp.toPx()
                val capH = 18.dp.toPx()
                val capLeft = thumbX - capW / 2f
                val capTop = centerY - capH / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(palette.surfaceElevated, palette.surfaceRack),
                        startY = capTop,
                        endY = capTop + capH,
                    ),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.85f),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx()),
                )
                // Center indicator groove on fader cap
                drawLine(
                    color = palette.goldBright,
                    start = Offset(thumbX, capTop + 3.dp.toPx()),
                    end = Offset(thumbX, capTop + capH - 3.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    if (compactInline) {
        Row(
            modifier = modifier.alpha(if (enabled) 1f else 0.45f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            trackComposable(Modifier.weight(1f))
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = accentColor,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .widthIn(min = 38.dp)
                    .clickable(enabled = enabled) { showEditDialog = true },
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
    } else {
        Column(
            modifier = modifier.alpha(if (enabled) 1f else 0.45f),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                )
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(enabled = enabled) { showEditDialog = true }
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            Spacer(modifier = Modifier.height(1.dp))
            trackComposable(Modifier.fillMaxWidth())
        }
    }

    if (showEditDialog) {
        SingleNumberEditDialog(
            label = label,
            initialDisplayValue = value * displayMultiplier,
            minDisplay = minV * displayMultiplier,
            maxDisplay = maxV * displayMultiplier,
            onDismiss = { showEditDialog = false },
            onConfirm = { entered ->
                val domain = (entered / displayMultiplier).coerceIn(minV, maxV)
                onValueChange(domain)
                showEditDialog = false
            },
        )
    }
}
