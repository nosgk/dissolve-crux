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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.service.SleepTimerState
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.components.StudioTickFader
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr

/**
 * Persistent Bottom Master & Transport Dock:
 * Master volume tick fader, sleep timer countdown + touch lock, hero champagne-gold transport
 * controls with preset cycling, layer drawer, and one-tap Landscape/Portrait console mode switch.
 */
@Composable
fun MasterTransportDock(
    isLandscape: Boolean,
    isPlaying: Boolean,
    playPending: Boolean,
    masterVolume: Float,
    sleepState: SleepTimerState,
    orientationMode: StudioOrientationMode,
    canCyclePresets: Boolean,
    onMasterVolumeChange: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onPrevPreset: () -> Unit,
    onNextPreset: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onActivateTouchLock: () -> Unit,
    onOpenLayerDrawer: () -> Unit,
    onCycleOrientationMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    val sleepClock = if (sleepState.active) {
        val totalSec = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
        tr(R.string.sleep_timer_remaining, (totalSec / 60L).toInt(), (totalSec % 60L).toInt())
    } else {
        null
    }

    val orientBadge = when (orientationMode) {
        StudioOrientationMode.AUTO -> "AUTO"
        StudioOrientationMode.LANDSCAPE_CONSOLE -> "16:9"
        StudioOrientationMode.PORTRAIT_DECK -> "9:16"
    }

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(palette.surfaceRack)
                .border(1.dp, palette.borderHairline)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Left: Master Volume Fader + Vertical Divider + Sleep Timer & Touch Lock
            Row(
                modifier = Modifier.weight(2.2f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StudioTickFader(
                    label = tr(R.string.dock_master_volume),
                    value = masterVolume.coerceIn(0f, 1f),
                    formattedValue = ParamMapping.formatPercent(masterVolume),
                    valueRange = 0f..1f,
                    compactInline = true,
                    accentColor = palette.goldPrimary,
                    onValueChange = onMasterVolumeChange,
                    modifier = Modifier.weight(1.35f),
                )

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(palette.borderHairline),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = if (sleepClock != null) {
                            tr(R.string.dock_sleep_active, sleepClock)
                        } else {
                            tr(R.string.dock_sleep_off)
                        },
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        color = if (sleepClock != null) palette.cyanSpatial else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onOpenSleepTimer),
                    )
                    Text(
                        text = tr(R.string.dock_touch_lock),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.goldPrimary,
                        modifier = Modifier.clickable(onClick = onActivateTouchLock),
                    )
                }
            }

            // Center: Hero Transport Control ("播放 / 暂停 / 循环")
            Row(
                modifier = Modifier.weight(2.1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                IconButton(
                    onClick = onPrevPreset,
                    enabled = canCyclePresets,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = tr(R.string.action_prev_preset),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isPlaying) palette.goldContainer else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (isPlaying) palette.goldPrimary else palette.borderHairline,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable(onClick = onTogglePlay)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (playPending && !isPlaying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = palette.goldBright,
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (isPlaying) palette.goldBright else palette.goldPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = tr(if (isPlaying) R.string.dock_transport_playing else R.string.dock_transport_paused),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isPlaying) palette.goldBright else palette.goldPrimary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = onNextPreset,
                    enabled = canCyclePresets,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = tr(R.string.action_next_preset),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Right: Timer + Layer Drawer + Global Orientation Mode Switch
            Row(
                modifier = Modifier.weight(1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                IconButton(onClick = onOpenSleepTimer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = tr(R.string.action_timer),
                        tint = if (sleepState.active) palette.cyanSpatial else palette.goldPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onOpenLayerDrawer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = tr(R.string.dock_layers_drawer),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(8.dp))
                        .clickable(onClick = onCycleOrientationMode)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = null,
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${tr(R.string.dock_global_switch)} · $orientBadge",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.goldBright,
                        maxLines = 1,
                    )
                }
            }
        }
    } else {
        // Portrait Ergonomic Two-Tier Thumb Dock
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(palette.surfaceRack)
                .border(1.dp, palette.borderHairline)
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioTickFader(
                    label = tr(R.string.dock_master_volume),
                    value = masterVolume.coerceIn(0f, 1f),
                    formattedValue = ParamMapping.formatPercent(masterVolume),
                    valueRange = 0f..1f,
                    compactInline = true,
                    accentColor = palette.goldPrimary,
                    onValueChange = onMasterVolumeChange,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (sleepState.active) palette.goldContainer else palette.surfaceCard)
                        .border(
                            0.75.dp,
                            if (sleepState.active) palette.cyanSpatial else palette.borderSubtle,
                            RoundedCornerShape(7.dp),
                        )
                        .clickable(onClick = onOpenSleepTimer)
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = tr(R.string.action_timer),
                            tint = if (sleepState.active) palette.cyanSpatial else palette.goldPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = sleepClock ?: tr(R.string.action_timer),
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            fontSize = 10.sp,
                            color = if (sleepState.active) palette.cyanSpatial else palette.textSecondary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onOpenLayerDrawer, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = tr(R.string.dock_layers_drawer),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(21.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = onPrevPreset,
                        enabled = canCyclePresets,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = tr(R.string.action_prev_preset),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPlaying) palette.goldPrimary else palette.goldContainer)
                            .border(1.dp, palette.goldBright, RoundedCornerShape(12.dp))
                            .clickable(onClick = onTogglePlay)
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (playPending && !isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = palette.goldBright,
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (isPlaying) palette.onGold else palette.goldBright,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Text(
                            text = tr(
                                when {
                                    isPlaying -> R.string.action_pause
                                    playPending -> R.string.action_preparing
                                    else -> R.string.action_play
                                },
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isPlaying) palette.onGold else palette.goldBright,
                        )
                    }

                    IconButton(
                        onClick = onNextPreset,
                        enabled = canCyclePresets,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = tr(R.string.action_next_preset),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // One-tap Panoramic Landscape Console Switcher ("全局切换")
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderHairline, RoundedCornerShape(8.dp))
                        .clickable(onClick = onCycleOrientationMode)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = tr(R.string.dock_global_switch),
                        tint = palette.goldPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = orientBadge,
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.goldBright,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
