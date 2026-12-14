package com.dissolvecrux.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.UnboundedDbEditDialog
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-size L or R Channel Output Monitor Card matching Row 1 Left/Right of the studio concept:
 * - Real-time scrolling dBFS emerald-to-gold bar history meter
 * - Stereo Link pill (Left card) or Reset 0dB icon (Right card)
 * - Tactile - / trim dB / + Pillow-Mode Ear Trim strip at the bottom
 */
@Composable
fun StereoLevelMeterCard(
    isLeftChannel: Boolean,
    telemetryState: State<AudioTelemetrySnapshot>,
    trimDb: Float,
    stereoLocked: Boolean,
    onToggleStereoLock: () -> Unit,
    onStepTrimDb: (Float) -> Unit,
    onSetTrimDb: (Float) -> Unit,
    onResetTrimDb: () -> Unit,
    modifier: Modifier = Modifier,
    meterHeight: Dp = 62.dp,
) {
    val palette = StudioTheme.colors
    var showDbDialog by remember { mutableStateOf(false) }
    val channelBadge = if (isLeftChannel) "L" else "R"
    val channelAccent = if (isLeftChannel) palette.cyanSpatial else palette.coralRight
    val headerTitle = if (isLeftChannel) tr(R.string.channel_left_header) else tr(R.string.channel_right_header)

    Column(
        modifier = modifier
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = channelBadge,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = channelAccent,
                )
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isLeftChannel) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (stereoLocked) palette.goldPrimary else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (stereoLocked) palette.goldBright else palette.borderHairline,
                            RoundedCornerShape(8.dp),
                        )
                        .clickable(onClick = onToggleStereoLock)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = tr(if (stereoLocked) R.string.stereo_lock_on else R.string.stereo_lock_off),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stereoLocked) palette.onGold else palette.textSecondary,
                    )
                    Icon(
                        imageVector = if (stereoLocked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                        contentDescription = null,
                        tint = if (stereoLocked) palette.onGold else palette.textSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(7.dp))
                        .clickable(onClick = onResetTrimDb),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = tr(R.string.channel_trim_reset),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // Dual-Band Live Scrolling Spectrum Bar Meter + dB Scale
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(meterHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.bgCanvas)
                .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("dB", style = MaterialTheme.typography.labelSmall.tabularNums(), fontSize = 8.sp, color = palette.textMuted)
                Text("-6", style = MaterialTheme.typography.labelSmall.tabularNums(), fontSize = 8.sp, color = palette.cyanSpatial.copy(alpha = 0.8f))
                Text("-18", style = MaterialTheme.typography.labelSmall.tabularNums(), fontSize = 8.sp, color = palette.textMuted)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                val snap = telemetryState.value
                val meterBars = if (isLeftChannel) snap.meterBarsL else snap.meterBarsR
                val peakHoldAmp = if (isLeftChannel) snap.peakHoldL else snap.peakHoldR
                val peakNorm = AudioTelemetrySnapshot.normalizedMeterLevel(peakHoldAmp)

                val count = meterBars.size.coerceAtLeast(1)
                val gap = 1.5.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1.5.dp.toPx())
                val upperH = size.height * 0.34f
                val splitGap = 3.dp.toPx()
                val lowerTop = upperH + splitGap
                val lowerH = (size.height - lowerTop).coerceAtLeast(1f)

                val barBrush = Brush.horizontalGradient(
                    colors = listOf(palette.meterLow, palette.cyanSpatial, palette.meterMid),
                )

                // Subtle reference lines
                drawLine(
                    color = palette.borderSubtle,
                    start = Offset(0f, upperH + splitGap * 0.5f),
                    end = Offset(size.width, upperH + splitGap * 0.5f),
                    strokeWidth = 0.75.dp.toPx(),
                )

                for (i in 0 until count) {
                    val lvl = meterBars[i].coerceIn(0f, 1f)
                    val x = i * (barW + gap)

                    // Upper RMS / transient density strip
                    val upBarH = (upperH * (lvl * 0.85f).coerceAtLeast(0.06f))
                    drawRect(
                        brush = barBrush,
                        topLeft = Offset(x, upperH - upBarH),
                        size = Size(barW, upBarH),
                        alpha = if (lvl > 0.02f) 0.85f else 0.18f,
                    )

                    // Lower main output bar strip (emerald -> gold -> peak coral)
                    val loBarH = (lowerH * lvl.coerceAtLeast(0.05f))
                    val barColor = when {
                        lvl > 0.88f -> palette.meterPeak
                        lvl > 0.62f -> palette.meterMid
                        else -> palette.meterLow
                    }
                    drawRect(
                        color = if (lvl > 0.02f) barColor else palette.borderHairline.copy(alpha = 0.45f),
                        topLeft = Offset(x, lowerTop + (lowerH - loBarH)),
                        size = Size(barW, loBarH),
                    )
                }

                // Peak hold marker line
                if (peakNorm > 0.02f) {
                    val peakY = lowerTop + lowerH * (1f - peakNorm)
                    drawLine(
                        color = if (peakNorm > 0.88f) palette.meterPeak else palette.goldBright,
                        start = Offset(0f, peakY),
                        end = Offset(size.width, peakY),
                        strokeWidth = 1.dp.toPx(),
                        alpha = 0.85f,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("0", style = MaterialTheme.typography.labelSmall.tabularNums(), fontSize = 8.sp, color = palette.goldPrimary)
                Text("-18", style = MaterialTheme.typography.labelSmall.tabularNums(), fontSize = 8.sp, color = palette.textSecondary)
            }
        }

        // Bottom Ear Trim (- 0dB +) Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = { onStepTrimDb(-1f) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = tr(R.string.channel_trim_dec),
                    tint = palette.goldPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(8.dp))
                    .clickable { showDbDialog = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = ParamMapping.formatSignedDb(trimDb),
                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (abs(trimDb) > 0.05f) palette.goldBright else palette.textPrimary,
                )
                Icon(
                    imageVector = Icons.Rounded.Hearing,
                    contentDescription = tr(R.string.edit_db_tap_hint),
                    tint = palette.goldPrimary.copy(alpha = 0.9f),
                    modifier = Modifier.size(15.dp),
                )
            }

            IconButton(
                onClick = { onStepTrimDb(+1f) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = tr(R.string.channel_trim_inc),
                    tint = palette.goldPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    if (showDbDialog) {
        UnboundedDbEditDialog(
            channelLabel = headerTitle,
            initialDb = trimDb,
            onDismiss = { showDbDialog = false },
            onConfirm = { nextDb ->
                onSetTrimDb(nextDb)
                showDbDialog = false
            },
        )
    }
}

/**
 * Compact dual L/R live bar strip for Portrait Phone layout, expandable to show unbounded Ear Trim controls.
 * Reads [telemetryState] strictly inside draw-phase [Canvas] lambdas so the parent UI never recomposes.
 */
@Composable
fun CompactStereoMeterStrip(
    telemetryState: State<AudioTelemetrySnapshot>,
    stereoLocked: Boolean,
    leftTrimDb: Float,
    rightTrimDb: Float,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleStereoLock: () -> Unit,
    onAdjustLeftDb: (Float) -> Unit,
    onAdjustRightDb: (Float) -> Unit,
    onSetLeftDb: (Float) -> Unit,
    onSetRightDb: (Float) -> Unit,
    onResetBothDb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "L",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = palette.cyanSpatial,
            )
            LinearStereoMeterBar(
                isLeftChannel = true,
                telemetryState = telemetryState,
                modifier = Modifier
                    .weight(1f)
                    .height(10.dp),
            )
            Text(
                text = "R",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = palette.coralRight,
            )
            LinearStereoMeterBar(
                isLeftChannel = false,
                telemetryState = telemetryState,
                modifier = Modifier
                    .weight(1f)
                    .height(10.dp),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (stereoLocked) palette.goldContainer else palette.surfaceCard)
                    .border(
                        0.75.dp,
                        if (stereoLocked) palette.goldPrimary else palette.borderHairline,
                        RoundedCornerShape(6.dp),
                    )
                    .clickable(onClick = onToggleStereoLock)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (stereoLocked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                        contentDescription = tr(if (stereoLocked) R.string.stereo_lock_on else R.string.stereo_lock_off),
                        tint = if (stereoLocked) palette.goldBright else palette.textSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (abs(leftTrimDb) > 0.05f || abs(rightTrimDb) > 0.05f) {
                            "${ParamMapping.formatCompactDb(leftTrimDb)}/${ParamMapping.formatCompactDb(rightTrimDb)}dB"
                        } else {
                            "0dB"
                        },
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        color = if (stereoLocked) palette.goldBright else palette.textSecondary,
                    )
                }
            }
        }

        if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StereoLevelMeterCard(
                    isLeftChannel = true,
                    telemetryState = telemetryState,
                    trimDb = leftTrimDb,
                    stereoLocked = stereoLocked,
                    onToggleStereoLock = onToggleStereoLock,
                    onStepTrimDb = onAdjustLeftDb,
                    onSetTrimDb = onSetLeftDb,
                    onResetTrimDb = onResetBothDb,
                    modifier = Modifier.weight(1f),
                )
                StereoLevelMeterCard(
                    isLeftChannel = false,
                    telemetryState = telemetryState,
                    trimDb = rightTrimDb,
                    stereoLocked = stereoLocked,
                    onToggleStereoLock = onToggleStereoLock,
                    onStepTrimDb = onAdjustRightDb,
                    onSetTrimDb = onSetRightDb,
                    onResetTrimDb = onResetBothDb,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * Zero-Canvas static L/R Ear Trim control bar for Power-Saving Lightweight Mode.
 * Eliminates all live spectrum meters and animation overhead while preserving full L/R gain tuning.
 */
@Composable
fun LightweightStereoTrimStrip(
    stereoLocked: Boolean,
    leftTrimDb: Float,
    rightTrimDb: Float,
    onToggleStereoLock: () -> Unit,
    onAdjustLeftDb: (Float) -> Unit,
    onAdjustRightDb: (Float) -> Unit,
    onSetLeftDb: (Float) -> Unit,
    onSetRightDb: (Float) -> Unit,
    onResetBothDb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    var editChannel by remember { mutableStateOf<Boolean?>(null) } // true=L, false=R

    Row(
        modifier = modifier
            .fillMaxWidth()
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Left Ear Trim
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "L",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = palette.cyanSpatial,
            )
            IconButton(onClick = { onAdjustLeftDb(-1f) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Remove, tr(R.string.channel_trim_dec), tint = palette.goldPrimary, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
                    .clickable { editChannel = true }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = ParamMapping.formatSignedDb(leftTrimDb),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (abs(leftTrimDb) > 0.05f) palette.goldBright else palette.textPrimary,
                )
            }
            IconButton(onClick = { onAdjustLeftDb(+1f) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Add, tr(R.string.channel_trim_inc), tint = palette.goldPrimary, modifier = Modifier.size(16.dp))
            }
        }

        // Stereo Link Toggle + Reset
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(if (stereoLocked) palette.goldContainer else palette.surfaceCard)
                .border(
                    0.75.dp,
                    if (stereoLocked) palette.goldPrimary else palette.borderHairline,
                    RoundedCornerShape(7.dp),
                )
                .clickable(onClick = onToggleStereoLock)
                .padding(horizontal = 7.dp, vertical = 5.dp),
        ) {
            Icon(
                imageVector = if (stereoLocked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                contentDescription = tr(if (stereoLocked) R.string.stereo_lock_on else R.string.stereo_lock_off),
                tint = if (stereoLocked) palette.goldBright else palette.textSecondary,
                modifier = Modifier.size(14.dp),
            )
        }

        // Right Ear Trim
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "R",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = palette.coralRight,
            )
            IconButton(onClick = { onAdjustRightDb(-1f) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Remove, tr(R.string.channel_trim_dec), tint = palette.goldPrimary, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
                    .clickable { editChannel = false }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = ParamMapping.formatSignedDb(rightTrimDb),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (abs(rightTrimDb) > 0.05f) palette.goldBright else palette.textPrimary,
                )
            }
            IconButton(onClick = { onAdjustRightDb(+1f) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Add, tr(R.string.channel_trim_inc), tint = palette.goldPrimary, modifier = Modifier.size(16.dp))
            }
        }

        if (abs(leftTrimDb) > 0.05f || abs(rightTrimDb) > 0.05f) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderHairline, RoundedCornerShape(7.dp))
                    .clickable(onClick = onResetBothDb),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = tr(R.string.channel_trim_reset),
                    tint = palette.goldPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }

    val editingLeft = editChannel
    if (editingLeft != null) {
        UnboundedDbEditDialog(
            channelLabel = tr(if (editingLeft) R.string.channel_left_header else R.string.channel_right_header),
            initialDb = if (editingLeft) leftTrimDb else rightTrimDb,
            onDismiss = { editChannel = null },
            onConfirm = { nextDb ->
                if (editingLeft) onSetLeftDb(nextDb) else onSetRightDb(nextDb)
                editChannel = null
            },
        )
    }
}

