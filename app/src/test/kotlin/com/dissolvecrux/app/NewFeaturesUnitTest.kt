package com.dissolvecrux.app

import com.dissolvecrux.app.audio.AudioDecodeCache
import com.dissolvecrux.app.audio.AudioSpectrumAnalyzer
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.audio.DecodedPcm
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AntiRepeatPool
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.SoundPackCodec
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.TrueRandom
import com.dissolvecrux.app.data.UserPreferencesSnapshot
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class NewFeaturesUnitTest {
    private fun loadPack() =
        listOf(File("src/main/assets/soundpack_default.json"), File("app/src/main/assets/soundpack_default.json"))
            .first { it.isFile }
            .inputStream()
            .use { SoundPackCodec.decodeFromStream(it) }

    @Test
    fun trueRandom_producesUniformDistribution() {
        val buckets = IntArray(8)
        repeat(2000) {
            buckets[TrueRandom.nextInt(8)]++
        }
        assertTrue(buckets.all { it in 140..360 })
    }

    @Test
    fun antiRepeatPool_reduceRepeatVsStandardBehaveDistinctly() {
        val items = listOf("a", "b", "c", "d", "e", "f")
        val pool = AntiRepeatPool<String>()
        val rng = Random(4242)

        // ReduceRepeat covers every item in first 6 picks and never repeats back-to-back across 60 picks
        val firstCycle = mutableSetOf<String>()
        var prev: String? = null
        repeat(60) { i ->
            val picked = pool.drawOne(items, RandomAlgorithmMode.REDUCE_REPEAT, rng)
            assertNotNull(picked)
            if (i < items.size) firstCycle.add(picked!!)
            if (prev != null) {
                assertTrue("Unexpected consecutive repeat at step $i: $picked", picked != prev)
            }
            prev = picked
        }
        assertEquals(items.toSet(), firstCycle)

        // Standard mode is memoryless and naturally exhibits consecutive repeats over 200 draws on 4 items
        val small = listOf("1", "2", "3", "4")
        var repeats = 0
        prev = null
        repeat(200) {
            val picked = pool.drawOne(small, RandomAlgorithmMode.STANDARD, rng)!!
            if (picked == prev) repeats++
            prev = picked
        }
        assertTrue("Expected natural consecutive repeats in STANDARD mode, got $repeats", repeats >= 15)
    }

    @Test
    fun randomizeConfig_generatesValidAndVariedAllParamConfigs() {
        val configs = List(30) { SoundscapeRandomizer.randomizeConfig(hasFavorites = true) }
        for (cfg in configs) {
            assertTrue(cfg.layerCountMin in 1..3 && cfg.layerCountMax in cfg.layerCountMin..3)
            assertTrue(cfg.sourceCountMin in 1..8 && cfg.sourceCountMax in cfg.sourceCountMin..8)
            assertTrue(cfg.allowedCategories.isNotEmpty())
            assertFalse(cfg.keepExistingSources)
            assertTrue(cfg.materialSubsetRatioMin in 0.05f..1.0f && cfg.materialSubsetRatioMax in cfg.materialSubsetRatioMin..1.0f)
            assertTrue(
                cfg.materialOverlayCountMin in 1..SourceTrackState.MAX_MATERIAL_OVERLAY_COUNT &&
                    cfg.materialOverlayCountMax in cfg.materialOverlayCountMin..SourceTrackState.MAX_MATERIAL_OVERLAY_COUNT,
            )
            assertTrue(cfg.volumeMin in 0.05f..1.0f && cfg.volumeMax in cfg.volumeMin..1.0f)
            assertTrue(cfg.intervalMinSec in 0.25f..120f && cfg.intervalMaxSec in cfg.intervalMinSec..120f)
            assertTrue(cfg.pitchRangeMin in 0.25f..4.0f && cfg.pitchRangeMax in cfg.pitchRangeMin..4.0f)
            assertTrue(cfg.loopSpeedMin in 0.25f..4.0f && cfg.loopSpeedMax in cfg.loopSpeedMin..4.0f)
            assertTrue(cfg.panMin in -1.0f..1.0f && cfg.panMax in cfg.panMin..1.0f)
            assertTrue(cfg.filterCountMin in 0..6 && cfg.filterCountMax in cfg.filterCountMin..6)
            assertTrue(cfg.allowedFilterTypes.isNotEmpty())
            assertTrue(cfg.allowedFilterTypes.all { it in FilterNodeState.ALL_FILTER_TYPES })
            assertTrue(cfg.fxIntensityMin in 0.05f..1.0f && cfg.fxIntensityMax in cfg.fxIntensityMin..1.0f)
            assertTrue(cfg.reverbTimeMinSec in 0.1f..5.0f && cfg.reverbTimeMaxSec in cfg.reverbTimeMinSec..5.0f)
            assertTrue(cfg.cutoffMinHz in 80f..10000f && cfg.cutoffMaxHz in cfg.cutoffMinHz..10000f)
            assertTrue(cfg.modRateMinHz in 0.02f..1.0f && cfg.modRateMaxHz in cfg.modRateMinHz..1.0f)
        }

        // Ensure genuine variation across runs
        assertTrue(configs.map { it.sourceCountMax }.distinct().size > 2)
        assertTrue(configs.map { it.allowedFilterTypes }.distinct().size > 5)
        assertTrue(configs.any { it.randomizeMaterialOverlay })
        assertTrue(configs.any { !it.randomizeMaterialOverlay })
    }

    @Test
    fun sourceTrackOverlay_defaultsSingleRandomAndPreservesInPresetCodec() {
        val pack = loadPack()
        val defaultTrack = SourceTrackState(
            id = "t1",
            soundSetId = "Gurgles",
            name = "Gurgles",
            isInterval = true,
        )
        assertFalse(defaultTrack.materialOverlayEnabled)
        assertEquals(2 to 3, defaultTrack.normalizedOverlayRange())

        val overlaidTrack = defaultTrack.copy(
            materialOverlayEnabled = true,
            materialOverlayMin = 5,
            materialOverlayMax = 2, // intentionally swapped to test normalization
        )
        assertEquals(2 to 5, overlaidTrack.normalizedOverlayRange())

        val scene = MixerSceneState(
            soundscapes = listOf(SoundscapeState(id = "sc1", name = "Overlay Test", sources = listOf(overlaidTrack))),
            selectedSoundscapeId = "sc1",
        )
        val exported = PresetShareCodec.exportJson("Overlay Preset", scene)
        val imported = PresetShareCodec.importPreset(exported, pack, "Fallback")
        val roundTripped = imported.scene.soundscapes.first().sources.first()
        assertTrue(roundTripped.materialOverlayEnabled)
        assertEquals(2 to 5, roundTripped.normalizedOverlayRange())
    }

    @Test
    fun audioDecodeCache_roundTripsPcmSelfHealsCorruptionAndClears() {
        val tempDir = Files.createTempDirectory("dissolve_pcm_cache_test").toFile()
        try {
            val clipA = AudioClipSpec(
                key = "audio/gurgles/gurgle (1).ogg",
                assetPath = "audio/gurgles/gurgle (1).ogg",
                channels = 2,
                sampleRateHz = 44100,
                durationSec = 1.5,
                sizeBytes = 12345L,
            )
            val clipB = AudioClipSpec(
                key = "audio/heartbeat.ogg",
                assetPath = "audio/heartbeat.ogg",
                channels = 1,
                sampleRateHz = 48000,
                durationSec = 2.0,
                sizeBytes = 22222L,
            )

            assertFalse(AudioDecodeCache.isCached(tempDir, clipA))
            assertNull(AudioDecodeCache.read(tempDir, clipA))

            val pcmA = DecodedPcm(
                samples = ShortArray(4096) { i -> ((i * 73) % 32000 - 16000).toShort() },
                sampleRateHz = 44100,
                channels = 2,
            )
            val pcmB = DecodedPcm(
                samples = ShortArray(2048) { i -> ((i * 19) % 20000 - 10000).toShort() },
                sampleRateHz = 48000,
                channels = 1,
            )

            assertTrue(AudioDecodeCache.write(tempDir, clipA, pcmA))
            assertTrue(AudioDecodeCache.write(tempDir, clipB, pcmB))
            assertTrue(AudioDecodeCache.isCached(tempDir, clipA))
            assertTrue(AudioDecodeCache.isCached(tempDir, clipB))

            val loadedA = AudioDecodeCache.read(tempDir, clipA)
            assertNotNull(loadedA)
            assertEquals(44100, loadedA!!.sampleRateHz)
            assertEquals(2, loadedA.channels)
            assertArrayEquals(pcmA.samples, loadedA.samples)

            val loadedB = AudioDecodeCache.read(tempDir, clipB)
            assertNotNull(loadedB)
            assertEquals(48000, loadedB!!.sampleRateHz)
            assertEquals(1, loadedB.channels)
            assertArrayEquals(pcmB.samples, loadedB.samples)

            val stats = AudioDecodeCache.computeStats(tempDir)
            assertEquals(2, stats.cachedFileCount)
            assertEquals((20L + 4096L * 2L) + (20L + 2048L * 2L), stats.totalBytes)
            assertTrue(AudioDecodeCache.formatBytes(stats.totalBytes).endsWith("KB"))

            // Corrupt clipA file -> read returns null and self-heals by removing corrupt file
            val fileA = AudioDecodeCache.cacheFileFor(tempDir, clipA)
            fileA.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))
            assertNull(AudioDecodeCache.read(tempDir, clipA))
            assertFalse(fileA.exists())

            // Clear remaining cache
            val freed = AudioDecodeCache.clear(tempDir)
            assertTrue(freed > 0L)
            val afterClear = AudioDecodeCache.computeStats(tempDir)
            assertEquals(0, afterClear.cachedFileCount)
            assertEquals(0L, afterClear.totalBytes)
            assertEquals("0 B", AudioDecodeCache.formatBytes(0L))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun nativePitchAndEndoscopyMode_preferencesRoundTripAndDefaults() {
        val defaults = UserPreferencesSnapshot()
        assertFalse(defaults.nativePitchEnabled)
        assertEquals(EndoscopyVisualizerMode.BODY.code, defaults.endoscopyViewModeCode)
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode(null))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("unknown"))

        // Full 7-station anatomical gastroscopy route: 贲门 → 胃底 → 胃体 → 胃角 → 胃窦 → 幽门 → 十二指肠
        assertEquals(EndoscopyVisualizerMode.CARDIA, EndoscopyVisualizerMode.fromCode("cardia"))
        assertEquals(EndoscopyVisualizerMode.FUNDUS, EndoscopyVisualizerMode.fromCode("fundus"))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("body"))
        assertEquals(EndoscopyVisualizerMode.ANGLE, EndoscopyVisualizerMode.fromCode("angle"))
        assertEquals(EndoscopyVisualizerMode.ANTRUM, EndoscopyVisualizerMode.fromCode("antrum"))
        assertEquals(EndoscopyVisualizerMode.PYLORUS, EndoscopyVisualizerMode.fromCode("pylorus"))
        assertEquals(EndoscopyVisualizerMode.DUODENUM, EndoscopyVisualizerMode.fromCode("duodenum"))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), EndoscopyVisualizerMode.entries.map { it.stationIndex })

        // Backwards compatibility: legacy dual-view & tri-view codes migrate cleanly
        assertEquals(EndoscopyVisualizerMode.FUNDUS, EndoscopyVisualizerMode.fromCode("gastric_fluid"))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("stomach_chamber"))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("tri_view"))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("endoscopy_scan"))
        assertEquals(EndoscopyVisualizerMode.BODY, EndoscopyVisualizerMode.fromCode("probe_view"))

        val custom = defaults.copy(
            nativePitchEnabled = true,
            endoscopyViewModeCode = EndoscopyVisualizerMode.ANTRUM.code,
        )
        val json = PresetShareCodec.json.encodeToString(UserPreferencesSnapshot.serializer(), custom)
        val restored = PresetShareCodec.json.decodeFromString(UserPreferencesSnapshot.serializer(), json)
        assertTrue(restored.nativePitchEnabled)
        assertEquals(EndoscopyVisualizerMode.ANTRUM, EndoscopyVisualizerMode.fromCode(restored.endoscopyViewModeCode))
    }

    @Test
    fun audioSpectrumAnalyzer_separatesLowAndHighFrequenciesCleanly() {
        val n = 64
        val lowWave = List(n) { i -> sin(2.0 * PI * 2.0 * i / n).toFloat() * 0.8f }
        val highWave = List(n) { i -> sin(2.0 * PI * 23.0 * i / n).toFloat() * 0.8f }

        val lowBands = FloatArray(AudioSpectrumAnalyzer.BAND_COUNT)
        val highBands = FloatArray(AudioSpectrumAnalyzer.BAND_COUNT)
        val lowSnap = AudioTelemetrySnapshot(rmsL = 0.55f, rmsR = 0.55f, scopeL = lowWave, scopeR = lowWave)
        val highSnap = AudioTelemetrySnapshot(rmsL = 0.55f, rmsR = 0.55f, scopeL = highWave, scopeR = highWave)
        AudioSpectrumAnalyzer.extractBands(lowSnap, lowBands)
        AudioSpectrumAnalyzer.extractBands(highSnap, highBands)

        assertTrue(lowBands.all { it in 0f..1f })
        assertTrue(highBands.all { it in 0f..1f })
        assertTrue("Expected low bin to dominate low-freq signal", lowBands[1] > lowBands[14] + 0.2f)
        assertTrue("Expected high bin to dominate high-freq signal", highBands[14] > highBands[1] + 0.2f)

        val scratch = FloatArray(AudioSpectrumAnalyzer.BAND_COUNT)
        val lowEnergies = AudioSpectrumAnalyzer.computeBandEnergies(lowSnap, scratch)
        val highEnergies = AudioSpectrumAnalyzer.computeBandEnergies(highSnap, scratch)
        assertTrue("Expected lowBass > highBubble on bass sine", lowEnergies.lowBass > highEnergies.lowBass && lowEnergies.lowBass > lowEnergies.highBubble + 0.15f)
        assertTrue("Expected highBubble > lowBass on high sine", highEnergies.highBubble > highEnergies.lowBass + 0.15f)
        assertTrue("Expected higher spectralCentroid on high sine", highEnergies.spectralCentroid > lowEnergies.spectralCentroid + 0.15f)

        val rightBiased = AudioSpectrumAnalyzer.computeBandEnergies(
            AudioTelemetrySnapshot(rmsL = 0.12f, rmsR = 0.72f, scopeL = lowWave, scopeR = lowWave),
            scratch,
        )
        val leftBiased = AudioSpectrumAnalyzer.computeBandEnergies(
            AudioTelemetrySnapshot(rmsL = 0.72f, rmsR = 0.12f, scopeL = lowWave, scopeR = lowWave),
            scratch,
        )
        assertTrue("Expected positive stereoTilt when right dominates", rightBiased.stereoTilt > 0.2f)
        assertTrue("Expected negative stereoTilt when left dominates", leftBiased.stereoTilt < -0.2f)
    }
}
