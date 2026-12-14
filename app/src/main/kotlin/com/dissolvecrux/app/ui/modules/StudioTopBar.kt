package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr

enum class StudioWorkspaceTab {
    PRESETS,
    SPATIAL_STUDIO,
    SOUND_LIBRARY,
    SETTINGS,
}

/**
 * Top studio navigation bar featuring the champagne-gold wave emblem, live Oboe engine
 * polyphony/decode badge, 4 primary workspace tabs, and quick utility actions.
 */
@Composable
fun StudioTopBar(
    isLandscape: Boolean,
    activeTab: StudioWorkspaceTab,
    isPlaying: Boolean,
    telemetryState: State<AudioTelemetrySnapshot>,
    loadingProgress: Pair<Int, Int>?,
    multiLayerEnabled: Boolean,
    lightweightMode: Boolean = false,
    hasUnsavedChanges: Boolean = false,
    onSavePresetChanges: () -> Unit = {},
    onSelectTab: (StudioWorkspaceTab) -> Unit,
    onOpenQuickAdd: () -> Unit,
    onOpenRandomizer: () -> Unit,
    onOpenGenerateAudio: () -> Unit = {},
    onToggleMultiLayer: () -> Unit,
    onOpenDimMode: () -> Unit,
    onOpenTouchLock: () -> Unit,
    onOpenEngineLayers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors

    val tabs = listOf(
        StudioWorkspaceTab.PRESETS to tr(R.string.tab_presets),
        StudioWorkspaceTab.SPATIAL_STUDIO to tr(R.string.tab_spatial_studio),
        StudioWorkspaceTab.SOUND_LIBRARY to tr(R.string.tab_sound_library),
        StudioWorkspaceTab.SETTINGS to tr(R.string.tab_settings),
    )

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(palette.bgCanvas)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Left: Brand Logo + Engine Polyphony Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrandWaveEmblem(modifier = Modifier.size(22.dp))
                Text(
                    text = tr(R.string.studio_brand_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                    maxLines = 1,
                )
                EngineStatusPill(
                    isPlaying = isPlaying,
                    telemetryState = telemetryState,
                    loadingProgress = loadingProgress,
                    lightweightMode = lightweightMode,
                    compact = false,
                    onClick = onOpenEngineLayers,
                )
            }

            // Center: 4 Workspace Tabs
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceRack)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (tab, label) ->
                    StudioTabPill(
                        label = label,
                        selected = tab == activeTab,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }

            // Right: Utility Action Icons + Top-Right Save Button when preset has unsaved edits
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = onOpenGenerateAudio, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = tr(R.string.generate_audio_title),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onOpenRandomizer, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = tr(R.string.randomizer_title),
                        tint = palette.cyanSpatial,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onOpenQuickAdd, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.AddCircleOutline,
                        contentDescription = tr(R.string.action_add_sound),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onToggleMultiLayer, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = tr(if (multiLayerEnabled) R.string.mix_mode_multi else R.string.mix_mode_single),
                        tint = if (multiLayerEnabled) palette.cyanSpatial else palette.textSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onOpenDimMode, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = tr(R.string.action_dim_mode),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = { onSelectTab(StudioWorkspaceTab.SETTINGS) },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = tr(R.string.action_settings),
                        tint = if (activeTab == StudioWorkspaceTab.SETTINGS) palette.goldBright else palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (hasUnsavedChanges) {
                    Spacer(Modifier.width(4.dp))
                    TopRightSavePresetButton(
                        compact = false,
                        onClick = onSavePresetChanges,
                    )
                }
            }
        }
    } else {
        // Portrait Compact 2-Row Top Bar
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(palette.bgCanvas)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                    BrandWaveEmblem(modifier = Modifier.size(22.dp))
                    Text(
                        text = tr(R.string.studio_brand_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    EngineStatusPill(
                        isPlaying = isPlaying,
                        telemetryState = telemetryState,
                        loadingProgress = loadingProgress,
                        lightweightMode = lightweightMode,
                        compact = true,
                        onClick = onOpenEngineLayers,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    IconButton(onClick = onOpenGenerateAudio, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = tr(R.string.generate_audio_title),
                            tint = palette.goldPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onOpenRandomizer, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = tr(R.string.randomizer_title),
                            tint = palette.cyanSpatial,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onOpenQuickAdd, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.AddCircleOutline,
                            contentDescription = tr(R.string.action_add_sound),
                            tint = palette.goldPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    if (!hasUnsavedChanges) {
                        IconButton(onClick = onOpenDimMode, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = tr(R.string.action_dim_mode),
                                tint = palette.textSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(onClick = onOpenTouchLock, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = tr(R.string.action_lock),
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(3.dp))
                        TopRightSavePresetButton(
                            compact = true,
                            onClick = onSavePresetChanges,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceRack)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                tabs.forEach { (tab, label) ->
                    StudioTabPill(
                        label = label,
                        selected = tab == activeTab,
                        compact = true,
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(if (selected) palette.surfaceElevated else palette.surfaceRack)
            .then(
                if (selected) Modifier.border(1.dp, palette.goldPrimary.copy(alpha = 0.55f), shape)
                else Modifier,
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontSize = if (compact) 11.sp else 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) palette.goldBright else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TopRightSavePresetButton(
    compact: Boolean,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(palette.goldPrimary)
            .border(1.dp, palette.goldBright, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Save,
            contentDescription = tr(R.string.preset_save_btn),
            tint = palette.onGold,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = tr(R.string.preset_save_btn),
            style = MaterialTheme.typography.labelMedium,
            fontSize = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            color = palette.onGold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EngineStatusPill(
    isPlaying: Boolean,
    telemetryState: State<AudioTelemetrySnapshot>,
    loadingProgress: Pair<Int, Int>?,
    lightweightMode: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(8.dp)
    val label = when {
        loadingProgress != null && loadingProgress.second > 0 ->
            tr(
                if (compact) R.string.studio_engine_pill_decoding_compact else R.string.studio_engine_pill_decoding,
                loadingProgress.first,
                loadingProgress.second,
            )
        lightweightMode ->
            tr(
                if (isPlaying) R.string.studio_engine_pill_lightweight_playing
                else R.string.studio_engine_pill_lightweight_idle,
            )
        isPlaying ->
            tr(
                if (compact) R.string.studio_engine_pill_online_compact else R.string.studio_engine_pill_online,
                telemetryState.value.activeVoices,
            )
        else ->
            tr(if (compact) R.string.studio_engine_pill_idle_compact else R.string.studio_engine_pill_idle)
    }

    Row(
        modifier = Modifier
            .clip(shape)
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderHairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (loadingProgress != null && loadingProgress.second > 0) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = palette.goldPrimary,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) palette.cyanSpatial else palette.goldDim),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 10.sp,
            color = if (isPlaying) palette.textPrimary else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BrandWaveEmblem(modifier: Modifier = Modifier) {
    val palette = StudioTheme.colors
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.72f)
            lineTo(w * 0.30f, h * 0.24f)
            lineTo(w * 0.48f, h * 0.58f)
            lineTo(w * 0.68f, h * 0.16f)
            lineTo(w * 0.92f, h * 0.72f)
        }
        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(palette.goldDim, palette.goldBright, palette.goldPrimary),
            ),
            style = Stroke(
                width = 2.2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
