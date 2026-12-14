package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.withActive
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.components.GastricEndoscopyVisualizer
import com.dissolvecrux.app.ui.components.RotaryArcKnob
import com.dissolvecrux.app.ui.filterShortSlotName
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tr
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Center hero 3D Spatial Reverb & Chainable ASMR DSP FX Rack.
 * Supports all 20 native C++20 DSP filters (5 classic + 15 acoustic ASMR effects across 4 dimensions)
 * with filter chain slot switching, bypass LED, chain reorder, reset, and delete.
 */
@Composable
fun SpatialDspRack(
    soundscape: SoundscapeState,
    telemetryState: State<AudioTelemetrySnapshot>,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    isLandscape: Boolean,
    lightweightMode: Boolean = false,
    endoscopyViewMode: EndoscopyVisualizerMode = EndoscopyVisualizerMode.BODY,
    onSelectEndoscopyViewMode: (EndoscopyVisualizerMode) -> Unit = {},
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
    val haptics = LocalHapticFeedback.current
    val filters = soundscape.filters
    val selectedIdx = soundscape.resolvedSelectedFilterIndex()
    val selectedFilter = soundscape.resolvedSelectedFilter()

    val reverbNode = filters.filterIsInstance<FilterNodeState.Reverb>().firstOrNull { it.active }
    val microNode = filters.filterIsInstance<FilterNodeState.MicroSpaceReverb>().firstOrNull { it.active }
    val widthNode = filters.filterIsInstance<FilterNodeState.StereoWidth>().firstOrNull { it.active }
    val orbitNode = filters.filterIsInstance<FilterNodeState.BinauralOrbit>().firstOrNull { it.active }
    val visWet = reverbNode?.wetMix ?: microNode?.wetMix?.times(2.5f) ?: orbitNode?.depth?.times(0.6f) ?: 0.25f
    val visTime = reverbNode?.timeSec ?: if (microNode != null) 0.55f else 1.0f
    val visWidth = widthNode?.width ?: orbitNode?.depth ?: 1.0f

    Column(
        modifier = modifier
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Header Row: Filter Chain Slot Bar + Active Filter Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filters.forEachIndexed { idx, flt ->
                    val isSel = idx == selectedIdx
                    val slotLabel = filterShortSlotName(flt)
                    Row(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSel) palette.goldContainer else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (isSel) palette.goldPrimary else palette.borderSubtle,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectFilter(flt.id)
                            }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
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

                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(7.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenAddFilterSheet()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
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
                        text = "ASMR FX",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.goldPrimary,
                    )
                }
            }

            if (selectedFilter != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    if (filters.size > 1) {
                        IconButton(
                            onClick = {
                                if (selectedIdx > 0) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveFilter(selectedIdx, selectedIdx - 1)
                                }
                            },
                            enabled = selectedIdx > 0,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = tr(R.string.action_move_up),
                                tint = if (selectedIdx > 0) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                if (selectedIdx in 0 until filters.lastIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveFilter(selectedIdx, selectedIdx + 1)
                                }
                            },
                            enabled = selectedIdx in 0 until filters.lastIndex,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = tr(R.string.action_move_down),
                                tint = if (selectedIdx < filters.lastIndex) palette.textSecondary else palette.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdateFilter(selectedFilter.withActive(!selectedFilter.active))
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = tr(R.string.section_filters, filters.size),
                            tint = if (selectedFilter.active) palette.cyanSpatial else palette.textMuted,
                            modifier = Modifier.size(17.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onResetFilter(selectedFilter)
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr(R.string.action_reset),
                            tint = palette.goldPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDeleteFilter(selectedFilter)
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr(R.string.action_delete),
                            tint = palette.coralRight.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Body: Centered 1:1 Square Clinical Gastric Endoscopy Monitor (hidden in Power-Saving Lightweight Mode)
        if (!lightweightMode) {
            GastricEndoscopyVisualizer(
                telemetryState = telemetryState,
                reverbWet = if (selectedFilter == null) 0.18f else visWet,
                reverbTimeSec = if (selectedFilter == null) 0.8f else visTime,
                stereoWidth = if (selectedFilter == null) 1.0f else visWidth,
                isPlaying = isPlaying,
                reducedMotion = reducedMotion,
                viewMode = endoscopyViewMode,
                onSelectViewMode = onSelectEndoscopyViewMode,
                isLandscape = isLandscape,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (selectedFilter == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(R.string.spatial_rack_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.goldContainer)
                            .border(1.dp, palette.goldPrimary, RoundedCornerShape(8.dp))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onQuickAddReverb()
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr(R.string.spatial_quick_add_reverb),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.goldBright,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderHairline, RoundedCornerShape(8.dp))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenAddFilterSheet()
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr(R.string.action_add_filter),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.cyanSpatial,
                        )
                    }
                }
            }
        } else {
            FilterKnobsStrip(
                filter = selectedFilter,
                knobSize = 44.dp,
                onUpdateFilter = onUpdateFilter,
                modifier = Modifier.fillMaxWidth(),
            )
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
    when (filter) {
        is FilterNodeState.Reverb,
        is FilterNodeState.Lowpass,
        is FilterNodeState.Highpass,
        is FilterNodeState.StereoWidth,
        is FilterNodeState.Delay -> ClassicFilterKnobs(filter, knobSize, onUpdateFilter, modifier)

        is FilterNodeState.BinauralOrbit,
        is FilterNodeState.ProximityPull,
        is FilterNodeState.OrganicDrift,
        is FilterNodeState.DopplerSweep -> SpatialAsmrFilterKnobs(filter, knobSize, onUpdateFilter, modifier)

        is FilterNodeState.Occlusion,
        is FilterNodeState.BoneConduction,
        is FilterNodeState.MicroSpaceReverb -> OcclusionAsmrFilterKnobs(filter, knobSize, onUpdateFilter, modifier)

        is FilterNodeState.ParallelIntimateComp,
        is FilterNodeState.SilkyDeEsser,
        is FilterNodeState.TactileSubBass -> TextureAsmrFilterKnobs(filter, knobSize, onUpdateFilter, modifier)

        is FilterNodeState.PingPongEcho,
        is FilterNodeState.GranularMelt,
        is FilterNodeState.BreathingModulator,
        is FilterNodeState.BinauralBeats,
        is FilterNodeState.Whisperizer -> RhythmAsmrFilterKnobs(filter, knobSize, onUpdateFilter, modifier)
    }
}

