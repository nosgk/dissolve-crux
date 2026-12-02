package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.components.RotaryArcKnob
import com.dissolvecrux.app.ui.components.SpatialFieldVisualizer
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tr
import kotlin.math.roundToInt

/**
 * Center hero 3D Spatial Reverb & Chainable DSP FX Rack matching Row 1 Center of the concept art.
 * Supports all 5 native C++ DSP filters (Reverb, Lowpass, Highpass, StereoWidth, Delay)
 * with filter chain slot switching, bypass LED, single-pointer chain reorder, reset, and delete.
 */
@Composable
fun SpatialDspRack(
    soundscape: SoundscapeState,
    telemetry: AudioTelemetrySnapshot,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    isLandscape: Boolean,
    onSelectFilter: (String) -> Unit,
    onUpdateFilter: (FilterNodeState) -> Unit,
    onMoveFilter: (Int, Int) -> Unit,
    onResetFilter: (FilterNodeState) -> Unit,
    onDeleteFilter: (FilterNodeState) -> Unit,
    onQuickAddReverb: () -> Unit,
    onOpenAddFilterSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    val filters = soundscape.filters
    val selectedIdx = soundscape.resolvedSelectedFilterIndex()
    val selectedFilter = soundscape.resolvedSelectedFilter()

    val reverbNode = filters.filterIsInstance<FilterNodeState.Reverb>().firstOrNull { it.active }
    val widthNode = filters.filterIsInstance<FilterNodeState.StereoWidth>().firstOrNull { it.active }
    val visWet = reverbNode?.wetMix ?: 0.25f
    val visTime = reverbNode?.timeSec ?: 1.0f
    val visWidth = widthNode?.width ?: 1.0f

    Column(
        modifier = modifier
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Header Row: Rack Title / Filter Chain Slot Bar + Active Filter Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(end = 6.dp),
            ) {
                itemsIndexed(filters, key = { _, f -> f.id }) { idx, flt ->
                    val isSel = idx == selectedIdx
                    val slotLabel = when (flt) {
                        is FilterNodeState.Reverb -> tr(R.string.filter_slot_reverb)
                        is FilterNodeState.Lowpass -> tr(R.string.filter_slot_lowpass)
                        is FilterNodeState.Highpass -> tr(R.string.filter_slot_highpass)
                        is FilterNodeState.StereoWidth -> tr(R.string.filter_slot_width)
                        is FilterNodeState.Delay -> tr(R.string.filter_slot_delay)
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSel) palette.goldContainer else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (isSel) palette.goldPrimary else palette.borderSubtle,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable { onSelectFilter(flt.id) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (flt.active) palette.cyanSpatial else palette.textMuted,
                                ),
                        )
                        Text(
                            text = slotLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) palette.goldBright else palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                }

                item(key = "add_fx_slot") {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderHairline, RoundedCornerShape(7.dp))
                            .clickable(onClick = onOpenAddFilterSheet)
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = tr(R.string.action_add_filter),
                            tint = palette.goldPrimary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "FX",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.goldPrimary,
                        )
                    }
                }
            }

            // Right utility icons for currently focused filter node
            if (selectedFilter != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    if (filters.size > 1) {
                        IconButton(
                            onClick = { if (selectedIdx > 0) onMoveFilter(selectedIdx, selectedIdx - 1) },
                            enabled = selectedIdx > 0,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = tr(R.string.action_move_up),
                                tint = if (selectedIdx > 0) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                if (selectedIdx in 0 until filters.lastIndex) {
                                    onMoveFilter(selectedIdx, selectedIdx + 1)
                                }
                            },
                            enabled = selectedIdx in 0 until filters.lastIndex,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = tr(R.string.action_move_down),
                                tint = if (selectedIdx < filters.lastIndex) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    // Active / Bypass toggle
                    IconButton(
                        onClick = {
                            val toggled = when (selectedFilter) {
                                is FilterNodeState.Lowpass -> selectedFilter.copy(active = !selectedFilter.active)
                                is FilterNodeState.Highpass -> selectedFilter.copy(active = !selectedFilter.active)
                                is FilterNodeState.StereoWidth -> selectedFilter.copy(active = !selectedFilter.active)
                                is FilterNodeState.Delay -> selectedFilter.copy(active = !selectedFilter.active)
                                is FilterNodeState.Reverb -> selectedFilter.copy(active = !selectedFilter.active)
                            }
                            onUpdateFilter(toggled)
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = tr(R.string.section_filters, filters.size),
                            tint = if (selectedFilter.active) palette.cyanSpatial else palette.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    IconButton(
                        onClick = { onResetFilter(selectedFilter) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr(R.string.action_reset),
                            tint = palette.goldPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    IconButton(
                        onClick = { onDeleteFilter(selectedFilter) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr(R.string.action_delete),
                            tint = palette.coralRight.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        // Body: Knobs + 3D Spatial Field Oscilloscope
        if (selectedFilter == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isLandscape) 104.dp else 94.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1.4f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr(R.string.spatial_rack_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.goldContainer)
                                .border(1.dp, palette.goldPrimary, RoundedCornerShape(8.dp))
                                .clickable(onClick = onQuickAddReverb)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = tr(R.string.spatial_quick_add_reverb),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.goldBright,
                            )
                        }
                    }
                }

                SpatialFieldVisualizer(
                    telemetry = telemetry,
                    reverbWet = 0.15f,
                    reverbTimeSec = 0.6f,
                    stereoWidth = 1f,
                    isPlaying = isPlaying,
                    reducedMotion = reducedMotion,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterKnobsStrip(
                    filter = selectedFilter,
                    knobSize = 50.dp,
                    onUpdateFilter = onUpdateFilter,
                    modifier = Modifier.weight(2.25f),
                )
                SpatialFieldVisualizer(
                    telemetry = telemetry,
                    reverbWet = visWet,
                    reverbTimeSec = visTime,
                    stereoWidth = visWidth,
                    isPlaying = isPlaying,
                    reducedMotion = reducedMotion,
                    modifier = Modifier
                        .weight(1.1f)
                        .height(98.dp),
                )
            }
        } else {
            // Portrait: Visualizer bar on top + full-width Knobs row below for comfortable thumb drag
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpatialFieldVisualizer(
                    telemetry = telemetry,
                    reverbWet = visWet,
                    reverbTimeSec = visTime,
                    stereoWidth = visWidth,
                    isPlaying = isPlaying,
                    reducedMotion = reducedMotion,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp),
                )
                FilterKnobsStrip(
                    filter = selectedFilter,
                    knobSize = 54.dp,
                    onUpdateFilter = onUpdateFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun FilterKnobsStrip(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        is FilterNodeState.Reverb -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_time),
                    subLabel = tr(R.string.knob_reverb_time_sub),
                    formattedValue = ParamMapping.formatReverbSeconds(filter.timeSec),
                    domainValue = filter.timeSec,
                    domainMin = 0.1f,
                    domainMax = 5f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                    accentColor = palette.cyanSpatial,
                    knobSize = knobSize,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(timeSec = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(timeSec = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_decay),
                    subLabel = tr(R.string.knob_reverb_decay_sub),
                    formattedValue = ParamMapping.formatDecayRate(filter.decayRate),
                    domainValue = filter.decayRate,
                    domainMin = 0.1f,
                    domainMax = 5f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                    accentColor = palette.goldPrimary,
                    knobSize = knobSize,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(decayRate = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(decayRate = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_wet),
                    subLabel = tr(R.string.knob_reverb_wet_sub),
                    formattedValue = "${(filter.wetMix * 100f).roundToInt()}%",
                    domainValue = filter.wetMix,
                    domainMin = 0f,
                    domainMax = 1f,
                    toSliderSpace = { it },
                    fromSliderSpace = { it },
                    displayMultiplier = 100f,
                    accentColor = palette.goldPrimary,
                    knobSize = knobSize,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(wetMix = 0.5f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(wetMix = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_dry),
                    subLabel = tr(R.string.knob_reverb_dry_sub),
                    formattedValue = "${(filter.dryMix * 100f).roundToInt()}%",
                    domainValue = filter.dryMix,
                    domainMin = 0f,
                    domainMax = 1f,
                    toSliderSpace = { it },
                    fromSliderSpace = { it },
                    displayMultiplier = 100f,
                    accentColor = palette.goldBright,
                    knobSize = knobSize,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(dryMix = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(dryMix = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.Lowpass -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RotaryArcKnob(
                    label = tr(R.string.knob_cutoff),
                    subLabel = tr(R.string.knob_cutoff_sub),
                    formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                    domainValue = filter.cutoffHz,
                    domainMin = 10f,
                    domainMax = 10000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                    accentColor = palette.cyanSpatial,
                    knobSize = knobSize + 4.dp,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cutoffHz = 1000f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cutoffHz = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("450 Hz", filter.cutoffHz in 400f..500f) {
                        onUpdateFilter(filter.copy(cutoffHz = 450f, active = true))
                    }
                    QuickPresetChip("900 Hz", filter.cutoffHz in 820f..980f) {
                        onUpdateFilter(filter.copy(cutoffHz = 900f, active = true))
                    }
                    QuickPresetChip("2.4 kHz", filter.cutoffHz in 2200f..2600f) {
                        onUpdateFilter(filter.copy(cutoffHz = 2400f, active = true))
                    }
                }
            }
        }

        is FilterNodeState.Highpass -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RotaryArcKnob(
                    label = tr(R.string.knob_cutoff),
                    subLabel = tr(R.string.knob_cutoff_sub),
                    formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                    domainValue = filter.cutoffHz,
                    domainMin = 10f,
                    domainMax = 10000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                    accentColor = palette.goldPrimary,
                    knobSize = knobSize + 4.dp,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cutoffHz = 200f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cutoffHz = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("80 Hz", filter.cutoffHz in 70f..95f) {
                        onUpdateFilter(filter.copy(cutoffHz = 80f, active = true))
                    }
                    QuickPresetChip("200 Hz", filter.cutoffHz in 180f..220f) {
                        onUpdateFilter(filter.copy(cutoffHz = 200f, active = true))
                    }
                    QuickPresetChip("600 Hz", filter.cutoffHz in 550f..650f) {
                        onUpdateFilter(filter.copy(cutoffHz = 600f, active = true))
                    }
                }
            }
        }

        is FilterNodeState.StereoWidth -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RotaryArcKnob(
                    label = tr(R.string.knob_stereo_width),
                    subLabel = tr(R.string.knob_stereo_width_sub),
                    formattedValue = ParamMapping.formatPercent(filter.width),
                    domainValue = filter.width,
                    domainMin = 0f,
                    domainMax = 1f,
                    toSliderSpace = { it },
                    fromSliderSpace = { it },
                    displayMultiplier = 100f,
                    accentColor = palette.cyanIce,
                    knobSize = knobSize + 4.dp,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(width = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(width = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("0% Mono", filter.width < 0.05f) {
                        onUpdateFilter(filter.copy(width = 0f, active = true))
                    }
                    QuickPresetChip("60% Mid", filter.width in 0.55f..0.65f) {
                        onUpdateFilter(filter.copy(width = 0.6f, active = true))
                    }
                    QuickPresetChip("100% Wide", filter.width > 0.95f) {
                        onUpdateFilter(filter.copy(width = 1f, active = true))
                    }
                }
            }
        }

        is FilterNodeState.Delay -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RotaryArcKnob(
                    label = tr(R.string.knob_delay_left),
                    subLabel = tr(R.string.knob_delay_left_sub),
                    formattedValue = ParamMapping.formatDelayMs(filter.leftDelayMs),
                    domainValue = filter.leftDelayMs,
                    domainMin = 1f,
                    domainMax = 1000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                    accentColor = palette.cyanIce,
                    knobSize = knobSize + 2.dp,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(leftDelayMs = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(leftDelayMs = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_delay_right),
                    subLabel = tr(R.string.knob_delay_right_sub),
                    formattedValue = ParamMapping.formatDelayMs(filter.rightDelayMs),
                    domainValue = filter.rightDelayMs,
                    domainMin = 1f,
                    domainMax = 1000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                    accentColor = palette.coralRight,
                    knobSize = knobSize + 2.dp,
                    enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(rightDelayMs = 50f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(rightDelayMs = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuickPresetChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) palette.goldContainer else palette.surfaceCard)
            .border(
                0.75.dp,
                if (active) palette.goldPrimary else palette.borderSubtle,
                RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = if (active) palette.goldBright else palette.textSecondary,
        )
    }
}
