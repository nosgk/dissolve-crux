package com.dissolvecrux.app.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.dissolvecrux.app.MainActivity
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioEngineController
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.data.BundledSoundPackRepository
import com.dissolvecrux.app.data.SoundPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PlaybackServiceState(
    val ready: Boolean = false,
    val isPlaying: Boolean = false,
    val presets: List<SavedPreset> = emptyList(),
    val activePresetIndex: Int = 0,
    val scene: MixerSceneState = MixerSceneState(),
    val nativeBanner: String = "",
    val soundSetCount: Int = 0,
    val totalClipCount: Int = 0,
)

/**
 * Foreground MediaSessionService hosting the C++ Oboe procedural ASMR engine,
 * WakeLock, AudioFocus, BecomingNoisy protection, and Sleep Timer fade-out.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    inner class LocalBinder : Binder() {
        fun getService(): PlaybackService = this@PlaybackService
    }

    private val localBinder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sceneMutex = Mutex()

    private lateinit var soundPack: SoundPack
    private lateinit var engineController: AudioEngineController
    private lateinit var sessionPlayer: AsmrSessionPlayer
    private lateinit var audioFocusController: AudioFocusController
    private lateinit var becomingNoisyReceiver: BecomingNoisyReceiver
    private lateinit var sleepTimerController: SleepTimerController
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSession? = null

    @Volatile
    private var sleepFadeGain = 1.0f

    @Volatile
    private var audioFocusDuckGain = 1.0f

    private val _runtimeState = MutableStateFlow(PlaybackServiceState())
    val runtimeState: StateFlow<PlaybackServiceState> = _runtimeState.asStateFlow()

    val sleepTimerState: StateFlow<SleepTimerState>
        get() = sleepTimerController.state

    override fun onCreate() {
        super.onCreate()

        soundPack = BundledSoundPackRepository(applicationContext).loadDefaultPack()
        engineController = AudioEngineController(applicationContext)

        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "dissolve:AsmrPlaybackLock",
        ).apply {
            setReferenceCounted(false)
        }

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
            pack = soundPack,
            defaultName = getString(R.string.preset_default_name),
            gentleName = getString(R.string.preset_gentle_breathing_name),
            deepName = getString(R.string.preset_deep_rumble_name),
        )
        val initialScene = builtIns.first().scene

        sessionPlayer = AsmrSessionPlayer(
            looper = mainLooper,
            artistLabel = getString(R.string.notification_artist),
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
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val sessionActivity = PendingIntent.getActivity(this, 0, launchIntent, piFlags)

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .build()

        val banner = NativeAudioBridge.nativeGetEngineBanner()
        _runtimeState.value = PlaybackServiceState(
            ready = false,
            isPlaying = false,
            presets = builtIns,
            activePresetIndex = 0,
            scene = initialScene,
            nativeBanner = banner,
            soundSetCount = soundPack.soundSets.size,
            totalClipCount = soundPack.totalClipCount,
        )
        syncMediaSessionMetadata()

        serviceScope.launch {
            sceneMutex.withLock {
                engineController.ensureInitialized()
                engineController.syncScene(initialScene, soundPack)
                _runtimeState.value = _runtimeState.value.copy(ready = true)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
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
        sleepTimerController.cancel()
        becomingNoisyReceiver.unregister()
        audioFocusController.abandonFocus()
        releaseWakeLock()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        engineController.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    fun getSoundPack(): SoundPack = soundPack

    fun togglePlayPause() {
        if (_runtimeState.value.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        serviceScope.launch {
            playInternal(requestFocus = true)
        }
    }

    fun pause() {
        serviceScope.launch {
            pauseInternal(abandonFocus = true)
        }
    }

    fun selectPreset(index: Int) {
        val list = _runtimeState.value.presets
        if (list.isEmpty()) return
        val safeIdx = index.coerceIn(0, list.lastIndex)
        val targetPreset = list[safeIdx]
        serviceScope.launch {
            sceneMutex.withLock {
                engineController.syncScene(targetPreset.scene, soundPack)
                _runtimeState.value = _runtimeState.value.copy(
                    activePresetIndex = safeIdx,
                    scene = targetPreset.scene,
                )
                syncMediaSessionMetadata()
            }
        }
    }

    fun updateSceneTopology(nextScene: MixerSceneState) {
        serviceScope.launch {
            sceneMutex.withLock {
                engineController.syncScene(nextScene, soundPack)
                _runtimeState.value = _runtimeState.value.copy(scene = nextScene)
            }
        }
    }

    fun updateSceneParameters(nextScene: MixerSceneState) {
        _runtimeState.value = _runtimeState.value.copy(scene = nextScene)
        engineController.updateParametersOnly(nextScene)
    }

    fun setMasterVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1.5f)
        val updated = _runtimeState.value.scene.copy(masterVolume = clamped)
        updateSceneParameters(updated)
    }

    fun setPresets(presets: List<SavedPreset>, activeIndex: Int) {
        if (presets.isEmpty()) return
        val safeIdx = activeIndex.coerceIn(0, presets.lastIndex)
        _runtimeState.value = _runtimeState.value.copy(
            presets = presets,
            activePresetIndex = safeIdx,
        )
        syncMediaSessionMetadata()
    }

    fun startSleepTimerMinutes(minutes: Int) {
        sleepTimerController.startMinutes(minutes)
    }

    fun cancelSleepTimer() {
        sleepTimerController.cancel()
    }

    private suspend fun playInternal(requestFocus: Boolean) {
        if (requestFocus && !audioFocusController.requestFocus()) {
            return
        }
        sceneMutex.withLock {
            if (!_runtimeState.value.ready) {
                engineController.ensureInitialized()
                engineController.syncScene(_runtimeState.value.scene, soundPack)
            }
            sleepFadeGain = sleepTimerController.state.value.fadeGain.takeIf {
                sleepTimerController.state.value.active
            } ?: 1.0f
            applyEnvelopeGain()

            if (engineController.startPlayback()) {
                ContextCompat.startForegroundService(
                    applicationContext,
                    Intent(applicationContext, PlaybackService::class.java),
                )
                acquireWakeLock()
                _runtimeState.value = _runtimeState.value.copy(ready = true, isPlaying = true)
                syncMediaSessionMetadata()
            }
        }
    }

    private suspend fun pauseInternal(
        abandonFocus: Boolean = true,
        resetSleepGainAfterPause: Boolean = false,
    ) {
        _runtimeState.value = _runtimeState.value.copy(isPlaying = false)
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
        sessionPlayer.syncState(
            presets = entries,
            activeIndex = st.activePresetIndex,
            isPlaying = st.isPlaying,
        )
    }

    private fun applyEnvelopeGain() {
        engineController.setSleepTimerGain((sleepFadeGain * audioFocusDuckGain).coerceIn(0f, 1f))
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