@Composable
private fun ClassicFilterKnobs(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        // --- Classic 5 Studio Filters ---
        is FilterNodeState.Reverb -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_time), subLabel = tr(R.string.knob_reverb_time_sub),
                    formattedValue = ParamMapping.formatReverbSeconds(filter.timeSec),
                    domainValue = filter.timeSec, domainMin = 0.1f, domainMax = 5f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(timeSec = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(timeSec = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_decay), subLabel = tr(R.string.knob_reverb_decay_sub),
                    formattedValue = ParamMapping.formatDecayRate(filter.decayRate),
                    domainValue = filter.decayRate, domainMin = 0.1f, domainMax = 5f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(decayRate = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(decayRate = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_wet), subLabel = tr(R.string.knob_reverb_wet_sub),
                    formattedValue = "${(filter.wetMix * 100f).roundToInt()}%",
                    domainValue = filter.wetMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(wetMix = 0.5f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(wetMix = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_dry), subLabel = tr(R.string.knob_reverb_dry_sub),
                    formattedValue = "${(filter.dryMix * 100f).roundToInt()}%",
                    domainValue = filter.dryMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(dryMix = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(dryMix = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.Lowpass -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.knob_cutoff), subLabel = tr(R.string.knob_cutoff_sub),
                    formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                    domainValue = filter.cutoffHz, domainMin = 10f, domainMax = 10000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                    accentColor = palette.cyanSpatial, knobSize = knobSize + 4.dp, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cutoffHz = 1000f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cutoffHz = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("450 Hz", filter.cutoffHz in 400f..500f) { onUpdateFilter(filter.copy(cutoffHz = 450f, active = true)) }
                    QuickPresetChip("900 Hz", filter.cutoffHz in 820f..980f) { onUpdateFilter(filter.copy(cutoffHz = 900f, active = true)) }
                    QuickPresetChip("2.4 kHz", filter.cutoffHz in 2200f..2600f) { onUpdateFilter(filter.copy(cutoffHz = 2400f, active = true)) }
                }
            }
        }

        is FilterNodeState.Highpass -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.knob_cutoff), subLabel = tr(R.string.knob_cutoff_sub),
                    formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                    domainValue = filter.cutoffHz, domainMin = 10f, domainMax = 10000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                    accentColor = palette.goldPrimary, knobSize = knobSize + 4.dp, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cutoffHz = 200f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cutoffHz = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("80 Hz", filter.cutoffHz in 70f..95f) { onUpdateFilter(filter.copy(cutoffHz = 80f, active = true)) }
                    QuickPresetChip("200 Hz", filter.cutoffHz in 180f..220f) { onUpdateFilter(filter.copy(cutoffHz = 200f, active = true)) }
                    QuickPresetChip("600 Hz", filter.cutoffHz in 550f..650f) { onUpdateFilter(filter.copy(cutoffHz = 600f, active = true)) }
                }
            }
        }

        is FilterNodeState.StereoWidth -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.knob_stereo_width), subLabel = tr(R.string.knob_stereo_width_sub),
                    formattedValue = ParamMapping.formatPercent(filter.width),
                    domainValue = filter.width, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize + 4.dp, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(width = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(width = it)) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickPresetChip("0% Mono", filter.width < 0.05f) { onUpdateFilter(filter.copy(width = 0f, active = true)) }
                    QuickPresetChip("60% Mid", filter.width in 0.55f..0.65f) { onUpdateFilter(filter.copy(width = 0.6f, active = true)) }
                    QuickPresetChip("100% Wide", filter.width > 0.95f) { onUpdateFilter(filter.copy(width = 1f, active = true)) }
                }
            }
        }

        is FilterNodeState.Delay -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.knob_delay_left), subLabel = tr(R.string.knob_delay_left_sub),
                    formattedValue = ParamMapping.formatDelayMs(filter.leftDelayMs),
                    domainValue = filter.leftDelayMs, domainMin = 1f, domainMax = 1000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                    accentColor = palette.cyanIce, knobSize = knobSize + 2.dp, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(leftDelayMs = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(leftDelayMs = it)) },
                    modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_delay_right), subLabel = tr(R.string.knob_delay_right_sub),
                    formattedValue = ParamMapping.formatDelayMs(filter.rightDelayMs),
                    domainValue = filter.rightDelayMs, domainMin = 1f, domainMax = 1000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                    accentColor = palette.coralRight, knobSize = knobSize + 2.dp, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(rightDelayMs = 50f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(rightDelayMs = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun SpatialAsmrFilterKnobs(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        // --- Dimension I: Spatial & Motion Trajectories ---
        is FilterNodeState.BinauralOrbit -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_orbit_rate), formattedValue = ParamMapping.formatHzDecimal(filter.rateHz),
                    domainValue = filter.rateHz, domainMin = 0.02f, domainMax = 1.0f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.02f, 1.0f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 0.02f, 1.0f) },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(rateHz = 0.12f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(rateHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_depth), formattedValue = ParamMapping.formatPercent(filter.depth),
                    domainValue = filter.depth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(depth = 0.85f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(depth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_head_shadow), formattedValue = ParamMapping.formatPercent(filter.headShadow),
                    domainValue = filter.headShadow, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(headShadow = 0.75f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(headShadow = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_mix), formattedValue = ParamMapping.formatPercent(filter.mix),
                    domainValue = filter.mix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(mix = 1f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(mix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.ProximityPull -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_distance), formattedValue = ParamMapping.formatPercent(filter.distance),
                    domainValue = filter.distance, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(distance = 0.25f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(distance = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_warmth), formattedValue = ParamMapping.formatPercent(filter.warmth),
                    domainValue = filter.warmth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(warmth = 0.65f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(warmth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_motion_rate), formattedValue = ParamMapping.formatHzDecimal(filter.motionRateHz),
                    domainValue = filter.motionRateHz, domainMin = 0f, domainMax = 0.5f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(motionRateHz = 0.08f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(motionRateHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_motion_depth), formattedValue = ParamMapping.formatPercent(filter.motionDepth),
                    domainValue = filter.motionDepth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(motionDepth = 0.5f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(motionDepth = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.OrganicDrift -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_drift_speed), formattedValue = ParamMapping.formatRateMultiplier(filter.driftSpeed.coerceAtLeast(0.25f)),
                    domainValue = filter.driftSpeed, domainMin = 0.05f, domainMax = 2.0f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.05f, 2.0f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 0.05f, 2.0f) },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(driftSpeed = 0.35f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(driftSpeed = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_spread), formattedValue = ParamMapping.formatPercent(filter.spread),
                    domainValue = filter.spread, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(spread = 0.8f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(spread = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_cloud), formattedValue = ParamMapping.formatPercent(filter.cloudMix),
                    domainValue = filter.cloudMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cloudMix = 0.35f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cloudMix = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_head_shadow), formattedValue = ParamMapping.formatPercent(filter.headShadow),
                    domainValue = filter.headShadow, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(headShadow = 0.6f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(headShadow = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.DopplerSweep -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_sweep_rate), formattedValue = ParamMapping.formatHzDecimal(filter.sweepRateHz),
                    domainValue = filter.sweepRateHz, domainMin = 0.05f, domainMax = 1.5f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.05f, 1.5f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 0.05f, 1.5f) },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(sweepRateHz = 0.25f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(sweepRateHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_doppler), formattedValue = ParamMapping.formatPercent(filter.dopplerIntensity),
                    domainValue = filter.dopplerIntensity, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(dopplerIntensity = 0.55f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(dopplerIntensity = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_spread), formattedValue = ParamMapping.formatPercent(filter.sweepWidth),
                    domainValue = filter.sweepWidth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(sweepWidth = 0.85f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(sweepWidth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_mix), formattedValue = ParamMapping.formatPercent(filter.mix),
                    domainValue = filter.mix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(mix = 0.85f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(mix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun OcclusionAsmrFilterKnobs(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        // --- Dimension II: Occlusion & Physical Cavities ---
        is FilterNodeState.Occlusion -> {
            Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    RotaryArcKnob(
                        label = tr(R.string.fx_p_occlusion_depth), formattedValue = ParamMapping.formatPercent(filter.depth),
                        domainValue = filter.depth, domainMin = 0f, domainMax = 1f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(depth = 0.55f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(depth = it)) }, modifier = Modifier.weight(1f),
                    )
                    RotaryArcKnob(
                        label = tr(R.string.fx_p_warmth), formattedValue = ParamMapping.formatPercent(filter.warmth),
                        domainValue = filter.warmth, domainMin = 0f, domainMax = 1f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(warmth = 0.5f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(warmth = it)) }, modifier = Modifier.weight(1f),
                    )
                    RotaryArcKnob(
                        label = tr(R.string.fx_p_pressure), formattedValue = ParamMapping.formatPercent(filter.pressureRumble),
                        domainValue = filter.pressureRumble, domainMin = 0f, domainMax = 1f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(pressureRumble = 0.15f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(pressureRumble = it)) }, modifier = Modifier.weight(1f),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        QuickPresetChip(tr(R.string.fx_occ_blanket), abs(filter.depth - 0.38f) < 0.08f) {
                            onUpdateFilter(filter.copy(depth = 0.38f, warmth = 0.45f, pressureRumble = 0.08f, active = true))
                        }
                        QuickPresetChip(tr(R.string.fx_occ_earcup), abs(filter.depth - 0.68f) < 0.08f) {
                            onUpdateFilter(filter.copy(depth = 0.68f, warmth = 0.65f, pressureRumble = 0.18f, active = true))
                        }
                        QuickPresetChip(tr(R.string.fx_occ_underwater), filter.depth > 0.84f) {
                            onUpdateFilter(filter.copy(depth = 0.92f, warmth = 0.80f, pressureRumble = 0.30f, active = true))
                        }
                    }
                }
            }
        }

        is FilterNodeState.BoneConduction -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_cavity_size), formattedValue = ParamMapping.formatPercent(filter.cavitySize),
                    domainValue = filter.cavitySize, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(cavitySize = 0.45f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(cavitySize = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_resonance), formattedValue = ParamMapping.formatPercent(filter.bodyResonance),
                    domainValue = filter.bodyResonance, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(bodyResonance = 0.65f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(bodyResonance = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_damping), formattedValue = ParamMapping.formatPercent(filter.damping),
                    domainValue = filter.damping, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(damping = 0.6f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(damping = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_mix), formattedValue = ParamMapping.formatPercent(filter.mix),
                    domainValue = filter.mix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(mix = 0.7f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(mix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.MicroSpaceReverb -> {
            Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val spaces = listOf(
                        0 to tr(R.string.fx_space_bedroom),
                        1 to tr(R.string.fx_space_tent),
                        2 to tr(R.string.fx_space_car),
                        3 to tr(R.string.fx_space_bath),
                        4 to tr(R.string.fx_space_cabin),
                    )
                    spaces.forEach { (idx, title) ->
                        QuickPresetChip(title, filter.spaceType == idx) {
                            onUpdateFilter(filter.copy(spaceType = idx, active = true))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    RotaryArcKnob(
                        label = tr(R.string.fx_p_tightness), formattedValue = ParamMapping.formatPercent(filter.roomTightness),
                        domainValue = filter.roomTightness, domainMin = 0f, domainMax = 1f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.cyanSpatial, knobSize = knobSize - 4.dp, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(roomTightness = 0.5f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(roomTightness = it)) }, modifier = Modifier.weight(1f),
                    )
                    RotaryArcKnob(
                        label = tr(R.string.fx_p_damping), formattedValue = ParamMapping.formatPercent(filter.damping),
                        domainValue = filter.damping, domainMin = 0f, domainMax = 1f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.goldPrimary, knobSize = knobSize - 4.dp, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(damping = 0.65f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(damping = it)) }, modifier = Modifier.weight(1f),
                    )
                    RotaryArcKnob(
                        label = tr(R.string.knob_reverb_wet), formattedValue = ParamMapping.formatPercent(filter.wetMix),
                        domainValue = filter.wetMix, domainMin = 0f, domainMax = 0.5f,
                        toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                        accentColor = palette.goldBright, knobSize = knobSize - 4.dp, enabled = filter.active,
                        onDoubleTapReset = { onUpdateFilter(filter.copy(wetMix = 0.08f)) },
                        onValueChanged = { onUpdateFilter(filter.copy(wetMix = it)) }, modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        else -> Unit
    }
}

@Composable
private fun TextureAsmrFilterKnobs(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        // --- Dimension III: Micro-Texture & Tactile Sensation ---
        is FilterNodeState.ParallelIntimateComp -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_texture_lift), formattedValue = ParamMapping.formatPercent(filter.lift),
                    domainValue = filter.lift, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(lift = 0.55f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(lift = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_parallel_mix), formattedValue = ParamMapping.formatPercent(filter.detailMix),
                    domainValue = filter.detailMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(detailMix = 0.4f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(detailMix = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_softness), formattedValue = ParamMapping.formatPercent(filter.softness),
                    domainValue = filter.softness, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(softness = 0.5f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(softness = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_floor_guard), formattedValue = ParamMapping.formatPercent(filter.noiseFloorGuard),
                    domainValue = filter.noiseFloorGuard, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(noiseFloorGuard = 0.6f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(noiseFloorGuard = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.SilkyDeEsser -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_silk), formattedValue = ParamMapping.formatPercent(filter.silkAmount),
                    domainValue = filter.silkAmount, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(silkAmount = 0.55f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(silkAmount = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_sib_freq), formattedValue = ParamMapping.formatCutoffHz(filter.sibilanceFreqHz),
                    domainValue = filter.sibilanceFreqHz, domainMin = 4500f, domainMax = 8500f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(sibilanceFreqHz = 6200f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(sibilanceFreqHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_air), formattedValue = ParamMapping.formatSignedPercent(filter.airTilt),
                    domainValue = filter.airTilt, domainMin = -1f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(airTilt = 0.15f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(airTilt = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_warmth), formattedValue = ParamMapping.formatPercent(filter.warmth),
                    domainValue = filter.warmth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(warmth = 0.25f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(warmth = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.TactileSubBass -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_sub_depth), formattedValue = ParamMapping.formatPercent(filter.subDepth),
                    domainValue = filter.subDepth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.coralRight, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(subDepth = 0.45f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(subDepth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_tube_warmth), formattedValue = ParamMapping.formatPercent(filter.tubeWarmth),
                    domainValue = filter.tubeWarmth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(tubeWarmth = 0.4f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(tubeWarmth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_sub_freq), formattedValue = ParamMapping.formatCutoffHz(filter.subFreqHz),
                    domainValue = filter.subFreqHz, domainMin = 40f, domainMax = 110f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(subFreqHz = 65f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(subFreqHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_mix), formattedValue = ParamMapping.formatPercent(filter.mix),
                    domainValue = filter.mix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(mix = 0.7f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(mix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun RhythmAsmrFilterKnobs(
    filter: FilterNodeState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateFilter: (FilterNodeState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    when (filter) {
        // --- Dimension IV: Time, Layering & Hypnotic Rhythm ---
        is FilterNodeState.PingPongEcho -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_echo_time), formattedValue = ParamMapping.formatDelayMs(filter.delayMs),
                    domainValue = filter.delayMs, domainMin = 120f, domainMax = 900f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(delayMs = 380f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(delayMs = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_feedback), formattedValue = ParamMapping.formatPercent(filter.feedback),
                    domainValue = filter.feedback, domainMin = 0f, domainMax = 0.72f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(feedback = 0.34f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(feedback = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_tape_tone), formattedValue = ParamMapping.formatCutoffHz(filter.dampingHz),
                    domainValue = filter.dampingHz, domainMin = 800f, domainMax = 6000f,
                    toSliderSpace = { ParamMapping.log2Map(it, 800f, 6000f) }, fromSliderSpace = { ParamMapping.log2Unmap(it, 800f, 6000f) },
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(dampingHz = 2400f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(dampingHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_wet), formattedValue = ParamMapping.formatPercent(filter.wetMix),
                    domainValue = filter.wetMix, domainMin = 0f, domainMax = 0.8f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(wetMix = 0.32f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(wetMix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.GranularMelt -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_slow_pitch), formattedValue = ParamMapping.formatRateMultiplier(filter.pitchRatio),
                    domainValue = filter.pitchRatio, domainMin = 0.50f, domainMax = 1.0f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(pitchRatio = 0.78f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(pitchRatio = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_grain_ms), formattedValue = ParamMapping.formatDelayMs(filter.grainMs),
                    domainValue = filter.grainMs, domainMin = 40f, domainMax = 240f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(grainMs = 120f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(grainMs = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_melt_wash), formattedValue = ParamMapping.formatPercent(filter.meltWash),
                    domainValue = filter.meltWash, domainMin = 0f, domainMax = 0.85f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(meltWash = 0.45f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(meltWash = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.knob_reverb_wet), formattedValue = ParamMapping.formatPercent(filter.wetMix),
                    domainValue = filter.wetMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(wetMix = 0.55f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(wetMix = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.BreathingModulator -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_breath_bpm), formattedValue = ParamMapping.formatBpm(filter.breathsPerMin),
                    domainValue = filter.breathsPerMin, domainMin = 3.5f, domainMax = 12.0f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(breathsPerMin = 6.0f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(breathsPerMin = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_inhale_ratio), formattedValue = ParamMapping.formatPercent(filter.inhaleRatio),
                    domainValue = filter.inhaleRatio, domainMin = 0.25f, domainMax = 0.60f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(inhaleRatio = 0.40f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(inhaleRatio = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_depth), formattedValue = ParamMapping.formatPercent(filter.depth),
                    domainValue = filter.depth, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(depth = 0.55f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(depth = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_tone_sweep), formattedValue = ParamMapping.formatPercent(filter.toneSweep),
                    domainValue = filter.toneSweep, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(toneSweep = 0.65f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(toneSweep = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        is FilterNodeState.BinauralBeats -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_carrier_hz), formattedValue = ParamMapping.formatCutoffHz(filter.carrierHz),
                    domainValue = filter.carrierHz, domainMin = 100f, domainMax = 300f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(carrierHz = 180f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(carrierHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_beat_hz), formattedValue = ParamMapping.formatHzDecimal(filter.beatHz),
                    domainValue = filter.beatHz, domainMin = 1.0f, domainMax = 14.0f,
                    toSliderSpace = { it }, fromSliderSpace = { it },
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(beatHz = 5.5f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(beatHz = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_bed_level), formattedValue = ParamMapping.formatPercent(filter.level),
                    domainValue = filter.level, domainMin = 0f, domainMax = 0.25f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(level = 0.06f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(level = it)) }, modifier = Modifier.weight(1f),
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    QuickPresetChip("Delta 2.5Hz", filter.beatHz in 1.5f..3.8f) {
                        onUpdateFilter(filter.copy(beatHz = 2.5f, carrierHz = 140f, active = true))
                    }
                    QuickPresetChip("Theta 5.5Hz", filter.beatHz in 4.2f..7.2f) {
                        onUpdateFilter(filter.copy(beatHz = 5.5f, carrierHz = 180f, active = true))
                    }
                    QuickPresetChip("Alpha 9.5Hz", filter.beatHz in 8.0f..12.0f) {
                        onUpdateFilter(filter.copy(beatHz = 9.5f, carrierHz = 210f, active = true))
                    }
                }
            }
        }

        is FilterNodeState.Whisperizer -> {
            Row(modifier = modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RotaryArcKnob(
                    label = tr(R.string.fx_p_whisper_mix), formattedValue = ParamMapping.formatPercent(filter.whisperMix),
                    domainValue = filter.whisperMix, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanSpatial, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(whisperMix = 0.65f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(whisperMix = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_breath_color), formattedValue = ParamMapping.formatPercent(filter.breathColor),
                    domainValue = filter.breathColor, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldPrimary, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(breathColor = 0.45f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(breathColor = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_articulation), formattedValue = ParamMapping.formatPercent(filter.articulation),
                    domainValue = filter.articulation, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.goldBright, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(articulation = 0.6f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(articulation = it)) }, modifier = Modifier.weight(1f),
                )
                RotaryArcKnob(
                    label = tr(R.string.fx_p_air), formattedValue = ParamMapping.formatPercent(filter.airBoost),
                    domainValue = filter.airBoost, domainMin = 0f, domainMax = 1f,
                    toSliderSpace = { it }, fromSliderSpace = { it }, displayMultiplier = 100f,
                    accentColor = palette.cyanIce, knobSize = knobSize, enabled = filter.active,
                    onDoubleTapReset = { onUpdateFilter(filter.copy(airBoost = 0.4f)) },
                    onValueChanged = { onUpdateFilter(filter.copy(airBoost = it)) }, modifier = Modifier.weight(1f),
                )
            }
        }

        else -> Unit
    }
}

@Composable
private fun QuickPresetChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .heightIn(min = 28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) palette.goldContainer else palette.surfaceCard)
            .border(
                0.75.dp,
                if (active) palette.goldPrimary else palette.borderSubtle,
                RoundedCornerShape(6.dp),
            )
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 4.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.5.sp,
            color = if (active) palette.goldBright else palette.textSecondary,
            maxLines = 1,
        )
    }
}
