package com.dissolvecrux.app

import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SceneMixCalculator
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.audio.WebPermalinkCodec
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.RandomizerConfig
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundLibraryMerger
import com.dissolvecrux.app.data.SoundPackCodec
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.UserLibraryState
import com.dissolvecrux.app.data.UserSoundFolder
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import kotlin.random.Random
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

        val mutes = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(listOf(sc1, sc2), multiLayerMixEnabled = true),
        )
        assertTrue(mutes.soundscapeMuted["sc1"] == true)
        assertFalse(mutes.soundscapeMuted["sc2"] == true)
        assertTrue(mutes.sourceMuted["s1"] == true)
        assertTrue(mutes.sourceMuted["s2"] == true)
        assertFalse(mutes.sourceMuted["s3"] == true)

        // With no soundscape solo in multi-layer mode, track-level solo inside sc1 isolates s1 over s2.
        val sc1SoloOnly = sc1.copy(soloed = false)
        val mutes2 = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(listOf(sc1SoloOnly, sc2.copy(soloed = false)), multiLayerMixEnabled = true),
        )
        assertFalse(mutes2.sourceMuted["s1"] == true)
        assertTrue(mutes2.sourceMuted["s2"] == true)
        assertFalse(mutes2.sourceMuted["s3"] == true)

        // Deactivating sc2 mutes sc2 and its tracks even without M.
        val mutes3 = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(listOf(sc1SoloOnly, sc2.copy(active = false, soloed = false)), multiLayerMixEnabled = true),
        )
        assertTrue(mutes3.soundscapeMuted["sc2"] == true)
        assertTrue(mutes3.sourceMuted["s3"] == true)
    }

    @Test
    fun mixCalculator_planBDefaultIsolatesSelectedSoundscapeOnly() {
        val s1 = SourceTrackState(id = "s1", soundSetId = "Rumble", name = "Rumble", isInterval = false)
        val s2 = SourceTrackState(id = "s2", soundSetId = "Guts", name = "Guts", isInterval = true)
        val s3 = SourceTrackState(id = "s3", soundSetId = "Breathing", name = "Breathing", isInterval = false)
        val sc1 = SoundscapeState(id = "sc1", name = "A", sources = listOf(s1, s2))
        val sc2 = SoundscapeState(id = "sc2", name = "B", sources = listOf(s3), soloed = true)

        // Default single-layer focus: only sc1 (selected) is unmuted; sc2 and s3 stay silent.
        val focusSc1 = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(soundscapes = listOf(sc1, sc2), multiLayerMixEnabled = false, selectedSoundscapeId = "sc1"),
        )
        assertFalse(focusSc1.soundscapeMuted["sc1"] == true)
        assertTrue(focusSc1.soundscapeMuted["sc2"] == true)
        assertFalse(focusSc1.sourceMuted["s1"] == true)
        assertTrue(focusSc1.sourceMuted["s3"] == true)

        // Switching selectedSoundscapeId to sc2 plays sc2 only and mutes sc1.
        val focusSc2 = SceneMixCalculator.computeEffectiveMutes(
            MixerSceneState(soundscapes = listOf(sc1, sc2), multiLayerMixEnabled = false, selectedSoundscapeId = "sc2"),
        )
        assertTrue(focusSc2.soundscapeMuted["sc1"] == true)
        assertFalse(focusSc2.soundscapeMuted["sc2"] == true)
        assertTrue(focusSc2.sourceMuted["s1"] == true)
        assertFalse(focusSc2.sourceMuted["s3"] == true)
    }

    @Test
    fun variantSelection_resolvesLoopAndIntervalClipsStrictly() {
        val pack = loadPack()
        val loopSet = pack.soundSets.first { it.id == "VSP_Pumpkin_Passives_Loop" }
        assertTrue(loopSet.clips.size > 5)

        val defaultLoop = SourceTrackState(
            id = "l_def",
            soundSetId = loopSet.id,
            name = loopSet.nameEn,
            isInterval = false,
        )
        assertFalse(defaultLoop.materialOverlayEnabled)
        assertEquals(loopSet.clips.size, defaultLoop.resolveActiveClipKeys(loopSet).size)

        val pickedKey = loopSet.clips[4].key
        val pickedKey2 = loopSet.clips[5].key
        val customLoop = defaultLoop.copy(selectedClipKeys = listOf(pickedKey, pickedKey2))
        assertEquals(listOf(pickedKey, pickedKey2), customLoop.resolveActiveClipKeys(loopSet))

        val intervalSet = pack.soundSets.first { it.id == "VSP_Burps_X2_ISO" }
        val defaultInterval = SourceTrackState(
            id = "i_def",
            soundSetId = intervalSet.id,
            name = intervalSet.nameEn,
            isInterval = true,
        )
        assertEquals(intervalSet.clips.size, defaultInterval.resolveActiveClipKeys(intervalSet).size)

        val chosen = listOf(intervalSet.clips[1].key, intervalSet.clips[3].key, "nonexistent/key")
        val customInterval = defaultInterval.copy(selectedClipKeys = chosen)
        assertEquals(
            listOf(intervalSet.clips[1].key, intervalSet.clips[3].key),
            customInterval.resolveActiveClipKeys(intervalSet),
        )
    }

    @Test
    fun soundscapeSelectionHelpers_resolveSelectedSourceAndPreferReverbFilter() {
        val s1 = SourceTrackState(id = "s1", soundSetId = "Rumble", name = "Rumble", isInterval = false)
        val s2 = SourceTrackState(id = "s2", soundSetId = "Guts", name = "Guts", isInterval = true)
        val lpf = FilterNodeState.Lowpass(id = "f_lpf", cutoffHz = 800f)
        val rev = FilterNodeState.Reverb(id = "f_rev", timeSec = 1.2f)

        val sc = SoundscapeState(
            id = "sc1",
            name = "Studio",
            sources = listOf(s1, s2),
            filters = listOf(lpf, rev),
        )

        assertEquals("s1", sc.resolvedSelectedSource()?.id)
        assertEquals("f_rev", sc.resolvedSelectedFilter()?.id)

        val scExplicit = sc.copy(selectedSourceId = "s2", selectedFilterId = "f_lpf")
        assertEquals("s2", scExplicit.resolvedSelectedSource()?.id)
        assertEquals("f_lpf", scExplicit.resolvedSelectedFilter()?.id)

        val scStale = sc.copy(selectedSourceId = "deleted_id", selectedFilterId = "deleted_flt")
        assertEquals("s1", scStale.resolvedSelectedSource()?.id)
        assertEquals("f_rev", scStale.resolvedSelectedFilter()?.id)
    }

    @Test
    fun soundCategoryCatalogAndWaveformBars_validateCleanly() {
        val pack = loadPack()
        val favs = setOf("Gurgles", "Heartbeat")
        assertEquals(pack.soundSets.size, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.ALL, favs))
        assertEquals(5, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.BODY_RHYTHM, favs))
        assertEquals(10, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.STOMACH_GURGLE, favs))
        assertEquals(4, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.THROAT_SWALLOW, favs))
        assertEquals(5, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.WATER_LIQUID, favs))
        assertEquals(6, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.SQUISH_TEXTURE, favs))
        assertEquals(5, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.GAS_RELEASE, favs))
        assertEquals(2, SoundCategoryCatalog.countInCategory(pack, StudioSoundCategory.FAVORITES, favs))

        val pcm = ShortArray(4800) { i -> ((i % 100) * 250).toShort() }
        val bars = WaveformEnvelopeCache.computeNormalizedBars(pcm, channels = 2, barCount = 48)
        assertEquals(48, bars.size)
        assertTrue(bars.all { it in 0.05f..1.0f })
    }

    @Test
    fun userLibraryMerger_handlesCustomFoldersRenamesAndLinkedMaterials() {
        val pack = loadPack()
        val sampleKey1 = pack.soundSets.first { it.id == "Heartbeat" }.clips.first().key
        val sampleKey2 = pack.soundSets.first { it.id == "Gurgles" }.clips[2].key

        val overlay = UserLibraryState(
            customFolders = listOf(
                UserSoundFolder(
                    id = "custom_rain_night",
                    name = "雨夜贴耳精选",
                    categoryId = StudioSoundCategory.CUSTOM_FOLDERS.name,
                    sourceType = SoundSourceType.INTERVAL,
                    linkedClipKeys = listOf(sampleKey1, sampleKey2),
                ),
            ),
            folderNameOverrides = mapOf("Heartbeat" to "温柔心跳文件夹"),
            materialNameOverrides = mapOf(sampleKey1 to "慢拍心跳素材"),
        )

        val merged = SoundLibraryMerger.merge(pack, overlay)
        assertEquals(pack.soundSets.size + 1, merged.soundSets.size)

        val customFolder = merged.soundSets.first { it.id == "custom_rain_night" }
        assertTrue(customFolder.isUserCreated)
        assertEquals("雨夜贴耳精选", customFolder.nameZh)
        assertEquals(2, customFolder.clips.size)
        assertEquals("慢拍心跳素材", customFolder.clips[0].displayTitle(true))

        val renamedBuiltIn = merged.soundSets.first { it.id == "Heartbeat" }
        assertEquals("温柔心跳文件夹", renamedBuiltIn.nameZh)
        assertEquals("慢拍心跳素材", renamedBuiltIn.clips.first().displayTitle(true))
    }

    @Test
    fun soundscapeRandomizer_respectsCustomRangesAndGeneratesAllAsmrFx() {
        val pack = loadPack()
        val cfg = RandomizerConfig(
            layerCountMin = 2,
            layerCountMax = 2,
            sourceCountMin = 3,
            sourceCountMax = 4,
            randomizeVolume = true,
            volumeMin = 0.40f,
            volumeMax = 0.70f,
            randomizeInterval = true,
            intervalMinSec = 3.0f,
            intervalMaxSec = 9.0f,
            randomizePitchRange = true,
            pitchRangeMin = 0.80f,
            pitchRangeMax = 1.20f,
            randomizeLoopSpeed = true,
            loopSpeedMin = 0.75f,
            loopSpeedMax = 1.05f,
            randomizePanRange = true,
            panMin = -0.60f,
            panMax = 0.60f,
            randomizeFilters = true,
            filterCountMin = 3,
            filterCountMax = 3,
            allowedFilterTypes = setOf("BinauralOrbit", "OcclusionFilter", "BreathingModulator", "PingPongEcho"),
        )
        val scene = SoundscapeRandomizer.randomizePreset(
            pack = pack,
            favorites = emptySet(),
            config = cfg,
            isChinese = true,
            rng = Random(2026),
        )
        assertEquals(2, scene.soundscapes.size)
        assertTrue(scene.multiLayerMixEnabled)
        for (sc in scene.soundscapes) {
            assertTrue(sc.sources.size in 3..4)
            assertEquals(3, sc.filters.size)
            for (src in sc.sources) {
                assertTrue(src.volume in 0.39f..0.71f)
                assertTrue(src.intervalMinSec in 2.99f..9.01f && src.intervalMaxSec in src.intervalMinSec..9.01f)
                assertTrue(src.pitchMin in 0.79f..1.21f && src.pitchMax in src.pitchMin..1.21f)
                assertTrue(src.pitch in 0.74f..1.06f)
                assertTrue(src.panMin in -0.61f..0.61f && src.panMax in src.panMin..0.61f)
            }
        }

        // Lossless JSON export/import round-trip with all 15 new ASMR filters
        val allAsmrFilters = listOf(
            FilterNodeState.BinauralOrbit(),
            FilterNodeState.ProximityPull(),
            FilterNodeState.OrganicDrift(),
            FilterNodeState.DopplerSweep(),
            FilterNodeState.Occlusion(),
            FilterNodeState.BoneConduction(),
            FilterNodeState.MicroSpaceReverb(spaceType = 2),
            FilterNodeState.ParallelIntimateComp(),
            FilterNodeState.SilkyDeEsser(),
            FilterNodeState.TactileSubBass(),
            FilterNodeState.PingPongEcho(),
            FilterNodeState.GranularMelt(),
            FilterNodeState.BreathingModulator(),
            FilterNodeState.BinauralBeats(),
            FilterNodeState.Whisperizer(),
        )
        val fullScene = MixerSceneState(
            soundscapes = listOf(SoundscapeState(id = "all_fx", name = "ASMR All FX", filters = allAsmrFilters)),
            selectedSoundscapeId = "all_fx",
        )
        val exportedJson = PresetShareCodec.exportJson("ASMR Full", fullScene)
        val imported = PresetShareCodec.importPreset(exportedJson, pack, "Fallback")
        assertEquals(15, imported.scene.soundscapes.first().filters.size)
    }
}
