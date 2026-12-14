package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.ui.LocalAppContext
import com.dissolvecrux.app.ui.RangeNumberEditDialog
import com.dissolvecrux.app.ui.StudioTheme
import kotlin.math.roundToInt
import com.dissolvecrux.app.ui.components.BinauralPanArc
import com.dissolvecrux.app.ui.components.DualRangeRotaryKnob
import com.dissolvecrux.app.ui.components.RotaryArcKnob
import com.dissolvecrux.app.ui.components.StudioTickFader
import com.dissolvecrux.app.ui.components.WaveformSilhouetteCanvas
import com.dissolvecrux.app.ui.isChineseLocale
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr

/**
 * Row 2 Selected Source Editor ("音源细控区"):
 * Unified fine control for EVERY sound source regardless of mode:
 * - Trigger/Drift Interval range (0.25s..300s)
 * - Loop Speed / Pitch multiplier (0.25x..4.0x)
 * - Pitch Min & Pitch Max bounds (0.25x..4.0x)
 * - Always-enabled 3D Binaural Soundstage Pan Arc (-100% L .. +100% R)
 * - Live playback mode switcher (Random Interval <-> Seamless Loop)
 * - Active materials pill ("已启用素材 xx/xx") opening Folder & Material manager
 */
@Composable
fun SelectedSourceEditor(
    soundscape: SoundscapeState,
    track: SourceTrackState?,
    soundSet: SoundSetDefinition?,
    effectivelyMuted: Boolean,
    envelopeRevision: Int,
    isLandscape: Boolean,
    nativePitchEnabled: Boolean = false,
    lightweightMode: Boolean = false,
    onUpdateTrack: (SourceTrackState) -> Unit,
    onTogglePlaybackMode: (SourceTrackState) -> Unit,
    onUpdateLayerVolume: (Float) -> Unit,
    onOpenMaterials: () -> Unit,
    onAuditionTrack: () -> Unit,
    onResetTrack: () -> Unit,
    onDeleteTrack: () -> Unit,
    onOpenAddSound: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    val isZh = LocalAppContext.current.isChineseLocale()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Text(
                    text = tr(R.string.source_editor_header),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (nativePitchEnabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.cyanSpatial.copy(alpha = 0.16f))
                            .border(0.75.dp, palette.cyanSpatial.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = tr(R.string.badge_native_pitch_active),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.cyanSpatial,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (track != null) {
                val statusText = when {
                    !track.active -> tr(R.string.track_status_off)
                    track.muted -> tr(R.string.track_status_muted)
                    effectivelyMuted -> tr(R.string.track_status_solo_blocked)
                    track.soloed -> tr(R.string.solo_short)
                    else -> if (track.isInterval) tr(R.string.mode_interval_short) else tr(R.string.mode_loop_short)
                }
                val statusColor = when {
                    !track.active -> palette.textMuted
                    track.muted || effectivelyMuted -> palette.coralRight
                    track.soloed -> palette.goldBright
                    else -> palette.cyanSpatial
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Playback Mode Toggle Pill (Interval <-> Loop)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.goldPrimary.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .clickable { onTogglePlaybackMode(track) }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (track.isInterval) Icons.Rounded.Shuffle else Icons.Rounded.Loop,
                            contentDescription = tr(R.string.action_switch_playback_mode),
                            tint = palette.goldBright,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = tr(if (track.isInterval) R.string.mode_interval_short else R.string.mode_loop_short),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.goldBright,
                        )
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceCard)
                            .clickable(onClick = onResetTrack)
                            .padding(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr(R.string.action_reset),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceCard)
                            .clickable(onClick = onDeleteTrack)
                            .padding(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr(R.string.action_delete),
                            tint = palette.coralRight,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        if (track == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(R.string.source_editor_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.goldContainer)
                        .border(1.dp, palette.goldPrimary, RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenAddSound)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = palette.goldBright,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = tr(R.string.action_add_sound),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.goldBright,
                    )
                }
            }
            return
        }

        val activeClipKeys = remember(track.selectedClipKeys, track.isInterval, soundSet) {
            track.resolveActiveClipKeys(soundSet)
        }
        val envelopeBars = remember(track.soundSetId, track.isInterval, envelopeRevision, lightweightMode) {
            if (lightweightMode) emptyList() else WaveformEnvelopeCache.getEnvelope(track.soundSetId, isLooping = !track.isInterval)
        }
        val displayTitle = SoundCategoryCatalog.compactDisplayName(soundSet, track.name, isZh)
        val totalClips = soundSet?.clips?.size ?: 0
        val activeCount = activeClipKeys.size.coerceAtMost(totalClips)
        val audible = track.active && !effectivelyMuted

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. Selected Source Identity + Active Materials Preview
                SourceIdentityPreviewBox(
                    title = displayTitle,
                    activeCount = activeCount,
                    totalClips = totalClips,
                    envelopeBars = envelopeBars,
                    audible = audible,
                    lightweightMode = lightweightMode,
                    onAudition = onAuditionTrack,
                    onOpenMaterials = onOpenMaterials,
                    modifier = Modifier.weight(1.8f),
                )

                // 2. Dual Calibrated Faders (Track Gain + Layer Bus Gain)
                Column(
                    modifier = Modifier.weight(1.35f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    StudioTickFader(
                        label = tr(R.string.source_fader_volume),
                        value = track.volume,
                        formattedValue = ParamMapping.formatPercent(track.volume),
                        valueRange = 0f..1f,
                        accentColor = palette.goldPrimary,
                        onValueChange = { onUpdateTrack(track.copy(volume = it)) },
                    )
                    StudioTickFader(
                        label = tr(R.string.source_fader_layer),
                        value = soundscape.volume,
                        formattedValue = ParamMapping.formatPercent(soundscape.volume),
                        valueRange = 0f..1f,
                        accentColor = palette.cyanSpatial,
                        showTicks = false,
                        onValueChange = onUpdateLayerVolume,
                    )
                }

                // 3. ALL 4 Unified Parameter Knobs (Interval, Loop Speed/Pitch, Pitch Min, Pitch Max)
                UnifiedSourceParameterKnobs(
                    track = track,
                    knobSize = 44.dp,
                    onUpdateTrack = onUpdateTrack,
                    modifier = Modifier.weight(2.8f),
                )

                // 4. 3D Binaural Soundstage Pan Arc (ALWAYS enabled for ALL sources!)
                BinauralPanArc(
                    panMin = track.panMin,
                    panMax = track.panMax,
                    enabled = true,
                    onPanRangeChanged = { lo, hi ->
                        onUpdateTrack(track.copy(panMin = lo, panMax = hi))
                    },
                    arcHeight = 80.dp,
                    modifier = Modifier.weight(1.55f),
                )

                // 5. Tactile 2x2 Action Cluster (Active / Solo / Audition / Mute)
                SourceActionGrid(
                    track = track,
                    onUpdateTrack = onUpdateTrack,
                    onAudition = onAuditionTrack,
                    modifier = Modifier.width(92.dp),
                )
            }
        } else {
            // Portrait Ergonomic Studio Editor
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SourceIdentityPreviewBox(
                        title = displayTitle,
                        activeCount = activeCount,
                        totalClips = totalClips,
                        envelopeBars = envelopeBars,
                        audible = audible,
                        lightweightMode = lightweightMode,
                        onAudition = onAuditionTrack,
                        onOpenMaterials = onOpenMaterials,
                        modifier = Modifier.weight(1f),
                    )
                    SourceActionGrid(
                        track = track,
                        onUpdateTrack = onUpdateTrack,
                        onAudition = onAuditionTrack,
                        modifier = Modifier.width(100.dp),
                    )
                }

                StudioTickFader(
                    label = tr(R.string.source_fader_volume),
                    value = track.volume,
                    formattedValue = ParamMapping.formatPercent(track.volume),
                    valueRange = 0f..1f,
                    accentColor = palette.goldPrimary,
                    onValueChange = { onUpdateTrack(track.copy(volume = it)) },
                    modifier = Modifier.fillMaxWidth(),
                )

                UnifiedSourceParameterKnobs(
                    track = track,
                    knobSize = 46.dp,
                    onUpdateTrack = onUpdateTrack,
                    modifier = Modifier.fillMaxWidth(),
                )

                BinauralPanArc(
                    panMin = track.panMin,
                    panMax = track.panMax,
                    enabled = true,
                    onPanRangeChanged = { lo, hi ->
                        onUpdateTrack(track.copy(panMin = lo, panMax = hi))
                    },
                    arcHeight = 76.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Material Overlay Playback Control Strip (Single Random default <-> Stacked Overlay [min..max])
        MaterialOverlayControlStrip(
            track = track,
            activeMaterialCount = activeCount.coerceAtLeast(1),
            onUpdateTrack = onUpdateTrack,
        )
    }
}

