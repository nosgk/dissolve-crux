package com.dissolvecrux.app.audio

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Immutable UI-safe snapshot of real-time stereo audio telemetry and scrolling bar-meter history.
 */
@Immutable
data class AudioTelemetrySnapshot(
    val peakL: Float = 0f,
    val peakR: Float = 0f,
    val rmsL: Float = 0f,
    val rmsR: Float = 0f,
    val peakHoldL: Float = 0f,
    val peakHoldR: Float = 0f,
    val activeVoices: Int = 0,
    val stereoCorrelation: Float = 0f,
    val scopeL: List<Float> = EmptyScope,
    val scopeR: List<Float> = EmptyScope,
    val meterBarsL: List<Float> = EmptyBars,
    val meterBarsR: List<Float> = EmptyBars,
) {
    val peakDbL: Float get() = amplitudeToDb(peakL)
    val peakDbR: Float get() = amplitudeToDb(peakR)

    companion object {
        const val METER_HISTORY_BARS: Int = 36
        const val MIN_METER_DB: Float = -42f

        val EmptyScope: List<Float> = List(NativeAudioBridge.SCOPE_POINT_COUNT) { 0f }
        val EmptyBars: List<Float> = List(METER_HISTORY_BARS) { 0f }
        val Silent = AudioTelemetrySnapshot()

        fun amplitudeToDb(amp: Float, floorDb: Float = MIN_METER_DB): Float {
            if (amp <= 1e-5f) return floorDb
            return (20f * log10(amp)).coerceIn(floorDb, 6f)
        }

        fun normalizedMeterLevel(amp: Float, floorDb: Float = MIN_METER_DB): Float {
            val db = amplitudeToDb(amp, floorDb)
            return ((db - floorDb) / (0f - floorDb)).coerceIn(0f, 1f)
        }
    }
}

/**
 * Stateful accumulator maintaining scrolling meter bars & peak-hold decay on the UI side.
 */
class AudioTelemetryTracker {
    private val rawBuf = FloatArray(NativeAudioBridge.TELEMETRY_FLOAT_COUNT)
    private val barsL = FloatArray(AudioTelemetrySnapshot.METER_HISTORY_BARS)
    private val barsR = FloatArray(AudioTelemetrySnapshot.METER_HISTORY_BARS)
    private var holdL = 0f
    private var holdR = 0f

    fun pollFromNative(): AudioTelemetrySnapshot {
        NativeAudioBridge.nativePollAudioTelemetry(rawBuf)
        val pL = rawBuf[0].coerceIn(0f, 1.2f)
        val pR = rawBuf[1].coerceIn(0f, 1.2f)
        val rL = rawBuf[2].coerceIn(0f, 1.2f)
        val rR = rawBuf[3].coerceIn(0f, 1.2f)
        val voices = rawBuf[4].toInt().coerceAtLeast(0)
        val corr = rawBuf[5].coerceIn(-1f, 1f)

        holdL = maxOf(pL, holdL * 0.965f).let { if (it < 1e-4f) 0f else it }
        holdR = maxOf(pR, holdR * 0.965f).let { if (it < 1e-4f) 0f else it }

        val normL = AudioTelemetrySnapshot.normalizedMeterLevel(pL * 0.65f + rL * 0.35f)
        val normR = AudioTelemetrySnapshot.normalizedMeterLevel(pR * 0.65f + rR * 0.35f)

        System.arraycopy(barsL, 1, barsL, 0, barsL.size - 1)
        System.arraycopy(barsR, 1, barsR, 0, barsR.size - 1)
        barsL[barsL.lastIndex] = normL
        barsR[barsR.lastIndex] = normR

        val n = NativeAudioBridge.SCOPE_POINT_COUNT
        val sL = ArrayList<Float>(n)
        val sR = ArrayList<Float>(n)
        for (i in 0 until n) {
            sL.add(rawBuf[6 + i])
            sR.add(rawBuf[6 + n + i])
        }

        return AudioTelemetrySnapshot(
            peakL = pL,
            peakR = pR,
            rmsL = rL,
            rmsR = rR,
            peakHoldL = holdL,
            peakHoldR = holdR,
            activeVoices = voices,
            stereoCorrelation = corr,
            scopeL = sL,
            scopeR = sR,
            meterBarsL = barsL.toList(),
            meterBarsR = barsR.toList(),
        )
    }

    fun decayTowardSilence(): AudioTelemetrySnapshot {
        holdL = (holdL * 0.85f).let { if (it < 1e-3f) 0f else it }
        holdR = (holdR * 0.85f).let { if (it < 1e-3f) 0f else it }
        var anyNonZero = holdL > 0f || holdR > 0f
        for (i in barsL.indices) {
            barsL[i] = (barsL[i] * 0.80f).let { if (it < 1e-3f) 0f else it }
            barsR[i] = (barsR[i] * 0.80f).let { if (it < 1e-3f) 0f else it }
            if (barsL[i] > 0f || barsR[i] > 0f) anyNonZero = true
        }
        if (!anyNonZero) return AudioTelemetrySnapshot.Silent
        return AudioTelemetrySnapshot(
            peakHoldL = holdL,
            peakHoldR = holdR,
            meterBarsL = barsL.toList(),
            meterBarsR = barsR.toList(),
        )
    }
}

/**
 * Lightweight zero-allocation Hann-windowed DFT spectrum band extractor
 * operating on the native engine's 64-point real-time stereo oscilloscope snapshot.
 */
object AudioSpectrumAnalyzer {
    const val BAND_COUNT: Int = 18
    private const val N: Int = NativeAudioBridge.SCOPE_POINT_COUNT

