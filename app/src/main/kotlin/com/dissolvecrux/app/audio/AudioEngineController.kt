package com.dissolvecrux.app.audio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.dissolvecrux.app.data.SoundPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

/**
 * Coordinates lazy parallel Ogg->PCM asset decoding and lock-free synchronization with Oboe.
 */
class AudioEngineController(
    private val context: Context,
) {
    private val decodeMutex = Mutex()
    private val loadedClipKeys = Collections.synchronizedSet(HashSet<String>())
    private val _preloadProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val preloadProgress: StateFlow<Pair<Int, Int>?> = _preloadProgress.asStateFlow()

    @Volatile
    private var initialized = false

    suspend fun ensureInitialized(): Boolean = withContext(Dispatchers.IO) {
        if (!initialized) {
            initialized = NativeAudioBridge.nativeInitEngine()
        }
        initialized
    }

    /**
     * Decodes all clips belonging to the given SoundSets concurrently (4-way) on IO dispatcher.
     */
    suspend fun preloadSoundSets(pack: SoundPack, soundSetIds: Set<String>) = withContext(Dispatchers.IO) {
        decodeMutex.withLock {
            val missingClips = pack.soundSets
                .asSequence()
                .filter { it.id in soundSetIds }
                .flatMap { it.clips.asSequence() }
                .distinctBy { it.key }
                .filter { !loadedClipKeys.contains(it.key) }
                .toList()
            if (missingClips.isEmpty()) return@withLock

            val startedMs = SystemClock.elapsedRealtime()
            val total = missingClips.size
            val doneCount = AtomicInteger(0)
            _preloadProgress.value = 0 to total

            val semaphore = Semaphore(4)
            try {
                coroutineScope {
                    missingClips.map { clip ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val decoded = OggAssetDecoder.decodeAsset(context, clip.assetPath)
                                NativeAudioBridge.nativeRegisterClip(
                                    key = clip.key,
                                    samples = decoded.samples,
                                    sampleRateHz = decoded.sampleRateHz,
                                    channels = decoded.channels,
                                )
                                loadedClipKeys.add(clip.key)
                                _preloadProgress.value = doneCount.incrementAndGet() to total
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                _preloadProgress.value = null
                Log.i(
                    "DissolveAudio",
                    "Decoded $total Ogg clip(s) in ${SystemClock.elapsedRealtime() - startedMs} ms",
                )
            }
        }
    }

    suspend fun preloadAllClips(pack: SoundPack) {
        preloadSoundSets(pack, pack.soundSets.map { it.id }.toSet())
    }

    /**
     * Commits full scene topology to C++ engine while preserving active node phase/delay state.
     */
    suspend fun syncScene(scene: MixerSceneState, pack: SoundPack) {
        val neededSets = scene.soundscapes
            .flatMap { it.sources }
            .map { it.soundSetId }
            .toSet()
        preloadSoundSets(pack, neededSets)

        val clipKeyMap = pack.soundSets.associate { set ->
            set.id to set.clips.map { it.key }.toTypedArray()
        }
        val mutes = SceneMixCalculator.computeEffectiveMutes(scene)

        NativeAudioBridge.nativeBeginSceneUpdate()
        for (sc in scene.soundscapes) {
            NativeAudioBridge.nativeAddSoundscape(
                id = sc.id,
                name = sc.name,
                volume = sc.volume,
                effectiveMuted = mutes.soundscapeMuted[sc.id] ?: false,
            )
            for (src in sc.sources) {
                val keys = clipKeyMap[src.soundSetId] ?: emptyArray()
                val effMuted = mutes.sourceMuted[src.id] ?: false
                if (src.isInterval) {
                    NativeAudioBridge.nativeAddIntervalSource(
                        soundscapeId = sc.id,
                        nodeId = src.id,
                        soundSetId = src.soundSetId,
                        clipKeys = keys,
                        volume = src.volume,
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                } else {
                    NativeAudioBridge.nativeAddLoopingSource(
                        soundscapeId = sc.id,
                        nodeId = src.id,
                        soundSetId = src.soundSetId,
                        clipKeys = keys,
                        volume = src.volume,
                        pitch = src.pitch,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                }
            }
            for (f in sc.filters) {
                when (f) {
                    is FilterNodeState.Lowpass -> NativeAudioBridge.nativeAddBiquadFilter(
                        soundscapeId = sc.id,
                        filterId = f.id,
                        isHighpass = false,
                        cutoffHz = f.cutoffHz,
                        active = f.active,
                    )
                    is FilterNodeState.Highpass -> NativeAudioBridge.nativeAddBiquadFilter(
                        soundscapeId = sc.id,
                        filterId = f.id,
                        isHighpass = true,
                        cutoffHz = f.cutoffHz,
                        active = f.active,
                    )
                    is FilterNodeState.StereoWidth -> NativeAudioBridge.nativeAddStereoWidthFilter(
                        soundscapeId = sc.id,
                        filterId = f.id,
                        width = f.width,
                        active = f.active,
                    )
                    is FilterNodeState.Delay -> NativeAudioBridge.nativeAddDelayFilter(
                        soundscapeId = sc.id,
                        filterId = f.id,
                        leftDelayMs = f.leftDelayMs,
                        rightDelayMs = f.rightDelayMs,
                        active = f.active,
                    )
                    is FilterNodeState.Reverb -> NativeAudioBridge.nativeAddReverbFilter(
                        soundscapeId = sc.id,
                        filterId = f.id,
                        timeSec = f.timeSec,
                        decayRate = f.decayRate,
                        dryMix = f.dryMix,
                        wetMix = f.wetMix,
                        active = f.active,
                    )
                }
            }
        }
        NativeAudioBridge.nativeSetMasterVolume(scene.masterVolume)
        NativeAudioBridge.nativeCommitSceneUpdate()
    }

    fun updateParametersOnly(scene: MixerSceneState) {
        val mutes = SceneMixCalculator.computeEffectiveMutes(scene)
        NativeAudioBridge.nativeSetMasterVolume(scene.masterVolume)
        for (sc in scene.soundscapes) {
            NativeAudioBridge.nativeUpdateSoundscapeMix(
                soundscapeId = sc.id,
                volume = sc.volume,
                effectiveMuted = mutes.soundscapeMuted[sc.id] ?: false,
            )
            for (src in sc.sources) {
                val effMuted = mutes.sourceMuted[src.id] ?: false
                if (src.isInterval) {
                    NativeAudioBridge.nativeUpdateIntervalNode(
                        nodeId = src.id,
                        volume = src.volume,
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                } else {
                    NativeAudioBridge.nativeUpdateLoopingNode(
                        nodeId = src.id,
                        volume = src.volume,
                        pitch = src.pitch,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                }
            }
            for (f in sc.filters) {
                when (f) {
                    is FilterNodeState.Lowpass -> NativeAudioBridge.nativeUpdateBiquadFilter(f.id, f.cutoffHz, f.active)
                    is FilterNodeState.Highpass -> NativeAudioBridge.nativeUpdateBiquadFilter(f.id, f.cutoffHz, f.active)
                    is FilterNodeState.StereoWidth -> NativeAudioBridge.nativeUpdateStereoWidthFilter(f.id, f.width, f.active)
                    is FilterNodeState.Delay -> NativeAudioBridge.nativeUpdateDelayFilter(f.id, f.leftDelayMs, f.rightDelayMs, f.active)
                    is FilterNodeState.Reverb -> NativeAudioBridge.nativeUpdateReverbFilter(
                        f.id, f.timeSec, f.decayRate, f.dryMix, f.wetMix, f.active
                    )
                }
            }
        }
    }

    suspend fun startPlayback(): Boolean {
        ensureInitialized()
        return NativeAudioBridge.nativeStartPlayback()
    }

    suspend fun pausePlaybackWithFade() {
        NativeAudioBridge.nativePausePlayback()
        delay(100.milliseconds)
        NativeAudioBridge.nativePauseHardwareStream()
    }

    fun setSleepTimerGain(gain: Float) {
        NativeAudioBridge.nativeSetSleepTimerGain(gain)
    }

    fun shutdown() {
        NativeAudioBridge.nativeShutdownEngine()
        initialized = false
    }
}
