package com.dissolvecrux.app.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.RandomizerArchetype
import com.dissolvecrux.app.data.RandomizerConfig
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioSoundCategory
import kotlin.math.roundToInt

/**
 * Fully customizable Soundscape & Preset Randomizer sheet:
 * lets users toggle individual randomization targets and edit exact min/max bounds for
 * sources, fine controls (volume, interval, pitch min/max, loop speed, 3D pan, material subset),
 * and the 20-effect ASMR DSP chain.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RandomizerBottomSheet(
    initialConfig: RandomizerConfig,
    hasFavorites: Boolean = false,
    onConfigChanged: (RandomizerConfig) -> Unit,
    onRandomizeSoundscape: (RandomizerConfig) -> Unit,
    onRandomizePreset: (RandomizerConfig, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = StudioTheme.colors
    val isZh = LocalAppContext.current.isChineseLocale()
    var cfg by remember(initialConfig) { mutableStateOf(initialConfig) }

    fun updateCfg(next: RandomizerConfig) {
        cfg = next
        onConfigChanged(next)
    }

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = palette.goldContainer,
        selectedLabelColor = palette.goldBright,
    )

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + side-by-side "随机所有参数" & "重置参数" actions
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.goldBright,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = tr(R.string.randomizer_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = {
                            updateCfg(SoundscapeRandomizer.randomizeConfig(hasFavorites = hasFavorites))
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Casino,
                            contentDescription = null,
                            tint = palette.goldBright,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = tr(R.string.randomizer_randomize_all_params),
                            color = palette.goldBright,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    TextButton(onClick = { updateCfg(RandomizerConfig()) }) {
                        Text(tr(R.string.action_reset), color = palette.cyanSpatial)
                    }
                }
            }

            // Scrollable configuration body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Quick Archetype Templates
                Text(
                    text = tr(R.string.randomizer_archetypes_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.goldPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val templates = listOf(
                        RandomizerArchetype.SLEEP_COCOON to tr(R.string.randomizer_style_sleep),
                        RandomizerArchetype.INTIMATE_3D to tr(R.string.randomizer_style_intimate),
                        RandomizerArchetype.DEEP_LIQUID to tr(R.string.randomizer_style_liquid),
                        RandomizerArchetype.DREAMY_MELT to tr(R.string.randomizer_style_dreamy),
                    )
                    templates.forEach { (arch, title) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surfaceCard)
                                .border(1.dp, palette.goldPrimary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .clickable { updateCfg(RandomizerConfig.forArchetype(arch)) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.goldBright,
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.borderHairline)

                // Section 1: Soundscape & Sources Pool
                Text(
                    text = tr(R.string.randomizer_section_sources),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.goldPrimary,
                )

                ToggleOptionRow(
                    title = tr(R.string.randomizer_keep_existing),
                    checked = cfg.keepExistingSources,
                    onCheckedChange = { updateCfg(cfg.copy(keepExistingSources = it)) },
                )

                if (!cfg.keepExistingSources) {
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_source_count),
                        formattedRange = "${cfg.sourceCountMin} – ${cfg.sourceCountMax}",
                        domainLow = cfg.sourceCountMin.toFloat(),
                        domainHigh = cfg.sourceCountMax.toFloat(),
                        domainMin = 1f,
                        domainMax = 8f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        onRangeChanged = { lo, hi ->
                            val iLo = lo.roundToInt().coerceIn(1, 8)
                            val iHi = hi.roundToInt().coerceIn(iLo, 8)
                            updateCfg(cfg.copy(sourceCountMin = iLo, sourceCountMax = iHi))
                        },
                    )
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_layer_count),
                        formattedRange = "${cfg.layerCountMin} – ${cfg.layerCountMax}",
                        domainLow = cfg.layerCountMin.toFloat(),
                        domainHigh = cfg.layerCountMax.toFloat(),
                        domainMin = 1f,
                        domainMax = 3f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        onRangeChanged = { lo, hi ->
                            val iLo = lo.roundToInt().coerceIn(1, 3)
                            val iHi = hi.roundToInt().coerceIn(iLo, 3)
                            updateCfg(cfg.copy(layerCountMin = iLo, layerCountMax = iHi))
                        },
                    )
                    ToggleOptionRow(
                        title = tr(R.string.randomizer_favorites_only),
                        checked = cfg.favoritesOnly,
                        onCheckedChange = { updateCfg(cfg.copy(favoritesOnly = it)) },
                    )
                    ToggleOptionRow(
                        title = tr(R.string.randomizer_playback_mode),
                        checked = cfg.randomizePlaybackMode,
                        onCheckedChange = { updateCfg(cfg.copy(randomizePlaybackMode = it)) },
                    )

                    Text(
                        text = tr(R.string.randomizer_allowed_categories),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SoundCategoryCatalog.assignablesForFolder.forEach { cat ->
                            val selected = cat.name in cfg.allowedCategories
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) {
                                        cfg.allowedCategories - cat.name
                                    } else {
                                        cfg.allowedCategories + cat.name
                                    }
                                    updateCfg(cfg.copy(allowedCategories = next))
                                },
                                label = { Text(SoundCategoryCatalog.categoryShortLabel(cat, isZh)) },
                                colors = chipColors,
                            )
                        }
                    }
                }

                ToggleOptionRow(
                    title = tr(R.string.randomizer_material_subset),
                    checked = cfg.randomizeMaterialSubset,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeMaterialSubset = it)) },
                )
                if (cfg.randomizeMaterialSubset) {
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_material_ratio),
                        formattedRange = "${ParamMapping.formatPercent(cfg.materialSubsetRatioMin)} – ${ParamMapping.formatPercent(cfg.materialSubsetRatioMax)}",
                        domainLow = cfg.materialSubsetRatioMin,
                        domainHigh = cfg.materialSubsetRatioMax,
                        domainMin = 0.05f,
                        domainMax = 1.0f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi ->
                            updateCfg(cfg.copy(materialSubsetRatioMin = lo, materialSubsetRatioMax = hi))
                        },
                    )
                }

                ToggleOptionRow(
                    title = tr(R.string.randomizer_material_overlay),
                    checked = cfg.randomizeMaterialOverlay,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeMaterialOverlay = it)) },
                )
                if (cfg.randomizeMaterialOverlay) {
                    val maxOv = SourceTrackState.MAX_MATERIAL_OVERLAY_COUNT
                    val curLo = cfg.materialOverlayCountMin.coerceIn(1, maxOv)
                    val curHi = cfg.materialOverlayCountMax.coerceIn(curLo, maxOv)
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_material_overlay_range),
                        formattedRange = tr(R.string.material_overlay_range_fmt, curLo, curHi),
                        domainLow = curLo.toFloat(),
                        domainHigh = curHi.toFloat(),
                        domainMin = 1f,
                        domainMax = maxOv.toFloat(),
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        onRangeChanged = { lo, hi ->
                            val iLo = lo.roundToInt().coerceIn(1, maxOv)
                            val iHi = hi.roundToInt().coerceIn(iLo, maxOv)
                            updateCfg(cfg.copy(materialOverlayCountMin = iLo, materialOverlayCountMax = iHi))
                        },
                    )
                }

                HorizontalDivider(color = palette.borderHairline)

                // Section 2: Per-Source Fine Controls
                Text(
                    text = tr(R.string.randomizer_section_fine_controls),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.goldPrimary,
                )

                ToggleOptionRow(
                    title = tr(R.string.param_volume),
                    checked = cfg.randomizeVolume,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeVolume = it)) },
                )
                if (cfg.randomizeVolume) {
                    PrecisionRangeSlider(
                        label = tr(R.string.param_volume),
                        formattedRange = "${ParamMapping.formatPercent(cfg.volumeMin)} – ${ParamMapping.formatPercent(cfg.volumeMax)}",
                        domainLow = cfg.volumeMin,
                        domainHigh = cfg.volumeMax,
                        domainMin = 0.05f,
                        domainMax = 1.0f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(volumeMin = lo, volumeMax = hi)) },
                    )
                }

                ToggleOptionRow(
                    title = tr(R.string.param_interval),
                    checked = cfg.randomizeInterval,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeInterval = it)) },
                )
                if (cfg.randomizeInterval) {
                    PrecisionRangeSlider(
                        label = tr(R.string.param_interval),
                        formattedRange = "${ParamMapping.formatIntervalSeconds(cfg.intervalMinSec)} – ${ParamMapping.formatIntervalSeconds(cfg.intervalMaxSec)}",
                        domainLow = cfg.intervalMinSec,
                        domainHigh = cfg.intervalMaxSec,
                        domainMin = 0.25f,
                        domainMax = 120f,
                        toSliderSpace = { ParamMapping.log2Map(it, 0.25f, 120f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 0.25f, 120f) },
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(intervalMinSec = lo, intervalMaxSec = hi)) },
                    )
                }

                ToggleOptionRow(
                    title = tr(R.string.randomizer_pitch_bounds),
                    checked = cfg.randomizePitchRange,
                    onCheckedChange = { updateCfg(cfg.copy(randomizePitchRange = it)) },
                )
                if (cfg.randomizePitchRange) {
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_pitch_bounds),
                        formattedRange = "${ParamMapping.formatRateMultiplier(cfg.pitchRangeMin)} – ${ParamMapping.formatRateMultiplier(cfg.pitchRangeMax)}",
                        domainLow = cfg.pitchRangeMin,
                        domainHigh = cfg.pitchRangeMax,
                        domainMin = 0.25f,
                        domainMax = 4.0f,
                        toSliderSpace = { ParamMapping.log4Map(it) },
                        fromSliderSpace = { ParamMapping.log4Unmap(it) },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(pitchRangeMin = lo, pitchRangeMax = hi)) },
                    )
                }

                ToggleOptionRow(
                    title = tr(R.string.knob_pitch_loop_title),
                    checked = cfg.randomizeLoopSpeed,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeLoopSpeed = it)) },
                )
                if (cfg.randomizeLoopSpeed) {
                    PrecisionRangeSlider(
                        label = tr(R.string.knob_pitch_loop_title),
                        formattedRange = "${ParamMapping.formatRateMultiplier(cfg.loopSpeedMin)} – ${ParamMapping.formatRateMultiplier(cfg.loopSpeedMax)}",
                        domainLow = cfg.loopSpeedMin,
                        domainHigh = cfg.loopSpeedMax,
                        domainMin = 0.25f,
                        domainMax = 4.0f,
                        toSliderSpace = { ParamMapping.log4Map(it) },
                        fromSliderSpace = { ParamMapping.log4Unmap(it) },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(loopSpeedMin = lo, loopSpeedMax = hi)) },
                    )
                }

                ToggleOptionRow(
                    title = tr(R.string.binaural_pan_center_label),
                    checked = cfg.randomizePanRange,
                    onCheckedChange = { updateCfg(cfg.copy(randomizePanRange = it)) },
                )
                if (cfg.randomizePanRange) {
                    PrecisionRangeSlider(
                        label = tr(R.string.binaural_pan_center_label),
                        formattedRange = "${ParamMapping.formatPan(cfg.panMin)} – ${ParamMapping.formatPan(cfg.panMax)}",
                        domainLow = cfg.panMin,
                        domainHigh = cfg.panMax,
                        domainMin = -1f,
                        domainMax = 1f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(panMin = lo, panMax = hi)) },
                    )
                }

                HorizontalDivider(color = palette.borderHairline)

                // Section 3: DSP FX Chain Randomization
                Text(
                    text = tr(R.string.randomizer_section_fx),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.goldPrimary,
                )

                ToggleOptionRow(
                    title = tr(R.string.randomizer_enable_fx),
                    checked = cfg.randomizeFilters,
                    onCheckedChange = { updateCfg(cfg.copy(randomizeFilters = it)) },
                )

                if (cfg.randomizeFilters) {
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_fx_count),
                        formattedRange = "${cfg.filterCountMin} – ${cfg.filterCountMax}",
                        domainLow = cfg.filterCountMin.toFloat(),
                        domainHigh = cfg.filterCountMax.toFloat(),
                        domainMin = 0f,
                        domainMax = 6f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        onRangeChanged = { lo, hi ->
                            val iLo = lo.roundToInt().coerceIn(0, 6)
                            val iHi = hi.roundToInt().coerceIn(iLo, 6)
                            updateCfg(cfg.copy(filterCountMin = iLo, filterCountMax = iHi))
                        },
                    )
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_fx_intensity),
                        formattedRange = "${ParamMapping.formatPercent(cfg.fxIntensityMin)} – ${ParamMapping.formatPercent(cfg.fxIntensityMax)}",
                        domainLow = cfg.fxIntensityMin,
                        domainHigh = cfg.fxIntensityMax,
                        domainMin = 0.05f,
                        domainMax = 1.0f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(fxIntensityMin = lo, fxIntensityMax = hi)) },
                    )
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_fx_cutoff),
                        formattedRange = "${ParamMapping.formatCutoffHz(cfg.cutoffMinHz)} – ${ParamMapping.formatCutoffHz(cfg.cutoffMaxHz)}",
                        domainLow = cfg.cutoffMinHz,
                        domainHigh = cfg.cutoffMaxHz,
                        domainMin = 80f,
                        domainMax = 10000f,
                        toSliderSpace = { ParamMapping.log2Map(it, 80f, 10000f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 80f, 10000f) },
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(cutoffMinHz = lo, cutoffMaxHz = hi)) },
                    )
                    PrecisionRangeSlider(
                        label = tr(R.string.randomizer_fx_reverb_time),
                        formattedRange = "${ParamMapping.formatReverbSeconds(cfg.reverbTimeMinSec)} – ${ParamMapping.formatReverbSeconds(cfg.reverbTimeMaxSec)}",
                        domainLow = cfg.reverbTimeMinSec,
                        domainHigh = cfg.reverbTimeMaxSec,
                        domainMin = 0.1f,
                        domainMax = 5.0f,
                        toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5.0f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5.0f) },
                        onRangeChanged = { lo, hi -> updateCfg(cfg.copy(reverbTimeMinSec = lo, reverbTimeMaxSec = hi)) },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr(R.string.randomizer_fx_pool, cfg.allowedFilterTypes.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = tr(R.string.batch_select_all),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.goldBright,
                                modifier = Modifier.clickable {
                                    updateCfg(cfg.copy(allowedFilterTypes = FilterNodeState.ALL_FILTER_TYPES.toSet()))
                                },
                            )
                            Text(
                                text = tr(R.string.batch_deselect_all),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted,
                                modifier = Modifier.clickable {
                                    updateCfg(cfg.copy(allowedFilterTypes = emptySet()))
                                },
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        FilterNodeState.ALL_FILTER_TYPES.forEach { type ->
                            val selected = type in cfg.allowedFilterTypes
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) cfg.allowedFilterTypes - type else cfg.allowedFilterTypes + type
                                    updateCfg(cfg.copy(allowedFilterTypes = next))
                                },
                                label = { Text(filterTypeShortLabel(type), fontSize = 11.sp) },
                                colors = chipColors,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.borderHairline)

            // Action CTA Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onRandomizeSoundscape(cfg) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.randomizer_btn_soundscape), maxLines = 1)
                }
                Button(
                    onClick = {
                        onRandomizePreset(cfg, true)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.goldPrimary,
                        contentColor = palette.onGold,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.randomizer_btn_save_preset), fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = StudioTheme.colors.textMuted,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioTheme.colors.textPrimary,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun filterTypeShortLabel(type: String): String = when (type) {
    "BinauralOrbit" -> tr(R.string.fx_slot_binaural_orbit)
    "ProximityPull" -> tr(R.string.fx_slot_proximity_pull)
    "OrganicDrift" -> tr(R.string.fx_slot_organic_drift)
    "DopplerSweep" -> tr(R.string.fx_slot_doppler_sweep)
    "OcclusionFilter" -> tr(R.string.fx_slot_occlusion)
    "BoneConduction" -> tr(R.string.fx_slot_bone_conduction)
    "MicroSpaceReverb" -> tr(R.string.fx_slot_micro_space)
    "ParallelIntimateComp" -> tr(R.string.fx_slot_parallel_comp)
    "SilkyDeEsser" -> tr(R.string.fx_slot_silky_deesser)
    "TactileSubBass" -> tr(R.string.fx_slot_tactile_sub)
    "PingPongEcho" -> tr(R.string.fx_slot_pingpong_echo)
    "GranularMelt" -> tr(R.string.fx_slot_granular_melt)
    "BreathingModulator" -> tr(R.string.fx_slot_breathing_mod)
    "BinauralBeats" -> tr(R.string.fx_slot_binaural_beats)
    "Whisperizer" -> tr(R.string.fx_slot_whisperizer)
    "ReverbFilter" -> tr(R.string.filter_slot_reverb)
    "LowpassFilter" -> tr(R.string.filter_slot_lowpass)
    "HighpassFilter" -> tr(R.string.filter_slot_highpass)
    "StereoWidthFilter" -> tr(R.string.filter_slot_width)
    "DelayFilter" -> tr(R.string.filter_slot_delay)
    else -> type
}