    private val hannWindow = FloatArray(N) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (N - 1)))).toFloat()
    }

    // Logarithmically spaced bin centers across Nyquist range [1..31]
    private val bandBins = intArrayOf(
        1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 14, 16, 18, 20, 23, 25, 28, 30,
    )

    private val cosTable = Array(BAND_COUNT) { b ->
        val k = bandBins[b]
        FloatArray(N) { n -> cos(2.0 * PI * k * n / N).toFloat() * hannWindow[n] }
    }

    private val sinTable = Array(BAND_COUNT) { b ->
        val k = bandBins[b]
        FloatArray(N) { n -> sin(2.0 * PI * k * n / N).toFloat() * hannWindow[n] }
    }

    fun extractBands(
        telemetry: AudioTelemetrySnapshot,
        outBands: FloatArray,
    ) {
        val count = minOf(outBands.size, BAND_COUNT)
        val scopeL = telemetry.scopeL
        val scopeR = telemetry.scopeR
        val samples = minOf(scopeL.size, scopeR.size, N)
        val energy = ((telemetry.rmsL + telemetry.rmsR) * 0.5f).coerceIn(0f, 1.2f)

        if (samples < 8) {
            for (b in 0 until count) outBands[b] = 0f
            return
        }

        val scale = 2.6f / samples.toFloat()
        for (b in 0 until count) {
            val cosRow = cosTable[b]
            val sinRow = sinTable[b]
            var re = 0f
            var im = 0f
            for (n in 0 until samples) {
                val mono = (scopeL[n] + scopeR[n]) * 0.5f
                re += mono * cosRow[n]
                im -= mono * sinRow[n]
            }
            val mag = hypot(re, im) * scale
            // Gentle perceptual tilt & compression so low rumbles and high water droplets both read vividly
            val tilt = 1f + (b.toFloat() / BAND_COUNT) * 0.85f
            val shaped = sqrt((mag * tilt * 2.4f + energy * 0.18f).coerceAtLeast(0f))
            outBands[b] = shaped.coerceIn(0f, 1f)
        }
    }

    /**
     * Extracts 3 physiological band energies shared across the Dual-View Gastric Endoscopy engine:
     * - lowBass (bins 0..3): drives low-frequency heartbeat tremor, clench compression & heavy slosh
     * - midPeristalsis (bins 4..10): drives asymmetric wall peristalsis waves & thick fluid rolling
     * - highBubble (bins 11..17): drives mucosal local spasms & viscous acid bubble eruption rate
     */
    fun computeBandEnergies(
        telemetry: AudioTelemetrySnapshot,
        scratchBands: FloatArray = FloatArray(BAND_COUNT),
    ): AudioBandEnergies {
        extractBands(telemetry, scratchBands)
        val count = minOf(scratchBands.size, BAND_COUNT)
        if (count < BAND_COUNT) return AudioBandEnergies.Silent

        var lowSum = 0f
        var lowMax = 0f
        for (i in 0..3) {
            val v = scratchBands[i]
            lowSum += v
            if (v > lowMax) lowMax = v
        }
        var midSum = 0f
        var midMax = 0f
        for (i in 4..10) {
            val v = scratchBands[i]
            midSum += v
            if (v > midMax) midMax = v
        }
        var highSum = 0f
        var highMax = 0f
        for (i in 11..17) {
            val v = scratchBands[i]
            highSum += v
            if (v > highMax) highMax = v
        }

        val rmsAvg = ((telemetry.rmsL + telemetry.rmsR) * 0.5f).coerceIn(0f, 1.2f)
        val peakMax = maxOf(telemetry.peakL, telemetry.peakR).coerceIn(0f, 1.2f)
        val lowBand = (lowSum / 4f) * 0.50f + lowMax * 0.50f
        val midBand = (midSum / 7f) * 0.50f + midMax * 0.50f
        val highBand = (highSum / 7f) * 0.45f + highMax * 0.55f

        val lowBass = (lowBand * 0.86f + rmsAvg * 0.16f + peakMax * 0.06f).coerceIn(0f, 1f)
        val midPeristalsis = (midBand * 0.88f + rmsAvg * 0.14f).coerceIn(0f, 1f)
        val highBubble = (highBand * 0.88f + rmsAvg * 0.10f + peakMax * 0.08f).coerceIn(0f, 1f)
        val stereoTilt = ((telemetry.peakR - telemetry.peakL) * 0.55f + (telemetry.rmsR - telemetry.rmsL) * 0.65f)
            .coerceIn(-1f, 1f)

        var weightedBinSum = 0f
        var totalBinWeight = 0f
        for (i in 0 until BAND_COUNT) {
            val w = scratchBands[i] * scratchBands[i]
            weightedBinSum += w * (i.toFloat() / (BAND_COUNT - 1).toFloat())
            totalBinWeight += w
        }
        val centroid = if (totalBinWeight > 1e-4f) {
            (weightedBinSum / totalBinWeight).coerceIn(0f, 1f)
        } else {
            0.35f
        }

        return AudioBandEnergies(
            lowBass = lowBass,
            midPeristalsis = midPeristalsis,
            highBubble = highBubble,
            overallEnergy = (rmsAvg * 0.6f + peakMax * 0.4f).coerceIn(0f, 1f),
            stereoTilt = stereoTilt,
            spectralCentroid = centroid,
        )
    }
}

@Immutable
data class AudioBandEnergies(
    val lowBass: Float = 0f,
    val midPeristalsis: Float = 0f,
    val highBubble: Float = 0f,
    val overallEnergy: Float = 0f,
    val stereoTilt: Float = 0f,
    val spectralCentroid: Float = 0.35f,
) {
    companion object {
        val Silent = AudioBandEnergies()
    }
}
