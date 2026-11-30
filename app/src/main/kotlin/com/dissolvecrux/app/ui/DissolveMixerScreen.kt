package com.dissolvecrux.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.service.SleepTimerState
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private enum class ActiveSheet {
    NONE,
    ADD_SOUND,
    ADD_FILTER,
    PRESETS,
    SLEEP_TIMER,
    SETTINGS,
}

@Composable
fun DissolveMixerScreen(
    serviceConnected: Boolean,
    state: PlaybackServiceState,
    sleepState: SleepTimerState,
    soundPack: SoundPack?,
    onTogglePlay: () -> Unit,
    onSelectPreset: (Int) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onUpdateSceneTopology: (MixerSceneState) -> Unit,
    onUpdateSceneParameters: (MixerSceneState) -> Unit,
    onSaveNewPreset: (String) -> Unit,
    onOverwritePreset: () -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportPresetText: (String, (Result<SavedPreset>) -> Unit) -> Unit,
    onStartSleepTimer: (Int, Boolean) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onToggleOledBlack: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit = {},
    onStopPreview: () -> Unit = {},
) {
    val context = LocalAppContext.current
    val isZh = context.isChineseLocale()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var touchLocked by remember { mutableStateOf(false) }
    var dimMode by remember { mutableStateOf(false) }
    var renamingSoundscape by remember { mutableStateOf<SoundscapeState?>(null) }
    var variantPickerTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    val soundSetById = remember(soundPack) {
        soundPack?.soundSets?.associateBy { it.id }.orEmpty()
    }
    val scene = state.scene
    val soundscapes = scene.soundscapes
    val safeScIdx = scene.resolvedSelectedIndex()
    val activeSoundscape = scene.resolvedSelectedSoundscape()
    val effectiveMutes = remember(scene) { SceneMixCalculator.computeEffectiveMutes(scene) }
    val activePreset = state.presets.getOrNull(state.activePresetIndex)

    fun showUndoableDeletion(itemLabel: String, previousScene: MixerSceneState) {
        scope.launch {
            val res = snackbarHostState.showSnackbar(
                message = context.getString(R.string.deleted_item_msg, itemLabel),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                onUpdateSceneTopology(previousScene)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .safeDrawingPadding()
                .then(if (touchLocked || dimMode) Modifier.clearAndSetSemantics {} else Modifier),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { innerPadding ->
            if (!serviceConnected || !state.ready || soundPack == null) {
                val prog = state.loadingProgress
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = if (prog != null && prog.second > 0) {
                                tr(R.string.service_decoding_progress, prog.first, prog.second)
                            } else {
                                tr(R.string.service_connecting)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                return@Scaffold
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                val isWide = maxWidth >= 760.dp

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 1. Global Header & Transport Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr(R.string.app_name),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = activePreset?.name ?: tr(R.string.subtitle_offline_engine),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }

                                Button(
                                    onClick = onTogglePlay,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (state.isPlaying) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    ),
                                ) {
                                    if (state.playPending && !state.isPlaying) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = tr(
                                            when {
                                                state.isPlaying -> R.string.action_pause
                                                state.playPending -> R.string.action_preparing
                                                else -> R.string.action_play
                                            },
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            state.loadingProgress?.let { (done, total) ->
                                if (total > 0) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        LinearProgressIndicator(
                                            progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            text = tr(R.string.service_decoding_progress, done, total),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = tr(
                                        R.string.master_volume_label,
                                        (scene.masterVolume * 100f).roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Slider(
                                    value = scene.masterVolume.coerceIn(0f, 1f),
                                    onValueChange = onMasterVolumeChange,
                                    valueRange = 0f..1f,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AssistChip(
                                    onClick = { activeSheet = ActiveSheet.PRESETS },
                                    leadingIcon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(tr(R.string.action_presets)) },
                                )
                                val timerLabel = if (sleepState.active) {
                                    val totalSec = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                                    val clock = tr(
                                        R.string.sleep_timer_remaining,
                                        (totalSec / 60L).toInt(),
                                        (totalSec % 60L).toInt(),
                                    )
                                    if (sleepState.isFadingOut) "$clock · ${tr(R.string.sleep_timer_fading)}" else clock
                                } else {
                                    tr(R.string.action_timer)
                                }
                                AssistChip(
                                    onClick = { activeSheet = ActiveSheet.SLEEP_TIMER },
                                    leadingIcon = { Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(timerLabel) },
                                )
                                AssistChip(
                                    onClick = { touchLocked = true },
                                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(tr(R.string.action_lock)) },
                                )
                                AssistChip(
                                    onClick = { dimMode = true; touchLocked = true },
                                    leadingIcon = { Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(tr(R.string.action_dim_mode)) },
                                )
                                AssistChip(
                                    onClick = { activeSheet = ActiveSheet.SETTINGS },
                                    leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(tr(R.string.action_settings)) },
                                )
                            }
                        }
                    }

                    // 2. Mix Mode Selector (Plan B: Selected Layer Only by default, optional Multi-Layer Mix)
                    val activeAudibleLayers = soundscapes.count { sc ->
                        effectiveMutes.soundscapeMuted[sc.id] != true &&
                            sc.sources.any { it.active && effectiveMutes.sourceMuted[it.id] != true }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = !scene.multiLayerMixEnabled,
                                    onClick = {
                                        if (scene.multiLayerMixEnabled) {
                                            onUpdateSceneParameters(
                                                scene.copy(
                                                    multiLayerMixEnabled = false,
                                                    selectedSoundscapeId = activeSoundscape?.id,
                                                ),
                                            )
                                        }
                                    },
                                    label = { Text(tr(R.string.mix_mode_single)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                                FilterChip(
                                    selected = scene.multiLayerMixEnabled,
                                    onClick = {
                                        if (!scene.multiLayerMixEnabled) {
                                            onUpdateSceneParameters(
                                                scene.copy(
                                                    multiLayerMixEnabled = true,
                                                    selectedSoundscapeId = activeSoundscape?.id,
                                                ),
                                            )
                                        }
                                    },
                                    label = { Text(tr(R.string.mix_mode_multi)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                                        selectedLabelColor = MaterialTheme.colorScheme.secondary,
                                    ),
                                )
                            }
                            val selectedName = activeSoundscape?.let {
                                displaySoundscapeTitle(
                                    rawName = it.name,
                                    isChinese = isZh,
                                    fallbackName = tr(R.string.soundscape_prefix, safeScIdx + 1),
                                )
                            } ?: ""
                            val selectedActiveTracks = activeSoundscape?.sources?.count {
                                it.active && effectiveMutes.sourceMuted[it.id] != true
                            } ?: 0
                            Text(
                                text = if (scene.multiLayerMixEnabled) {
                                    tr(R.string.mix_mode_multi_desc, activeAudibleLayers)
                                } else {
                                    tr(R.string.mix_mode_single_desc, selectedName, selectedActiveTracks)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // 3. Soundscape Layer Tab Strip
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        itemsIndexed(soundscapes, key = { _, sc -> sc.id }) { idx, sc ->
                            val isSelected = idx == safeScIdx
                            val label = displaySoundscapeTitle(
                                rawName = sc.name,
                                isChinese = isZh,
                                fallbackName = tr(R.string.soundscape_prefix, idx + 1),
                            )
                            val audibleTracks = sc.sources.count {
                                it.active && effectiveMutes.sourceMuted[it.id] != true
                            }
                            val isLayerAudible = effectiveMutes.soundscapeMuted[sc.id] != true && audibleTracks > 0
                            val chipLabel = buildString {
                                if (isLayerAudible) append("● ")
                                append(label)
                                append(" ($audibleTracks)")
                                if (scene.multiLayerMixEnabled) {
                                    when {
                                        !sc.active -> append(" · ${tr(R.string.track_status_off)}")
                                        sc.muted -> append(" (M)")
                                        sc.soloed -> append(" (S)")
                                    }
                                } else if (sc.muted && isSelected) {
                                    append(" (M)")
                                }
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    onUpdateSceneParameters(scene.copy(selectedSoundscapeId = sc.id))
                                },
                                label = { Text(text = chipLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                        item(key = "add_sc") {
                            FilledTonalButton(
                                onClick = {
                                    val newIndex = soundscapes.size + 1
                                    val newLayer = SoundscapeState(
                                        id = "sc_${UUID.randomUUID()}",
                                        name = context.getString(R.string.soundscape_prefix, newIndex),
                                    )
                                    val updated = scene.copy(
                                        soundscapes = soundscapes + newLayer,
                                        selectedSoundscapeId = newLayer.id,
                                    )
                                    onUpdateSceneTopology(updated)
                                },
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr(R.string.action_add_soundscape))
                            }
                        }
                    }

                    // 4. Active Soundscape Layer Controls + Sources + Filter Chain
                    if (activeSoundscape != null) {
                        val scEffMuted = effectiveMutes.soundscapeMuted[activeSoundscape.id] == true
                        val layerAudibleCount = activeSoundscape.sources.count {
                            it.active && effectiveMutes.sourceMuted[it.id] != true
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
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
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { renamingSoundscape = activeSoundscape },
                                    ) {
                                        Text(
                                            text = displaySoundscapeTitle(
                                                rawName = activeSoundscape.name,
                                                isChinese = isZh,
                                                fallbackName = tr(R.string.soundscape_prefix, safeScIdx + 1),
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = tr(R.string.action_rename),
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (scene.multiLayerMixEnabled) {
                                            Switch(
                                                checked = activeSoundscape.active,
                                                onCheckedChange = { enabled ->
                                                    val next = replaceSoundscape(
                                                        scene,
                                                        activeSoundscape.copy(active = enabled),
                                                    )
                                                    onUpdateSceneParameters(next)
                                                },
                                            )
                                        }
                                        FilterChip(
                                            selected = activeSoundscape.muted,
                                            onClick = {
                                                val nextMuted = !activeSoundscape.muted
                                                val next = replaceSoundscape(
                                                    scene,
                                                    activeSoundscape.copy(
                                                        muted = nextMuted,
                                                        soloed = if (nextMuted) false else activeSoundscape.soloed,
                                                    ),
                                                )
                                                onUpdateSceneParameters(next)
                                            },
                                            label = { Text(tr(R.string.mute_short)) },
                                        )
                                        if (scene.multiLayerMixEnabled) {
                                            FilterChip(
                                                selected = activeSoundscape.soloed,
                                                onClick = {
                                                    val nextSolo = !activeSoundscape.soloed
                                                    val next = replaceSoundscape(
                                                        scene,
                                                        activeSoundscape.copy(
                                                            soloed = nextSolo,
                                                            muted = if (nextSolo) false else activeSoundscape.muted,
                                                            active = if (nextSolo) true else activeSoundscape.active,
                                                        ),
                                                    )
                                                    onUpdateSceneParameters(next)
                                                },
                                                label = { Text(tr(R.string.solo_short)) },
                                            )
                                        }
                                        if (soundscapes.size > 1) {
                                            IconButton(
                                                onClick = {
                                                    val nextList = soundscapes.filterNot { it.id == activeSoundscape.id }
                                                    val nextSelectedId = nextList.getOrNull(
                                                        safeScIdx.coerceAtMost(nextList.lastIndex),
                                                    )?.id
                                                    onUpdateSceneTopology(
                                                        scene.copy(
                                                            soundscapes = nextList,
                                                            selectedSoundscapeId = nextSelectedId,
                                                        ),
                                                    )
                                                    showUndoableDeletion(activeSoundscape.name, scene)
                                                },
                                                modifier = Modifier.size(44.dp),
                                            ) {
                                                Icon(Icons.Rounded.Delete, contentDescription = tr(R.string.action_delete))
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = tr(
                                            R.string.soundscape_volume_label,
                                            (activeSoundscape.volume * 100f).roundToInt(),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (scEffMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Slider(
                                        value = activeSoundscape.volume.coerceIn(0f, 1f),
                                        onValueChange = { v ->
                                            onUpdateSceneParameters(
                                                replaceSoundscape(scene, activeSoundscape.copy(volume = v)),
                                            )
                                        },
                                        valueRange = 0f..1f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    )
                                }

                                if (scEffMuted || layerAudibleCount == 0) {
                                    Text(
                                        text = if (scEffMuted) {
                                            tr(R.string.layer_muted_hint)
                                        } else {
                                            tr(R.string.layer_silent_hint)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (scEffMuted) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }

                        // Sources Section
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = tr(R.string.section_sources, activeSoundscape.sources.size),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                FilledTonalButton(onClick = { activeSheet = ActiveSheet.ADD_SOUND }) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr(R.string.action_add_sound))
                                }
                            }
                            Text(
                                text = tr(R.string.ms_help_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (activeSoundscape.sources.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                            ) {
                                Text(
                                    text = tr(R.string.empty_sources_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        } else {
                            AdaptiveCardGrid(
                                items = activeSoundscape.sources,
                                columns = if (isWide) 2 else 1,
                                keySelector = { it.id },
                            ) { src ->
                                val setDef = soundSetById[src.soundSetId]
                                SourceTrackCard(
                                    track = src,
                                    soundSet = setDef,
                                    effectivelyMuted = effectiveMutes.sourceMuted[src.id] == true,
                                    onUpdate = { updatedTrack ->
                                        val nextSc = activeSoundscape.copy(
                                            sources = activeSoundscape.sources.map {
                                                if (it.id == updatedTrack.id) updatedTrack else it
                                            },
                                        )
                                        onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                    },
                                    onOpenVariants = {
                                        variantPickerTarget = activeSoundscape.id to src.id
                                    },
                                    onReset = {
                                        val resetTrack = if (setDef != null) {
                                            buildTrackFromDefaults(setDef, existingId = src.id)
                                        } else {
                                            src
                                        }
                                        val nextSc = activeSoundscape.copy(
                                            sources = activeSoundscape.sources.map {
                                                if (it.id == src.id) resetTrack else it
                                            },
                                        )
                                        onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                    },
                                    onDelete = {
                                        val nextSc = activeSoundscape.copy(
                                            sources = activeSoundscape.sources.filterNot { it.id == src.id },
                                        )
                                        onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                        showUndoableDeletion(setDef?.nameZh ?: src.name, scene)
                                    },
                                )
                            }
                        }

                        // Filters Section
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                Text(
                                    text = tr(R.string.section_filters, activeSoundscape.filters.size),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            OutlinedButton(onClick = { activeSheet = ActiveSheet.ADD_FILTER }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr(R.string.action_add_filter))
                            }
                        }

                        if (activeSoundscape.filters.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                            ) {
                                Text(
                                    text = tr(R.string.empty_filters_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        } else {
                            AdaptiveIndexedCardGrid(
                                items = activeSoundscape.filters,
                                columns = if (isWide) 2 else 1,
                                keySelector = { it.id },
                            ) { idx, flt ->
                                FilterNodeCard(
                                    filter = flt,
                                    canMoveUp = idx > 0,
                                    canMoveDown = idx < activeSoundscape.filters.lastIndex,
                                    onUpdate = { updatedFlt ->
                                        val nextSc = activeSoundscape.copy(
                                            filters = activeSoundscape.filters.map {
                                                if (it.id == updatedFlt.id) updatedFlt else it
                                            },
                                        )
                                        onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                    },
                                    onMoveUp = {
                                        if (idx > 0) {
                                            val mutable = activeSoundscape.filters.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx - 1, item)
                                            onUpdateSceneTopology(
                                                replaceSoundscape(scene, activeSoundscape.copy(filters = mutable)),
                                            )
                                        }
                                    },
                                    onMoveDown = {
                                        if (idx < activeSoundscape.filters.lastIndex) {
                                            val mutable = activeSoundscape.filters.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx + 1, item)
                                            onUpdateSceneTopology(
                                                replaceSoundscape(scene, activeSoundscape.copy(filters = mutable)),
                                            )
                                        }
                                    },
                                    onReset = {
                                        val resetFlt = resetFilterDefaults(flt)
                                        val nextSc = activeSoundscape.copy(
                                            filters = activeSoundscape.filters.map {
                                                if (it.id == flt.id) resetFlt else it
                                            },
                                        )
                                        onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                    },
                                    onDelete = {
                                        val nextSc = activeSoundscape.copy(
                                            filters = activeSoundscape.filters.filterNot { it.id == flt.id },
                                        )
                                        onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                        showUndoableDeletion(flt.name, scene)
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }

        // Touch Lock & Bedtime Dim Overlay
        if (touchLocked || dimMode) {
            TouchLockOverlay(
                dimMode = dimMode,
                presetName = activePreset?.name ?: tr(R.string.app_name),
                isPlaying = state.isPlaying,
                sleepState = sleepState,
                onTogglePlay = onTogglePlay,
                onUnlock = {
                    touchLocked = false
                    dimMode = false
                },
            )
        }
    }

    // Bottom Sheets & Dialogs
    when (activeSheet) {
        ActiveSheet.ADD_SOUND -> if (soundPack != null && activeSoundscape != null) {
            AddSoundBottomSheet(
                soundPack = soundPack,
                onSelectSoundSet = { setDef ->
                    val newTrack = buildTrackFromDefaults(setDef)
                    val nextSc = activeSoundscape.copy(sources = activeSoundscape.sources + newTrack)
                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                    activeSheet = ActiveSheet.NONE
                },
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.ADD_FILTER -> if (activeSoundscape != null) {
            AddFilterBottomSheet(
                onSelectFilter = { flt ->
                    val nextSc = activeSoundscape.copy(filters = activeSoundscape.filters + flt)
                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                    activeSheet = ActiveSheet.NONE
                },
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.SLEEP_TIMER -> {
            SleepTimerBottomSheet(
                sleepState = sleepState,
                customMinutes = state.customSleepMinutes,
                onSelectMinutes = onStartSleepTimer,
                onCancel = onCancelSleepTimer,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.PRESETS -> {
            PresetManagerBottomSheet(
                presets = state.presets,
                activeIndex = state.activePresetIndex,
                currentScene = scene,
                onSelectPreset = onSelectPreset,
                onSaveNew = onSaveNewPreset,
                onOverwriteActive = onOverwritePreset,
                onRenamePreset = onRenamePreset,
                onDeletePreset = onDeletePreset,
                onImportText = onImportPresetText,
                onShowMessage = { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                },
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.SETTINGS -> if (soundPack != null) {
            SettingsBottomSheet(
                state = state,
                soundPack = soundPack,
                onToggleOledBlack = onToggleOledBlack,
                onSelectLanguage = onSelectLanguage,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.NONE -> Unit
    }

    variantPickerTarget?.let { (scId, trackId) ->
        val targetSc = scene.soundscapes.firstOrNull { it.id == scId }
        val targetTrack = targetSc?.sources?.firstOrNull { it.id == trackId }
        val targetSet = targetTrack?.let { soundSetById[it.soundSetId] }
        if (targetSc != null && targetTrack != null && targetSet != null && targetSet.clips.isNotEmpty()) {
            VariantSelectorBottomSheet(
                track = targetTrack,
                soundSet = targetSet,
                onSelectedKeysChanged = { keys ->
                    val updatedTrack = targetTrack.copy(selectedClipKeys = keys)
                    val nextSc = targetSc.copy(
                        sources = targetSc.sources.map {
                            if (it.id == updatedTrack.id) updatedTrack else it
                        },
                    )
                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                },
                onPreviewClip = onPreviewClip,
                onStopPreview = onStopPreview,
                onDismiss = {
                    onStopPreview()
                    variantPickerTarget = null
                },
            )
        } else {
            variantPickerTarget = null
        }
    }

    renamingSoundscape?.let { target ->
        var edited by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingSoundscape = null },
            title = { Text(tr(R.string.action_rename)) },
            text = {
                OutlinedTextField(
                    value = edited,
                    onValueChange = { edited = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = edited.trim()
                    if (clean.isNotEmpty()) {
                        onUpdateSceneParameters(replaceSoundscape(scene, target.copy(name = clean)))
                    }
                    renamingSoundscape = null
                }) {
                    Text(tr(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSoundscape = null }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun <T> AdaptiveCardGrid(
    items: List<T>,
    columns: Int,
    keySelector: (T) -> Any,
    itemContent: @Composable (T) -> Unit,
) {
    if (columns <= 1) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEach { item ->
                key(keySelector(item)) {
                    itemContent(item)
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { item ->
                    key(keySelector(item)) {
                        Box(modifier = Modifier.weight(1f)) {
                            itemContent(item)
                        }
                    }
                }
                if (rowItems.size < columns) {
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> AdaptiveIndexedCardGrid(
    items: List<T>,
    columns: Int,
    keySelector: (T) -> Any,
    itemContent: @Composable (Int, T) -> Unit,
) {
    val indexed = items.mapIndexed { i, v -> i to v }
    AdaptiveCardGrid(
        items = indexed,
        columns = columns,
        keySelector = { (_, value) -> keySelector(value) },
    ) { (idx, value) ->
        itemContent(idx, value)
    }
}

private fun replaceSoundscape(scene: MixerSceneState, updated: SoundscapeState): MixerSceneState =
    scene.copy(
        soundscapes = scene.soundscapes.map { if (it.id == updated.id) updated else it },
    )

private fun buildTrackFromDefaults(
    set: SoundSetDefinition,
    existingId: String = "src_${UUID.randomUUID()}",
): SourceTrackState {
    val d = set.defaults
    return if (set.sourceType == SoundSourceType.INTERVAL) {
        SourceTrackState(
            id = existingId,
            soundSetId = set.id,
            name = set.id,
            isInterval = true,
            active = true,
            volume = d.volume,
            intervalMinSec = d.intervalMinSec ?: 4f,
            intervalMaxSec = d.intervalMaxSec ?: 6f,
            pitchMin = d.pitchMin ?: 0.9f,
            pitchMax = d.pitchMax ?: 1.1f,
            panMin = d.panMin ?: -0.2f,
            panMax = d.panMax ?: 0.2f,
        )
    } else {
        SourceTrackState(
            id = existingId,
            soundSetId = set.id,
            name = set.id,
            isInterval = false,
            active = true,
            volume = d.volume,
            pitch = d.pitch ?: 1f,
        )
    }
}

private fun resetFilterDefaults(filter: FilterNodeState): FilterNodeState = when (filter) {
    is FilterNodeState.Lowpass -> filter.copy(active = true, cutoffHz = 1000f)
    is FilterNodeState.Highpass -> filter.copy(active = true, cutoffHz = 200f)
    is FilterNodeState.StereoWidth -> filter.copy(active = true, width = 1f)
    is FilterNodeState.Delay -> filter.copy(active = true, leftDelayMs = 1f, rightDelayMs = 50f)
    is FilterNodeState.Reverb -> filter.copy(active = true, timeSec = 1f, decayRate = 1f, dryMix = 1f, wetMix = 0.5f)
}
