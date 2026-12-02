package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.dissolvecrux.app.ui.StudioTheme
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
 * Binds to the currently focused waveform pad, offering live waveform identity, calibrated gain faders,
 * interval/pitch rotary knobs, 3D Binaural Pan Arc, and tactile Active / Solo / Mute / Reset / Delete buttons.
 */
@Composable
fun SelectedSourceEditor(
    soundscape: SoundscapeState,
    track: SourceTrackState?,
    soundSet: SoundSetDefinition?,
    effectivelyMuted: Boolean,
    envelopeRevision: Int,
    isLandscape: Boolean,
    onUpdateTrack: (SourceTrackState) -> Unit,
    onUpdateLayerVolume: (Float) -> Unit,
    onOpenVariants: () -> Unit,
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
            Text(
                text = tr(R.string.source_editor_header),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.goldPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (track != null) {
                val statusText = when {
                    !track.active -> tr(R.string.track_status_off)
                    track.muted -> tr(R.string.track_status_muted)
                    effectivelyMuted -> tr(R.string.track_status_solo_blocked)
                    track.soloed -> tr(R.string.solo_short)
                    else -> if (track.isInterval) "INTERVAL" else "LOOP"
                }
                val statusColor = when {
                    !track.active -> palette.textMuted
                    track.muted || effectivelyMuted -> palette.coralRight
                    track.soloed -> palette.goldBright
                    else -> palette.cyanSpatial
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                    )
                    // Quick reset & delete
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
        val envelopeBars = remember(track.soundSetId, track.isInterval, envelopeRevision) {
            WaveformEnvelopeCache.getEnvelope(track.soundSetId, isLooping = !track.isInterval)
        }
        val badgeTag = SoundCategoryCatalog.cornerBadgeTag(soundSet, isIntervalFallback = track.isInterval)
        val displayTitle = SoundCategoryCatalog.compactDisplayName(soundSet, track.name, isZh)
        val totalClips = soundSet?.clips?.size ?: 1
        val audible = track.active && !effectivelyMuted

        if (isLandscape) {
            // Panoramic single-row studio inspector matching Concept Art Row 2
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. Selected Source Waveform Card Preview
                SourceIdentityPreviewBox(
                    title = displayTitle,
                    badgeTag = badgeTag,
                    activeCount = activeClipKeys.size.coerceAtLeast(1),
                    totalClips = totalClips,
                    envelopeBars = envelopeBars,
                    audible = audible,
                    onAudition = onAuditionTrack,
                    onOpenVariants = onOpenVariants,
                    modifier = Modifier.weight(1.9f),
                )

                // 2. Dual Calibrated Faders (Track Gain + Layer Bus Gain)
                Column(
                    modifier = Modifier.weight(1.55f),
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

                // 3. Interval & Pitch/Speed Knobs
                SourceParameterKnobs(
                    track = track,
                    knobSize = 48.dp,
                    onUpdateTrack = onUpdateTrack,
                    modifier = Modifier.weight(2.2f),
                )

                // 4. 3D Binaural Soundstage Pan Arc
                BinauralPanArc(
                    panMin = track.panMin,
                    panMax = track.panMax,
                    enabled = track.isInterval,
                    onPanRangeChanged = { lo, hi ->
                        onUpdateTrack(track.copy(panMin = lo, panMax = hi))
                    },
                    arcHeight = 80.dp,
                    modifier = Modifier.weight(1.65f),
                )

                // 5. Tactile 2x2 Action Cluster (Active / Solo / Audition / Mute)
                SourceActionGrid(
                    track = track,
                    onUpdateTrack = onUpdateTrack,
                    onAudition = onAuditionTrack,
                    modifier = Modifier.width(96.dp),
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
                        badgeTag = badgeTag,
                        activeCount = activeClipKeys.size.coerceAtLeast(1),
                        totalClips = totalClips,
                        envelopeBars = envelopeBars,
                        audible = audible,
                        onAudition = onAuditionTrack,
                        onOpenVariants = onOpenVariants,
                        modifier = Modifier.weight(1f),
                    )
                    SourceActionGrid(
                        track = track,
                        onUpdateTrack = onUpdateTrack,
                        onAudition = onAuditionTrack,
                        modifier = Modifier.width(104.dp),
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

                SourceParameterKnobs(
                    track = track,
                    knobSize = 48.dp,
                    onUpdateTrack = onUpdateTrack,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (track.isInterval) {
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
        }
    }
}

@Composable
private fun SourceIdentityPreviewBox(
    title: String,
    badgeTag: String,
    activeCount: Int,
    totalClips: Int,
    envelopeBars: List<Float>,
    audible: Boolean,
    onAudition: () -> Unit,
    onOpenVariants: () -> Unit,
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
        // Mini Pulse Emblem + Audition / Variants buttons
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
                        .clickable(onClick = onOpenVariants),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = tr(R.string.variants_button, activeCount, totalClips),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        // Title + Badge + Real Ogg Waveform Silhouette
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
                        .clickable(onClick = onOpenVariants)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "$badgeTag $activeCount/$totalClips",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                    )
                }
            }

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

@Composable
private fun SourceParameterKnobs(
    track: SourceTrackState,
    knobSize: androidx.compose.ui.unit.Dp,
    onUpdateTrack: (SourceTrackState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    if (track.isInterval) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top,
        ) {
            DualRangeRotaryKnob(
                label = tr(R.string.knob_interval_title),
                subLabel = tr(R.string.knob_interval_sub),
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
    } else {
        // LoopingSource: single high-precision Pitch/Speed knob + musical octave detents
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                accentColor = palette.goldPrimary,
                knobSize = knobSize + 4.dp,
                onDoubleTapReset = { onUpdateTrack(track.copy(pitch = 1f)) },
                onValueChanged = { onUpdateTrack(track.copy(pitch = it)) },
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val detents = listOf(0.5f to "0.5x", 0.8f to "0.8x", 1.0f to "1.0x", 1.25f to "1.25x")
                detents.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        pair.forEach { (rate, txt) ->
                            val isHit = kotlin.math.abs(track.pitch - rate) < 0.03f
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isHit) palette.goldContainer else palette.surfaceCard)
                                    .border(
                                        0.75.dp,
                                        if (isHit) palette.goldPrimary else palette.borderSubtle,
                                        RoundedCornerShape(6.dp),
                                    )
                                    .clickable { onUpdateTrack(track.copy(pitch = rate)) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = txt,
                                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                                    fontSize = 10.sp,
                                    color = if (isHit) palette.goldBright else palette.textSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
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
