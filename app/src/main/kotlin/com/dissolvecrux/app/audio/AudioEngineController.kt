package com.dissolvecrux.app.audio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.TrueRandom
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

data class DecodePrecacheResult(
    val totalClips: Int,
    val cachedClips: Int,
    val newlyDecoded: Int,
    val lowSpaceStopped: Boolean,
)

/**
 * Coordinates lazy parallel Ogg/local-audio->PCM decoding backed by disk PCM decode caching,
 * clip preview audition, cache pruning, true-random mode sync, and lock-free Oboe sync.
 */
class AudioEngineController(
    private val context: Context,
) {
    private val decodeMutex = Mutex()
    private val loadedClipKeys = Collections.synchronizedSet(LinkedHashSet<String>())
    private val _preloadProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val preloadProgress: StateFlow<Pair<Int, Int>?> = _preloadProgress.asStateFlow()

    private val _decodeCacheStats = MutableStateFlow(DecodeCacheStats())
    val decodeCacheStats: StateFlow<DecodeCacheStats> = _decodeCacheStats.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var activeRandomMode: RandomAlgorithmMode = RandomAlgorithmMode.REDUCE_REPEAT

    @Volatile
    private var nativePitchEnabled: Boolean = false

    @Volatile
    private var telemetryEnabled: Boolean = true

    suspend fun ensureInitialized(): Boolean = withContext(Dispatchers.IO) {
        if (!initialized) {
            initialized = NativeAudioBridge.nativeInitEngine()
            if (initialized) {
                NativeAudioBridge.nativeSetRandomAlgorithm(activeRandomMode.nativeCode)
                NativeAudioBridge.nativeSetNativePitch(nativePitchEnabled)
                NativeAudioBridge.nativeSetTelemetryEnabled(telemetryEnabled)
            }
        }
        initialized
    }

    fun setRandomAlgorithm(mode: RandomAlgorithmMode) {
        activeRandomMode = mode
        if (initialized) {
            NativeAudioBridge.nativeSetRandomAlgorithm(mode.nativeCode)
        }
    }

    fun setNativePitchEnabled(enabled: Boolean) {
        nativePitchEnabled = enabled
        if (initialized) {
            NativeAudioBridge.nativeSetNativePitch(enabled)
        }
    }

    fun setTelemetryEnabled(enabled: Boolean) {
        telemetryEnabled = enabled
        if (initialized) {
            NativeAudioBridge.nativeSetTelemetryEnabled(enabled)
        }
    }

    suspend fun refreshDecodeCacheStats(): DecodeCacheStats = withContext(Dispatchers.IO) {
        val stats = AudioDecodeCache.computeStats(context)
        _decodeCacheStats.value = stats
        stats
    }

    suspend fun clearDecodeCache(): Long = withContext(Dispatchers.IO) {
        val freed = AudioDecodeCache.clear(context)
        _decodeCacheStats.value = AudioDecodeCache.computeStats(context)
        freed
    }

    /**
     * Pre-decodes all uncached audio clips in [pack] directly to the disk PCM cache
     * without retaining full PCM buffers in RAM. Safe to run concurrently with playback
     * and cleanly cancellable.
     */
    suspend fun precacheAllClips(
        pack: SoundPack,
        onProgress: (done: Int, total: Int, stats: DecodeCacheStats) -> Unit,
    ): DecodePrecacheResult = withContext(Dispatchers.IO) {
        val uniqueClips = LinkedHashMap<String, AudioClipSpec>()
        for (set in pack.soundSets) {
            for (clip in set.clips) {
                uniqueClips.putIfAbsent(clip.key, clip)
            }
        }
        val allClips = uniqueClips.values.toList()
        val total = allClips.size
        if (total == 0) {
            val stats = refreshDecodeCacheStats()
            return@withContext DecodePrecacheResult(0, 0, 0, lowSpaceStopped = false)
        }

        val cacheDir = AudioDecodeCache.cacheDir(context)
        val missing = ArrayList<AudioClipSpec>()
        var alreadyCached = 0
        for (clip in allClips) {
            coroutineContext.ensureActive()
            if (AudioDecodeCache.isCached(cacheDir, clip)) {
                alreadyCached++
            } else {
                missing.add(clip)
            }
        }

        val initialStats = AudioDecodeCache.computeStats(cacheDir)
        _decodeCacheStats.value = initialStats
        onProgress(alreadyCached, total, initialStats)

        if (missing.isEmpty()) {
            return@withContext DecodePrecacheResult(
                totalClips = total,
                cachedClips = alreadyCached,
                newlyDecoded = 0,
                lowSpaceStopped = false,
            )
        }

        val doneCounter = AtomicInteger(alreadyCached)
        val newlyDecoded = AtomicInteger(0)
        val lowSpaceFlag = AtomicBoolean(false)
        val semaphore = Semaphore(4)

        try {
            coroutineScope {
                missing.map { clip ->
                    async(Dispatchers.IO) {
                        coroutineContext.ensureActive()
                        if (lowSpaceFlag.get()) return@async
                        semaphore.withPermit {
                            coroutineContext.ensureActive()
                            if (lowSpaceFlag.get()) return@withPermit
                            val ok = runCatching {
                                AudioDecodeCache.ensurePrecached(context, clip)
                            }.onFailure { err ->
                                Log.w("DissolveAudio", "Precache failed for ${clip.key}: ${err.message}")
                            }.getOrDefault(false)

                            if (!ok && !AudioDecodeCache.hasSafeFreeSpace(cacheDir)) {
                                lowSpaceFlag.set(true)
                                return@withPermit
                            }
                            if (ok) {
                                newlyDecoded.incrementAndGet()
                            }
                            val nowDone = doneCounter.incrementAndGet()
                            if (nowDone == total || nowDone % 8 == 0) {
                                val liveStats = AudioDecodeCache.computeStats(cacheDir)
                                _decodeCacheStats.value = liveStats
                                onProgress(nowDone, total, liveStats)
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            val finalStats = AudioDecodeCache.computeStats(cacheDir)
            _decodeCacheStats.value = finalStats
            onProgress(doneCounter.get().coerceAtMost(total), total, finalStats)
        }

        DecodePrecacheResult(
            totalClips = total,
            cachedClips = (alreadyCached + newlyDecoded.get()).coerceAtMost(total),
            newlyDecoded = newlyDecoded.get(),
            lowSpaceStopped = lowSpaceFlag.get(),
        )
    }

    fun hasAllClipsLoaded(track: SourceTrackState, pack: SoundPack): Boolean {
        val set = pack.soundSets.firstOrNull { it.id == track.soundSetId } ?: return true
        return track.resolveActiveClipKeys(set).all { loadedClipKeys.contains(it) }
    }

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
                val unloaded = keys.filter { !loadedClipKeys.contains(it) }
                // True-random shuffle unloaded keys before slicing priority batch so cold-start picks aren't biased to index 0..7
                val randomizedUnloaded = if (unloaded.size > priorityPerTrack) {
                    unloaded.shuffled(TrueRandom)
                } else {
                    unloaded
                }
                randomizedUnloaded.forEachIndexed { idx, key ->
                    if (idx < priorityPerTrack) {
                        priority.add(key)
                    } else if (key !in priority) {
                        deferred.add(key)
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
        val clipByKey = LinkedHashMap<String, Pair<String, AudioClipSpec>>()
        for (set in pack.soundSets) {
            for (clip in set.clips) {
                clipByKey.putIfAbsent(clip.key, set.id to clip)
            }
        }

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
                                runCatching {
                                    val decoded = AudioDecodeCache.decodeOrLoad(context, clip)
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
                                }.onFailure { err ->
                                    Log.w("DissolveAudio", "Failed decoding clip ${clip.key}: ${err.message}")
                                }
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
                _decodeCacheStats.value = AudioDecodeCache.computeStats(context)
                Log.i(
                    "DissolveAudio",
                    "Loaded/decoded $total audio material(s) in ${SystemClock.elapsedRealtime() - startedMs} ms",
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
                    val decoded = runCatching { AudioDecodeCache.decodeOrLoad(context, clip) }.getOrNull()
                        ?: return@withLock
                    NativeAudioBridge.nativeRegisterClip(
                        key = clip.key,
                        samples = decoded.samples,
                        sampleRateHz = decoded.sampleRateHz,
                        channels = decoded.channels,
                    )
                    loadedClipKeys.add(clip.key)
                    _decodeCacheStats.value = AudioDecodeCache.computeStats(context)
                }
            }
        }
        NativeAudioBridge.nativeTriggerPreview(clip.key, gain)
    }

    fun stopPreview() {
        NativeAudioBridge.nativeStopPreview()
    }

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

        NativeAudioBridge.nativeSetRandomAlgorithm(activeRandomMode.nativeCode)
        NativeAudioBridge.nativeSetNativePitch(nativePitchEnabled)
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
                val (ovMin, ovMax) = src.normalizedOverlayRange()
                if (src.isInterval) {
                    NativeAudioBridge.nativeAddIntervalSource(
                        soundscapeId = sc.id,
                        nodeId = src.id,
                        soundSetId = src.soundSetId,
                        clipKeys = keys,
                        volume = src.volume,
                        pitch = src.pitch,
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        overlayEnabled = src.materialOverlayEnabled,
                        overlayMin = ovMin,
                        overlayMax = ovMax,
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
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        overlayEnabled = src.materialOverlayEnabled,
                        overlayMin = ovMin,
                        overlayMax = ovMax,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                }
            }
            for (f in sc.filters) {
                addNativeFilter(sc.id, f)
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
                val (ovMin, ovMax) = src.normalizedOverlayRange()
                if (src.isInterval) {
                    NativeAudioBridge.nativeUpdateIntervalNode(
                        nodeId = src.id,
                        volume = src.volume,
                        pitch = src.pitch,
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        overlayEnabled = src.materialOverlayEnabled,
                        overlayMin = ovMin,
                        overlayMax = ovMax,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                } else {
                    NativeAudioBridge.nativeUpdateLoopingNode(
                        nodeId = src.id,
                        volume = src.volume,
                        pitch = src.pitch,
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
                        overlayEnabled = src.materialOverlayEnabled,
                        overlayMin = ovMin,
                        overlayMax = ovMax,
                        active = src.active,
                        effectiveMuted = effMuted,
                    )
                }
            }
            for (f in sc.filters) {
                updateNativeFilter(f)
            }
        }
    }

    private fun addNativeFilter(soundscapeId: String, f: FilterNodeState) {
        when (f) {
            is FilterNodeState.Lowpass -> NativeAudioBridge.nativeAddBiquadFilter(
                soundscapeId, f.id, false, f.cutoffHz, f.active,
            )
            is FilterNodeState.Highpass -> NativeAudioBridge.nativeAddBiquadFilter(
                soundscapeId, f.id, true, f.cutoffHz, f.active,
            )
            is FilterNodeState.StereoWidth -> NativeAudioBridge.nativeAddStereoWidthFilter(
                soundscapeId, f.id, f.width, f.active,
            )
            is FilterNodeState.Delay -> NativeAudioBridge.nativeAddDelayFilter(
                soundscapeId, f.id, f.leftDelayMs, f.rightDelayMs, f.active,
            )
            is FilterNodeState.Reverb -> NativeAudioBridge.nativeAddReverbFilter(
                soundscapeId, f.id, f.timeSec, f.decayRate, f.dryMix, f.wetMix, f.active,
            )
            is FilterNodeState.BinauralOrbit -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "BinauralOrbit", f.rateHz, f.depth, f.headShadow, f.mix, f.active,
            )
            is FilterNodeState.ProximityPull -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "ProximityPull", f.distance, f.warmth, f.motionRateHz, f.motionDepth, f.active,
            )
            is FilterNodeState.OrganicDrift -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "OrganicDrift", f.driftSpeed, f.spread, f.cloudMix, f.headShadow, f.active,
            )
            is FilterNodeState.DopplerSweep -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "DopplerSweep", f.sweepRateHz, f.dopplerIntensity, f.sweepWidth, f.mix, f.active,
            )
            is FilterNodeState.Occlusion -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "OcclusionFilter", f.depth, f.warmth, f.pressureRumble, f.mix, f.active,
            )
            is FilterNodeState.BoneConduction -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "BoneConduction", f.cavitySize, f.bodyResonance, f.damping, f.mix, f.active,
            )
            is FilterNodeState.MicroSpaceReverb -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "MicroSpaceReverb", f.spaceType.toFloat(), f.roomTightness, f.damping, f.wetMix, f.active,
            )
            is FilterNodeState.ParallelIntimateComp -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "ParallelIntimateComp", f.lift, f.detailMix, f.softness, f.noiseFloorGuard, f.active,
            )
            is FilterNodeState.SilkyDeEsser -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "SilkyDeEsser", f.silkAmount, f.sibilanceFreqHz, f.airTilt, f.warmth, f.active,
            )
            is FilterNodeState.TactileSubBass -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "TactileSubBass", f.subDepth, f.tubeWarmth, f.subFreqHz, f.mix, f.active,
            )
            is FilterNodeState.PingPongEcho -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "PingPongEcho", f.delayMs, f.feedback, f.dampingHz, f.wetMix, f.active,
            )
            is FilterNodeState.GranularMelt -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "GranularMelt", f.pitchRatio, f.grainMs, f.meltWash, f.wetMix, f.active,
            )
            is FilterNodeState.BreathingModulator -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "BreathingModulator", f.breathsPerMin, f.inhaleRatio, f.depth, f.toneSweep, f.active,
            )
            is FilterNodeState.BinauralBeats -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "BinauralBeats", f.carrierHz, f.beatHz, f.level, f.warmth, f.active,
            )
            is FilterNodeState.Whisperizer -> NativeAudioBridge.nativeAddAsmrFilter(
                soundscapeId, f.id, "Whisperizer", f.whisperMix, f.breathColor, f.articulation, f.airBoost, f.active,
            )
        }
    }

    private fun updateNativeFilter(f: FilterNodeState) {
        when (f) {
            is FilterNodeState.Lowpass -> NativeAudioBridge.nativeUpdateBiquadFilter(f.id, f.cutoffHz, f.active)
            is FilterNodeState.Highpass -> NativeAudioBridge.nativeUpdateBiquadFilter(f.id, f.cutoffHz, f.active)
            is FilterNodeState.StereoWidth -> NativeAudioBridge.nativeUpdateStereoWidthFilter(f.id, f.width, f.active)
            is FilterNodeState.Delay -> NativeAudioBridge.nativeUpdateDelayFilter(f.id, f.leftDelayMs, f.rightDelayMs, f.active)
            is FilterNodeState.Reverb -> NativeAudioBridge.nativeUpdateReverbFilter(
                f.id, f.timeSec, f.decayRate, f.dryMix, f.wetMix, f.active,
            )
            is FilterNodeState.BinauralOrbit -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.rateHz, f.depth, f.headShadow, f.mix, f.active,
            )
            is FilterNodeState.ProximityPull -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.distance, f.warmth, f.motionRateHz, f.motionDepth, f.active,
            )
            is FilterNodeState.OrganicDrift -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.driftSpeed, f.spread, f.cloudMix, f.headShadow, f.active,
            )
            is FilterNodeState.DopplerSweep -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.sweepRateHz, f.dopplerIntensity, f.sweepWidth, f.mix, f.active,
            )
            is FilterNodeState.Occlusion -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.depth, f.warmth, f.pressureRumble, f.mix, f.active,
            )
            is FilterNodeState.BoneConduction -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.cavitySize, f.bodyResonance, f.damping, f.mix, f.active,
            )
            is FilterNodeState.MicroSpaceReverb -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.spaceType.toFloat(), f.roomTightness, f.damping, f.wetMix, f.active,
            )
            is FilterNodeState.ParallelIntimateComp -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.lift, f.detailMix, f.softness, f.noiseFloorGuard, f.active,
            )
            is FilterNodeState.SilkyDeEsser -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.silkAmount, f.sibilanceFreqHz, f.airTilt, f.warmth, f.active,
            )
            is FilterNodeState.TactileSubBass -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.subDepth, f.tubeWarmth, f.subFreqHz, f.mix, f.active,
            )
            is FilterNodeState.PingPongEcho -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.delayMs, f.feedback, f.dampingHz, f.wetMix, f.active,
            )
            is FilterNodeState.GranularMelt -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.pitchRatio, f.grainMs, f.meltWash, f.wetMix, f.active,
            )
            is FilterNodeState.BreathingModulator -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.breathsPerMin, f.inhaleRatio, f.depth, f.toneSweep, f.active,
            )
            is FilterNodeState.BinauralBeats -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.carrierHz, f.beatHz, f.level, f.warmth, f.active,
            )
            is FilterNodeState.Whisperizer -> NativeAudioBridge.nativeUpdateAsmrFilter(
                f.id, f.whisperMix, f.breathColor, f.articulation, f.airBoost, f.active,
            )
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
