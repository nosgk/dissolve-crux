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
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioDecodeCache
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.AudioTelemetryTracker
import com.dissolvecrux.app.audio.DecodePrecacheResult
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.GeneratedAudioFormat
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.audio.resetToDefaults
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.RandomizerConfig
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.service.SleepTimerState
import com.dissolvecrux.app.ui.components.CompactStereoMeterStrip
import com.dissolvecrux.app.ui.components.LightweightStereoTrimStrip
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
    RANDOMIZER,
    GENERATE_AUDIO,
}

private sealed interface PendingPresetLeaveAction {
    data class SwitchPreset(val targetIndex: Int, val switchToStudio: Boolean) : PendingPresetLeaveAction
    data object ExitApp : PendingPresetLeaveAction
    data class ImportPreset(val rawText: String, val callback: (Result<SavedPreset>) -> Unit) : PendingPresetLeaveAction
    data class RandomizeAndSavePreset(val config: RandomizerConfig) : PendingPresetLeaveAction
}

private data class FolderSheetTarget(
    val soundSetId: String,
    val soundscapeId: String? = null,
    val trackId: String? = null,
)

@Composable
fun DissolveMixerScreen(
    serviceConnected: Boolean,
    state: PlaybackServiceState,
    sleepState: SleepTimerState,
    soundPack: SoundPack?,
    allMaterialsPool: List<AudioClipSpec> = emptyList(),
    onTogglePlay: () -> Unit,
    onSelectPreset: (Int) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onUpdateSceneTopology: (MixerSceneState) -> Unit,
    onUpdateSceneParameters: (MixerSceneState) -> Unit,
    onSaveNewPreset: (String) -> Unit,
    onOverwritePreset: () -> Unit,
    onDiscardUnsavedPresetChanges: () -> Unit = {},
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportPresetText: (String, (Result<SavedPreset>) -> Unit) -> Unit,
    onStartSleepTimer: (Int, Boolean) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onToggleOledBlack: (Boolean) -> Unit,
    onToggleLightweightMode: (Boolean) -> Unit = {},
    onSetTelemetryEnabled: (Boolean) -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onBatchSetFavorites: (Set<String>, Boolean) -> Unit = { _, _ -> },
    onSetStereoBalance: (Boolean, Float, Float) -> Unit = { _, _, _ -> },
    onSetOrientationMode: (StudioOrientationMode) -> Unit = {},
    onSetRandomAlgorithm: (RandomAlgorithmMode) -> Unit = {},
    onToggleNativePitch: (Boolean) -> Unit = {},
    onSelectEndoscopyViewMode: (EndoscopyVisualizerMode) -> Unit = {},
    onRefreshDecodeCacheStats: () -> Unit = {},
    onStartDecodePrecache: ((DecodePrecacheResult) -> Unit) -> Unit = {},
    onCancelDecodePrecache: () -> Unit = {},
    onClearDecodeCache: ((Long) -> Unit) -> Unit = {},
    onPreviewClip: (AudioClipSpec) -> Unit = {},
    onStopPreview: () -> Unit = {},
    onCreateFolder: (String, StudioSoundCategory, SoundSourceType) -> String = { _, _, _ -> "" },
    onRenameFolder: (String, String) -> Unit = { _, _ -> },
    onChangeFolderCategory: (String, StudioSoundCategory) -> Unit = { _, _ -> },
    onDeleteCustomFolder: (String) -> Unit = {},
    onRenameMaterial: (String, String) -> Unit = { _, _ -> },
    onLinkMaterialsToFolder: (String, List<String>) -> Unit = { _, _ -> },
    onUnlinkMaterialFromFolder: (String, String) -> Unit = { _, _ -> },
    onRequestImportAudio: (String?) -> Unit = {},
    onUpdateRandomizerConfig: (RandomizerConfig) -> Unit = {},
    onRandomizeActiveSoundscape: (RandomizerConfig) -> Unit = {},
    onRandomizePreset: (RandomizerConfig, Boolean) -> SavedPreset? = { _, _ -> null },
    onStartGenerateAsmrAudio: (
        presetName: String,
        targetScene: MixerSceneState,
        durationSec: Int,
        format: GeneratedAudioFormat,
        customFileName: String?,
    ) -> Unit = { _, _, _, _, _ -> },
    onCancelGenerateAsmrAudio: () -> Unit = {},
    onResetAudioGenerationStatus: () -> Unit = {},
    onExitApp: () -> Unit = {},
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
    var folderSheetTarget by remember { mutableStateOf<FolderSheetTarget?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var previewPulseNonce by remember { mutableIntStateOf(0) }
    var generateAudioInitialPresetId by remember { mutableStateOf<String?>(null) }
    var pendingLeaveAction by remember { mutableStateOf<PendingPresetLeaveAction?>(null) }
    var showSaveAsNewDialog by remember { mutableStateOf(false) }
    var pendingAfterSaveAsNew by remember { mutableStateOf<PendingPresetLeaveAction?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppForeground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isAppForeground = true
                Lifecycle.Event.ON_STOP -> isAppForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val envelopeRevision by WaveformEnvelopeCache.revision.collectAsState()
    val telemetryTracker = remember { AudioTelemetryTracker() }
    // Kept as a State object (NEVER read .value in DissolveMixerScreen body) so leaf Canvas visualizers
    // draw live telemetry with ZERO high-frequency recomposition of the entire mixer UI!
    val telemetryState = remember { mutableStateOf(AudioTelemetrySnapshot.Silent) }
    val studioScrollState = rememberScrollState()

    val hasUnsavedChanges = state.hasUnsavedPresetChanges

    BackHandler(enabled = touchLocked || dimMode) { /* Intentionally blocked until 1.2s unlock */ }
    BackHandler(enabled = !touchLocked && !dimMode && activeTab != StudioWorkspaceTab.SPATIAL_STUDIO) {
        activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
    }
    BackHandler(
        enabled = !touchLocked && !dimMode &&
            activeTab == StudioWorkspaceTab.SPATIAL_STUDIO &&
            hasUnsavedChanges &&
            pendingLeaveAction == null &&
            !showSaveAsNewDialog,
    ) {
        pendingLeaveAction = PendingPresetLeaveAction.ExitApp
    }

    val shouldPollTelemetry = isAppForeground &&
        serviceConnected &&
        state.ready &&
        !state.lightweightMode &&
        !dimMode &&
        !reducedMotion &&
        activeTab == StudioWorkspaceTab.SPATIAL_STUDIO

    LaunchedEffect(shouldPollTelemetry, serviceConnected) {
        if (serviceConnected) {
            onSetTelemetryEnabled(shouldPollTelemetry)
        }
    }

    LaunchedEffect(
        shouldPollTelemetry,
        state.isPlaying,
        previewPulseNonce,
    ) {
        if (!shouldPollTelemetry) {
            telemetryState.value = AudioTelemetrySnapshot.Silent
            return@LaunchedEffect
        }
        while (true) {
            val previewActive = runCatching { NativeAudioBridge.nativeIsPreviewActive() }.getOrDefault(false)
            if (state.isPlaying || previewActive) {
                telemetryState.value = telemetryTracker.pollFromNative()
                delay(50.milliseconds) // 20 FPS telemetry saves CPU/battery vs 30 FPS
            } else {
                val decayed = telemetryTracker.decayTowardSilence()
                telemetryState.value = decayed
                if (decayed == AudioTelemetrySnapshot.Silent) break
                delay(55.milliseconds)
            }
        }
    }

    val soundSetById = remember(soundPack, state.libraryRevision) {
        soundPack?.soundSets?.associateBy { it.id }.orEmpty()
    }
    val scene = state.scene
    val soundscapes = scene.soundscapes
    val safeScIdx = scene.resolvedSelectedIndex()
    val activeSoundscape = scene.resolvedSelectedSoundscape()
    val effectiveMutes = remember(scene) { SceneMixCalculator.computeEffectiveMutes(scene) }
    val activePreset = state.presets.getOrNull(state.activePresetIndex)

    fun executeLeaveAction(action: PendingPresetLeaveAction, discardBeforeExit: Boolean) {
        when (action) {
            is PendingPresetLeaveAction.SwitchPreset -> {
                onSelectPreset(action.targetIndex)
                if (action.switchToStudio) {
                    activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
                }
            }
            PendingPresetLeaveAction.ExitApp -> {
                if (discardBeforeExit) {
                    onDiscardUnsavedPresetChanges()
                }
                onExitApp()
            }
            is PendingPresetLeaveAction.ImportPreset -> {
                onImportPresetText(action.rawText, action.callback)
            }
            is PendingPresetLeaveAction.RandomizeAndSavePreset -> {
                val created = onRandomizePreset(action.config, true)
                activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
                scope.launch {
                    val msg = if (created != null) {
                        context.getString(R.string.randomizer_saved_preset, created.name)
                    } else {
                        context.getString(R.string.randomizer_applied_soundscape)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    fun requestPresetLeaveAction(action: PendingPresetLeaveAction) {
        if (action is PendingPresetLeaveAction.SwitchPreset && action.targetIndex == state.activePresetIndex) {
            if (action.switchToStudio) activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
            return
        }
        if (hasUnsavedChanges) {
            pendingLeaveAction = action
        } else {
            executeLeaveAction(action, discardBeforeExit = false)
        }
    }

    fun handleSaveCurrentPreset(afterSaveAction: PendingPresetLeaveAction? = null) {
        val current = activePreset ?: return
        if (!current.isBuiltIn) {
            onOverwritePreset()
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.preset_saved_msg, current.name))
            }
            if (afterSaveAction != null) {
                executeLeaveAction(afterSaveAction, discardBeforeExit = false)
            }
        } else {
            pendingAfterSaveAsNew = afterSaveAction
            showSaveAsNewDialog = true
        }
    }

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

    fun batchMountSoundSetsToActiveLayer(sets: List<SoundSetDefinition>, switchToStudio: Boolean = false) {
        val sc = activeSoundscape ?: return
        if (sets.isEmpty()) return
        val newTracks = sets.map { buildTrackFromDefaults(it) }
        val nextSc = sc.copy(
            sources = sc.sources + newTracks,
            selectedSourceId = newTracks.last().id,
        )
        onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
        matrixCategory = StudioSoundCategory.ACTIVE_SCENE
        if (switchToStudio) {
            activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
        }
    }

    // Unbounded Left / Right output gain helpers
    fun setLeftTrimExact(nextL: Float) {
        onSetStereoBalance(
            state.stereoBalanceLocked,
            nextL,
            if (state.stereoBalanceLocked) nextL else state.rightTrimDb,
        )
    }

    fun setRightTrimExact(nextR: Float) {
        onSetStereoBalance(
            state.stereoBalanceLocked,
            if (state.stereoBalanceLocked) nextR else state.leftTrimDb,
            nextR,
        )
    }

    fun stepLeftTrim(delta: Float) = setLeftTrimExact(state.leftTrimDb + delta)

    fun stepRightTrim(delta: Float) = setRightTrimExact(state.rightTrimDb + delta)

    fun toggleStereoLink() {
        val nextLocked = !state.stereoBalanceLocked
        val synced = if (nextLocked) {
            (state.leftTrimDb + state.rightTrimDb) * 0.5f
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
                            telemetryState = telemetryState,
                            loadingProgress = state.loadingProgress,
                            multiLayerEnabled = scene.multiLayerMixEnabled,
                            lightweightMode = state.lightweightMode,
                            hasUnsavedChanges = hasUnsavedChanges,
                            onSavePresetChanges = { handleSaveCurrentPreset() },
                            onSelectTab = { activeTab = it },
                            onOpenQuickAdd = { activeSheet = ActiveStudioSheet.ADD_SOUND },
                            onOpenRandomizer = { activeSheet = ActiveStudioSheet.RANDOMIZER },
                            onOpenGenerateAudio = {
                                generateAudioInitialPresetId = null
                                activeSheet = ActiveStudioSheet.GENERATE_AUDIO
                            },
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
                                    requestPresetLeaveAction(
                                        PendingPresetLeaveAction.SwitchPreset(prev, switchToStudio = false),
                                    )
                                }
                            },
                            onNextPreset = {
                                if (state.presets.size > 1) {
                                    val next = (state.activePresetIndex + 1) % state.presets.size
                                    requestPresetLeaveAction(
                                        PendingPresetLeaveAction.SwitchPreset(next, switchToStudio = false),
                                    )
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
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // ROW 1: Dual Unbounded L/R Output Monitors + 3D Spatial ASMR DSP Rack
                                    if (state.lightweightMode) {
                                        LightweightStereoTrimStrip(
                                            stereoLocked = state.stereoBalanceLocked,
                                            leftTrimDb = state.leftTrimDb,
                                            rightTrimDb = state.rightTrimDb,
                                            onToggleStereoLock = ::toggleStereoLink,
                                            onAdjustLeftDb = ::stepLeftTrim,
                                            onAdjustRightDb = ::stepRightTrim,
                                            onSetLeftDb = ::setLeftTrimExact,
                                            onSetRightDb = ::setRightTrimExact,
                                            onResetBothDb = {
                                                onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                            },
                                        )

                                        SpatialDspRack(
                                            soundscape = activeSoundscape,
                                            telemetryState = telemetryState,
                                            isPlaying = state.isPlaying,
                                            reducedMotion = reducedMotion,
                                            isLandscape = isLandscapeConsole,
                                            lightweightMode = true,
                                            endoscopyViewMode = state.endoscopyViewMode,
                                            onSelectEndoscopyViewMode = onSelectEndoscopyViewMode,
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
                                                val resetFlt = flt.resetToDefaults()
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
                                    } else if (isLandscapeConsole) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Max),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            StereoLevelMeterCard(
                                                isLeftChannel = true,
                                                telemetryState = telemetryState,
                                                trimDb = state.leftTrimDb,
                                                stereoLocked = state.stereoBalanceLocked,
                                                onToggleStereoLock = ::toggleStereoLink,
                                                onStepTrimDb = ::stepLeftTrim,
                                                onSetTrimDb = ::setLeftTrimExact,
                                                onResetTrimDb = {
                                                    onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                                },
                                                meterHeight = 148.dp,
                                                modifier = Modifier
                                                    .weight(2.45f)
                                                    .fillMaxHeight(),
                                            )

                                            SpatialDspRack(
                                                soundscape = activeSoundscape,
                                                telemetryState = telemetryState,
                                                isPlaying = state.isPlaying,
                                                reducedMotion = reducedMotion,
                                                isLandscape = true,
                                                lightweightMode = false,
                                                endoscopyViewMode = state.endoscopyViewMode,
                                                onSelectEndoscopyViewMode = onSelectEndoscopyViewMode,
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
                                                    val resetFlt = flt.resetToDefaults()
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
                                                telemetryState = telemetryState,
                                                trimDb = state.rightTrimDb,
                                                stereoLocked = state.stereoBalanceLocked,
                                                onToggleStereoLock = ::toggleStereoLink,
                                                onStepTrimDb = ::stepRightTrim,
                                                onSetTrimDb = ::setRightTrimExact,
                                                onResetTrimDb = {
                                                    onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                                },
                                                meterHeight = 148.dp,
                                                modifier = Modifier
                                                    .weight(2.45f)
                                                    .fillMaxHeight(),
                                            )
                                        }
                                    } else {
                                        CompactStereoMeterStrip(
                                            telemetryState = telemetryState,
                                            stereoLocked = state.stereoBalanceLocked,
                                            leftTrimDb = state.leftTrimDb,
                                            rightTrimDb = state.rightTrimDb,
                                            expanded = portraitMetersExpanded,
                                            onToggleExpanded = { portraitMetersExpanded = !portraitMetersExpanded },
                                            onToggleStereoLock = ::toggleStereoLink,
                                            onAdjustLeftDb = ::stepLeftTrim,
                                            onAdjustRightDb = ::stepRightTrim,
                                            onSetLeftDb = ::setLeftTrimExact,
                                            onSetRightDb = ::setRightTrimExact,
                                            onResetBothDb = {
                                                onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f)
                                            },
                                        )

                                        SpatialDspRack(
                                            soundscape = activeSoundscape,
                                            telemetryState = telemetryState,
                                            isPlaying = state.isPlaying,
                                            reducedMotion = reducedMotion,
                                            isLandscape = false,
                                            lightweightMode = false,
                                            endoscopyViewMode = state.endoscopyViewMode,
                                            onSelectEndoscopyViewMode = onSelectEndoscopyViewMode,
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
                                                val resetFlt = flt.resetToDefaults()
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

                                    // ROW 2: Selected Source Editor ("音源细控区" — ALL controls for EVERY source)
                                    SelectedSourceEditor(
                                        soundscape = activeSoundscape,
                                        track = selectedTrack,
                                        soundSet = selectedTrackSet,
                                        effectivelyMuted = selectedTrackEffMuted,
                                        envelopeRevision = envelopeRevision,
                                        isLandscape = isLandscapeConsole,
                                        nativePitchEnabled = state.nativePitchEnabled,
                                        lightweightMode = state.lightweightMode,
                                        onUpdateTrack = { updatedTrack ->
                                            val nextSc = activeSoundscape.copy(
                                                sources = activeSoundscape.sources.map {
                                                    if (it.id == updatedTrack.id) updatedTrack else it
                                                },
                                            )
                                            onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                        },
                                        onTogglePlaybackMode = { track ->
                                            val toggled = track.copy(isInterval = !track.isInterval)
                                            val nextSc = activeSoundscape.copy(
                                                sources = activeSoundscape.sources.map {
                                                    if (it.id == toggled.id) toggled else it
                                                },
                                            )
                                            onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                        },
                                        onUpdateLayerVolume = { nextVol ->
                                            onUpdateSceneParameters(
                                                replaceSoundscape(scene, activeSoundscape.copy(volume = nextVol)),
                                            )
                                        },
                                        onOpenMaterials = {
                                            if (selectedTrack != null) {
                                                folderSheetTarget = FolderSheetTarget(
                                                    soundSetId = selectedTrack.soundSetId,
                                                    soundscapeId = activeSoundscape.id,
                                                    trackId = selectedTrack.id,
                                                )
                                            }
                                        },
                                        onAuditionTrack = {
                                            if (selectedTrack != null && selectedTrackSet != null) {
                                                val activeKeySet = selectedTrack.resolveActiveClipKeys(selectedTrackSet).toHashSet()
                                                val activeClips = selectedTrackSet.clips.filter { it.key in activeKeySet }
                                                    .ifEmpty { selectedTrackSet.clips }
                                                val clip = SoundscapeRandomizer.pickAuditionClip(
                                                    trackKey = selectedTrack.id,
                                                    clips = activeClips,
                                                    mode = state.randomAlgorithm,
                                                )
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
                                                onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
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

                                    // ROW 3: Waveform Pad Matrix (Active materials count + Long-press batch ops)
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
                                        randomAlgorithm = state.randomAlgorithm,
                                        lightweightMode = state.lightweightMode,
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
                                        onOpenTrackMaterials = { track ->
                                            folderSheetTarget = FolderSheetTarget(
                                                soundSetId = track.soundSetId,
                                                soundscapeId = activeSoundscape.id,
                                                trackId = track.id,
                                            )
                                        },
                                        onBatchSetTracksActive = { ids, active ->
                                            val nextSc = activeSoundscape.copy(
                                                sources = activeSoundscape.sources.map { src ->
                                                    if (src.id in ids) src.copy(active = active) else src
                                                },
                                            )
                                            onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                                        },
                                        onBatchRemoveTracks = { ids ->
                                            val nextList = activeSoundscape.sources.filterNot { it.id in ids }
                                            val nextSc = activeSoundscape.copy(
                                                sources = nextList,
                                                selectedSourceId = nextList.firstOrNull()?.id,
                                            )
                                            onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                                            showUndoableDeletion("${ids.size}", scene)
                                        },
                                        onBatchSetFavorites = onBatchSetFavorites,
                                        onBatchMountSoundSets = { sets ->
                                            batchMountSoundSetsToActiveLayer(sets, switchToStudio = false)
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
                                randomAlgorithm = state.randomAlgorithm,
                                lightweightMode = state.lightweightMode,
                                onMountSoundSet = { setDef ->
                                    mountSoundSetToActiveLayer(setDef, switchToStudio = true)
                                },
                                onBatchMountSoundSets = { sets ->
                                    batchMountSoundSetsToActiveLayer(sets, switchToStudio = true)
                                },
                                onOpenFolderMaterials = { setDef ->
                                    folderSheetTarget = FolderSheetTarget(soundSetId = setDef.id)
                                },
                                onCreateNewFolder = { showCreateFolderDialog = true },
                                onRenameFolder = onRenameFolder,
                                onDeleteCustomFolder = onDeleteCustomFolder,
                                onImportLocalAudio = { onRequestImportAudio(null) },
                                onPreviewClip = ::triggerAuditionClip,
                                onStopPreview = onStopPreview,
                                onToggleFavorite = onToggleFavorite,
                                onBatchSetFavorites = onBatchSetFavorites,
                            )
                        }

                        StudioWorkspaceTab.PRESETS -> {
                            PresetsWorkspace(
                                presets = state.presets,
                                activeIndex = state.activePresetIndex,
                                currentScene = scene,
                                hasUnsavedChanges = hasUnsavedChanges,
                                isLandscape = isLandscapeConsole,
                                onSelectPreset = { idx ->
                                    requestPresetLeaveAction(
                                        PendingPresetLeaveAction.SwitchPreset(idx, switchToStudio = true),
                                    )
                                },
                                onSaveNew = { name ->
                                    onSaveNewPreset(name)
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.preset_saved_as_new_msg, name.trim()),
                                        )
                                    }
                                },
                                onOverwriteActive = { handleSaveCurrentPreset() },
                                onRenamePreset = onRenamePreset,
                                onDeletePreset = onDeletePreset,
                                onImportText = { raw, cb ->
                                    requestPresetLeaveAction(PendingPresetLeaveAction.ImportPreset(raw, cb))
                                },
                                onOpenRandomizer = { activeSheet = ActiveStudioSheet.RANDOMIZER },
                                onOpenGenerateAudio = { targetPresetId ->
                                    generateAudioInitialPresetId = targetPresetId
                                    activeSheet = ActiveStudioSheet.GENERATE_AUDIO
                                },
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                            )
                        }

                        StudioWorkspaceTab.SETTINGS -> {
                            val settingsActiveVoices = remember(state.isPlaying, state.lightweightMode) {
                                if (state.isPlaying) {
                                    runCatching { NativeAudioBridge.nativeGetActiveVoiceCount() }.getOrDefault(0)
                                } else {
                                    0
                                }
                            }
                            SettingsWorkspace(
                                state = state,
                                soundPack = soundPack,
                                activeVoicesLive = settingsActiveVoices,
                                onToggleOledBlack = onToggleOledBlack,
                                onToggleLightweightMode = onToggleLightweightMode,
                                onSelectLanguage = onSelectLanguage,
                                onSelectOrientationMode = onSetOrientationMode,
                                onSelectRandomAlgorithm = onSetRandomAlgorithm,
                                onToggleNativePitch = onToggleNativePitch,
                                onRefreshDecodeCacheStats = onRefreshDecodeCacheStats,
                                onStartDecodePrecache = {
                                    onStartDecodePrecache { result ->
                                        scope.launch {
                                            val msg = if (result.lowSpaceStopped) {
                                                context.getString(
                                                    R.string.settings_decode_precache_low_space,
                                                    result.cachedClips,
                                                    result.totalClips,
                                                )
                                            } else {
                                                context.getString(
                                                    R.string.settings_decode_precache_done_msg,
                                                    result.cachedClips,
                                                    result.totalClips,
                                                )
                                            }
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                onCancelDecodePrecache = onCancelDecodePrecache,
                                onClearDecodeCache = {
                                    onClearDecodeCache { freedBytes ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(
                                                    R.string.settings_decode_cache_cleared_msg,
                                                    AudioDecodeCache.formatBytes(freedBytes),
                                                ),
                                            )
                                        }
                                    }
                                },
                                onSetStereoBalance = onSetStereoBalance,
                            )
                        }
                    }
                }
            }
        }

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
                onOpenRandomizer = { activeSheet = ActiveStudioSheet.RANDOMIZER },
                onUpdateSoundscape = { updatedSc ->
                    onUpdateSceneParameters(replaceSoundscape(scene, updatedSc))
                },
                onRenameSoundscape = { target -> renamingSoundscape = target },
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
                onCreateNewFolder = {
                    activeSheet = ActiveStudioSheet.NONE
                    showCreateFolderDialog = true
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

        ActiveStudioSheet.RANDOMIZER -> {
            RandomizerBottomSheet(
                initialConfig = state.randomizerConfig,
                hasFavorites = state.favoriteSoundSetIds.isNotEmpty(),
                onConfigChanged = onUpdateRandomizerConfig,
                onRandomizeSoundscape = { cfg ->
                    onRandomizeActiveSoundscape(cfg)
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.randomizer_applied_soundscape))
                    }
                },
                onRandomizePreset = { cfg, save ->
                    if (save) {
                        activeSheet = ActiveStudioSheet.NONE
                        requestPresetLeaveAction(PendingPresetLeaveAction.RandomizeAndSavePreset(cfg))
                    } else {
                        onRandomizePreset(cfg, false)
                        activeTab = StudioWorkspaceTab.SPATIAL_STUDIO
                        scope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.randomizer_applied_soundscape))
                        }
                    }
                },
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.GENERATE_AUDIO -> {
            GenerateAudioBottomSheet(
                presets = state.presets,
                activePresetIndex = state.activePresetIndex,
                currentLiveScene = scene,
                hasUnsavedChanges = hasUnsavedChanges,
                initialPresetId = generateAudioInitialPresetId,
                status = state.audioGenerationStatus,
                onStartGenerate = onStartGenerateAsmrAudio,
                onCancelGenerate = onCancelGenerateAsmrAudio,
                onResetStatus = onResetAudioGenerationStatus,
                onDismiss = { activeSheet = ActiveStudioSheet.NONE },
            )
        }

        ActiveStudioSheet.NONE -> Unit
    }

    folderSheetTarget?.let { target ->
        val targetSet = soundSetById[target.soundSetId]
        val targetSc = target.soundscapeId?.let { scId -> scene.soundscapes.firstOrNull { it.id == scId } }
        val targetTrack = target.trackId?.let { tId -> targetSc?.sources?.firstOrNull { it.id == tId } }
        if (targetSet != null) {
            MaterialFolderBottomSheet(
                soundSet = targetSet,
                track = targetTrack,
                allMaterialsPool = allMaterialsPool,
                onSelectedKeysChanged = if (targetSc != null && targetTrack != null) {
                    { keys ->
                        val updatedTrack = targetTrack.copy(selectedClipKeys = keys)
                        val nextSc = targetSc.copy(
                            sources = targetSc.sources.map {
                                if (it.id == updatedTrack.id) updatedTrack else it
                            },
                        )
                        onUpdateSceneTopology(replaceSoundscape(scene, nextSc))
                    }
                } else {
                    null
                },
                onUpdateTrackOverlay = if (targetSc != null && targetTrack != null) {
                    { enabled, minCount, maxCount ->
                        val updatedTrack = targetTrack.copy(
                            materialOverlayEnabled = enabled,
                            materialOverlayMin = minCount,
                            materialOverlayMax = maxCount,
                        )
                        val nextSc = targetSc.copy(
                            sources = targetSc.sources.map {
                                if (it.id == updatedTrack.id) updatedTrack else it
                            },
                        )
                        onUpdateSceneParameters(replaceSoundscape(scene, nextSc))
                    }
                } else {
                    null
                },
                onRenameFolder = onRenameFolder,
                onChangeFolderCategory = onChangeFolderCategory,
                onRenameMaterial = onRenameMaterial,
                onLinkMaterialsToFolder = onLinkMaterialsToFolder,
                onUnlinkMaterialFromFolder = onUnlinkMaterialFromFolder,
                onImportLocalAudioToFolder = { folderId -> onRequestImportAudio(folderId) },
                onPreviewClip = ::triggerAuditionClip,
                onStopPreview = onStopPreview,
                onDismiss = {
                    onStopPreview()
                    folderSheetTarget = null
                },
            )
        } else {
            folderSheetTarget = null
        }
    }

    if (showCreateFolderDialog) {
        CreateSoundFolderDialog(
            onCreate = { name, cat, type ->
                val newId = onCreateFolder(name, cat, type)
                showCreateFolderDialog = false
                if (newId.isNotBlank()) {
                    folderSheetTarget = FolderSheetTarget(soundSetId = newId)
                }
            },
            onDismiss = { showCreateFolderDialog = false },
        )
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

    // Unsaved preset changes confirmation prompt when switching preset or exiting app
    pendingLeaveAction?.let { action ->
        val presetName = activePreset?.name ?: tr(R.string.app_name)
        val isBuiltIn = activePreset?.isBuiltIn == true
        AlertDialog(
            onDismissRequest = { pendingLeaveAction = null },
            title = { Text(tr(R.string.preset_unsaved_dialog_title)) },
            text = { Text(tr(R.string.preset_unsaved_dialog_body, presetName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingLeaveAction = null
                        handleSaveCurrentPreset(afterSaveAction = action)
                    },
                ) {
                    Text(
                        text = tr(
                            if (isBuiltIn) R.string.preset_unsaved_action_save_as
                            else R.string.preset_unsaved_action_save,
                        ),
                        color = palette.goldBright,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { pendingLeaveAction = null }) {
                        Text(tr(R.string.action_cancel), color = palette.textSecondary)
                    }
                    TextButton(
                        onClick = {
                            pendingLeaveAction = null
                            executeLeaveAction(action, discardBeforeExit = true)
                        },
                    ) {
                        Text(tr(R.string.preset_unsaved_action_discard), color = palette.coralRight)
                    }
                }
            },
        )
    }

    // Quick Save-As-New-Preset dialog when saving modifications made on a built-in preset
    if (showSaveAsNewDialog) {
        val defaultName = remember(activePreset?.id) {
            val base = activePreset?.name ?: context.getString(R.string.presets_custom_tag)
            "$base (${context.getString(R.string.preset_custom_copy_suffix)})"
        }
        var editedName by remember(defaultName) { mutableStateOf(defaultName) }
        AlertDialog(
            onDismissRequest = {
                showSaveAsNewDialog = false
                pendingAfterSaveAsNew = null
            },
            title = { Text(tr(R.string.preset_save_as_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = tr(R.string.preset_save_as_dialog_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        label = { Text(tr(R.string.presets_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editedName.isNotBlank(),
                    onClick = {
                        val clean = editedName.trim()
                        if (clean.isNotEmpty()) {
                            val nextAction = pendingAfterSaveAsNew
                            showSaveAsNewDialog = false
                            pendingAfterSaveAsNew = null
                            onSaveNewPreset(clean)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.preset_saved_as_new_msg, clean),
                                )
                            }
                            if (nextAction != null) {
                                executeLeaveAction(nextAction, discardBeforeExit = false)
                            }
                        }
                    },
                ) {
                    Text(tr(R.string.action_save), color = palette.goldBright)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSaveAsNewDialog = false
                        pendingAfterSaveAsNew = null
                    },
                ) {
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
            pitch = d.pitch ?: 1.0f,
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
            intervalMinSec = d.intervalMinSec ?: 6f,
            intervalMaxSec = d.intervalMaxSec ?: 12f,
            pitchMin = d.pitchMin ?: 1.0f,
            pitchMax = d.pitchMax ?: 1.0f,
            panMin = d.panMin ?: 0f,
            panMax = d.panMax ?: 0f,
        )
    }
}
