package com.dissolvecrux.app.data

import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class RandomizerArchetype {
    SLEEP_COCOON,
    INTIMATE_3D,
    DEEP_LIQUID,
    DREAMY_MELT,
}

/**
 * Fully customizable configuration for randomizing a Soundscape or full Preset,
 * including granular enable flags and min/max ranges for sources, fine controls, and DSP FX.
 */
@Serializable
data class RandomizerConfig(
    // Soundscape & Source selection
    val layerCountMin: Int = 1,
    val layerCountMax: Int = 2,
    val sourceCountMin: Int = 3,
    val sourceCountMax: Int = 5,
    val allowedCategories: Set<String> = setOf(
        StudioSoundCategory.BODY_RHYTHM.name,
        StudioSoundCategory.STOMACH_GURGLE.name,
        StudioSoundCategory.THROAT_SWALLOW.name,
        StudioSoundCategory.WATER_LIQUID.name,
        StudioSoundCategory.SQUISH_TEXTURE.name,
        StudioSoundCategory.CUSTOM_FOLDERS.name,
    ),
    val favoritesOnly: Boolean = false,
    val keepExistingSources: Boolean = false,
    val randomizePlaybackMode: Boolean = false,
    val randomizeMaterialSubset: Boolean = true,
    val materialSubsetRatioMin: Float = 0.35f,
    val materialSubsetRatioMax: Float = 1.0f,

    // Per-source fine control randomization
    val randomizeVolume: Boolean = true,
    val volumeMin: Float = 0.35f,
    val volumeMax: Float = 0.90f,

    val randomizeInterval: Boolean = true,
    val intervalMinSec: Float = 2.0f,
    val intervalMaxSec: Float = 14.0f,

    val randomizePitchRange: Boolean = true,
    val pitchRangeMin: Float = 0.72f,
    val pitchRangeMax: Float = 1.18f,

    val randomizeLoopSpeed: Boolean = true,
    val loopSpeedMin: Float = 0.75f,
    val loopSpeedMax: Float = 1.10f,

    val randomizePanRange: Boolean = true,
    val panMin: Float = -0.80f,
    val panMax: Float = 0.80f,

    // DSP FX Chain randomization
    val randomizeFilters: Boolean = true,
    val filterCountMin: Int = 2,
    val filterCountMax: Int = 4,
    val allowedFilterTypes: Set<String> = setOf(
        "BinauralOrbit",
        "ProximityPull",
        "OrganicDrift",
        "OcclusionFilter",
        "BoneConduction",
        "MicroSpaceReverb",
        "ParallelIntimateComp",
        "SilkyDeEsser",
        "TactileSubBass",
        "PingPongEcho",
        "GranularMelt",
        "BreathingModulator",
        "BinauralBeats",
        "ReverbFilter",
        "LowpassFilter",
    ),
    val fxIntensityMin: Float = 0.20f,
    val fxIntensityMax: Float = 0.68f,
    val reverbTimeMinSec: Float = 0.25f,
    val reverbTimeMaxSec: Float = 1.80f,
    val cutoffMinHz: Float = 420f,
    val cutoffMaxHz: Float = 3800f,
    val modRateMinHz: Float = 0.06f,
    val modRateMaxHz: Float = 0.24f,
) {
    companion object {
        fun forArchetype(archetype: RandomizerArchetype): RandomizerConfig = when (archetype) {
            RandomizerArchetype.SLEEP_COCOON -> RandomizerConfig(
                layerCountMin = 1,
                layerCountMax = 2,
                sourceCountMin = 2,
                sourceCountMax = 4,
                allowedCategories = setOf(
                    StudioSoundCategory.BODY_RHYTHM.name,
                    StudioSoundCategory.STOMACH_GURGLE.name,
                    StudioSoundCategory.WATER_LIQUID.name,
                ),
                volumeMin = 0.35f,
                volumeMax = 0.80f,
                intervalMinSec = 4.0f,
                intervalMaxSec = 18.0f,
                pitchRangeMin = 0.65f,
                pitchRangeMax = 0.98f,
                loopSpeedMin = 0.72f,
                loopSpeedMax = 0.96f,
                panMin = -0.55f,
                panMax = 0.55f,
                filterCountMin = 2,
                filterCountMax = 4,
                allowedFilterTypes = setOf(
                    "OcclusionFilter",
                    "BoneConduction",
                    "MicroSpaceReverb",
                    "BreathingModulator",
                    "BinauralBeats",
                    "TactileSubBass",
                    "SilkyDeEsser",
                    "LowpassFilter",
                ),
                fxIntensityMin = 0.25f,
                fxIntensityMax = 0.65f,
                cutoffMinHz = 380f,
                cutoffMaxHz = 1800f,
            )

            RandomizerArchetype.INTIMATE_3D -> RandomizerConfig(
                layerCountMin = 1,
                layerCountMax = 2,
                sourceCountMin = 3,
                sourceCountMax = 5,
                allowedCategories = setOf(
                    StudioSoundCategory.BODY_RHYTHM.name,
                    StudioSoundCategory.THROAT_SWALLOW.name,
                    StudioSoundCategory.SQUISH_TEXTURE.name,
                    StudioSoundCategory.WATER_LIQUID.name,
                ),
                volumeMin = 0.45f,
                volumeMax = 0.92f,
                intervalMinSec = 1.6f,
                intervalMaxSec = 8.5f,
                pitchRangeMin = 0.85f,
                pitchRangeMax = 1.18f,
                loopSpeedMin = 0.88f,
                loopSpeedMax = 1.08f,
                panMin = -0.95f,
                panMax = 0.95f,
                filterCountMin = 2,
                filterCountMax = 4,
                allowedFilterTypes = setOf(
                    "BinauralOrbit",
                    "ProximityPull",
                    "OrganicDrift",
                    "DopplerSweep",
                    "ParallelIntimateComp",
                    "SilkyDeEsser",
                    "MicroSpaceReverb",
                    "PingPongEcho",
                ),
                fxIntensityMin = 0.30f,
                fxIntensityMax = 0.75f,
                modRateMinHz = 0.08f,
                modRateMaxHz = 0.32f,
            )

            RandomizerArchetype.DEEP_LIQUID -> RandomizerConfig(
                layerCountMin = 1,
                layerCountMax = 2,
                sourceCountMin = 3,
                sourceCountMax = 6,
                allowedCategories = setOf(
                    StudioSoundCategory.STOMACH_GURGLE.name,
                    StudioSoundCategory.WATER_LIQUID.name,
                    StudioSoundCategory.SQUISH_TEXTURE.name,
                    StudioSoundCategory.BODY_RHYTHM.name,
                ),
                volumeMin = 0.40f,
                volumeMax = 0.88f,
                intervalMinSec = 1.8f,
                intervalMaxSec = 10.0f,
                pitchRangeMin = 0.58f,
                pitchRangeMax = 1.05f,
                loopSpeedMin = 0.62f,
                loopSpeedMax = 0.95f,
                panMin = -0.75f,
                panMax = 0.75f,
                filterCountMin = 2,
                filterCountMax = 4,
                allowedFilterTypes = setOf(
                    "OcclusionFilter",
                    "BoneConduction",
                    "TactileSubBass",
                    "OrganicDrift",
                    "MicroSpaceReverb",
                    "ReverbFilter",
                    "LowpassFilter",
                ),
                fxIntensityMin = 0.28f,
                fxIntensityMax = 0.72f,
                cutoffMinHz = 450f,
                cutoffMaxHz = 2600f,
            )

            RandomizerArchetype.DREAMY_MELT -> RandomizerConfig(
                layerCountMin = 1,
                layerCountMax = 3,
                sourceCountMin = 3,
                sourceCountMax = 5,
                allowedCategories = SoundCategoryCatalog.assignablesForFolder.map { it.name }.toSet(),
                volumeMin = 0.35f,
                volumeMax = 0.85f,
                intervalMinSec = 2.5f,
                intervalMaxSec = 14.0f,
                pitchRangeMin = 0.55f,
                pitchRangeMax = 0.95f,
                loopSpeedMin = 0.55f,
                loopSpeedMax = 0.88f,
                panMin = -0.90f,
                panMax = 0.90f,
                filterCountMin = 3,
                filterCountMax = 5,
                allowedFilterTypes = setOf(
                    "GranularMelt",
                    "PingPongEcho",
                    "OrganicDrift",
                    "BreathingModulator",
                    "BinauralBeats",
                    "Whisperizer",
                    "BinauralOrbit",
                    "ReverbFilter",
                ),
                fxIntensityMin = 0.35f,
                fxIntensityMax = 0.80f,
                reverbTimeMinSec = 0.8f,
                reverbTimeMaxSec = 2.8f,
            )
        }
    }
}

