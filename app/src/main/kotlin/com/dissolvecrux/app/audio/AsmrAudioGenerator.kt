package com.dissolvecrux.app.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.SoundPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

enum class GeneratedAudioFormat(
    val extension: String,
    val mimeType: String,
) {
    M4A("m4a", "audio/mp4"),
    WAV("wav", "audio/wav"),
}

sealed interface AudioGenerationStatus {
    data object Idle : AudioGenerationStatus

    data class Preparing(
        val presetName: String,
        val clipCount: Int,
    ) : AudioGenerationStatus

    data class Rendering(
        val presetName: String,
        val progress: Float,
        val renderedSec: Int,
        val totalSec: Int,
    ) : AudioGenerationStatus

    data class Saving(
        val presetName: String,
    ) : AudioGenerationStatus

    data class Completed(
        val presetName: String,
        val fileName: String,
        val displayPath: String,
        val contentUriString: String,
        val durationSec: Int,
        val sizeBytes: Long,
        val format: GeneratedAudioFormat,
    ) : AudioGenerationStatus

    data class Failed(
        val message: String,
    ) : AudioGenerationStatus
}

/**
 * Faster-than-real-time offline ASMR audio renderer & exporter.
 * Drives an isolated native C++20 [AudioMixerEngine] session (100% bit-accurate DSP parity with
 * live playback, without interfering with active hardware playback) and encodes to M4A (AAC 192kbps)
 * or lossless 16-bit Stereo WAV saved cleanly to the user's Music/Dissolve directory.
 */
object AsmrAudioGenerator {
    const val SAMPLE_RATE_HZ: Int = 48_000
    const val CHANNELS: Int = 2
    const val CHUNK_FRAMES: Int = 4_096
    const val MIN_DURATION_SEC: Int = 5
    const val MAX_DURATION_SEC: Int = 7_200 // 120 minutes

