package com.dissolvecrux.app

import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.audio.WebPermalinkCodec
import com.dissolvecrux.app.data.SoundPackCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AudioSceneModelsTest {
    private fun loadPack() =
        listOf(File("src/main/assets/soundpack_default.json"), File("app/src/main/assets/soundpack_default.json"))
            .first { it.isFile }
            .inputStream()
            .use { SoundPackCodec.decodeFromStream(it) }

    @Test
    fun defaultPreset_roundTripsWebHashLosslessly() {
        val pack = loadPack()
        val scene = WebPermalinkCodec.fromSoundPackDefaults(pack)
        assertEquals(3, scene.soundscapes.size)
        assertEquals(7, scene.soundscapes[0].sources.size)
        assertEquals(1, scene.soundscapes[0].filters.size)
        assertEquals(1, scene.soundscapes[1].sources.size)
        assertEquals(2, scene.soundscapes[1].filters.size)
        assertEquals(2, scene.soundscapes[2].sources.size)
        assertEquals(2, scene.soundscapes[2].filters.size)

        val hash = WebPermalinkCodec.encodeWebHash(scene)
        assertTrue(hash.startsWith("#"))
        val decoded = WebPermalinkCodec.decodeWebHash(hash, pack)

        assertEquals(scene.soundscapes.size, decoded.soundscapes.size)
        assertEquals(
            (scene.soundscapes[1].filters[0] as FilterNodeState.Lowpass).cutoffHz,
            (decoded.soundscapes[1].filters[0] as FilterNodeState.Lowpass).cutoffHz,
            1e-3f,
        )
        assertEquals(
            scene.soundscapes[0].sources[3].intervalMinSec,
            decoded.soundscapes[0].sources[3].intervalMinSec,
            1e-4f,
        )
    }

    @Test
    fun mixCalculator_handlesMuteAndSoloHierarchyCorrectly() {
        val s1 = SourceTrackState(id = "s1", soundSetId = "Rumble", name = "Rumble", isInterval = false, soloed = true)
        val s2 = SourceTrackState(id = "s2", soundSetId = "Guts", name = "Guts", isInterval = true, soloed = false)
        val s3 = SourceTrackState(id = "s3", soundSetId = "Heartbeat", name = "Heartbeat", isInterval = false)
        val sc1 = SoundscapeState(id = "sc1", name = "A", sources = listOf(s1, s2), soloed = false)
        val sc2 = SoundscapeState(id = "sc2", name = "B", sources = listOf(s3), soloed = true)

        val mutes = SceneMixCalculator.computeEffectiveMutes(MixerSceneState(listOf(sc1, sc2)))
        assertTrue(mutes.soundscapeMuted["sc1"] == true)
        assertFalse(mutes.soundscapeMuted["sc2"] == true)
        assertTrue(mutes.sourceMuted["s1"] == true)
        assertTrue(mutes.sourceMuted["s2"] == true)
        assertFalse(mutes.sourceMuted["s3"] == true)

        // With no soundscape solo, track-level solo inside sc1 isolates s1 over s2.
        val sc1SoloOnly = sc1.copy(soloed = false)
        val mutes2 = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(listOf(sc1SoloOnly, sc2.copy(soloed = false))),
        )
        assertFalse(mutes2.sourceMuted["s1"] == true)
        assertTrue(mutes2.sourceMuted["s2"] == true)
        assertFalse(mutes2.sourceMuted["s3"] == true)
    }
}