object SoundscapeRandomizer {

    private val poeticNamesZh = listOf(
        "微光耳畔", "深海被窝", "雨夜微舱", "星尘漂流", "温热潮汐",
        "雾中轻语", "琥珀梦境", "绒羽绕耳", "静谧腔体", "慢融液光",
        "深夜呼吸", "流云回响", "幽蓝脉动", "柔软触觉",
    )

    private val poeticNamesEn = listOf(
        "Velvet Whisper", "Midnight Cocoon", "Rainy Cabin", "Starlight Drift", "Warm Tide",
        "Misty Breath", "Amber Melt", "Feather Orbit", "Quiet Cavity", "Liquid Dream",
        "Deep Slumber", "Echo Cloud", "Indigo Pulse", "Silk Texture",
    )

    fun generatePresetName(isChinese: Boolean, rng: Random = Random.Default): String {
        val pool = if (isChinese) poeticNamesZh else poeticNamesEn
        val base = pool[rng.nextInt(pool.size)]
        val suffix = rng.nextInt(10, 99)
        return "$base #$suffix"
    }

    fun randomizeSoundscape(
        current: SoundscapeState,
        pack: SoundPack,
        favorites: Set<String>,
        config: RandomizerConfig,
        rng: Random = Random.Default,
    ): SoundscapeState {
        val candidates = resolveCandidateSets(pack, favorites, config)
        val nextSources = if (config.keepExistingSources && current.sources.isNotEmpty()) {
            val byId = pack.soundSets.associateBy { it.id }
            current.sources.map { track ->
                randomizeTrackParams(track, byId[track.soundSetId], config, rng)
            }
        } else {
            val lo = min(config.sourceCountMin, config.sourceCountMax).coerceAtLeast(1)
            val hi = max(config.sourceCountMin, config.sourceCountMax).coerceAtLeast(lo)
            val desiredCount = rng.nextInt(lo, hi + 1).coerceAtMost(candidates.size.coerceAtLeast(1))
            val pickedSets = pickBalancedSets(candidates, desiredCount, rng)
            pickedSets.map { set ->
                val isInterval = if (config.randomizePlaybackMode) {
                    rng.nextBoolean()
                } else {
                    set.sourceType == SoundSourceType.INTERVAL
                }
                val baseTrack = SourceTrackState(
                    id = "rnd_src_${UUID.randomUUID()}",
                    soundSetId = set.id,
                    name = set.id,
                    isInterval = isInterval,
                    active = true,
                    volume = set.defaults.volume,
                    pitch = set.defaults.pitch ?: 1.0f,
                    intervalMinSec = set.defaults.intervalMinSec ?: 4.0f,
                    intervalMaxSec = set.defaults.intervalMaxSec ?: 8.0f,
                    pitchMin = set.defaults.pitchMin ?: 0.9f,
                    pitchMax = set.defaults.pitchMax ?: 1.1f,
                    panMin = set.defaults.panMin ?: -0.35f,
                    panMax = set.defaults.panMax ?: 0.35f,
                )
                randomizeTrackParams(baseTrack, set, config, rng)
            }
        }

        val nextFilters = if (config.randomizeFilters) {
            generateFilterChain(config, rng)
        } else {
            current.filters
        }

        return current.copy(
            active = true,
            muted = false,
            soloed = false,
            sources = nextSources,
            filters = nextFilters,
            selectedSourceId = nextSources.firstOrNull()?.id,
            selectedFilterId = nextFilters.firstOrNull()?.id,
        )
    }