    suspend fun generate(
        context: Context,
        engineController: AudioEngineController,
        pack: SoundPack,
        presetName: String,
        scene: MixerSceneState,
        durationSec: Int,
        format: GeneratedAudioFormat,
        customBaseName: String?,
        randomAlgorithm: RandomAlgorithmMode,
        nativePitchEnabled: Boolean,
        leftTrimDb: Float,
        rightTrimDb: Float,
        onStatus: (AudioGenerationStatus) -> Unit,
    ): AudioGenerationStatus = withContext(Dispatchers.IO) {
        val safeDurationSec = durationSec.coerceIn(MIN_DURATION_SEC, MAX_DURATION_SEC)
        val setById = pack.soundSets.associateBy { it.id }
        val mutes = SceneMixCalculator.computeEffectiveMutes(scene)

        // Collect every clip key referenced by audible tracks in the selected preset.
        val requiredClipKeys = LinkedHashSet<String>()
        for (sc in scene.soundscapes) {
            if (mutes.soundscapeMuted[sc.id] == true) continue
            for (src in sc.sources) {
                if (!src.active || mutes.sourceMuted[src.id] == true) continue
                requiredClipKeys.addAll(src.resolveActiveClipKeys(setById[src.soundSetId]))
            }
        }

        if (requiredClipKeys.isEmpty()) {
            val failed = AudioGenerationStatus.Failed("NO_ACTIVE_SOURCES")
            onStatus(failed)
            return@withContext failed
        }

        onStatus(AudioGenerationStatus.Preparing(presetName = presetName, clipCount = requiredClipKeys.size))
        engineController.ensureInitialized()
        engineController.preloadClipKeys(pack, requiredClipKeys, reportProgress = false)
        coroutineContext.ensureActive()

        val tempFile = File(
            context.cacheDir,
            "dissolve_export_${System.currentTimeMillis()}.${format.extension}",
        )

        val totalFrames = safeDurationSec.toLong() * SAMPLE_RATE_HZ.toLong()
        val leftGain = ParamMapping.dbToLinearGain(leftTrimDb)
        val rightGain = ParamMapping.dbToLinearGain(rightTrimDb)

        try {
            // Configure isolated native C++20 DSP engine graph for this preset.
            NativeAudioBridge.nativeOfflineBegin(
                sampleRateHz = SAMPLE_RATE_HZ,
                randomMode = randomAlgorithm.nativeCode,
                nativePitch = nativePitchEnabled,
                leftGain = leftGain,
                rightGain = rightGain,
                masterVolume = scene.masterVolume,
            )

            for (sc in scene.soundscapes) {
                val scMuted = mutes.soundscapeMuted[sc.id] ?: false
                NativeAudioBridge.nativeOfflineAddSoundscape(
                    id = sc.id,
                    name = sc.name,
                    volume = sc.volume,
                    effectiveMuted = scMuted,
                )
                if (scMuted) continue
                for (src in sc.sources) {
                    val keys = src.resolveActiveClipKeys(setById[src.soundSetId]).toTypedArray()
                    val effMuted = mutes.sourceMuted[src.id] ?: false
                    val (ovMin, ovMax) = src.normalizedOverlayRange()
                    if (src.isInterval) {
                        NativeAudioBridge.nativeOfflineAddIntervalSource(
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
                        NativeAudioBridge.nativeOfflineAddLoopingSource(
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
                    addOfflineFilter(sc.id, f)
                }
            }
            NativeAudioBridge.nativeOfflinePrepare()

            when (format) {
                GeneratedAudioFormat.WAV -> renderToWav(
                    outFile = tempFile,
                    totalFrames = totalFrames,
                    totalSec = safeDurationSec,
                    presetName = presetName,
                    onStatus = onStatus,
                )
                GeneratedAudioFormat.M4A -> renderToM4a(
                    outFile = tempFile,
                    totalFrames = totalFrames,
                    totalSec = safeDurationSec,
                    presetName = presetName,
                    onStatus = onStatus,
                )
            }

            coroutineContext.ensureActive()
            onStatus(AudioGenerationStatus.Saving(presetName = presetName))

            val fallbackBase = buildDefaultBaseName(presetName, safeDurationSec)
            val finalFileName = sanitizeOutputFileName(
                baseName = customBaseName?.trim().takeUnless { it.isNullOrEmpty() } ?: fallbackBase,
                format = format,
            )
            val saved = saveToPublicMusic(context, tempFile, finalFileName, format)
            val completed = AudioGenerationStatus.Completed(
                presetName = presetName,
                fileName = finalFileName,
                displayPath = saved.displayPath,
                contentUriString = saved.uriString,
                durationSec = safeDurationSec,
                sizeBytes = saved.sizeBytes,
                format = format,
            )
            onStatus(completed)
            completed
        } finally {
            runCatching { NativeAudioBridge.nativeOfflineEnd() }
            runCatching { tempFile.delete() }
        }
    }

    private suspend fun renderToWav(
        outFile: File,
        totalFrames: Long,
        totalSec: Int,
        presetName: String,
        onStatus: (AudioGenerationStatus) -> Unit,
    ) {
        val floatBuf = FloatArray(CHUNK_FRAMES * CHANNELS)
        val pcmBytes = ByteArray(CHUNK_FRAMES * CHANNELS * 2)
        var renderedFrames = 0L
        var lastReportedPercent = -1

        BufferedOutputStream(FileOutputStream(outFile), 65_536).use { out ->
            out.write(buildWavHeader(0L, SAMPLE_RATE_HZ, CHANNELS, 16))
            while (renderedFrames < totalFrames) {
                coroutineContext.ensureActive()
                val framesToRender = minOf(CHUNK_FRAMES.toLong(), totalFrames - renderedFrames).toInt()
                val ok = NativeAudioBridge.nativeOfflineRenderChunk(floatBuf, framesToRender)
                if (!ok) error("Native offline renderer aborted")

                encodeChunkToPcm16Le(
                    floatBuf = floatBuf,
                    frames = framesToRender,
                    startFrameIndex = renderedFrames,
                    totalFrames = totalFrames,
                    outPcmBytes = pcmBytes,
                )
                out.write(pcmBytes, 0, framesToRender * CHANNELS * 2)
                renderedFrames += framesToRender

                val pct = ((renderedFrames * 100L) / totalFrames).toInt().coerceIn(0, 100)
                if (pct != lastReportedPercent) {
                    lastReportedPercent = pct
                    onStatus(
                        AudioGenerationStatus.Rendering(
                            presetName = presetName,
                            progress = renderedFrames.toFloat() / totalFrames.toFloat(),
                            renderedSec = (renderedFrames / SAMPLE_RATE_HZ).toInt().coerceAtMost(totalSec),
                            totalSec = totalSec,
                        ),
                    )
                }
            }
            out.flush()
        }

        val dataSizeBytes = totalFrames * CHANNELS.toLong() * 2L
        RandomAccessFile(outFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(buildWavHeader(dataSizeBytes, SAMPLE_RATE_HZ, CHANNELS, 16))
        }
    }

    private suspend fun renderToM4a(
        outFile: File,
        totalFrames: Long,
        totalSec: Int,
        presetName: String,
        onStatus: (AudioGenerationStatus) -> Unit,
    ) {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            SAMPLE_RATE_HZ,
            CHANNELS,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK_FRAMES * CHANNELS * 2)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerTrackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        fun drainOutput(endOfStream: Boolean) {
            val timeoutUs = if (endOfStream) 10_000L else 0L
            var guard = 0
            while (guard++ < 4096) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxerTrackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted && muxerTrackIndex >= 0
                        ) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(muxerTrackIndex, outBuf, bufferInfo)
                        }
                        val eosReached = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (eosReached) break
                    }
                    else -> break
                }
            }
        }

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val floatBuf = FloatArray(CHUNK_FRAMES * CHANNELS)
            val pcmBytes = ByteArray(CHUNK_FRAMES * CHANNELS * 2)
            var renderedFrames = 0L
            var fedFrames = 0L
            var lastReportedPercent = -1

            while (renderedFrames < totalFrames) {
                coroutineContext.ensureActive()
                val framesToRender = minOf(CHUNK_FRAMES.toLong(), totalFrames - renderedFrames).toInt()
                val ok = NativeAudioBridge.nativeOfflineRenderChunk(floatBuf, framesToRender)
                if (!ok) error("Native offline renderer aborted")

                encodeChunkToPcm16Le(
                    floatBuf = floatBuf,
                    frames = framesToRender,
                    startFrameIndex = renderedFrames,
                    totalFrames = totalFrames,
                    outPcmBytes = pcmBytes,
                )
                val totalChunkBytes = framesToRender * CHANNELS * 2
                var byteOffset = 0
                while (byteOffset < totalChunkBytes) {
                    coroutineContext.ensureActive()
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val writable = minOf(inBuf.remaining(), totalChunkBytes - byteOffset)
                            val alignedWritable = writable - (writable % (CHANNELS * 2))
                            val chunkLen = if (alignedWritable > 0) alignedWritable else minOf(inBuf.remaining(), totalChunkBytes - byteOffset)
                            inBuf.put(pcmBytes, byteOffset, chunkLen)
                            val ptsUs = (fedFrames * 1_000_000L) / SAMPLE_RATE_HZ.toLong()
                            codec.queueInputBuffer(inIdx, 0, chunkLen, ptsUs, 0)
                            byteOffset += chunkLen
                            fedFrames += (chunkLen / (CHANNELS * 2)).toLong()
                        }
                    }
                    drainOutput(endOfStream = false)
                }

                renderedFrames += framesToRender
                val pct = ((renderedFrames * 100L) / totalFrames).toInt().coerceIn(0, 100)
                if (pct != lastReportedPercent) {
                    lastReportedPercent = pct
                    onStatus(
                        AudioGenerationStatus.Rendering(
                            presetName = presetName,
                            progress = renderedFrames.toFloat() / totalFrames.toFloat(),
                            renderedSec = (renderedFrames / SAMPLE_RATE_HZ).toInt().coerceAtMost(totalSec),
                            totalSec = totalSec,
                        ),
                    )
                }
            }

            // Signal EOS and drain remaining AAC packets
            var eosQueued = false
            var eosAttempts = 0
            while (!eosQueued && eosAttempts++ < 100) {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val ptsUs = (fedFrames * 1_000_000L) / SAMPLE_RATE_HZ.toLong()
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                } else {
                    drainOutput(endOfStream = false)
                }
            }
            drainOutput(endOfStream = true)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private data class SavedFileInfo(
        val displayPath: String,
        val uriString: String,
        val sizeBytes: Long,
    )

    private fun saveToPublicMusic(
        context: Context,
        tempFile: File,
        fileName: String,
        format: GeneratedAudioFormat,
    ): SavedFileInfo {
        val sizeBytes = tempFile.length()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Dissolve")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore audio entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out, 65_536) }
                } ?: error("Failed to open MediaStore output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                return SavedFileInfo(
                    displayPath = "Music/Dissolve/$fileName",
                    uriString = uri.toString(),
                    sizeBytes = sizeBytes,
                )
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        }

        val dir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir,
            "Dissolve",
        ).apply { mkdirs() }
        val destFile = File(dir, fileName)
        tempFile.inputStream().use { input ->
            destFile.outputStream().use { out -> input.copyTo(out, 65_536) }
        }
        return SavedFileInfo(
            displayPath = destFile.absolutePath,
            uriString = Uri.fromFile(destFile).toString(),
            sizeBytes = destFile.length(),
        )
    }

    private fun addOfflineFilter(soundscapeId: String, f: FilterNodeState) {
        when (f) {
            is FilterNodeState.Lowpass -> NativeAudioBridge.nativeOfflineAddBiquadFilter(
                soundscapeId, f.id, false, f.cutoffHz, f.active,
            )
            is FilterNodeState.Highpass -> NativeAudioBridge.nativeOfflineAddBiquadFilter(
                soundscapeId, f.id, true, f.cutoffHz, f.active,
            )
            is FilterNodeState.StereoWidth -> NativeAudioBridge.nativeOfflineAddStereoWidthFilter(
                soundscapeId, f.id, f.width, f.active,
            )
            is FilterNodeState.Delay -> NativeAudioBridge.nativeOfflineAddDelayFilter(
                soundscapeId, f.id, f.leftDelayMs, f.rightDelayMs, f.active,
            )
            is FilterNodeState.Reverb -> NativeAudioBridge.nativeOfflineAddReverbFilter(
                soundscapeId, f.id, f.timeSec, f.decayRate, f.dryMix, f.wetMix, f.active,
            )
            is FilterNodeState.BinauralOrbit -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "BinauralOrbit", f.rateHz, f.depth, f.headShadow, f.mix, f.active,
            )
            is FilterNodeState.ProximityPull -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "ProximityPull", f.distance, f.warmth, f.motionRateHz, f.motionDepth, f.active,
            )
            is FilterNodeState.OrganicDrift -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "OrganicDrift", f.driftSpeed, f.spread, f.cloudMix, f.headShadow, f.active,
            )
            is FilterNodeState.DopplerSweep -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "DopplerSweep", f.sweepRateHz, f.dopplerIntensity, f.sweepWidth, f.mix, f.active,
            )
            is FilterNodeState.Occlusion -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "OcclusionFilter", f.depth, f.warmth, f.pressureRumble, f.mix, f.active,
            )
            is FilterNodeState.BoneConduction -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "BoneConduction", f.cavitySize, f.bodyResonance, f.damping, f.mix, f.active,
            )
            is FilterNodeState.MicroSpaceReverb -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "MicroSpaceReverb", f.spaceType.toFloat(), f.roomTightness, f.damping, f.wetMix, f.active,
            )
            is FilterNodeState.ParallelIntimateComp -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "ParallelIntimateComp", f.lift, f.detailMix, f.softness, f.noiseFloorGuard, f.active,
            )
            is FilterNodeState.SilkyDeEsser -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "SilkyDeEsser", f.silkAmount, f.sibilanceFreqHz, f.airTilt, f.warmth, f.active,
            )
            is FilterNodeState.TactileSubBass -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "TactileSubBass", f.subDepth, f.tubeWarmth, f.subFreqHz, f.mix, f.active,
            )
            is FilterNodeState.PingPongEcho -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "PingPongEcho", f.delayMs, f.feedback, f.dampingHz, f.wetMix, f.active,
            )
            is FilterNodeState.GranularMelt -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "GranularMelt", f.pitchRatio, f.grainMs, f.meltWash, f.wetMix, f.active,
            )
            is FilterNodeState.BreathingModulator -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "BreathingModulator", f.breathsPerMin, f.inhaleRatio, f.depth, f.toneSweep, f.active,
            )
            is FilterNodeState.BinauralBeats -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "BinauralBeats", f.carrierHz, f.beatHz, f.level, f.warmth, f.active,
            )
            is FilterNodeState.Whisperizer -> NativeAudioBridge.nativeOfflineAddAsmrFilter(
                soundscapeId, f.id, "Whisperizer", f.whisperMix, f.breathColor, f.articulation, f.airBoost, f.active,
            )
        }
    }

    // =========================================================================
    // Pure-JVM Testable Audio Encoding & Envelope Utilities
    // =========================================================================

    fun encodeChunkToPcm16Le(
        floatBuf: FloatArray,
        frames: Int,
        startFrameIndex: Long,
        totalFrames: Long,
        outPcmBytes: ByteArray,
    ) {
        var outIdx = 0
        for (i in 0 until frames) {
            val gain = computeFadeGain(startFrameIndex + i.toLong(), totalFrames, SAMPLE_RATE_HZ)
            val l = (floatBuf[i * 2] * gain).coerceIn(-1f, 1f)
            val r = (floatBuf[i * 2 + 1] * gain).coerceIn(-1f, 1f)
            val sL = (l * 32767f).roundToInt().coerceIn(-32768, 32767)
            val sR = (r * 32767f).roundToInt().coerceIn(-32768, 32767)
            outPcmBytes[outIdx++] = (sL and 0xFF).toByte()
            outPcmBytes[outIdx++] = ((sL shr 8) and 0xFF).toByte()
            outPcmBytes[outIdx++] = (sR and 0xFF).toByte()
            outPcmBytes[outIdx++] = ((sR shr 8) and 0xFF).toByte()
        }
    }

    /**
     * Smooth raised-cosine fade-in (up to 1.5s) & fade-out (up to 2.5s) preventing clicks at clip edges.
     */
    fun computeFadeGain(frameIndex: Long, totalFrames: Long, sampleRateHz: Int): Float {
        if (totalFrames <= 0L || sampleRateHz <= 0) return 1f
        val fadeInFrames = minOf((sampleRateHz * 1.5).toLong(), totalFrames / 6L).coerceAtLeast(1L)
        val fadeOutFrames = minOf((sampleRateHz * 2.5).toLong(), totalFrames / 5L).coerceAtLeast(1L)
        var g = 1f
        if (frameIndex < fadeInFrames) {
            val u = frameIndex.toDouble() / fadeInFrames.toDouble()
            g *= (0.5 - 0.5 * cos(PI * u)).toFloat()
        }
        val rem = totalFrames - 1L - frameIndex
        if (rem < fadeOutFrames) {
            val u = rem.coerceAtLeast(0L).toDouble() / fadeOutFrames.toDouble()
            g *= (0.5 - 0.5 * cos(PI * u)).toFloat()
        }
        return g.coerceIn(0f, 1f)
    }

    /**
     * Constructs a standard 44-byte RIFF/WAVE PCM header.
     */
    fun buildWavHeader(
        dataSizeBytes: Long,
        sampleRateHz: Int,
        channels: Int,
        bitsPerSample: Int,
    ): ByteArray {
        val safeData = dataSizeBytes.coerceIn(0L, 0x7FFF_FFFFL - 36L).toInt()
        val riffChunkSize = 36 + safeData
        val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put('R'.code.toByte()).put('I'.code.toByte()).put('F'.code.toByte()).put('F'.code.toByte())
        bb.putInt(riffChunkSize)
        bb.put('W'.code.toByte()).put('A'.code.toByte()).put('V'.code.toByte()).put('E'.code.toByte())
        bb.put('f'.code.toByte()).put('m'.code.toByte()).put('t'.code.toByte()).put(' '.code.toByte())
        bb.putInt(16) // PCM fmt subchunk size
        bb.putShort(1) // AudioFormat = 1 (PCM)
        bb.putShort(channels.toShort())
        bb.putInt(sampleRateHz)
        bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put('d'.code.toByte()).put('a'.code.toByte()).put('t'.code.toByte()).put('a'.code.toByte())
        bb.putInt(safeData)
        return bb.array()
    }

    fun buildDefaultBaseName(presetName: String, durationSec: Int): String {
        val stamp = SimpleDateFormat("MMdd_HHmm", Locale.US).format(Date())
        val durTag = if (durationSec >= 60 && durationSec % 60 == 0) {
            "${durationSec / 60}m"
        } else {
            "${durationSec}s"
        }
        return "Dissolve_${presetName}_${durTag}_$stamp"
    }

    fun sanitizeOutputFileName(baseName: String, format: GeneratedAudioFormat): String {
        val stripped = baseName
            .trim()
            .removeSuffix(".${format.extension}")
            .removeSuffix(".${format.extension.uppercase(Locale.US)}")
            .replace(Regex("""[\\/:*?"<>|\r\n\t]+"""), "_")
            .replace(Regex("""\s+"""), "_")
            .trim('_', '.')
            .take(64)
            .ifEmpty { "Dissolve_ASMR" }
        return "$stripped.${format.extension}"
    }
}
