package com.dissolvecrux.app.audio

/**
 * JNI entrypoint wrapper for the C++20 Oboe native audio engine (`libdissolve_engine.so`).
 */
object NativeAudioBridge {
    const val SCOPE_POINT_COUNT: Int = 64
    const val TELEMETRY_FLOAT_COUNT: Int = 6 + SCOPE_POINT_COUNT * 2

    init {
        System.loadLibrary("dissolve_engine")
    }

    external fun nativeGetEngineBanner(): String

    external fun nativeInitEngine(): Boolean

    external fun nativeShutdownEngine()

    external fun nativeStartPlayback(): Boolean

    external fun nativePausePlayback()

    external fun nativePauseHardwareStream()

    external fun nativeRegisterClip(
        key: String,
        samples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
    )

    external fun nativeSetMasterVolume(volume: Float)

    external fun nativeSetChannelTrim(leftGain: Float, rightGain: Float)

    external fun nativeSetSleepTimerGain(gain: Float)

    external fun nativeSetRandomAlgorithm(mode: Int)

    external fun nativeSetNativePitch(enabled: Boolean)

    external fun nativeBeginSceneUpdate()

    external fun nativeAddSoundscape(
        id: String,
        name: String,
        volume: Float,
        effectiveMuted: Boolean,
    )

    external fun nativeAddIntervalSource(
        soundscapeId: String,
        nodeId: String,
        soundSetId: String,
        clipKeys: Array<String>,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeAddLoopingSource(
        soundscapeId: String,
        nodeId: String,
        soundSetId: String,
        clipKeys: Array<String>,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeAddBiquadFilter(
        soundscapeId: String,
        filterId: String,
        isHighpass: Boolean,
        cutoffHz: Float,
        active: Boolean,
    )

    external fun nativeAddStereoWidthFilter(
        soundscapeId: String,
        filterId: String,
        width: Float,
        active: Boolean,
    )

    external fun nativeAddDelayFilter(
        soundscapeId: String,
        filterId: String,
        leftDelayMs: Float,
        rightDelayMs: Float,
        active: Boolean,
    )

    external fun nativeAddReverbFilter(
        soundscapeId: String,
        filterId: String,
        timeSec: Float,
        decayRate: Float,
        dryMix: Float,
        wetMix: Float,
        active: Boolean,
    )

    external fun nativeAddAsmrFilter(
        soundscapeId: String,
        filterId: String,
        filterType: String,
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        active: Boolean,
    )

    external fun nativeCommitSceneUpdate()

    external fun nativeUpdateSoundscapeMix(
        soundscapeId: String,
        volume: Float,
        effectiveMuted: Boolean,
    )

    external fun nativeUpdateIntervalNode(
        nodeId: String,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeNudgeIntervalNode(nodeId: String)

    external fun nativeUpdateLoopingNode(
        nodeId: String,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeUpdateBiquadFilter(
        filterId: String,
        cutoffHz: Float,
        active: Boolean,
    )

    external fun nativeUpdateStereoWidthFilter(
        filterId: String,
        width: Float,
        active: Boolean,
    )

    external fun nativeUpdateDelayFilter(
        filterId: String,
        leftDelayMs: Float,
        rightDelayMs: Float,
        active: Boolean,
    )

    external fun nativeUpdateReverbFilter(
        filterId: String,
        timeSec: Float,
        decayRate: Float,
        dryMix: Float,
        wetMix: Float,
        active: Boolean,
    )

    external fun nativeUpdateAsmrFilter(
        filterId: String,
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        active: Boolean,
    )

    external fun nativeGetStreamSampleRate(): Int

    external fun nativeGetActiveVoiceCount(): Int

    external fun nativeGetXRunCount(): Int

    external fun nativeRetainClips(keptKeys: Array<String>)

    external fun nativeTriggerPreview(key: String, gain: Float = 0.85f): Boolean

    external fun nativeStopPreview()

    external fun nativeIsPreviewActive(): Boolean

    external fun nativeSetTelemetryEnabled(enabled: Boolean)

    external fun nativePollAudioTelemetry(outFloats: FloatArray)

    // Isolated offline faster-than-real-time ASMR audio renderer
    external fun nativeOfflineBegin(
        sampleRateHz: Int,
        randomMode: Int,
        nativePitch: Boolean,
        leftGain: Float,
        rightGain: Float,
        masterVolume: Float,
    )

    external fun nativeOfflineAddSoundscape(
        id: String,
        name: String,
        volume: Float,
        effectiveMuted: Boolean,
    )

    external fun nativeOfflineAddIntervalSource(
        soundscapeId: String,
        nodeId: String,
        soundSetId: String,
        clipKeys: Array<String>,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeOfflineAddLoopingSource(
        soundscapeId: String,
        nodeId: String,
        soundSetId: String,
        clipKeys: Array<String>,
        volume: Float,
        pitch: Float,
        intervalMinSec: Float,
        intervalMaxSec: Float,
        pitchMin: Float,
        pitchMax: Float,
        panMin: Float,
        panMax: Float,
        overlayEnabled: Boolean,
        overlayMin: Int,
        overlayMax: Int,
        active: Boolean,
        effectiveMuted: Boolean,
    )

    external fun nativeOfflineAddBiquadFilter(
        soundscapeId: String,
        filterId: String,
        isHighpass: Boolean,
        cutoffHz: Float,
        active: Boolean,
    )

    external fun nativeOfflineAddStereoWidthFilter(
        soundscapeId: String,
        filterId: String,
        width: Float,
        active: Boolean,
    )

    external fun nativeOfflineAddDelayFilter(
        soundscapeId: String,
        filterId: String,
        leftDelayMs: Float,
        rightDelayMs: Float,
        active: Boolean,
    )

    external fun nativeOfflineAddReverbFilter(
        soundscapeId: String,
        filterId: String,
        timeSec: Float,
        decayRate: Float,
        dryMix: Float,
        wetMix: Float,
        active: Boolean,
    )

    external fun nativeOfflineAddAsmrFilter(
        soundscapeId: String,
        filterId: String,
        filterType: String,
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        active: Boolean,
    )

    external fun nativeOfflinePrepare()

    external fun nativeOfflineRenderChunk(outInterleaved: FloatArray, numFrames: Int): Boolean

    external fun nativeOfflineEnd()
}