@Composable
private fun LinearStereoMeterBar(
    isLeftChannel: Boolean,
    telemetryState: State<AudioTelemetrySnapshot>,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(palette.bgCanvas),
    ) {
        val snap = telemetryState.value
        val level = AudioTelemetrySnapshot.normalizedMeterLevel(if (isLeftChannel) snap.peakL else snap.peakR)
        val peakHold = AudioTelemetrySnapshot.normalizedMeterLevel(if (isLeftChannel) snap.peakHoldL else snap.peakHoldR)

        val segments = 16
        val gap = 1.5.dp.toPx()
        val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(1f)
        val litCount = (level.coerceIn(0f, 1f) * segments).toInt()
        val holdIdx = (peakHold.coerceIn(0f, 1f) * (segments - 1)).toInt()

        for (i in 0 until segments) {
            val frac = (i + 1f) / segments
            val segColor = when {
                frac > 0.85f -> palette.meterPeak
                frac > 0.60f -> palette.meterMid
                else -> palette.meterLow
            }
            val isLit = i < litCount
            val isHold = peakHold > 0.03f && i == holdIdx
            drawRoundRect(
                color = when {
                    isLit -> segColor
                    isHold -> palette.goldBright
                    else -> palette.borderSubtle
                },
                topLeft = Offset(i * (segW + gap), 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            )
        }
    }
}

