package com.dissolvecrux.app.data

import android.content.Context
import com.dissolvecrux.app.audio.OggAssetDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Extracts and caches 48-segment normalized peak envelopes from bundled Ogg clips
 * with zero-jank deterministic acoustic silhouettes before lazy decode completes.
 */
object WaveformEnvelopeCache {
    const val BAR_COUNT: Int = 48

    private val decodedCache = ConcurrentHashMap<String, List<Float>>()
    private val fallbackCache = ConcurrentHashMap<String, List<Float>>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val decodeSemaphore = Semaphore(2)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun getEnvelope(soundSetId: String, isLooping: Boolean): List<Float> {
        decodedCache[soundSetId]?.let { return it }
        return fallbackCache.getOrPut(soundSetId) {
            generateAcousticFallback(soundSetId, isLooping)
        }
    }

    fun hasRealEnvelope(soundSetId: String): Boolean = decodedCache.containsKey(soundSetId)

    fun recordFromPcm(soundSetId: String, samples: ShortArray, channels: Int) {
        if (soundSetId.isBlank() || decodedCache.containsKey(soundSetId) || samples.isEmpty()) return
        val env = computeNormalizedBars(samples, channels.coerceIn(1, 2))
        if (decodedCache.putIfAbsent(soundSetId, env) == null) {
            _revision.value += 1
        }
    }

    suspend fun ensureEnvelopeLoaded(context: Context, set: SoundSetDefinition) {
        if (decodedCache.containsKey(set.id) || set.clips.isEmpty()) return
        if (!inFlight.add(set.id)) return
        try {
            withContext(Dispatchers.IO) {
                decodeSemaphore.withPermit {
                    if (decodedCache.containsKey(set.id)) return@withPermit
                    val representative = set.clips.minByOrNull {
                        abs(it.durationSec - 3.0)
                    } ?: set.clips.first()
                    runCatching {
                        val pcm = OggAssetDecoder.decodeAsset(context, representative.assetPath)
                        recordFromPcm(set.id, pcm.samples, pcm.channels)
                    }
                }
            }
        } finally {
            inFlight.remove(set.id)
        }
    }

    fun computeNormalizedBars(samples: ShortArray, channels: Int, barCount: Int = BAR_COUNT): List<Float> {
        val totalFrames = (samples.size / channels).coerceAtLeast(1)
        val out = FloatArray(barCount)
        var globalMax = 1e-4f

        for (b in 0 until barCount) {
            val startFrame = ((b.toLong() * totalFrames) / barCount).toInt()
            val endFrame = (((b + 1L) * totalFrames) / barCount).toInt().coerceAtLeast(startFrame + 1)
            val span = (endFrame - startFrame).coerceAtLeast(1)
            val stride = (span / 96).coerceAtLeast(1)

            var peak = 0f
            var sumSq = 0.0
            var count = 0
            var f = startFrame
            while (f < endFrame && f < totalFrames) {
                val base = f * channels
                val s0 = abs(samples[base].toInt()) / 32768f
                val amp = if (channels == 2 && base + 1 < samples.size) {
                    val s1 = abs(samples[base + 1].toInt()) / 32768f
                    maxOf(s0, s1)
                } else {
                    s0
                }
                if (amp > peak) peak = amp
                sumSq += amp * amp
                count++
                f += stride
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
            val blended = peak * 0.62f + rms * 0.38f
            out[b] = blended
            if (blended > globalMax) globalMax = blended
        }

        return List(barCount) { idx ->
            (out[idx] / globalMax).coerceIn(0.05f, 1.0f)
        }
    }

    private fun generateAcousticFallback(soundSetId: String, isLooping: Boolean): List<Float> {
        val hash = soundSetId.fold(2166136261L) { acc, ch ->
            (acc xor ch.code.toLong()) * 16777619L
        }
        val f1 = 2.2 + ((hash and 0xFF) / 255.0) * 3.8
        val f2 = 6.5 + (((hash shr 8) and 0xFF) / 255.0) * 7.5
        val phase = (((hash shr 16) and 0xFF) / 255.0) * 6.28318

        return List(BAR_COUNT) { i ->
            val t = i.toDouble() / (BAR_COUNT - 1).coerceAtLeast(1)
            val window = if (isLooping) {
                0.58 + 0.32 * sin(t * 6.28318 + phase)
            } else {
                // Organic transient burst profile for one-shot ASMR clips
                val env = sin(t * 3.1415926)
                0.15 + 0.85 * env * env
            }
            val mod = 0.55 + 0.28 * abs(sin(t * f1 * 3.14159 + phase)) +
                0.22 * abs(cos(t * f2 * 3.14159 - phase * 0.7))
            val jitter = (((hash shr (i % 24)) and 0x7).toFloat() / 7f) * 0.14f
            (window * mod + jitter).toFloat().coerceIn(0.08f, 0.96f)
        }
    }
}
