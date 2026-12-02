package com.dissolvecrux.app

import com.dissolvecrux.app.audio.ParamMapping
import org.junit.Assert.assertEquals
import org.junit.Test

class ParamMappingTest {
    @Test
    fun log2Mapping_roundTripsBoundsAndMidpoints() {
        val intervalVals = listOf(0.25f, 1.0f, 4.0f, 15.0f, 300.0f)
        for (v in intervalVals) {
            val mapped = ParamMapping.log2Map(v, 0.25f, 300f)
            val unmapped = ParamMapping.log2Unmap(mapped, 0.25f, 300f)
            assertEquals(v, unmapped, 1e-4f)
        }

        val cutoffVals = listOf(10f, 200f, 714f, 1000f, 10000f)
        for (v in cutoffVals) {
            val mapped = ParamMapping.log2Map(v, 10f, 10000f)
            val unmapped = ParamMapping.log2Unmap(mapped, 10f, 10000f)
            assertEquals(v, unmapped, 1e-2f)
        }
    }

    @Test
    fun log4PitchMapping_centersAtOneHundredPercent() {
        assertEquals(0.0f, ParamMapping.log4Map(1.0f), 1e-6f)
        assertEquals(-1.0f, ParamMapping.log4Map(0.25f), 1e-6f)
        assertEquals(1.0f, ParamMapping.log4Map(4.0f), 1e-6f)
        assertEquals(1.0f, ParamMapping.log4Unmap(0.0f), 1e-6f)
        assertEquals(0.5f, ParamMapping.log4Unmap(-0.5f), 1e-5f)
        assertEquals(2.0f, ParamMapping.log4Unmap(0.5f), 1e-5f)
    }

    @Test
    fun formatters_matchWebDisplayConventions() {
        assertEquals("70L", ParamMapping.formatPan(-0.7f))
        assertEquals("0", ParamMapping.formatPan(0f))
        assertEquals("70R", ParamMapping.formatPan(0.7f))
        assertEquals("100%", ParamMapping.formatPitchPercent(1.0f))
        assertEquals("82%", ParamMapping.formatPitchPercent(0.82359f))
        assertEquals("714Hz", ParamMapping.formatCutoffHz(714.1f))
        assertEquals("24.4ms", ParamMapping.formatDelayMs(24.42f))
        assertEquals("0.5s", ParamMapping.formatReverbSeconds(0.473f))
        assertEquals("0.63s", ParamMapping.formatIntervalSeconds(0.6328f))
        assertEquals("50%", ParamMapping.formatPercent(0.5f))
    }

    @Test
    fun decibelAndSemitoneConversions_areAccurate() {
        assertEquals(1.0f, ParamMapping.dbToLinearGain(0f), 1e-5f)
        assertEquals(0.501187f, ParamMapping.dbToLinearGain(-6f), 1e-3f)
        assertEquals(10.0f, ParamMapping.dbToLinearGain(20f), 1e-3f)
        assertEquals(0.001f, ParamMapping.dbToLinearGain(-60f), 1e-5f)
        assertEquals(0.0f, ParamMapping.dbToLinearGain(-120f), 1e-6f)
        assertEquals(0.0f, ParamMapping.linearGainToDb(1.0f), 1e-4f)
        assertEquals("0 dB", ParamMapping.formatSignedDb(0f))
        assertEquals("-6 dB", ParamMapping.formatSignedDb(-6f))
        assertEquals("+24 dB", ParamMapping.formatSignedDb(24f))
        assertEquals("+3.5 dB", ParamMapping.formatSignedDb(3.5f))
        assertEquals("-36 dB", ParamMapping.formatSignedDb(-36f))
        assertEquals("-∞ dB", ParamMapping.formatSignedDb(-120f))

        assertEquals(0f, ParamMapping.rateToSemitones(1.0f), 1e-4f)
        assertEquals(12f, ParamMapping.rateToSemitones(2.0f), 1e-4f)
        assertEquals(-12f, ParamMapping.rateToSemitones(0.5f), 1e-4f)
        assertEquals("+12st", ParamMapping.formatSemitones(2.0f))
        assertEquals("-12st", ParamMapping.formatSemitones(0.5f))
        assertEquals("1.00x", ParamMapping.formatRateMultiplier(1.0f))
    }
}