/**
 * 3D Perspective Spatial Ring & Binaural Phase Oscilloscope matching the top-center Reverb visualizer.
 */
@Composable
fun SpatialFieldVisualizer(
    telemetry: AudioTelemetrySnapshot,
    reverbWet: Float,
    reverbTimeSec: Float,
    stereoWidth: Float,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E1B20), palette.bgCanvas),
                ),
            )
            .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.54f
            val rx = size.width * 0.40f
            val ry = size.height * 0.27f

            // Perspective grid axes
            drawLine(
                color = palette.cyanSpatial.copy(alpha = 0.16f),
                start = Offset(cx - rx * 1.08f, cy),
                end = Offset(cx + rx * 1.08f, cy),
                strokeWidth = 0.8.dp.toPx(),
            )
            drawLine(
                color = palette.cyanSpatial.copy(alpha = 0.14f),
                start = Offset(cx, cy - ry * 1.55f),
                end = Offset(cx, cy + ry * 1.45f),
                strokeWidth = 0.8.dp.toPx(),
            )

            // Concentric 3D room-size rings modulated by Reverb time & Stereo width
            val roomScale = (0.72f + (reverbTimeSec.coerceIn(0.1f, 5f) / 5f) * 0.28f)
            val widthScale = (0.55f + stereoWidth.coerceIn(0f, 1f) * 0.45f)
            for (layer in 1..3) {
                val frac = (layer / 3f) * roomScale
                val rX = rx * frac * widthScale
                val rY = ry * frac
                drawOval(
                    color = palette.cyanIce.copy(alpha = 0.14f + 0.08f * (3 - layer)),
                    topLeft = Offset(cx - rX, cy - rY),
                    size = Size(rX * 2f, rY * 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // Live 3D soundstage ring waveform from C++ 64-point stereo scope
            val scopeL = telemetry.scopeL
            val scopeR = telemetry.scopeR
            val n = minOf(scopeL.size, scopeR.size)
            if (n >= 4) {
                val path = Path()
                val glowPath = Path()
                val ampScale = if (isPlaying && !reducedMotion) {
                    (size.height * 0.34f) * (0.65f + reverbWet.coerceIn(0f, 1f) * 0.65f)
                } else {
                    size.height * 0.08f
                }

                for (i in 0..n) {
                    val idx = i % n
                    val theta = (idx.toDouble() / n) * 2.0 * PI
                    val mid = (scopeL[idx] + scopeR[idx]) * 0.5f
                    val side = (scopeL[idx] - scopeR[idx]) * 0.5f
                    val radialBoost = 1f + side * 0.32f * widthScale
                    val px = cx + (cos(theta) * rx * roomScale * radialBoost).toFloat()
                    val py = cy + (sin(theta) * ry * roomScale).toFloat() - mid * ampScale
                    if (i == 0) {
                        path.moveTo(px, py)
                        glowPath.moveTo(px, py)
                    } else {
                        path.lineTo(px, py)
                        glowPath.lineTo(px, py)
                    }
                }

                // Soft emerald glow
                drawPath(
                    path = glowPath,
                    color = palette.cyanSpatial.copy(alpha = if (isPlaying) 0.32f else 0.12f),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                )
                // Sharp oscilloscope trace
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(
                        colors = listOf(palette.cyanIce, palette.cyanSpatial, palette.goldBright),
                    ),
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}

/**
 * Symmetric normalized audio waveform silhouette drawn inside Source Pads and the Selected Source Editor.
 */
@Composable
fun WaveformSilhouetteCanvas(
    bars: List<Float>,
    selected: Boolean,
    audible: Boolean,
    modifier: Modifier = Modifier,
    highlightGold: Boolean = false,
) {
    val palette = StudioTheme.colors
    val barColor = when {
        highlightGold -> palette.goldPrimary
        selected -> palette.waveformActive
        audible -> palette.waveformIdle
        else -> palette.waveformIdle.copy(alpha = 0.42f)
    }

    Canvas(modifier = modifier) {
        val centerY = size.height * 0.5f
        // Center horizon axis
        drawLine(
            color = palette.borderHairline.copy(alpha = 0.7f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = 0.75.dp.toPx(),
        )

        val count = bars.size.coerceAtLeast(1)
        val step = size.width / count
        val strokeW = (step * 0.58f).coerceIn(1.2.dp.toPx(), 3.2.dp.toPx())
        val maxHalfH = size.height * 0.44f

        for (i in 0 until count) {
            val amp = bars[i].coerceIn(0.04f, 1f)
            val halfH = (amp * maxHalfH).coerceAtLeast(1.2.dp.toPx())
            val x = (i + 0.5f) * step
            drawLine(
                color = barColor,
                start = Offset(x, centerY - halfH),
                end = Offset(x, centerY + halfH),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
        }
    }
}
