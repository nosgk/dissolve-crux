package com.dissolvecrux.app.audio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
 * Coordinates lazy parallel Ogg->PCM asset decoding, clip preview audition,
 * cache pruning, and lock-free synchronization with Oboe.
 */
class AudioEngineController(
    private val context: Context,
) {
    private val decodeMutex = Mutex()
    private val loadedClipKeys = Collections.synchronizedSet(LinkedHashSet<String>())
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

    fun hasAllClipsLoaded(track: SourceTrackState, pack: SoundPack): Boolean {
        val set = pack.soundSets.firstOrNull { it.id == track.soundSetId } ?: return true
        return track.resolveActiveClipKeys(set).all { loadedClipKeys.contains(it) }
    }

    /**
     * Returns priority (first [priorityPerTrack] clips per active track) and deferred remaining
     * active clip keys for progressive streaming without blocking playback startup.
     */
    fun planSceneClipLoads(
        scene: MixerSceneState,
        pack: SoundPack,
        priorityPerTrack: Int = 8,
    ): Pair<List<String>, List<String>> {
        val setById = pack.soundSets.associateBy { it.id }
        val mutes = SceneMixCalculator.computeEffectiveMutes(scene)
        val priority = LinkedHashSet<String>()
        val deferred = LinkedHashSet<String>()

        for (sc in scene.soundscapes) {
            if (mutes.soundscapeMuted[sc.id] == true) continue
            for (src in sc.sources) {
                if (!src.active || mutes.sourceMuted[src.id] == true) continue
                val keys = src.resolveActiveClipKeys(setById[src.soundSetId])
                keys.forEachIndexed { idx, key ->
                    if (!loadedClipKeys.contains(key)) {
                        if (idx < priorityPerTrack) {
                            priority.add(key)
                        } else if (key !in priority) {
                            deferred.add(key)
                        }
                    }
                }
            }
        }
        deferred.removeAll(priority)
        return priority.toList() to deferred.toList()
    }

    fun nudgeIntervalTrackSoon(nodeId: String) {
        NativeAudioBridge.nativeNudgeIntervalNode(nodeId)
    }

    suspend fun preloadClipKeys(
        pack: SoundPack,
        clipKeys: Collection<String>,
        reportProgress: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        if (clipKeys.isEmpty()) return@withContext
        val clipByKey = pack.soundSets
            .asSequence()
            .flatMap { set -> set.clips.asSequence().map { clip -> clip.key to (set.id to clip) } }
            .toMap()

        val targetSet = clipKeys.toHashSet()
        decodeMutex.withLock {
            val missingClips = targetSet
                .asSequence()
                .filter { !loadedClipKeys.contains(it) }
                .mapNotNull { clipByKey[it] }
                .toList()
            if (missingClips.isEmpty()) return@withLock

            val startedMs = SystemClock.elapsedRealtime()
            val total = missingClips.size
            val doneCount = AtomicInteger(0)
            if (reportProgress) {
                _preloadProgress.value = 0 to total
            }

            val semaphore = Semaphore(4)
            try {
                coroutineScope {
                    missingClips.map { (setId, clip) ->
                        async(Dispatchers.IO) {
                            coroutineContext.ensureActive()
                            semaphore.withPermit {
                                coroutineContext.ensureActive()
                                val decoded = OggAssetDecoder.decodeAsset(context, clip.assetPath)
                                WaveformEnvelopeCache.recordFromPcm(
                                    soundSetId = setId,
                                    samples = decoded.samples,
                                    channels = decoded.channels,
                                )
                                NativeAudioBridge.nativeRegisterClip(
                                    key = clip.key,
                                    samples = decoded.samples,
                                    sampleRateHz = decoded.sampleRateHz,
                                    channels = decoded.channels,
                                )
                                loadedClipKeys.add(clip.key)
                                if (reportProgress) {
                                    _preloadProgress.value = doneCount.incrementAndGet() to total
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                if (reportProgress) {
                    _preloadProgress.value = null
                }
                Log.i(
                    "DissolveAudio",
                    "Decoded $total Ogg clip(s) in ${SystemClock.elapsedRealtime() - startedMs} ms",
                )
            }
        }
    }

    suspend fun preloadSoundSets(pack: SoundPack, soundSetIds: Set<String>) {
        val keys = pack.soundSets
            .asSequence()
            .filter { it.id in soundSetIds }
            .flatMap { it.clips.asSequence() }
            .map { it.key }
            .toList()
        preloadClipKeys(pack, keys)
    }

    suspend fun previewClip(clip: AudioClipSpec, gain: Float = 0.85f): Boolean = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (!loadedClipKeys.contains(clip.key)) {
            decodeMutex.withLock {
                if (!loadedClipKeys.contains(clip.key)) {
                    val decoded = OggAssetDecoder.decodeAsset(context, clip.assetPath)
                    NativeAudioBridge.nativeRegisterClip(
                        key = clip.key,
                        samples = decoded.samples,
                        sampleRateHz = decoded.sampleRateHz,
                        channels = decoded.channels,
                    )
                    loadedClipKeys.add(clip.key)
                }
            }
        }
        NativeAudioBridge.nativeTriggerPreview(clip.key, gain)
    }

    fun stopPreview() {
        NativeAudioBridge.nativeStopPreview()
    }

    /**
     * Keeps active scene clips and trims surplus inactive decoded clips when memory cache grows large.
     */
    fun pruneUnusedClips(scene: MixerSceneState, pack: SoundPack, maxCachedClips: Int = 160) {
        val snapshotSize = synchronized(loadedClipKeys) { loadedClipKeys.size }
        if (snapshotSize <= maxCachedClips) return

        val setById = pack.soundSets.associateBy { it.id }
        val activeKeys = HashSet<String>()
        for (sc in scene.soundscapes) {
            for (src in sc.sources) {
                activeKeys.addAll(src.resolveActiveClipKeys(setById[src.soundSetId]))
            }
        }

        val retained = synchronized(loadedClipKeys) {
            val recentInactive = loadedClipKeys
                .filter { it !in activeKeys }
                .takeLast((maxCachedClips - activeKeys.size).coerceAtLeast(32))
            val keep = (activeKeys + recentInactive).toHashSet()
            loadedClipKeys.retainAll(keep)
            keep.toTypedArray()
        }
        NativeAudioBridge.nativeRetainClips(retained)
    }

    /**
     * Commits full scene topology to C++ engine while preserving active node phase/delay state.
     * Preloads priority clips when requested; deferred clips may be loaded progressively afterward.
     */
    suspend fun syncScene(
        scene: MixerSceneState,
        pack: SoundPack,
        preloadPriority: Boolean = true,
    ) {
        if (preloadPriority) {
            val (priorityKeys, _) = planSceneClipLoads(scene, pack)
            if (priorityKeys.isNotEmpty()) {
                preloadClipKeys(pack, priorityKeys)
            }
        }
        commitNativeSceneGraph(scene, pack)
    }

    fun commitNativeSceneGraph(scene: MixerSceneState, pack: SoundPack) {
        val setById = pack.soundSets.associateBy { it.id }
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
                val keys = src.resolveActiveClipKeys(setById[src.soundSetId]).toTypedArray()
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

    fun setChannelTrimDb(leftDb: Float, rightDb: Float) {
        val lGain = ParamMapping.dbToLinearGain(leftDb)
        val rGain = ParamMapping.dbToLinearGain(rightDb)
        NativeAudioBridge.nativeSetChannelTrim(lGain, rGain)
    }

    fun shutdown() {
        NativeAudioBridge.nativeShutdownEngine()
        initialized = false
    }
}
