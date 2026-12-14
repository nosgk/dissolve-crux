package com.dissolvecrux.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.dissolvecrux.app.MainActivity
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AsmrAudioGenerator
import com.dissolvecrux.app.audio.AudioEngineController
import com.dissolvecrux.app.audio.AudioGenerationStatus
import com.dissolvecrux.app.audio.DecodeCacheStats
import com.dissolvecrux.app.audio.DecodePrecacheResult
import com.dissolvecrux.app.audio.GeneratedAudioFormat
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.OggAssetDecoder
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.BundledSoundPackRepository
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.data.PresetRepository
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.RandomizerConfig
import com.dissolvecrux.app.data.SoundLibraryMerger
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.UserLibraryState
import com.dissolvecrux.app.data.UserSoundFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

data class PlaybackServiceState(
    val ready: Boolean = false,
    val audioReady: Boolean = false,
    val playPending: Boolean = false,
    val isPlaying: Boolean = false,
    val loadingProgress: Pair<Int, Int>? = null,
    val presets: List<SavedPreset> = emptyList(),
    val activePresetIndex: Int = 0,
    val scene: MixerSceneState = MixerSceneState(),
    val nativeBanner: String = "",
    val soundSetCount: Int = 0,
    val totalClipCount: Int = 0,
    val oledPureBlack: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val customSleepMinutes: Int = 20,
    val favoriteSoundSetIds: Set<String> = emptySet(),
    val stereoBalanceLocked: Boolean = true,
    val leftTrimDb: Float = 0f,
    val rightTrimDb: Float = 0f,
    val orientationMode: StudioOrientationMode = StudioOrientationMode.AUTO,
    val userLibrary: UserLibraryState = UserLibraryState(),
    val libraryRevision: Int = 0,
    val randomizerConfig: RandomizerConfig = RandomizerConfig(),
    val randomAlgorithm: RandomAlgorithmMode = RandomAlgorithmMode.REDUCE_REPEAT,
    val nativePitchEnabled: Boolean = false,
    val endoscopyViewMode: EndoscopyVisualizerMode = EndoscopyVisualizerMode.BODY,
    val lightweightMode: Boolean = false,
    val decodeCacheStats: DecodeCacheStats = DecodeCacheStats(),
    val precacheProgress: Pair<Int, Int>? = null,
    val audioGenerationStatus: AudioGenerationStatus = AudioGenerationStatus.Idle,
) {
    /** True when the active workspace scene differs from the currently selected preset's saved config. */
    val hasUnsavedPresetChanges: Boolean
        get() {
            if (!ready) return false
            val activePreset = presets.getOrNull(activePresetIndex) ?: return false
            return !scene.isConfigEquivalentTo(activePreset.scene)
        }
}

