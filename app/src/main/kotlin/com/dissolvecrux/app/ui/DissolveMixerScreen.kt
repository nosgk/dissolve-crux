package com.dissolvecrux.app.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.AudioTelemetryTracker
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.service.SleepTimerState
import com.dissolvecrux.app.ui.components.CompactStereoMeterStrip
import com.dissolvecrux.app.ui.components.StereoLevelMeterCard
import com.dissolvecrux.app.ui.modules.MasterTransportDock
import com.dissolvecrux.app.ui.modules.SelectedSourceEditor
import com.dissolvecrux.app.ui.modules.SpatialDspRack
import com.dissolvecrux.app.ui.modules.StudioTopBar
import com.dissolvecrux.app.ui.modules.StudioWorkspaceTab
import com.dissolvecrux.app.ui.modules.WaveformPadMatrix
import com.dissolvecrux.app.ui.tabs.PresetsWorkspace
import com.dissolvecrux.app.ui.tabs.SettingsWorkspace
import com.dissolvecrux.app.ui.tabs.SoundLibraryWorkspace
import com.dissolvecrux.app.ui.tabs.SoundscapeLayersBottomSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

private enum class ActiveStudioSheet {
    NONE,
    LAYERS,
    ADD_SOUND,
    ADD_FILTER,
    SLEEP_TIMER,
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
    onToggleFavorite: (String) -> Unit = {},
    onSetStereoBalance: (Boolean, Float, Float) -> Unit = { _, _, _ -> },
    onSetOrientationMode: (StudioOrientationMode) -> Unit = {},
    onPreviewClip: (AudioClipSpec) -> Unit = {},
    onStopPreview: () -> Unit = {},
) {
    val context = LocalAppContext.current
    val palette = StudioTheme.colors
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    var activeTab by remember { mutableStateOf(StudioWorkspaceTab.SPATIAL_STUDIO) }
    var activeSheet by remember { mutableStateOf(ActiveStudioSheet.NONE) }
    var matrixCategory by remember { mutableStateOf(StudioSoundCategory.ACTIVE_SCENE) }
    var portraitMetersExpanded by remember { mutableStateOf(false) }
    var touchLocked by remember { mutableStateOf(false) }
    var dimMode by remember { mutableStateOf(false) }
    var renamingSoundscape by remember { mutableStateOf<SoundscapeState?>(null) }
    var variantPickerTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var previewPulseNonce by remember { mutableIntStateOf(0) }

    val envelopeRevision by WaveformEnvelopeCache.revision.collectAsState()
    val telemetryTracker = remember { AudioTelemetryTracker() }
    var telemetry by remember { mutableStateOf(AudioTelemetrySnapshot.Silent) }
    val studioScrollState = rememberScrollState()

    // Protect bedtime touch lock from accidental system back-swipes, and return secondary tabs to Studio
    BackHandler(enabled = touchLocked || dimMode) { /* Intentionally blocked until 1.2s unlock */ }
    BackHandler(enabled = !touchLocked && !dimMode && activeTab != StudioWorkspaceTab.SPATIAL_STUDIO) {
        activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
    }

    // Battery-aware ~30fps lock-free audio telemetry loop (halted when paused, dimmed, or reduced motion)
    LaunchedEffect(
        serviceConnected,
        state.ready,
        state.isPlaying,
        dimMode,
        reducedMotion,
        previewPulseNonce,
    ) {
        if (!serviceConnected || !state.ready || dimMode || reducedMotion) {
            telemetry = AudioTelemetrySnapshot.Silent
            return@LaunchedEffect
        }
        while (true) {
            val previewActive = runCatching { NativeAudioBridge.nativeIsPreviewActive() }.getOrDefault(false)
            if (state.isPlaying || previewActive) {
                telemetry = telemetryTracker.pollFromNative()
                delay(33.milliseconds)
            } else {
                val decayed = telemetryTracker.decayTowardSilence()
                telemetry = decayed
                if (decayed == AudioTelemetrySnapshot.Silent) break
                delay(40.milliseconds)
            }
        }
    }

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

    fun triggerAuditionClip(clip: AudioClipSpec) {
        previewPulseNonce += 1
        onPreviewClip(clip)
    }

    fun mountSoundSetToActiveLayer(setDef: SoundSetDefinition, switchToStudio: Boolean = false) {
        val sc = activeSoundscape ?: return
        val newTrack = buildTrackFromDefaults(setDef)
        val nextSc = sc.copy(
            sources = sc.sources + newTrack,
            selectedSourceId = newTrack.id,
        )
        onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
        matrixCategory = StudioSoundCategory.ACTIVE_SCENE
        if (switchToStudio) {
            activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
        }
    }

    fun stepLeftTrim(delta: Float) {
        val nextL = (state.leftTrimDb + delta).coerceIn(-24f, 6f)
        onSetStereoBalance(
            state.stereoBalanceLocked,
            nextL,
            if (state.stereoBalanceLocked) nextL else state.rightTrimDb,
        )
    }

    fun stepRightTrim(delta: Float) {
        val nextR = (state.rightTrimDb + delta).coerceIn(-24f, 6f)
        onSetStereoBalance(
            state.stereoBalanceLocked,
            if (state.stereoBalanceLocked) nextR else state.leftTrimDb,
            nextR,
        )
    }

    fun toggleStereoLink() {
        val nextLocked = !state.stereoBalanceLocked
        val synced = if (nextLocked) {
            ((state.leftTrimDb + state.rightTrimDb) * 0.5f).coerceIn(-24f, 6f)
        } else {
            state.leftTrimDb
        }
        onSetStereoBalance(nextLocked, synced, if (nextLocked) synced else state.rightTrimDb)
    }

    fun cycleOrientationMode() {
        val next = when (state.orientationMode) {
            StudioOrientationMode.AUTO -> StudioOrientationMode.LANDSCAPE_CONSOLE
            StudioOrientationMode.LANDSCAPE_CONSOLE -> StudioOrientationMode.PORTRAIT_DECK
            StudioOrientationMode.PORTRAIT_DECK -> StudioOrientationMode.AUTO
        }
        onSetOrientationMode(next)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .then(if (touchLocked || dimMode) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            val isLandscapeConsole = maxWidth >= 700.dp
            LaunchedEffect(isLandscapeConsole) {
                studioScrollState.scrollTo(0)
            }
            val padColumns = when {
                maxWidth >= 840.dp -> 4
                maxWidth >= 620.dp -> 3
                else -> 2
            }
            val libraryColumns = when {
                maxWidth >= 860.dp -> 3
                maxWidth >= 560.dp -> 2
                else -> 1
            }

            Scaffold(
                containerColor = palette.bgCanvas,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    if (serviceConnected && state.ready && soundPack != null) {
                        StudioTopBar(
                            isLandscape = isLandscapeConsole,
                            activeTab = activeTab,
                            isPlaying = state.isPlaying,
                            activeVoices = telemetry.activeVoices,
                            loadingProgress = state.loadingProgress,
                            multiLayerEnabled = scene.multiLayerMixEnabled,
                            onSelectTab = { activeTab = it },
                            onOpenQuickAdd = { activeSheet = ActiveStudioSheet.ADD_SOUND },
                            onToggleMultiLayer = {
                                onUpdateSceneParameters(
                                    scene.copy(
                                        multiLayerMixEnabled = !scene.multiLayerMixEnabled,
                                        selectedSoundscapeId = activeSoundscape?.id,
                                    ),
                                )
                            },
                            onOpenDimMode = {
                                dimMode = true
                                touchLocked = true
                            },
                            onOpenTouchLock = { touchLocked = true },
                            onOpenEngineLayers = { activeSheet = ActiveStudioSheet.LAYERS },
                        )
                    }
                },
                bottomBar = {
                    if (serviceConnected && state.ready && soundPack != null) {
                        MasterTransportDock(
                            isLandscape = isLandscapeConsole,
                            isPlaying = state.isPlaying,
                            playPending = state.playPending,
                            masterVolume = scene.masterVolume,
                            sleepState = sleepState,
                            orientationMode = state.orientationMode,
                            canCyclePresets = state.presets.size > 1,
                            onMasterVolumeChange = onMasterVolumeChange,
                            onTogglePlay = onTogglePlay,
                            onPrevPreset = {
                                if (state.presets.size > 1) {
                                    val prev = (state.activePresetIndex - 1 + state.presets.size) % state.presets.size
                                    onSelectPreset(prev)
                                }
                            },
                            onNextPreset = {
                                if (state.presets.size > 1) {
                                    val next = (state.activePresetIndex + 1) % state.presets.size
                                    onSelectPreset(next)
                                }
                            },
                            onOpenSleepTimer = { activeSheet = ActiveStudioSheet.SLEEP_TIMER },
                            onActivateTouchLock = { touchLocked = true },
                            onOpenLayerDrawer = { activeSheet = ActiveStudioSheet.LAYERS },
                            onCycleOrientationMode = ::cycleOrientationMode,
                        )
                    }
                },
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
                            CircularProgressIndicator(color = palette.goldPrimary)
                            Text(
                                text = if (prog != null && prog.second > 0) {
                                    tr(R.string.service_decoding_progress, prog.first, prog.second)
                                } else {
                                    tr(R.string.service_connecting)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                            )
                        }
                    }
                    return@Scaffold
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    when (activeTab) {
                        StudioWorkspaceTab.SPATIAL_STUDIO -> {
                            if (activeSoundscape != null) {
                                val selectedTrack = activeSoundscape.resolvedSelectedSource()
                                val selectedTrackSet = selectedTrack?.let { soundSetById[it.soundSetId] }
                                val selectedTrackEffMuted = selectedTrack?.let {
                                    effectiveMutes.sourceMuted[it.id] == true
                                } ?: false

                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(studioScrollState)
                                        .padding(
                                            horizontal = 10.dp,
                                            vertical = 6.dp,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // ROW 1: Dual L/R Output Monitors + 3D Spatial DSP Rack (precision equal-height)
                                    if (isLandscapeConsole) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Max),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            StereoLevelMeterCard(
                                                isLeftChannel = true,
                                                meterBars = telemetry.meterBarsL,
                                                peakHoldAmp = telemetry.peakHoldL,
                                                trimDb = state.leftTrimDb,
                                                stereoLocked = state.stereoBalanceLocked,
                                                onToggleStereoLock = ::toggleStereoLink,
                                                onStepTrimDb = ::stepLeftTrim,
                                                onResetTrimDb = {
                                                    onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                                },
                                                modifier = Modifier
                                                    .weight(2.45f)
                                                    .fillMaxHeight(),
                                            )

                                            SpatialDspRack(
                                                soundscape = activeSoundscape,
                                                telemetry = telemetry,
                                                isPlaying = state.isPlaying,
                                                reducedMotion = reducedMotion,
                                                isLandscape = true,
                                                onSelectFilter = { fltId ->
                                                    onUpdateSceneParameters(
                                                        replaceSoundscape(
                                                            scene,
                                                            activeSoundscape.copy(selectedFilterId = fltId),
                                                        ),
                                                    )
                                                },
                                                onUpdateFilter = { updatedFlt ->
                                                    val nextSc = activeSoundscape.copy(
                                                        filters = activeSoundscape.filters.map {
                                                            if (it.id == updatedFlt.id) updatedFlt else it
                                                        },
                                                    )
                                                    onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                                },
                                                onMoveFilter = { fromIdx, toIdx ->
                                                    val mutable = activeSoundscape.filters.toMutableList()
                                                    if (fromIdx in mutable.indices && toIdx in mutable.indices) {
                                                        val item = mutable.removeAt(fromIdx)
                                                        mutable.add(toIdx, item)
                                                        onUpdateSceneTopology(
                                                            replaceSoundscape(
                                                                scene,
                                                                activeSoundscape.copy(filters = mutable),
                                                            ),
                                                        )
                                                    }
                                                },
                                                onResetFilter = { flt ->
                                                    val resetFlt = resetFilterDefaults(flt)
                                                    val nextSc = activeSoundscape.copy(
                                                        filters = activeSoundscape.filters.map {
                                                            if (it.id == flt.id) resetFlt else it
                                                        },
                                                    )
                                                    onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                                },
                                                onDeleteFilter = { flt ->
                                                    val nextList = activeSoundscape.filters.filterNot { it.id == flt.id }
                                                    val nextSc = activeSoundscape.copy(
                                                        filters = nextList,
                                                        selectedFilterId = nextList.firstOrNull()?.id,
                                                    )
                                                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                                    showUndoableDeletion(flt.name, scene)
                                                },
                                                onQuickAddReverb = {
                                                    val rev = FilterNodeState.Reverb()
                                                    val nextSc = activeSoundscape.copy(
                                                        filters = activeSoundscape.filters + rev,
                                                        selectedFilterId = rev.id,
                                                    )
                                                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                                },
                                                onOpenAddFilterSheet = {
                                                    activeSheet = ActiveStudioSheet.ADD_FILTER
                                                },
                                                modifier = Modifier
                                                    .weight(5.1f)
                                                    .fillMaxHeight(),
                                            )

                                            StereoLevelMeterCard(
                                                isLeftChannel = false,
                                                meterBars = telemetry.meterBarsR,
                                                peakHoldAmp = telemetry.peakHoldR,
                                                trimDb = state.rightTrimDb,
                                                stereoLocked = state.stereoBalanceLocked,
                                                onToggleStereoLock = ::toggleStereoLink,
                                                onStepTrimDb = ::stepRightTrim,
                                                onResetTrimDb = {
                                                    onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                                },
                                                modifier = Modifier
                                                    .weight(2.45f)
                                                    .fillMaxHeight(),
                                            )
                                        }
                                    } else {
                                        // Portrait Stack: Compact Expandable Dual Meter + 3D Spatial Rack
                                        CompactStereoMeterStrip(
                                            telemetry = telemetry,
                                            stereoLocked = state.stereoBalanceLocked,
                                            leftTrimDb = state.leftTrimDb,
                                            rightTrimDb = state.rightTrimDb,
                                            expanded = portraitMetersExpanded,
                                            onToggleExpanded = { portraitMetersExpanded = !portraitMetersExpanded },
                                            onToggleStereoLock = ::toggleStereoLink,
                                            onAdjustLeftDb = ::stepLeftTrim,
                                            onAdjustRightDb = ::stepRightTrim,
                                            onResetBothDb = {
                                                onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                            },
                                        )

                                        SpatialDspRack(
                                            soundscape = activeSoundscape,
                                            telemetry = telemetry,
                                            isPlaying = state.isPlaying,
                                            reducedMotion = reducedMotion,
                                            isLandscape = false,
                                            onSelectFilter = { fltId ->
                                                onUpdateSceneParameters(
                                                    replaceSoundscape(
                                                        scene,
                                                        activeSoundscape.copy(selectedFilterId = fltId),
                                                    ),
                                                )
                                            },
                                            onUpdateFilter = { updatedFlt ->
                                                val nextSc = activeSoundscape.copy(
                                                    filters = activeSoundscape.filters.map {
                                                        if (it.id == updatedFlt.id) updatedFlt else it
                                                    },
                                                )
                                                onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                            },
                                            onMoveFilter = { fromIdx, toIdx ->
                                                val mutable = activeSoundscape.filters.toMutableList()
                                                if (fromIdx in mutable.indices && toIdx in mutable.indices) {
                                                    val item = mutable.removeAt(fromIdx)
                                                    mutable.add(toIdx, item)
                                                    onUpdateSceneTopology(
                                                        replaceSoundscape(
                                                            scene,
                                                            activeSoundscape.copy(filters = mutable),
                                                        ),
                                                    )
                                                }
                                            },
                                            onResetFilter = { flt ->
                                                val resetFlt = resetFilterDefaults(flt)
                                                val nextSc = activeSoundscape.copy(
                                                    filters = activeSoundscape.filters.map {
                                                        if (it.id == flt.id) resetFlt else it
                                                    },
                                                )
                                                onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                            },
                                            onDeleteFilter = { flt ->
                                                val nextList = activeSoundscape.filters.filterNot { it.id == flt.id }
                                                val nextSc = activeSoundscape.copy(
                                                    filters = nextList,
                                                    selectedFilterId = nextList.firstOrNull()?.id,
                                                )
                                                onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                                showUndoableDeletion(flt.name, scene)
                                            },
                                            onQuickAddReverb = {
                                                val rev = FilterNodeState.Reverb()
                                                val nextSc = activeSoundscape.copy(
                                                    filters = activeSoundscape.filters + rev,
                                                    selectedFilterId = rev.id,
                                                )
                                                onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                            },
                                            onOpenAddFilterSheet = {
                                                activeSheet = ActiveStudioSheet.ADD_FILTER
                                            },
                                        )
                                    }

                                    // ROW 2: Selected Source Editor ("音源细控区")
                                    SelectedSourceEditor(
                                        soundscape = activeSoundscape,
                                        track = selectedTrack,
                                        soundSet = selectedTrackSet,
                                        effectivelyMuted = selectedTrackEffMuted,
                                        envelopeRevision = envelopeRevision,
                                        isLandscape = isLandscapeConsole,
                                        onUpdateTrack = { updatedTrack ->
                                            val nextSc = activeSoundscape.copy(
                                                sources = activeSoundscape.sources.map {
                                                    if (it.id == updatedTrack.id) updatedTrack else it
                                                },
                                            )
                                            onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                        },
                                        onUpdateLayerVolume = { nextVol ->
                                            onUpdateSceneParameters(
                                                replaceSoundscape(scene, activeSoundscape.copy(volume = nextVol)),
                                            )
                                        },
                                        onOpenVariants = {
                                            if (selectedTrack != null) {
                                                variantPickerTarget = activeSoundscape.id to selectedTrack.id
                                            }
                                        },
                                        onAuditionTrack = {
                                            if (selectedTrack != null && selectedTrackSet != null) {
                                                val activeKeys = selectedTrack.resolveActiveClipKeys(selectedTrackSet)
                                                val keyToPlay = activeKeys.firstOrNull()
                                                val clip = selectedTrackSet.clips.firstOrNull { it.key == keyToPlay }
                                                    ?: selectedTrackSet.clips.firstOrNull()
                                                if (clip != null) triggerAuditionClip(clip)
                                            }
                                        },
                                        onResetTrack = {
                                            if (selectedTrack != null && selectedTrackSet != null) {
                                                val resetTrack = buildTrackFromDefaults(
                                                    selectedTrackSet,
                                                    existingId = selectedTrack.id,
                                                )
                                                val nextSc = activeSoundscape.copy(
                                                    sources = activeSoundscape.sources.map {
                                                        if (it.id == selectedTrack.id) resetTrack else it
                                                    },
                                                )
                                                onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                            }
                                        },
                                        onDeleteTrack = {
                                            if (selectedTrack != null) {
                                                val nextList = activeSoundscape.sources.filterNot {
                                                    it.id == selectedTrack.id
                                                }
                                                val nextSc = activeSoundscape.copy(
                                                    sources = nextList,
                                                    selectedSourceId = nextList.firstOrNull()?.id,
                                                )
                                                onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                                showUndoableDeletion(
                                                    selectedTrackSet?.nameZh ?: selectedTrack.name,
                                                    scene,
                                                )
                                            }
                                        },
                                        onOpenAddSound = { activeSheet = ActiveStudioSheet.ADD_SOUND },
                                    )

                                    // ROW 3: Waveform Pad Matrix ("波形来源" + Category Filter + Glowing Pad Grid)
                                    WaveformPadMatrix(
                                        soundscape = activeSoundscape,
                                        soundscapeIndex = safeScIdx,
                                        effectiveMutes = effectiveMutes,
                                        soundPack = soundPack,
                                        soundSetById = soundSetById,
                                        selectedCategory = matrixCategory,
                                        favoriteSoundSetIds = state.favoriteSoundSetIds,
                                        envelopeRevision = envelopeRevision,
                                        columns = padColumns,
                                        onSelectCategory = { matrixCategory = it },
                                        onOpenLayerDrawer = { activeSheet = ActiveStudioSheet.LAYERS },
                                        onSelectTrack = { trackId ->
                                            onUpdateSceneParameters(
                                                replaceSoundscape(
                                                    scene,
                                                    activeSoundscape.copy(selectedSourceId = trackId),
                                                ),
                                            )
                                        },
                                        onToggleTrackActive = { track ->
                                            val updated = track.copy(active = !track.active)
                                            val nextSc = activeSoundscape.copy(
                                                sources = activeSoundscape.sources.map {
                                                    if (it.id == updated.id) updated else it
                                                },
                                            )
                                            onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                        },
                                        onOpenTrackVariants = { track ->
                                            variantPickerTarget = activeSoundscape.id to track.id
                                        },
                                        onMountSoundSet = { setDef ->
                                            mountSoundSetToActiveLayer(setDef, switchToStudio = false)
                                        },
                                        onPreviewClip = ::triggerAuditionClip,
                                        onToggleFavorite = onToggleFavorite,
                                        onOpenFullLibrary = { activeTab = StudioWorkspaceTab.SOUND_LIBRARY },
                                    )

                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }

                        StudioWorkspaceTab.SOUND_LIBRARY -> {
                            SoundLibraryWorkspace(
                                soundPack = soundPack,
                                activeSoundscape = activeSoundscape,
                                favoriteSoundSetIds = state.favoriteSoundSetIds,
                                envelopeRevision = envelopeRevision,
                                columns = libraryColumns,
                                onMountSoundSet = { setDef ->
                                    mountSoundSetToActiveLayer(setDef, switchToStudio = true)
                                },
                                onPreviewClip = ::triggerAuditionClip,
                                onStopPreview = onStopPreview,
                                onToggleFavorite = onToggleFavorite,
                            )
                        }

                        StudioWorkspaceTab.PRESETS -> {
                            PresetsWorkspace(
                                presets = state.presets,
                                activeIndex = state.activePresetIndex,
                                currentScene = scene,
                                isLandscape = isLandscapeConsole,
                                onSelectPreset = { idx ->
                                    onSelectPreset(idx)
                                    activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
                                },
                                onSaveNew = onSaveNewPreset,
                                onOverwriteActive = onOverwritePreset,
                                onRenamePreset = onRenamePreset,
                                onDeletePreset = onDeletePreset,
                                onImportText = onImportPresetText,
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                            )
                        }

                        StudioWorkspaceTab.SETTINGS -> {
                            SettingsWorkspace(
                                state = state,
                                soundPack = soundPack,
                                activeVoicesLive = telemetry.activeVoices,
                                onToggleOledBlack = onToggleOledBlack,
                                onSelectLanguage = onSelectLanguage,
                                onSelectOrientationMode = onSetOrientationMode,
                                onSetStereoBalance = onSetStereoBalance,
                            )
                        }
                    }
                }
            }
        }

        // Touch Lock & Bedtime Ultra-Dim Pure Black Overlay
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
        ActiveStudioSheet.LAYERS -> {
            SoundscapeLayersBottomSheet(
                scene = scene,
                effectiveMutes = effectiveMutes,
                onSelectSoundscape = { scId ->
                    onUpdateSceneParameters(scene.copy(selectedSoundscapeId = scId))
                },
                onToggleMultiLayer = { multi ->
                    onUpdateSceneParameters(
                        scene.copy(
                            multiLayerMixEnabled = multi,
                            selectedSoundscapeId = activeSoundscape?.id,
                        ),
                    )
                },
                onAddSoundscape = {
                    val newIndex = soundscapes.size + 1
                    val newLayer = SoundscapeState(
                        id = "sc_${UUID.randomUUID()}",
                        name = context.getString(R.string.soundscape_prefix, newIndex),
                    )
                    onUpdateSceneTopology(
                        scene.copy(
                            soundscapes = soundscapes + newLayer,
                            selectedSoundscapeId = newLayer.id,
                        ),
                    )
                },
                onUpdateSoundscape = { updatedSc ->
                    onUpdateSceneParameters(replaceSoundscape(scene, updatedSc))
                },
                onRenameSoundscape = { target ->
                    renamingSoundscape = target
                },
                onDeleteSoundscape = { target ->
                    if (soundscapes.size > 1) {
                        val nextList = soundscapes.filterNot { it.id == target.id }
                        val nextSelected = nextList.getOrNull(safeScIdx.coerceAtMost(nextList.lastIndex))?.id
                        onUpdateSceneTopology(
                            scene.copy(
                                soundscapes = nextList,
                                selectedSoundscapeId = nextSelected,
                            ),
                        )
                        showUndoableDeletion(target.name, scene)
                    }
                },
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.ADD_SOUND -> if (soundPack != null && activeSoundscape != null) {
            AddSoundBottomSheet(
                soundPack = soundPack,
                onSelectSoundSet = { setDef ->
                    mountSoundSetToActiveLayer(setDef, switchToStudio = false)
                    activeSheet = ActiveStudioSheet.NONE
                },
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.ADD_FILTER -> if (activeSoundscape != null) {
            AddFilterBottomSheet(
                onSelectFilter = { flt ->
                    val nextSc = activeSoundscape.copy(
                        filters = activeSoundscape.filters + flt,
                        selectedFilterId = flt.id,
                    )
                    onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                    activeSheet = ActiveStudioSheet.NONE
                },
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.SLEEP_TIMER -> {
            SleepTimerBottomSheet(
                sleepState = sleepState,
                customMinutes = state.customSleepMinutes,
                onSelectMinutes = onStartSleepTimer,
                onCancel = onCancelSleepTimer,
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.NONE -> Unit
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
                onPreviewClip = ::triggerAuditionClip,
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
