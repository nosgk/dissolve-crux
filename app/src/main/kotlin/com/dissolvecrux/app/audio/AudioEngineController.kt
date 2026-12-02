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
 * Coordinates lazy parallel Ogg/local-audio->PCM decoding, clip preview audition,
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
                                    val decoded = OggAssetDecoder.decodeClip(context, clip)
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
                Log.i(
                    "DissolveAudio",
                    "Decoded $total audio material(s) in ${SystemClock.elapsedRealtime() - startedMs} ms",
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
                    val decoded = runCatching { OggAssetDecoder.decodeClip(context, clip) }.getOrNull()
                        ?: return@withLock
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
                        pitch = src.pitch,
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
                        intervalMinSec = src.intervalMinSec,
                        intervalMaxSec = src.intervalMaxSec,
                        pitchMin = src.pitchMin,
                        pitchMax = src.pitchMax,
                        panMin = src.panMin,
                        panMax = src.panMax,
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
