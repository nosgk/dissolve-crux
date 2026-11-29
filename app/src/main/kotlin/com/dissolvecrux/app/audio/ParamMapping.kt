package com.dissolvecrux.app.audio

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Parameter mapping and formatting utilities matching Dissolve's Web UI controls.
 */
object ParamMapping {
    private val LN2 = ln(2.0)
    private val LN4 = ln(4.0)

    fun log2Map(domainValue: Float, min: Float, max: Float): Float {
        val clamped = domainValue.coerceIn(min, max)
        return (ln(clamped.toDouble()) / LN2).toFloat()
    }

    fun log2Unmap(sliderValue: Float, min: Float, max: Float): Float {
        val raw = 2.0.pow(sliderValue.toDouble()).toFloat()
        return raw.coerceIn(min, max)
    }

    fun log4Map(domainValue: Float, min: Float = 0.25f, max: Float = 4.0f): Float {
        val clamped = domainValue.coerceIn(min, max)
        return (ln(clamped.toDouble()) / LN4).toFloat()
    }

    fun log4Unmap(sliderValue: Float, min: Float = 0.25f, max: Float = 4.0f): Float {
        val raw = 4.0.pow(sliderValue.toDouble()).toFloat()
        return raw.coerceIn(min, max)
    }

    fun formatPercent(value: Float): String = "${(value * 100f).roundToInt()}%"

    fun formatPitchPercent(rate: Float): String = "${(rate * 100f).roundToInt()}%"

    fun formatIntervalSeconds(sec: Float): String {
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = 2
            isGroupingUsed = false
        }
        return "${nf.format(sec.toDouble())}s"
    }

    fun formatPan(pan: Float): String {
        val pct = (pan * 100f).roundToInt()
        return when {
            pct < 0 -> "${-pct}L"
            pct > 0 -> "${pct}R"
            else -> "0"
        }
    }

    fun formatCutoffHz(hz: Float): String {
        val nf = NumberFormat.getIntegerInstance(Locale.US)
        return "${nf.format(hz.roundToInt())}Hz"
    }

    fun formatReverbSeconds(sec: Float): String {
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = 1
            isGroupingUsed = false
        }
        return "${nf.format(sec.toDouble())}s"
    }

    fun formatDecayRate(decay: Float): String {
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = 1
            isGroupingUsed = false
        }
        return nf.format(decay.toDouble())
    }

    fun formatDelayMs(ms: Float): String {
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = 1
            isGroupingUsed = false
        }
        return "${nf.format(ms.toDouble())}ms"
    }
}