@Composable
private fun MaterialOverlayControlStrip(
    track: SourceTrackState,
    activeMaterialCount: Int,
    onUpdateTrack: (SourceTrackState) -> Unit,
) {
    val palette = StudioTheme.colors
    val (ovLo, ovHi) = track.normalizedOverlayRange()
    val maxLimit = SourceTrackState.MAX_MATERIAL_OVERLAY_COUNT
    var showRangeDialog by remember { mutableStateOf(false) }

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surfaceCard.copy(alpha = 0.72f))
            .border(0.75.dp, palette.borderHairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Layers,
                contentDescription = null,
                tint = if (track.materialOverlayEnabled) palette.goldBright else palette.textMuted,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = tr(R.string.material_playback_label),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
            )
        }

        // Segmented toggle: Single Random (default) vs Overlay Stack
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(palette.bgCanvas)
                .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(7.dp))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (!track.materialOverlayEnabled) palette.goldContainer else Color.Transparent)
                    .clickable {
                        if (track.materialOverlayEnabled) {
                            onUpdateTrack(track.copy(materialOverlayEnabled = false))
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tr(R.string.material_play_single),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = if (!track.materialOverlayEnabled) FontWeight.Bold else FontWeight.Medium,
                    color = if (!track.materialOverlayEnabled) palette.goldBright else palette.textSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (track.materialOverlayEnabled) palette.goldContainer else Color.Transparent)
                    .clickable {
                        if (!track.materialOverlayEnabled) {
                            onUpdateTrack(
                                track.copy(
                                    materialOverlayEnabled = true,
                                    materialOverlayMin = ovLo,
                                    materialOverlayMax = ovHi,
                                ),
                            )
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tr(R.string.material_play_overlay),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = if (track.materialOverlayEnabled) FontWeight.Bold else FontWeight.Medium,
                    color = if (track.materialOverlayEnabled) palette.goldBright else palette.textSecondary,
                )
            }
        }

        if (!track.materialOverlayEnabled) {
            Text(
                text = tr(R.string.material_overlay_single_hint),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = palette.textMuted,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Min stepper
                OverlayBoundStepper(
                    label = tr(R.string.material_overlay_min_short),
                    value = ovLo,
                    decDesc = tr(R.string.material_overlay_dec_min),
                    incDesc = tr(R.string.material_overlay_inc_min),
                    canDec = ovLo > 1,
                    canInc = ovLo < maxLimit,
                    onDec = {
                        val nextLo = (ovLo - 1).coerceAtLeast(1)
                        onUpdateTrack(track.copy(materialOverlayMin = nextLo, materialOverlayMax = ovHi.coerceAtLeast(nextLo)))
                    },
                    onInc = {
                        val nextLo = (ovLo + 1).coerceAtMost(maxLimit)
                        onUpdateTrack(track.copy(materialOverlayMin = nextLo, materialOverlayMax = ovHi.coerceAtLeast(nextLo)))
                    },
                )

                // Tappable exact range badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.goldContainer.copy(alpha = 0.85f))
                        .border(0.75.dp, palette.goldPrimary.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                        .clickable { showRangeDialog = true }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = tr(R.string.material_overlay_range_fmt, ovLo, ovHi),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                    )
                }

                // Max stepper
                OverlayBoundStepper(
                    label = tr(R.string.material_overlay_max_short),
                    value = ovHi,
                    decDesc = tr(R.string.material_overlay_dec_max),
                    incDesc = tr(R.string.material_overlay_inc_max),
                    canDec = ovHi > 1,
                    canInc = ovHi < maxLimit,
                    onDec = {
                        val nextHi = (ovHi - 1).coerceAtLeast(1)
                        onUpdateTrack(track.copy(materialOverlayMin = ovLo.coerceAtMost(nextHi), materialOverlayMax = nextHi))
                    },
                    onInc = {
                        val nextHi = (ovHi + 1).coerceAtMost(maxLimit)
                        onUpdateTrack(track.copy(materialOverlayMin = ovLo.coerceAtMost(nextHi), materialOverlayMax = nextHi))
                    },
                )

                if (activeMaterialCount < ovHi) {
                    Text(
                        text = "($activeMaterialCount)",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 9.sp,
                        color = palette.cyanSpatial,
                    )
                }
            }
        }
    }

    if (showRangeDialog) {
        RangeNumberEditDialog(
            label = tr(R.string.material_overlay_count_label),
            initialLow = ovLo.toFloat(),
            initialHigh = ovHi.toFloat(),
            minDisplay = 1f,
            maxDisplay = maxLimit.toFloat(),
            onDismiss = { showRangeDialog = false },
            onConfirm = { loF, hiF ->
                val nextLo = loF.roundToInt().coerceIn(1, maxLimit)
                val nextHi = hiF.roundToInt().coerceIn(nextLo, maxLimit)
                onUpdateTrack(track.copy(materialOverlayMin = nextLo, materialOverlayMax = nextHi))
                showRangeDialog = false
            },
        )
    }
}