    fun randomizePreset(
        pack: SoundPack,
        favorites: Set<String>,
        config: RandomizerConfig,
        isChinese: Boolean,
        rng: Random = Random.Default,
    ): MixerSceneState {
        val loLayers = min(config.layerCountMin, config.layerCountMax).coerceIn(1, 3)
        val hiLayers = max(config.layerCountMin, config.layerCountMax).coerceIn(loLayers, 3)
        val layerCount = rng.nextInt(loLayers, hiLayers + 1)

        val layers = (0 until layerCount).map { idx ->
            val name = if (isChinese) "随机声景 ${idx + 1}" else "Random Layer ${idx + 1}"
            val emptyLayer = SoundscapeState(
                id = "rnd_sc_${UUID.randomUUID()}",
                name = name,
                volume = if (layerCount > 1) rngFloat(rng, 0.68f, 0.95f) else 1.0f,
            )
            randomizeSoundscape(
                current = emptyLayer,
                pack = pack,
                favorites = favorites,
                config = config.copy(keepExistingSources = false),
                rng = rng,
            )
        }

        return MixerSceneState(
            soundscapes = layers,
            masterVolume = 0.85f,
            multiLayerMixEnabled = layerCount > 1,
            selectedSoundscapeId = layers.firstOrNull()?.id,
        )
    }

