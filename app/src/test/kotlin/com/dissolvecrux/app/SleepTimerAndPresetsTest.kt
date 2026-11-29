package com.dissolvecrux.app

import com.dissolvecrux.app.data.SoundPackCodec
import com.dissolvecrux.app.service.BuiltInPresets
import com.dissolvecrux.app.service.SleepTimerController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerAndPresetsTest {

    @Test
    fun sleepTimer_fadesSmoothlyOverFinal30SecondsAndExpires() = runTest {
        val observedGains = mutableListOf<Float>()
        var expiredCount = 0

        val controller = SleepTimerController(
            scope = this,
            tickIntervalMs = 5_000L,
            fadeWindowMs = 30_000L,
            onGainUpdated = { observedGains.add(it) },
            onExpired = { expiredCount++ },
        )

        controller.startMinutes(1) // 60s
        runCurrent()
        assertTrue(controller.state.value.active)
        assertEquals(1.0f, controller.state.value.fadeGain, 1e-5f)

        // Advance 25s -> still 35s left (> 30s fade window), gain stays 1.0
        advanceTimeBy(25_000L)
        runCurrent()
        assertEquals(1.0f, controller.state.value.fadeGain, 1e-5f)
        assertFalse(controller.state.value.isFadingOut)
        assertEquals(0, expiredCount)

        // Advance to 45s -> 15s left (midpoint of 30s fade window -> gain ~ 0.5)
        advanceTimeBy(20_000L)
        runCurrent()
        assertTrue(controller.state.value.isFadingOut)
        assertEquals(0.5f, controller.state.value.fadeGain, 1e-3f)

        // Advance past 60s -> expires cleanly
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(1, expiredCount)
        assertFalse(controller.state.value.active)
        assertEquals(0.0f, observedGains.last(), 1e-5f)
    }

    @Test
    fun sleepTimer_cancelRestoresUnityGainWithoutExpiring() = runTest {
        var expiredCount = 0
        var lastGain = 0.0f

        val controller = SleepTimerController(
            scope = this,
            tickIntervalMs = 1_000L,
            fadeWindowMs = 30_000L,
            onGainUpdated = { lastGain = it },
            onExpired = { expiredCount++ },
        )

        controller.startDurationMs(20_000L)
        advanceTimeBy(10_000L)
        runCurrent()
        assertTrue(lastGain < 1.0f)

        controller.cancel()
        assertFalse(controller.state.value.active)
        assertEquals(1.0f, lastGain, 1e-5f)

        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(0, expiredCount)
    }

    @Test
    fun builtInPresets_referenceValidSoundSetsInBundledPack() {
        val pack = listOf(
            File("src/main/assets/soundpack_default.json"),
            File("app/src/main/assets/soundpack_default.json"),
        ).first { it.isFile }.inputStream().use { SoundPackCodec.decodeFromStream(it) }

        val validSetIds = pack.soundSets.map { it.id }.toSet()
        val presets = BuiltInPresets.createAll(pack, "Default", "Gentle", "Deep")
        assertEquals(3, presets.size)

        presets.forEach { preset ->
            assertTrue(preset.scene.soundscapes.isNotEmpty())
            preset.scene.soundscapes.forEach { sc ->
                sc.sources.forEach { src ->
                    assertTrue(
                        "Preset ${preset.id} references unknown soundSetId=${src.soundSetId}",
                        src.soundSetId in validSetIds,
                    )
                }
            }
        }
    }
}