@Composable
private fun OverlayBoundStepper(
    label: String,
    value: Int,
    decDesc: String,
    incDesc: String,
    canDec: Boolean,
    canInc: Boolean,
    onDec: () -> Unit,
    onInc: () -> Unit,
) {
    val palette = StudioTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.bgCanvas)
            .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(6.dp))
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = palette.textMuted,
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (canDec) palette.surfaceCard else Color.Transparent)
                .clickable(enabled = canDec, onClick = onDec),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Remove,
                contentDescription = decDesc,
                tint = if (canDec) palette.goldPrimary else palette.textMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (canInc) palette.surfaceCard else Color.Transparent)
                .clickable(enabled = canInc, onClick = onInc),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = incDesc,
                tint = if (canInc) palette.goldPrimary else palette.textMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun SourceIdentityPreviewBox(
    title: String,
    activeCount: Int,
    totalClips: Int,
    envelopeBars: List<Float>,
    audible: Boolean,
    lightweightMode: Boolean,
    onAudition: () -> Unit,
    onOpenMaterials: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(9.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceCard)
            .border(1.dp, palette.goldPrimary.copy(alpha = 0.45f), shape)
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.bgCanvas)
                    .border(0.75.dp, palette.borderHairline, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (audible) palette.goldBright else palette.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.goldContainer)
                        .clickable(onClick = onAudition),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = tr(R.string.btn_audition_clip),
                        tint = palette.goldBright,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.surfaceElevated)
                        .clickable(onClick = onOpenMaterials),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = tr(R.string.materials_button, activeCount, totalClips),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.goldContainer)
                        .clickable(onClick = onOpenMaterials)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = tr(R.string.pad_active_materials, activeCount, totalClips),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                    )
                }
            }

            if (!lightweightMode) {
                WaveformSilhouetteCanvas(
                    bars = envelopeBars,
                    selected = true,
                    audible = audible,
                    highlightGold = audible,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                )
            }
        }
    }
}