    private fun resolveCandidateSets(
        pack: SoundPack,
        favorites: Set<String>,
        config: RandomizerConfig,
    ): List<SoundSetDefinition> {
        val nonEmpty = pack.soundSets.filter { it.clips.isNotEmpty() }
        if (nonEmpty.isEmpty()) return pack.soundSets

        val byFav = if (config.favoritesOnly) {
            nonEmpty.filter { it.id in favorites }.ifEmpty { nonEmpty }
        } else {
            nonEmpty
        }

        if (config.allowedCategories.isEmpty()) return byFav
        val matched = byFav.filter { set ->
            val cat = SoundCategoryCatalog.primaryCategoryOf(set)
            cat.name in config.allowedCategories ||
                (set.isUserCreated && StudioSoundCategory.CUSTOM_FOLDERS.name in config.allowedCategories)
        }
        return matched.ifEmpty { byFav }
    }

    private fun pickBalancedSets(
        candidates: List<SoundSetDefinition>,
        count: Int,
        rng: Random,
    ): List<SoundSetDefinition> {
        if (candidates.size <= count) return candidates.shuffled(rng)
        // Prefer mixing at least 1 continuous looping bed when available + interval textures
        val loops = candidates.filter { it.sourceType == SoundSourceType.LOOPING }.shuffled(rng)
        val intervals = candidates.filter { it.sourceType == SoundSourceType.INTERVAL }.shuffled(rng)
        val chosen = ArrayList<SoundSetDefinition>(count)
        if (loops.isNotEmpty() && count >= 2) {
            chosen.add(loops.first())
        }
        val rest = (candidates - chosen.toSet()).shuffled(rng)
        for (item in rest) {
            if (chosen.size >= count) break
            chosen.add(item)
        }
        return chosen
    }