/**
 * Foreground MediaSessionService hosting the C++ Oboe procedural ASMR engine,
 * WakeLock, AudioFocus, BecomingNoisy protection, Sleep Timer fade-out,
 * user folder/material library management, randomizer, and DataStore persistence.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    inner class LocalBinder : Binder() {
        fun getService(): PlaybackService = this@PlaybackService
    }

    private val localBinder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sceneMutex = Mutex()

    private lateinit var bundledSoundPack: SoundPack
    @Volatile
    private lateinit var effectiveSoundPack: SoundPack
    private lateinit var presetRepository: PresetRepository
    private lateinit var engineController: AudioEngineController
    private lateinit var sessionPlayer: AsmrSessionPlayer
    private lateinit var audioFocusController: AudioFocusController
    private lateinit var becomingNoisyReceiver: BecomingNoisyReceiver
    private lateinit var sleepTimerController: SleepTimerController
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSession? = null
    private var persistSceneJob: Job? = null
    private var sceneSyncJob: Job? = null
    private var deferredLoadJob: Job? = null
    private var precacheJob: Job? = null
    private var audioGenerationJob: Job? = null

    @Volatile
    private var sceneRevision: Long = 0L

    @Volatile
    private var userModifiedSceneBeforeRestore = false

    @Volatile
    private var sleepFadeGain = 1.0f

    @Volatile
    private var audioFocusDuckGain = 1.0f

    @Volatile
    private var cancelPendingPlay = false

    private val _runtimeState = MutableStateFlow(PlaybackServiceState())
    val runtimeState: StateFlow<PlaybackServiceState> = _runtimeState.asStateFlow()

    val sleepTimerState: StateFlow<SleepTimerState>
        get() = sleepTimerController.state

    override fun onCreate() {
        super.onCreate()

        bundledSoundPack = BundledSoundPackRepository(applicationContext).loadDefaultPack()
        effectiveSoundPack = SoundLibraryMerger.merge(bundledSoundPack, UserLibraryState())
        presetRepository = PresetRepository(applicationContext)
        engineController = AudioEngineController(applicationContext)

        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "dissolve:AsmrPlaybackLock",
        ).apply {
            setReferenceCounted(false)
        }

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_name)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        setMediaNotificationProvider(notificationProvider)

        sleepTimerController = SleepTimerController(
            scope = serviceScope,
            onGainUpdated = { gain ->
                sleepFadeGain = gain
                applyEnvelopeGain()
            },
            onExpired = {
                serviceScope.launch {
                    pauseInternal(resetSleepGainAfterPause = true)
                }
            },
        )

        audioFocusController = AudioFocusController(
            context = applicationContext,
            onPauseRequested = {
                serviceScope.launch { pauseInternal(abandonFocus = false) }
            },
            onResumeRequested = {
                serviceScope.launch { playInternal(requestFocus = false) }
            },
            onDuckMultiplierChanged = { duck ->
                audioFocusDuckGain = duck
                applyEnvelopeGain()
            },
        )

        becomingNoisyReceiver = BecomingNoisyReceiver(
            context = applicationContext,
            onBecomingNoisy = {
                serviceScope.launch { pauseInternal() }
            },
        )
        becomingNoisyReceiver.register()

        val builtIns = BuiltInPresets.createAll(
            pack = effectiveSoundPack,
            defaultName = getString(R.string.preset_default_name),
            gentleName = getString(R.string.preset_gentle_breathing_name),
            deepName = getString(R.string.preset_deep_rumble_name),
        )
        val initialScene = builtIns.first().scene

        sessionPlayer = AsmrSessionPlayer(
            looper = mainLooper,
            initialArtistLabel = getString(R.string.notification_artist),
            onPlayWhenReadyRequested = { shouldPlay ->
                if (shouldPlay) play() else pause()
            },
            onPresetIndexRequested = { index ->
                selectPreset(index)
            },
            onStopRequested = {
                pause()
            },
        )

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val sessionActivity = PendingIntent.getActivity(this, 0, launchIntent, piFlags)

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .build()
            .also { session -> addSession(session) }

        serviceScope.launch {
            engineController.preloadProgress.collect { progress ->
                _runtimeState.value = _runtimeState.value.copy(loadingProgress = progress)
            }
        }

        serviceScope.launch {
            engineController.decodeCacheStats.collect { stats ->
                _runtimeState.value = _runtimeState.value.copy(decodeCacheStats = stats)
            }
        }

        serviceScope.launch {
            engineController.refreshDecodeCacheStats()
        }

        val banner = NativeAudioBridge.nativeGetEngineBanner()
        _runtimeState.value = PlaybackServiceState(
            ready = false,
            isPlaying = false,
            presets = builtIns,
            activePresetIndex = 0,
            scene = initialScene,
            nativeBanner = banner,
            soundSetCount = effectiveSoundPack.soundSets.size,
            totalClipCount = effectiveSoundPack.totalClipCount,
        )
        syncMediaSessionMetadata()

        serviceScope.launch {
            val prefs = presetRepository.loadSnapshot()
            val appLang = AppLanguage.fromCode(prefs.languageCode)
            val orientMode = StudioOrientationMode.fromCode(prefs.orientationModeCode)
            val randomAlgo = RandomAlgorithmMode.fromCode(prefs.randomAlgorithmCode)
            val endoMode = EndoscopyVisualizerMode.fromCode(prefs.endoscopyViewModeCode)
            effectiveSoundPack = SoundLibraryMerger.merge(bundledSoundPack, prefs.userLibrary)
            val localizedBuiltIns = buildLocalizedBuiltIns(appLang)
            val allPresets = localizedBuiltIns + prefs.userPresets
            engineController.setChannelTrimDb(prefs.leftTrimDb, prefs.rightTrimDb)
            engineController.setRandomAlgorithm(randomAlgo)
            engineController.setNativePitchEnabled(prefs.nativePitchEnabled)
            engineController.setTelemetryEnabled(!prefs.lightweightMode)
            if (userModifiedSceneBeforeRestore) {
                val cur = _runtimeState.value
                val curActiveId = cur.presets.getOrNull(cur.activePresetIndex)?.id
                val preservedIdx = allPresets.indexOfFirst { it.id == curActiveId }.takeIf { it >= 0 } ?: 0
                _runtimeState.value = cur.copy(
                    ready = true,
                    presets = allPresets,
                    activePresetIndex = preservedIdx,
                    soundSetCount = effectiveSoundPack.soundSets.size,
                    totalClipCount = effectiveSoundPack.totalClipCount,
                    oledPureBlack = prefs.oledPureBlack,
                    language = appLang,
                    customSleepMinutes = prefs.lastCustomSleepMinutes,
                    favoriteSoundSetIds = prefs.favoriteSoundSetIds,
                    stereoBalanceLocked = prefs.stereoBalanceLocked,
                    leftTrimDb = prefs.leftTrimDb,
                    rightTrimDb = prefs.rightTrimDb,
                    orientationMode = orientMode,
                    userLibrary = prefs.userLibrary,
                    libraryRevision = cur.libraryRevision + 1,
                    randomizerConfig = prefs.randomizerConfig,
                    randomAlgorithm = randomAlgo,
                    nativePitchEnabled = prefs.nativePitchEnabled,
                    endoscopyViewMode = endoMode,
                    lightweightMode = prefs.lightweightMode,
                )
                syncMediaSessionMetadata()
                if (sceneSyncJob == null) {
                    scheduleSceneSync()
                }
                return@launch
            }

            val restoredIdx = allPresets.indexOfFirst { it.id == prefs.activePresetId }.takeIf { it >= 0 } ?: 0
            val restoredScene = prefs.lastWorkspaceScene?.takeIf { it.soundscapes.isNotEmpty() }
                ?: allPresets[restoredIdx].scene

            _runtimeState.value = _runtimeState.value.copy(
                ready = true,
                presets = allPresets,
                activePresetIndex = restoredIdx,
                scene = restoredScene,
                soundSetCount = effectiveSoundPack.soundSets.size,
                totalClipCount = effectiveSoundPack.totalClipCount,
                oledPureBlack = prefs.oledPureBlack,
                language = appLang,
                customSleepMinutes = prefs.lastCustomSleepMinutes,
                favoriteSoundSetIds = prefs.favoriteSoundSetIds,
                stereoBalanceLocked = prefs.stereoBalanceLocked,
                leftTrimDb = prefs.leftTrimDb,
                rightTrimDb = prefs.rightTrimDb,
                orientationMode = orientMode,
                userLibrary = prefs.userLibrary,
                libraryRevision = _runtimeState.value.libraryRevision + 1,
                randomizerConfig = prefs.randomizerConfig,
                randomAlgorithm = randomAlgo,
                nativePitchEnabled = prefs.nativePitchEnabled,
                endoscopyViewMode = endoMode,
                lightweightMode = prefs.lightweightMode,
            )
            syncMediaSessionMetadata()
            scheduleSceneSync()
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        val superBinder = super.onBind(intent)
        return superBinder ?: localBinder
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!_runtimeState.value.isPlaying) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        persistSceneJob?.cancel()
        sceneSyncJob?.cancel()
        deferredLoadJob?.cancel()
        precacheJob?.cancel()
        audioGenerationJob?.cancel()
        sleepTimerController.cancel()
        becomingNoisyReceiver.unregister()
        audioFocusController.abandonFocus()
        releaseWakeLock()
        mediaSession?.run {
            runCatching { removeSession(this) }
            player.release()
            release()
            mediaSession = null
        }
        engineController.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    fun getSoundPack(): SoundPack = effectiveSoundPack

    fun getAllMaterialsPool(): List<AudioClipSpec> =
        SoundLibraryMerger.buildMaterialPool(bundledSoundPack, _runtimeState.value.userLibrary).values.toList()

    // =========================================================================
    // User Sound Folders & Linked Materials CRUD
    // =========================================================================

    fun createSoundFolder(
        name: String,
        category: StudioSoundCategory = StudioSoundCategory.CUSTOM_FOLDERS,
        sourceType: SoundSourceType = SoundSourceType.INTERVAL,
        initialClipKeys: List<String> = emptyList(),
    ): String {
        val clean = name.trim().ifEmpty { return "" }
        val newId = "user_folder_${UUID.randomUUID()}"
        val folder = UserSoundFolder(
            id = newId,
            name = clean,
            categoryId = category.name,
            sourceType = sourceType,
            linkedClipKeys = initialClipKeys.distinct(),
        )
        val curLib = _runtimeState.value.userLibrary
        applyUserLibrary(curLib.copy(customFolders = listOf(folder) + curLib.customFolders))
        return newId
    }

    fun renameSoundFolder(folderId: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        val curLib = _runtimeState.value.userLibrary
        val isCustom = curLib.customFolders.any { it.id == folderId }
        val nextLib = if (isCustom) {
            curLib.copy(
                customFolders = curLib.customFolders.map {
                    if (it.id == folderId) it.copy(name = clean) else it
                },
                folderNameOverrides = curLib.folderNameOverrides - folderId,
            )
        } else {
            curLib.copy(
                folderNameOverrides = curLib.folderNameOverrides + (folderId to clean),
            )
        }
        applyUserLibrary(nextLib)
    }

    fun setSoundFolderCategory(folderId: String, category: StudioSoundCategory) {
        val curLib = _runtimeState.value.userLibrary
        val isCustom = curLib.customFolders.any { it.id == folderId }
        val nextLib = if (isCustom) {
            curLib.copy(
                customFolders = curLib.customFolders.map {
                    if (it.id == folderId) it.copy(categoryId = category.name) else it
                },
                folderCategoryOverrides = curLib.folderCategoryOverrides - folderId,
            )
        } else {
            curLib.copy(
                folderCategoryOverrides = curLib.folderCategoryOverrides + (folderId to category.name),
            )
        }
        applyUserLibrary(nextLib)
    }

    fun deleteCustomSoundFolder(folderId: String) {
        val curLib = _runtimeState.value.userLibrary
        if (curLib.customFolders.none { it.id == folderId }) return
        val nextLib = curLib.copy(
            customFolders = curLib.customFolders.filterNot { it.id == folderId },
            folderNameOverrides = curLib.folderNameOverrides - folderId,
            folderCategoryOverrides = curLib.folderCategoryOverrides - folderId,
            folderLinkedClipOverrides = curLib.folderLinkedClipOverrides - folderId,
        )
        applyUserLibrary(nextLib)
        if (folderId in _runtimeState.value.favoriteSoundSetIds) {
            setFavoritesBatch(listOf(folderId), favorite = false)
        }
    }

    fun setFolderLinkedMaterials(folderId: String, clipKeys: List<String>) {
        val unique = clipKeys.distinct()
        val curLib = _runtimeState.value.userLibrary
        val isCustom = curLib.customFolders.any { it.id == folderId }
        val nextLib = if (isCustom) {
            curLib.copy(
                customFolders = curLib.customFolders.map {
                    if (it.id == folderId) it.copy(linkedClipKeys = unique) else it
                },
            )
        } else {
            curLib.copy(
                folderLinkedClipOverrides = curLib.folderLinkedClipOverrides + (folderId to unique),
            )
        }
        applyUserLibrary(nextLib, resyncAudio = true)
    }

    fun linkMaterialsToFolder(folderId: String, newClipKeys: List<String>) {
        if (newClipKeys.isEmpty()) return
        val existingSet = effectiveSoundPack.soundSets.firstOrNull { it.id == folderId } ?: return
        val merged = (existingSet.clips.map { it.key } + newClipKeys).distinct()
        setFolderLinkedMaterials(folderId, merged)
    }

    fun unlinkMaterialFromFolder(folderId: String, clipKey: String) {
        val existingSet = effectiveSoundPack.soundSets.firstOrNull { it.id == folderId } ?: return
        val remaining = existingSet.clips.map { it.key }.filterNot { it == clipKey }
        setFolderLinkedMaterials(folderId, remaining)
    }

    fun renameMaterial(clipKey: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        val curLib = _runtimeState.value.userLibrary
        val nextLib = curLib.copy(
            materialNameOverrides = curLib.materialNameOverrides + (clipKey to clean),
            customMaterials = curLib.customMaterials.map {
                if (it.key == clipKey) it.copy(titleZh = clean, titleEn = clean) else it
            },
        )
        applyUserLibrary(nextLib)
    }

    fun importLocalAudioMaterials(
        uris: List<Uri>,
        targetFolderId: String? = null,
        onComplete: (Int) -> Unit = {},
    ) {
        if (uris.isEmpty()) {
            onComplete(0)
            return
        }
        serviceScope.launch {
            val importedSpecs = withContext(Dispatchers.IO) {
                val destDir = File(filesDir, "custom_materials").apply { mkdirs() }
                val out = mutableListOf<AudioClipSpec>()
                for (uri in uris) {
                    runCatching {
                        val displayName = resolveDisplayName(uri) ?: "Material_${System.currentTimeMillis()}"
                        val cleanBase = displayName.substringBeforeLast('.').ifBlank { displayName }
                        val ext = displayName.substringAfterLast('.', "ogg").lowercase(Locale.US)
                            .filter { it.isLetterOrDigit() }.ifBlank { "ogg" }
                        val uid = UUID.randomUUID().toString().take(8)
                        val destFile = File(destDir, "mat_${uid}.$ext")
                        contentResolver.openInputStream(uri)?.use { input ->
                            destFile.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Cannot open URI stream")

                        val probed = OggAssetDecoder.probeAudioFile(destFile)
                        out.add(
                            AudioClipSpec(
                                key = "custom/$uid/$cleanBase",
                                assetPath = "",
                                channels = probed.channels,
                                sampleRateHz = probed.sampleRateHz,
                                durationSec = probed.durationSec,
                                sizeBytes = probed.sizeBytes,
                                titleEn = cleanBase,
                                titleZh = cleanBase,
                                groupTag = "Local Import",
                                localFilePath = destFile.absolutePath,
                                isUserImported = true,
                            ),
                        )
                    }
                }
                out
            }

            if (importedSpecs.isNotEmpty()) {
                val curLib = _runtimeState.value.userLibrary
                var nextLib = curLib.copy(
                    customMaterials = curLib.customMaterials + importedSpecs,
                )
                if (targetFolderId != null) {
                    val newKeys = importedSpecs.map { it.key }
                    val isCustom = nextLib.customFolders.any { it.id == targetFolderId }
                    nextLib = if (isCustom) {
                        nextLib.copy(
                            customFolders = nextLib.customFolders.map {
                                if (it.id == targetFolderId) {
                                    it.copy(linkedClipKeys = (it.linkedClipKeys + newKeys).distinct())
                                } else {
                                    it
                                }
                            },
                        )
                    } else {
                        val existingKeys = effectiveSoundPack.soundSets
                            .firstOrNull { it.id == targetFolderId }
                            ?.clips?.map { it.key }
                            .orEmpty()
                        nextLib.copy(
                            folderLinkedClipOverrides = nextLib.folderLinkedClipOverrides +
                                (targetFolderId to (existingKeys + newKeys).distinct()),
                        )
                    }
                }
                applyUserLibrary(nextLib, resyncAudio = true)
            }
            onComplete(importedSpecs.size)
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun applyUserLibrary(nextLib: UserLibraryState, resyncAudio: Boolean = false) {
        effectiveSoundPack = SoundLibraryMerger.merge(bundledSoundPack, nextLib)
        _runtimeState.value = _runtimeState.value.copy(
            userLibrary = nextLib,
            soundSetCount = effectiveSoundPack.soundSets.size,
            totalClipCount = effectiveSoundPack.totalClipCount,
            libraryRevision = _runtimeState.value.libraryRevision + 1,
        )
        serviceScope.launch {
            presetRepository.saveUserLibrary(nextLib)
        }
        if (resyncAudio) {
            scheduleSceneSync()
        }
    }

    // =========================================================================
    // Randomizer Actions
    // =========================================================================

    fun updateRandomizerConfig(config: RandomizerConfig) {
        _runtimeState.value = _runtimeState.value.copy(randomizerConfig = config)
        serviceScope.launch {
            presetRepository.saveRandomizerConfig(config)
        }
    }

    fun randomizeActiveSoundscape(config: RandomizerConfig) {
        val st = _runtimeState.value
        val activeSc = st.scene.resolvedSelectedSoundscape() ?: return
        val randomizedSc = SoundscapeRandomizer.randomizeSoundscape(
            current = activeSc,
            pack = effectiveSoundPack,
            favorites = st.favoriteSoundSetIds,
            config = config,
            mode = st.randomAlgorithm,
        )
        val nextScene = st.scene.copy(
            soundscapes = st.scene.soundscapes.map { if (it.id == activeSc.id) randomizedSc else it },
        )
        updateRandomizerConfig(config)
        updateSceneTopology(nextScene)
    }

    fun randomizePreset(
        config: RandomizerConfig,
        saveAsNewPreset: Boolean,
        customName: String? = null,
    ): SavedPreset? {
        val st = _runtimeState.value
        val isZh = localizedContextFor(st.language).resources.configuration.locales[0]?.language == "zh"
        val nextScene = SoundscapeRandomizer.randomizePreset(
            pack = effectiveSoundPack,
            favorites = st.favoriteSoundSetIds,
            config = config,
            isChinese = isZh,
            mode = st.randomAlgorithm,
        )
        updateRandomizerConfig(config)
        if (!saveAsNewPreset) {
            updateSceneTopology(nextScene)
            return null
        }

        val presetName = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: SoundscapeRandomizer.generatePresetName(isZh, mode = st.randomAlgorithm)
        val newPreset = SavedPreset(
            id = "user_${UUID.randomUUID()}",
            name = presetName,
            isBuiltIn = false,
            scene = nextScene,
        )
        val updatedPresets = st.presets + newPreset
        val newIdx = updatedPresets.lastIndex
        userModifiedSceneBeforeRestore = true
        persistSceneJob?.cancel()
        engineController.stopPreview()
        _runtimeState.value = _runtimeState.value.copy(
            presets = updatedPresets,
            activePresetIndex = newIdx,
            scene = nextScene,
        )
        syncMediaSessionMetadata()
        scheduleSceneSync()
        persistUserPresetsAndWorkspace(updatedPresets, newPreset.id)
        return newPreset
    }

    // =========================================================================
    // Playback & Mixer Controls
    // =========================================================================

    fun togglePlayPause() {
        val st = _runtimeState.value
        if (st.isPlaying || st.playPending) {
            cancelPendingPlay = true
            pause()
        } else {
            play()
        }
    }

    fun play() {
        cancelPendingPlay = false
        if (!_runtimeState.value.audioReady) {
            _runtimeState.value = _runtimeState.value.copy(playPending = true)
        }
        serviceScope.launch {
            playInternal(requestFocus = true)
        }
    }

    fun pause() {
        cancelPendingPlay = true
        serviceScope.launch {
            pauseInternal(abandonFocus = true)
        }
    }

    fun selectPreset(index: Int) {
        val list = _runtimeState.value.presets
        if (list.isEmpty()) return
        userModifiedSceneBeforeRestore = true
        persistSceneJob?.cancel()
        engineController.stopPreview()
        val safeIdx = index.coerceIn(0, list.lastIndex)
        val targetPreset = list[safeIdx]
        _runtimeState.value = _runtimeState.value.copy(
            activePresetIndex = safeIdx,
            scene = targetPreset.scene,
        )
        syncMediaSessionMetadata()
        scheduleSceneSync()
        persistSceneJob = serviceScope.launch {
            presetRepository.saveWorkspace(targetPreset.scene, targetPreset.id)
        }
    }

    fun updateSceneTopology(nextScene: MixerSceneState) {
        userModifiedSceneBeforeRestore = true
        _runtimeState.value = _runtimeState.value.copy(scene = nextScene)
        scheduleSceneSync()
        schedulePersistWorkspace(nextScene)
    }

    fun updateSceneParameters(nextScene: MixerSceneState) {
        userModifiedSceneBeforeRestore = true
        val prevScene = _runtimeState.value.scene
        val mutes = SceneMixCalculator.computeEffectiveMutes(nextScene)
        val needsLazyDecode = nextScene.soundscapes.any { sc ->
            mutes.soundscapeMuted[sc.id] != true &&
                sc.sources.any { src ->
                    src.active &&
                        mutes.sourceMuted[src.id] != true &&
                        !engineController.hasAllClipsLoaded(src, effectiveSoundPack)
                }
        }
        if (needsLazyDecode) {
            updateSceneTopology(nextScene)
            return
        }
        _runtimeState.value = _runtimeState.value.copy(scene = nextScene)
        if (_runtimeState.value.audioReady) {
            engineController.updateParametersOnly(nextScene)
            val prevTracks = prevScene.soundscapes.flatMap { it.sources }.associateBy { it.id }
            nextScene.soundscapes.forEach { sc ->
                if (mutes.soundscapeMuted[sc.id] != true) {
                    sc.sources.forEach { src ->
                        val wasSolo = prevTracks[src.id]?.soloed == true
                        if (src.isInterval && src.active && src.soloed && !wasSolo) {
                            engineController.nudgeIntervalTrackSoon(src.id)
                        }
                    }
                }
            }
        }
        schedulePersistWorkspace(nextScene)
    }

    fun previewClip(clip: AudioClipSpec) {
        serviceScope.launch {
            engineController.previewClip(clip)
        }
    }

    fun stopPreview() {
        engineController.stopPreview()
    }

    fun setMasterVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.5f)
        val updated = _runtimeState.value.scene.copy(masterVolume = clamped)
        updateSceneParameters(updated)
    }

    fun saveAsNewPreset(name: String) {
        val cleanName = name.trim().ifEmpty { return }
        val newPreset = SavedPreset(
            id = "user_${UUID.randomUUID()}",
            name = cleanName,
            isBuiltIn = false,
            scene = _runtimeState.value.scene,
        )
        val updated = _runtimeState.value.presets + newPreset
        val newIdx = updated.lastIndex
        _runtimeState.value = _runtimeState.value.copy(
            presets = updated,
            activePresetIndex = newIdx,
        )
        syncMediaSessionMetadata()
        persistUserPresetsAndWorkspace(updated, newPreset.id)
    }

    fun updateActiveUserPreset() {
        val st = _runtimeState.value
        val active = st.presets.getOrNull(st.activePresetIndex) ?: return
        if (active.isBuiltIn) return
        val updated = st.presets.mapIndexed { idx, p ->
            if (idx == st.activePresetIndex) p.copy(scene = st.scene) else p
        }
        _runtimeState.value = st.copy(presets = updated)
        persistUserPresetsAndWorkspace(updated, active.id)
    }

    /** Reverts the live workspace scene back to the currently selected preset's saved snapshot. */
    fun discardActivePresetChanges() {
        val st = _runtimeState.value
        val active = st.presets.getOrNull(st.activePresetIndex) ?: return
        userModifiedSceneBeforeRestore = true
        persistSceneJob?.cancel()
        engineController.stopPreview()
        _runtimeState.value = st.copy(scene = active.scene)
        scheduleSceneSync()
        persistSceneJob = serviceScope.launch {
            presetRepository.saveWorkspace(active.scene, active.id)
        }
    }

    fun renamePreset(presetId: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        val updated = _runtimeState.value.presets.map { p ->
            if (p.id == presetId && !p.isBuiltIn) p.copy(name = clean) else p
        }
        _runtimeState.value = _runtimeState.value.copy(presets = updated)
        syncMediaSessionMetadata()
        persistUserPresets(updated)
    }

    fun deletePreset(presetId: String) {
        val st = _runtimeState.value
        val target = st.presets.firstOrNull { it.id == presetId } ?: return
        if (target.isBuiltIn) return
        val updated = st.presets.filterNot { it.id == presetId }
        val nextIdx = st.activePresetIndex.coerceIn(0, (updated.size - 1).coerceAtLeast(0))
        _runtimeState.value = st.copy(
            presets = updated,
            activePresetIndex = nextIdx,
        )
        syncMediaSessionMetadata()
        persistUserPresets(updated)
    }

    fun importPresetFromText(rawText: String, fallbackName: String): Result<SavedPreset> {
        return runCatching {
            val imported = PresetShareCodec.importPreset(rawText, effectiveSoundPack, fallbackName)
            val updated = _runtimeState.value.presets + imported
            val newIdx = updated.lastIndex
            userModifiedSceneBeforeRestore = true
            persistSceneJob?.cancel()
            engineController.stopPreview()
            _runtimeState.value = _runtimeState.value.copy(
                presets = updated,
                activePresetIndex = newIdx,
                scene = imported.scene,
            )
            syncMediaSessionMetadata()
            scheduleSceneSync()
            persistUserPresetsAndWorkspace(updated, imported.id)
            imported
        }
    }

    fun setOledPureBlack(enabled: Boolean) {
        _runtimeState.value = _runtimeState.value.copy(oledPureBlack = enabled)
        serviceScope.launch {
            presetRepository.setOledPureBlack(enabled)
        }
    }

    fun toggleFavoriteSoundSet(soundSetId: String) {
        val current = _runtimeState.value.favoriteSoundSetIds
        val next = if (soundSetId in current) current - soundSetId else current + soundSetId
        _runtimeState.value = _runtimeState.value.copy(favoriteSoundSetIds = next)
        serviceScope.launch {
            presetRepository.setFavoriteSoundSets(next)
        }
    }

    fun setFavoritesBatch(soundSetIds: Collection<String>, favorite: Boolean) {
        if (soundSetIds.isEmpty()) return
        val current = _runtimeState.value.favoriteSoundSetIds
        val next = if (favorite) current + soundSetIds else current - soundSetIds.toSet()
        _runtimeState.value = _runtimeState.value.copy(favoriteSoundSetIds = next)
        serviceScope.launch {
            presetRepository.setFavoriteSoundSets(next)
        }
    }

    fun setStereoBalance(locked: Boolean, leftDb: Float, rightDb: Float) {
        val safeL = if (leftDb.isFinite()) leftDb else 0f
        val safeR = if (locked) safeL else (if (rightDb.isFinite()) rightDb else 0f)
        _runtimeState.value = _runtimeState.value.copy(
            stereoBalanceLocked = locked,
            leftTrimDb = safeL,
            rightTrimDb = safeR,
        )
        engineController.setChannelTrimDb(safeL, safeR)
        serviceScope.launch {
            presetRepository.setStereoBalance(locked, safeL, safeR)
        }
    }

    fun setOrientationMode(mode: StudioOrientationMode) {
        _runtimeState.value = _runtimeState.value.copy(orientationMode = mode)
        serviceScope.launch {
            presetRepository.setOrientationMode(mode)
        }
    }

    fun setRandomAlgorithm(mode: RandomAlgorithmMode) {
        _runtimeState.value = _runtimeState.value.copy(randomAlgorithm = mode)
        engineController.setRandomAlgorithm(mode)
        serviceScope.launch {
            presetRepository.setRandomAlgorithm(mode)
        }
    }

    fun setNativePitchEnabled(enabled: Boolean) {
        _runtimeState.value = _runtimeState.value.copy(nativePitchEnabled = enabled)
        engineController.setNativePitchEnabled(enabled)
        serviceScope.launch {
            presetRepository.setNativePitchEnabled(enabled)
        }
    }

    fun setEndoscopyViewMode(mode: EndoscopyVisualizerMode) {
        _runtimeState.value = _runtimeState.value.copy(endoscopyViewMode = mode)
        serviceScope.launch {
            presetRepository.setEndoscopyViewMode(mode)
        }
    }

    fun setLightweightMode(enabled: Boolean) {
        _runtimeState.value = _runtimeState.value.copy(lightweightMode = enabled)
        engineController.setTelemetryEnabled(!enabled)
        serviceScope.launch {
            presetRepository.setLightweightMode(enabled)
        }
    }

    fun setTelemetryEnabled(enabled: Boolean) {
        val effective = enabled && !_runtimeState.value.lightweightMode
        engineController.setTelemetryEnabled(effective)
    }

    // =========================================================================
    // Offline ASMR Audio Clip Generation
    // =========================================================================

    fun startGenerateAsmrAudio(
        presetName: String,
        targetScene: MixerSceneState,
        durationSec: Int,
        format: GeneratedAudioFormat,
        customFileName: String? = null,
    ) {
        if (audioGenerationJob?.isActive == true) return
        val st = _runtimeState.value
        val packSnapshot = effectiveSoundPack
        audioGenerationJob = serviceScope.launch {
            try {
                AsmrAudioGenerator.generate(
                    context = applicationContext,
                    engineController = engineController,
                    pack = packSnapshot,
                    presetName = presetName,
                    scene = targetScene,
                    durationSec = durationSec,
                    format = format,
                    customBaseName = customFileName,
                    randomAlgorithm = st.randomAlgorithm,
                    nativePitchEnabled = st.nativePitchEnabled,
                    leftTrimDb = st.leftTrimDb,
                    rightTrimDb = st.rightTrimDb,
                    onStatus = { status ->
                        _runtimeState.update { cur -> cur.copy(audioGenerationStatus = status) }
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                _runtimeState.update { it.copy(audioGenerationStatus = AudioGenerationStatus.Idle) }
                throw e
            } catch (t: Throwable) {
                _runtimeState.update {
                    it.copy(
                        audioGenerationStatus = AudioGenerationStatus.Failed(
                            t.message ?: t.javaClass.simpleName,
                        ),
                    )
                }
            }
        }
    }

    fun cancelGenerateAsmrAudio() {
        audioGenerationJob?.cancel()
        audioGenerationJob = null
        _runtimeState.update { it.copy(audioGenerationStatus = AudioGenerationStatus.Idle) }
    }

    fun resetAudioGenerationStatus() {
        if (audioGenerationJob?.isActive == true) return
        _runtimeState.update { it.copy(audioGenerationStatus = AudioGenerationStatus.Idle) }
    }

    fun refreshDecodeCacheStats() {
        serviceScope.launch {
            engineController.refreshDecodeCacheStats()
        }
    }

    fun startDecodePrecache(onFinished: (DecodePrecacheResult) -> Unit = {}) {
        if (precacheJob?.isActive == true) return
        val packSnapshot = effectiveSoundPack
        precacheJob = serviceScope.launch {
            try {
                val result = engineController.precacheAllClips(packSnapshot) { done, total, stats ->
                    _runtimeState.update { cur ->
                        cur.copy(
                            precacheProgress = done to total,
                            decodeCacheStats = stats,
                        )
                    }
                }
                onFinished(result)
            } finally {
                _runtimeState.update { it.copy(precacheProgress = null) }
                engineController.refreshDecodeCacheStats()
            }
        }
    }

    fun cancelDecodePrecache() {
        precacheJob?.cancel()
        precacheJob = null
        _runtimeState.value = _runtimeState.value.copy(precacheProgress = null)
        refreshDecodeCacheStats()
    }

    fun clearDecodeCache(onCleared: (Long) -> Unit = {}) {
        precacheJob?.cancel()
        precacheJob = null
        _runtimeState.value = _runtimeState.value.copy(precacheProgress = null)
        serviceScope.launch {
            val freed = engineController.clearDecodeCache()
            onCleared(freed)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        val localizedBuiltIns = buildLocalizedBuiltIns(language).associateBy { it.id }
        val updatedPresets = _runtimeState.value.presets.map { preset ->
            localizedBuiltIns[preset.id]?.let { preset.copy(name = it.name) } ?: preset
        }
        _runtimeState.value = _runtimeState.value.copy(
            language = language,
            presets = updatedPresets,
        )
        syncMediaSessionMetadata()
        serviceScope.launch {
            presetRepository.setLanguage(language)
        }
    }

    fun startSleepTimerMinutes(minutes: Int, rememberCustom: Boolean = false) {
        sleepTimerController.startMinutes(minutes)
        if (rememberCustom && minutes > 0) {
            _runtimeState.value = _runtimeState.value.copy(customSleepMinutes = minutes)
            serviceScope.launch {
                presetRepository.setCustomSleepMinutes(minutes)
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerController.cancel()
    }

    private fun schedulePersistWorkspace(scene: MixerSceneState) {
        val activeId = _runtimeState.value.presets.getOrNull(_runtimeState.value.activePresetIndex)?.id
        persistSceneJob?.cancel()
        persistSceneJob = serviceScope.launch {
            delay(350.milliseconds)
            presetRepository.saveWorkspace(scene, activeId)
        }
    }

    private fun persistUserPresets(allPresets: List<SavedPreset>) {
        val userOnly = allPresets.filterNot { it.isBuiltIn }
        serviceScope.launch {
            presetRepository.saveUserPresets(userOnly)
        }
    }

    private fun persistUserPresetsAndWorkspace(allPresets: List<SavedPreset>, activeId: String?) {
        val userOnly = allPresets.filterNot { it.isBuiltIn }
        val scene = _runtimeState.value.scene
        serviceScope.launch {
            presetRepository.saveUserPresets(userOnly)
            presetRepository.saveWorkspace(scene, activeId)
        }
    }

    private fun scheduleSceneSync() {
        val targetRev = ++sceneRevision
        deferredLoadJob?.cancel()
        sceneSyncJob?.cancel()
        sceneSyncJob = serviceScope.launch {
            engineController.ensureInitialized()
            val pack = effectiveSoundPack
            val snapshotAtStart = _runtimeState.value.scene
            val (initialPriority, _) = engineController.planSceneClipLoads(
                snapshotAtStart,
                pack,
                priorityPerTrack = 8,
            )
            if (initialPriority.isNotEmpty()) {
                engineController.preloadClipKeys(pack, initialPriority, reportProgress = true)
            }
            if (sceneRevision != targetRev) return@launch

            val deferredKeys: List<String> = sceneMutex.withLock {
                if (sceneRevision != targetRev) return@launch
                val livePack = effectiveSoundPack
                var latestScene = _runtimeState.value.scene
                var plan = engineController.planSceneClipLoads(
                    latestScene,
                    livePack,
                    priorityPerTrack = 8,
                )
                if (plan.first.isNotEmpty()) {
                    engineController.preloadClipKeys(livePack, plan.first, reportProgress = true)
                    latestScene = _runtimeState.value.scene
                    plan = engineController.planSceneClipLoads(
                        latestScene,
                        livePack,
                        priorityPerTrack = 8,
                    )
                }
                if (sceneRevision != targetRev) return@launch
                engineController.commitNativeSceneGraph(latestScene, livePack)
                engineController.pruneUnusedClips(latestScene, livePack)
                _runtimeState.value = _runtimeState.value.copy(
                    audioReady = true,
                    loadingProgress = null,
                )
                plan.second
            }

            if (deferredKeys.isNotEmpty() && sceneRevision == targetRev) {
                deferredLoadJob = serviceScope.launch {
                    for (batch in deferredKeys.chunked(12)) {
                        if (sceneRevision != targetRev) return@launch
                        val livePack = effectiveSoundPack
                        engineController.preloadClipKeys(livePack, batch, reportProgress = false)
                        if (sceneRevision != targetRev) return@launch
                        sceneMutex.withLock {
                            if (sceneRevision != targetRev) return@launch
                            engineController.commitNativeSceneGraph(_runtimeState.value.scene, effectiveSoundPack)
                        }
                    }
                    if (sceneRevision == targetRev) {
                        engineController.pruneUnusedClips(_runtimeState.value.scene, effectiveSoundPack)
                    }
                }
            }
        }
    }

    private suspend fun playInternal(requestFocus: Boolean) {
        if (requestFocus && !audioFocusController.requestFocus()) {
            _runtimeState.value = _runtimeState.value.copy(playPending = false)
            return
        }
        while (true) {
            val pendingJob = sceneSyncJob ?: break
            if (!pendingJob.isActive) break
            pendingJob.join()
        }
        sceneMutex.withLock {
            if (cancelPendingPlay) {
                cancelPendingPlay = false
                _runtimeState.value = _runtimeState.value.copy(playPending = false)
                return
            }
            val latestScene = _runtimeState.value.scene
            if (!_runtimeState.value.audioReady) {
                engineController.ensureInitialized()
                engineController.syncScene(latestScene, effectiveSoundPack)
            } else {
                engineController.updateParametersOnly(latestScene)
            }
            sleepFadeGain = sleepTimerController.state.value.fadeGain.takeIf {
                sleepTimerController.state.value.active
            } ?: 1.0f
            applyEnvelopeGain()

            if (engineController.startPlayback()) {
                _runtimeState.value = _runtimeState.value.copy(
                    ready = true,
                    audioReady = true,
                    playPending = false,
                    loadingProgress = null,
                    isPlaying = true,
                )
                syncMediaSessionMetadata()
                ContextCompat.startForegroundService(
                    applicationContext,
                    Intent(applicationContext, PlaybackService::class.java),
                )
                acquireWakeLock()
            } else {
                _runtimeState.value = _runtimeState.value.copy(playPending = false)
            }
        }
    }

    private suspend fun pauseInternal(
        abandonFocus: Boolean = true,
        resetSleepGainAfterPause: Boolean = false,
    ) {
        if (abandonFocus) {
            engineController.stopPreview()
        }
        _runtimeState.value = _runtimeState.value.copy(isPlaying = false, playPending = false)
        syncMediaSessionMetadata()
        engineController.pausePlaybackWithFade()
        if (resetSleepGainAfterPause) {
            sleepFadeGain = 1.0f
            applyEnvelopeGain()
        }
        releaseWakeLock()
        if (abandonFocus) {
            audioFocusController.abandonFocus()
        }
    }

    private fun syncMediaSessionMetadata() {
        val st = _runtimeState.value
        val entries = st.presets.map { SessionPresetEntry(it.id, it.name) }
        val artist = localizedContextFor(st.language).getString(R.string.notification_artist)
        sessionPlayer.syncState(
            presets = entries,
            activeIndex = st.activePresetIndex,
            isPlaying = st.isPlaying,
            artistLabel = artist,
        )
    }

    private fun localizedContextFor(language: AppLanguage): Context {
        val locale = when (language) {
            AppLanguage.SYSTEM -> return this
            AppLanguage.ZH -> Locale.SIMPLIFIED_CHINESE
            AppLanguage.EN -> Locale.ENGLISH
        }
        val config = Configuration(resources.configuration)
        config.setLocale(locale)
        return createConfigurationContext(config)
    }

    private fun buildLocalizedBuiltIns(language: AppLanguage): List<SavedPreset> {
        val ctx = localizedContextFor(language)
        return BuiltInPresets.createAll(
            pack = effectiveSoundPack,
            defaultName = ctx.getString(R.string.preset_default_name),
            gentleName = ctx.getString(R.string.preset_gentle_breathing_name),
            deepName = ctx.getString(R.string.preset_deep_rumble_name),
        )
    }

    private fun applyEnvelopeGain() {
        engineController.setSleepTimerGain((sleepFadeGain * audioFocusDuckGain).coerceIn(0f, 1f))
        val st = _runtimeState.value
        engineController.setChannelTrimDb(st.leftTrimDb, st.rightTrimDb)
    }

    private fun acquireWakeLock() {
        wakeLock?.let { lock ->
            if (!lock.isHeld) {
                lock.acquire(12 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "dissolve_playback"
        private const val NOTIFICATION_ID = 1001
    }
}