/**
 * Unified 4-knob parameter strip active for ALL sound sources (both Interval and Loop):
 * 1. Trigger/Drift Interval (0.25s..300s)
 * 2. Loop Speed / Pitch (0.25x..4.0x)
 * 3. Pitch Min (0.25x..4.0x)
 * 4. Pitch Max (0.25x..4.0x)
 */
@Composable
private fun UnifiedSourceParameterKnobs(
    track: SourceTrackState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateTrack: (SourceTrackState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top,
    ) {
        DualRangeRotaryKnob(
            label = tr(R.string.knob_interval_title),
            subLabel = if (track.isInterval) tr(R.string.knob_interval_sub) else tr(R.string.knob_interval_drift_sub),
            formattedRange = "${ParamMapping.formatIntervalSeconds(track.intervalMinSec)}-${
                ParamMapping.formatIntervalSeconds(track.intervalMaxSec)
            }",
            domainLow = track.intervalMinSec,
            domainHigh = track.intervalMaxSec,
            domainMin = 0.25f,
            domainMax = 300f,
            toSliderSpace = { ParamMapping.log2Map(it, 0.25f, 300f) },
            fromSliderSpace = { ParamMapping.log2Unmap(it, 0.25f, 300f) },
            accentColor = palette.goldPrimary,
            knobSize = knobSize,
            onRangeChanged = { lo, hi ->
                onUpdateTrack(track.copy(intervalMinSec = lo, intervalMaxSec = hi))
            },
            modifier = Modifier.weight(1f),
        )

        RotaryArcKnob(
            label = tr(R.string.knob_pitch_loop_title),
            subLabel = ParamMapping.formatSemitones(track.pitch),
            formattedValue = ParamMapping.formatRateMultiplier(track.pitch),
            domainValue = track.pitch,
            domainMin = 0.25f,
            domainMax = 4f,
            toSliderSpace = { ParamMapping.log4Map(it) },
            fromSliderSpace = { ParamMapping.log4Unmap(it) },
            displayMultiplier = 100f,
            accentColor = palette.cyanSpatial,
            knobSize = knobSize,
            onDoubleTapReset = { onUpdateTrack(track.copy(pitch = 1f)) },
            onValueChanged = { onUpdateTrack(track.copy(pitch = it)) },
            modifier = Modifier.weight(1f),
        )

        RotaryArcKnob(
            label = tr(R.string.knob_pitch_min_title),
            subLabel = ParamMapping.formatSemitones(track.pitchMin),
            formattedValue = ParamMapping.formatRateMultiplier(track.pitchMin),
            domainValue = track.pitchMin,
            domainMin = 0.25f,
            domainMax = 4f,
            toSliderSpace = { ParamMapping.log4Map(it) },
            fromSliderSpace = { ParamMapping.log4Unmap(it) },
            displayMultiplier = 100f,
            accentColor = palette.goldPrimary,
            knobSize = knobSize,
            onDoubleTapReset = {
                val nextLo = 0.9f.coerceAtMost(track.pitchMax)
                onUpdateTrack(track.copy(pitchMin = nextLo))
            },
            onValueChanged = { nextLo ->
                onUpdateTrack(
                    track.copy(
                        pitchMin = nextLo,
                        pitchMax = track.pitchMax.coerceAtLeast(nextLo),
                    ),
                )
            },
            modifier = Modifier.weight(1f),
        )

        RotaryArcKnob(
            label = tr(R.string.knob_pitch_max_title),
            subLabel = ParamMapping.formatSemitones(track.pitchMax),
            formattedValue = ParamMapping.formatRateMultiplier(track.pitchMax),
            domainValue = track.pitchMax,
            domainMin = 0.25f,
            domainMax = 4f,
            toSliderSpace = { ParamMapping.log4Map(it) },
            fromSliderSpace = { ParamMapping.log4Unmap(it) },
            displayMultiplier = 100f,
            accentColor = palette.goldBright,
            knobSize = knobSize,
            onDoubleTapReset = {
                val nextHi = 1.1f.coerceAtLeast(track.pitchMin)
                onUpdateTrack(track.copy(pitchMax = nextHi))
            },
            onValueChanged = { nextHi ->
                onUpdateTrack(
                    track.copy(
                        pitchMax = nextHi,
                        pitchMin = track.pitchMin.coerceAtMost(nextHi),
                    ),
                )
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SourceActionGrid(
    track: SourceTrackState,
    onUpdateTrack: (SourceTrackState) -> Unit,
    onAudition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            TactileSquareButton(
                active = track.active,
                activeBg = palette.goldContainer,
                activeBorder = palette.goldPrimary,
                onClick = { onUpdateTrack(track.copy(active = !track.active)) },
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = tr(R.string.action_play),
                    tint = if (track.active) palette.cyanSpatial else palette.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            TactileSquareButton(
                active = track.soloed,
                activeBg = palette.goldContainer,
                activeBorder = palette.goldPrimary,
                onClick = {
                    val nextSolo = !track.soloed
                    onUpdateTrack(
                        track.copy(
                            soloed = nextSolo,
                            muted = if (nextSolo) false else track.muted,
                            active = if (nextSolo) true else track.active,
                        ),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp),
            ) {
                Text(
                    text = tr(R.string.btn_solo_bilingual),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = if (track.soloed) FontWeight.Bold else FontWeight.Medium,
                    color = if (track.soloed) palette.goldBright else palette.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            TactileSquareButton(
                active = false,
                activeBg = palette.surfaceElevated,
                activeBorder = palette.borderHairline,
                onClick = onAudition,
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = tr(R.string.btn_audition_clip),
                    tint = palette.goldPrimary,
                    modifier = Modifier.size(17.dp),
                )
            }
            TactileSquareButton(
                active = track.muted,
                activeBg = palette.coralMuted,
                activeBorder = palette.coralRight,
                onClick = {
                    val nextMuted = !track.muted
                    onUpdateTrack(
                        track.copy(
                            muted = nextMuted,
                            soloed = if (nextMuted) false else track.soloed,
                        ),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp),
            ) {
                if (track.muted) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = tr(R.string.mute_short),
                        tint = palette.coralRight,
                        modifier = Modifier.size(15.dp),
                    )
                } else {
                    Text(
                        text = tr(R.string.btn_mute_bilingual),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun TactileSquareButton(
    active: Boolean,
    activeBg: Color,
    activeBorder: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (active) activeBg else palette.surfaceCard)
            .border(1.dp, if (active) activeBorder else palette.borderHairline, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