    private fun randomizeTrackParams(
        base: SourceTrackState,
        soundSet: SoundSetDefinition?,
        config: RandomizerConfig,
        rng: Random,
    ): SourceTrackState {
        var track = base

        if (config.randomizeVolume) {
            val vLo = min(config.volumeMin, config.volumeMax).coerceIn(0.05f, 1f)
            val vHi = max(config.volumeMin, config.volumeMax).coerceIn(vLo, 1f)
            track = track.copy(volume = rngFloat(rng, vLo, vHi))
        }

        if (config.randomizeInterval) {
            val iLo = min(config.intervalMinSec, config.intervalMaxSec).coerceIn(0.25f, 300f)
            val iHi = max(config.intervalMinSec, config.intervalMaxSec).coerceIn(iLo, 300f)
            val a = rngFloat(rng, iLo, iHi)
            val b = rngFloat(rng, iLo, iHi)
            track = track.copy(intervalMinSec = min(a, b), intervalMaxSec = max(a, b))
        }

        if (config.randomizePitchRange) {
            val pLo = min(config.pitchRangeMin, config.pitchRangeMax).coerceIn(0.25f, 4f)
            val pHi = max(config.pitchRangeMin, config.pitchRangeMax).coerceIn(pLo, 4f)
            val a = rngFloat(rng, pLo, pHi)
            val b = rngFloat(rng, pLo, pHi)
            track = track.copy(pitchMin = min(a, b), pitchMax = max(a, b))
        }

        if (config.randomizeLoopSpeed) {
            val sLo = min(config.loopSpeedMin, config.loopSpeedMax).coerceIn(0.25f, 4f)
            val sHi = max(config.loopSpeedMin, config.loopSpeedMax).coerceIn(sLo, 4f)
            track = track.copy(pitch = rngFloat(rng, sLo, sHi))
        }

        if (config.randomizePanRange) {
            val panLo = min(config.panMin, config.panMax).coerceIn(-1f, 1f)
            val panHi = max(config.panMin, config.panMax).coerceIn(panLo, 1f)
            val a = rngFloat(rng, panLo, panHi)
            val b = rngFloat(rng, panLo, panHi)
            track = track.copy(panMin = min(a, b), panMax = max(a, b))
        }

        if (config.randomizeMaterialSubset && soundSet != null && soundSet.clips.size > 1) {
            val rLo = min(config.materialSubsetRatioMin, config.materialSubsetRatioMax).coerceIn(0.05f, 1f)
            val rHi = max(config.materialSubsetRatioMin, config.materialSubsetRatioMax).coerceIn(rLo, 1f)
            val ratio = rngFloat(rng, rLo, rHi)
            val pickCount = (soundSet.clips.size * ratio).toInt().coerceIn(1, soundSet.clips.size)
            val pickedKeys = soundSet.clips.shuffled(rng).take(pickCount).map { it.key }
            track = track.copy(selectedClipKeys = pickedKeys)
        }

        return track
    }

    private fun generateFilterChain(
        config: RandomizerConfig,
        rng: Random,
    ): List<FilterNodeState> {
        val pool = config.allowedFilterTypes.filter { it in FilterNodeState.ALL_FILTER_TYPES }
            .ifEmpty { FilterNodeState.ALL_FILTER_TYPES }
            .shuffled(rng)
        val lo = min(config.filterCountMin, config.filterCountMax).coerceIn(0, pool.size)
        val hi = max(config.filterCountMin, config.filterCountMax).coerceIn(lo, pool.size)
        val count = if (hi == 0) 0 else rng.nextInt(lo, hi + 1)

        val wetLo = min(config.fxIntensityMin, config.fxIntensityMax).coerceIn(0.05f, 1f)
        val wetHi = max(config.fxIntensityMin, config.fxIntensityMax).coerceIn(wetLo, 1f)
        val revLo = min(config.reverbTimeMinSec, config.reverbTimeMaxSec).coerceIn(0.1f, 5f)
        val revHi = max(config.reverbTimeMinSec, config.reverbTimeMaxSec).coerceIn(revLo, 5f)
        val cutLo = min(config.cutoffMinHz, config.cutoffMaxHz).coerceIn(80f, 10000f)
        val cutHi = max(config.cutoffMinHz, config.cutoffMaxHz).coerceIn(cutLo, 10000f)
        val modLo = min(config.modRateMinHz, config.modRateMaxHz).coerceIn(0.02f, 1.0f)
        val modHi = max(config.modRateMinHz, config.modRateMaxHz).coerceIn(modLo, 1.0f)

        return pool.take(count).map { type ->
            val id = "rnd_flt_${UUID.randomUUID()}"
            val intensity = rngFloat(rng, wetLo, wetHi)
            when (type) {
                "BinauralOrbit" -> FilterNodeState.BinauralOrbit(
                    id = id,
                    rateHz = rngFloat(rng, modLo, modHi),
                    depth = (0.45f + intensity * 0.55f).coerceIn(0.2f, 1f),
                    headShadow = rngFloat(rng, 0.45f, 0.90f),
                    mix = (0.65f + intensity * 0.35f).coerceIn(0.3f, 1f),
                )
                "ProximityPull" -> FilterNodeState.ProximityPull(
                    id = id,
                    distance = rngFloat(rng, 0.12f, 0.65f),
                    warmth = rngFloat(rng, 0.40f, 0.85f),
                    motionRateHz = rngFloat(rng, modLo.coerceAtMost(0.2f), modHi.coerceAtMost(0.3f)),
                    motionDepth = intensity,
                )
                "OrganicDrift" -> FilterNodeState.OrganicDrift(
                    id = id,
                    driftSpeed = rngFloat(rng, 0.15f, 0.85f),
                    spread = (0.40f + intensity * 0.60f).coerceIn(0.2f, 1f),
                    cloudMix = (intensity * 0.65f).coerceIn(0.1f, 0.65f),
                    headShadow = rngFloat(rng, 0.40f, 0.85f),
                )
                "DopplerSweep" -> FilterNodeState.DopplerSweep(
                    id = id,
                    sweepRateHz = rngFloat(rng, modLo, modHi.coerceAtMost(0.6f)),
                    dopplerIntensity = (intensity * 0.8f).coerceIn(0.15f, 0.8f),
                    sweepWidth = rngFloat(rng, 0.5f, 0.95f),
                    mix = (0.5f + intensity * 0.5f).coerceIn(0.3f, 1f),
                )
                "OcclusionFilter" -> FilterNodeState.Occlusion(
                    id = id,
                    depth = rngFloat(rng, 0.25f, (0.35f + intensity * 0.55f).coerceAtMost(0.92f)),
                    warmth = rngFloat(rng, 0.30f, 0.75f),
                    pressureRumble = rngFloat(rng, 0.05f, 0.28f),
                    mix = (0.55f + intensity * 0.45f).coerceIn(0.4f, 1f),
                )
                "BoneConduction" -> FilterNodeState.BoneConduction(
                    id = id,
                    cavitySize = rngFloat(rng, 0.25f, 0.75f),
                    bodyResonance = rngFloat(rng, 0.40f, 0.85f),
                    damping = rngFloat(rng, 0.45f, 0.80f),
                    mix = intensity.coerceIn(0.25f, 0.85f),
                )
                "MicroSpaceReverb" -> FilterNodeState.MicroSpaceReverb(
                    id = id,
                    spaceType = rng.nextInt(0, 5),
                    roomTightness = rngFloat(rng, 0.30f, 0.80f),
                    damping = rngFloat(rng, 0.45f, 0.85f),
                    wetMix = (0.04f + intensity * 0.18f).coerceIn(0.03f, 0.28f),
                )
                "ParallelIntimateComp" -> FilterNodeState.ParallelIntimateComp(
                    id = id,
                    lift = rngFloat(rng, 0.35f, 0.78f),
                    detailMix = (intensity * 0.75f).coerceIn(0.2f, 0.7f),
                    softness = rngFloat(rng, 0.35f, 0.75f),
                    noiseFloorGuard = rngFloat(rng, 0.50f, 0.80f),
                )
                "SilkyDeEsser" -> FilterNodeState.SilkyDeEsser(
                    id = id,
                    silkAmount = rngFloat(rng, 0.35f, 0.80f),
                    sibilanceFreqHz = rngFloat(rng, 5200f, 7600f),
                    airTilt = rngFloat(rng, -0.25f, 0.35f),
                    warmth = rngFloat(rng, 0.15f, 0.50f),
                )
                "TactileSubBass" -> FilterNodeState.TactileSubBass(
                    id = id,
                    subDepth = (intensity * 0.75f).coerceIn(0.18f, 0.72f),
                    tubeWarmth = rngFloat(rng, 0.25f, 0.65f),
                    subFreqHz = rngFloat(rng, 48f, 82f),
                    mix = rngFloat(rng, 0.45f, 0.85f),
                )
                "PingPongEcho" -> FilterNodeState.PingPongEcho(
                    id = id,
                    delayMs = rngFloat(rng, 280f, 540f),
                    feedback = rngFloat(rng, 0.20f, 0.48f),
                    dampingHz = rngFloat(rng, 1400f, 3600f),
                    wetMix = (intensity * 0.55f).coerceIn(0.14f, 0.48f),
                )
                "GranularMelt" -> FilterNodeState.GranularMelt(
                    id = id,
                    pitchRatio = rngFloat(rng, 0.62f, 0.88f),
                    grainMs = rngFloat(rng, 85f, 190f),
                    meltWash = rngFloat(rng, 0.25f, 0.68f),
                    wetMix = intensity.coerceIn(0.25f, 0.75f),
                )
                "BreathingModulator" -> FilterNodeState.BreathingModulator(
                    id = id,
                    breathsPerMin = rngFloat(rng, 4.5f, 7.5f),
                    inhaleRatio = rngFloat(rng, 0.35f, 0.46f),
                    depth = intensity.coerceIn(0.25f, 0.75f),
                    toneSweep = rngFloat(rng, 0.35f, 0.80f),
                )
                "BinauralBeats" -> FilterNodeState.BinauralBeats(
                    id = id,
                    carrierHz = rngFloat(rng, 130f, 220f),
                    beatHz = rngFloat(rng, 2.5f, 9.5f),
                    level = rngFloat(rng, 0.03f, 0.10f),
                    warmth = rngFloat(rng, 0.20f, 0.55f),
                )
                "Whisperizer" -> FilterNodeState.Whisperizer(
                    id = id,
                    whisperMix = (intensity * 0.85f).coerceIn(0.25f, 0.78f),
                    breathColor = rngFloat(rng, 0.25f, 0.68f),
                    articulation = rngFloat(rng, 0.45f, 0.80f),
                    airBoost = rngFloat(rng, 0.20f, 0.60f),
                )
                "LowpassFilter" -> FilterNodeState.Lowpass(
                    id = id,
                    cutoffHz = rngFloat(rng, cutLo, cutHi),
                )
                "HighpassFilter" -> FilterNodeState.Highpass(
                    id = id,
                    cutoffHz = rngFloat(rng, 40f, 260f),
                )
                "StereoWidthFilter" -> FilterNodeState.StereoWidth(
                    id = id,
                    width = rngFloat(rng, 0.45f, 1.0f),
                )
                "DelayFilter" -> FilterNodeState.Delay(
                    id = id,
                    leftDelayMs = rngFloat(rng, 1f, 14f),
                    rightDelayMs = rngFloat(rng, 12f, 45f),
                )
                else -> FilterNodeState.Reverb(
                    id = id,
                    timeSec = rngFloat(rng, revLo, revHi),
                    decayRate = rngFloat(rng, 0.7f, 2.2f),
                    dryMix = 1.0f,
                    wetMix = (intensity * 0.55f).coerceIn(0.10f, 0.55f),
                )
            }
        }
    }

    private fun rngFloat(rng: Random, lo: Float, hi: Float): Float {
        if (hi <= lo + 1e-5f) return lo
        return lo + rng.nextFloat() * (hi - lo)
    }
}
