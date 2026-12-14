package com.dissolvecrux.app.audio

import com.dissolvecrux.app.data.PresetFilterDto
import com.dissolvecrux.app.data.PresetSourceDto
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSetRefDto
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapePresetDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import java.util.UUID

@Serializable
data class SourceTrackState(
    val id: String = UUID.randomUUID().toString(),
    val soundSetId: String,
    val name: String,
    val isInterval: Boolean,
    val active: Boolean = true,
    val muted: Boolean = false,
    val soloed: Boolean = false,
    val volume: Float = 1.0f,
    val pitch: Float = 1.0f,
    val intervalMinSec: Float = 4.0f,
    val intervalMaxSec: Float = 6.0f,
    val pitchMin: Float = 0.9f,
    val pitchMax: Float = 1.1f,
    val panMin: Float = -0.2f,
    val panMax: Float = 0.2f,
    val selectedClipKeys: List<String>? = null,
    val materialOverlayEnabled: Boolean = false,
    val materialOverlayMin: Int = 2,
    val materialOverlayMax: Int = 3,
) {
    fun resolveActiveClipKeys(soundSet: SoundSetDefinition?): List<String> {
        val clips = soundSet?.clips ?: return emptyList()
        if (clips.isEmpty()) return emptyList()
        val available = clips.asSequence().map { it.key }.toHashSet()
        val chosen = selectedClipKeys
            ?.asSequence()
            ?.filter { it in available }
            ?.distinct()
            ?.toList()
            .orEmpty()
        if (chosen.isNotEmpty()) return chosen
        return clips.map { it.key }
    }

    fun normalizedOverlayRange(): Pair<Int, Int> {
        val lo = minOf(materialOverlayMin, materialOverlayMax).coerceIn(1, MAX_MATERIAL_OVERLAY_COUNT)
        val hi = maxOf(materialOverlayMin, materialOverlayMax).coerceIn(lo, MAX_MATERIAL_OVERLAY_COUNT)
        return lo to hi
    }

    companion object {
        const val MAX_MATERIAL_OVERLAY_COUNT: Int = 8
    }
}

enum class FilterDimension {
    SPATIAL_MOTION,
    OCCLUSION_CAVITY,
    MICRO_TEXTURE,
    HYPNOTIC_RHYTHM,
    CLASSIC_STUDIO,
}

@Serializable
sealed interface FilterNodeState {
    val id: String
    val name: String
    val active: Boolean

    // --- Classic Studio Filters ---

    @Serializable
    @SerialName("LowpassFilter")
    data class Lowpass(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Lowpass Filter",
        override val active: Boolean = true,
        val cutoffHz: Float = 1000f,
    ) : FilterNodeState

    @Serializable
    @SerialName("HighpassFilter")
    data class Highpass(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Highpass Filter",
        override val active: Boolean = true,
        val cutoffHz: Float = 200f,
    ) : FilterNodeState

    @Serializable
    @SerialName("StereoWidthFilter")
    data class StereoWidth(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Stereo Width",
        override val active: Boolean = true,
        val width: Float = 1.0f,
    ) : FilterNodeState

    @Serializable
    @SerialName("DelayFilter")
    data class Delay(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Delay Filter",
        override val active: Boolean = true,
        val leftDelayMs: Float = 1.0f,
        val rightDelayMs: Float = 50.0f,
    ) : FilterNodeState

    @Serializable
    @SerialName("ReverbFilter")
    data class Reverb(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Reverb Filter",
        override val active: Boolean = true,
        val timeSec: Float = 1.0f,
        val decayRate: Float = 1.0f,
        val dryMix: Float = 1.0f,
        val wetMix: Float = 0.5f,
    ) : FilterNodeState

    // --- Dimension I: Spatial & Motion Trajectories ---

    @Serializable
    @SerialName("BinauralOrbit")
    data class BinauralOrbit(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Binaural Orbit",
        override val active: Boolean = true,
        val rateHz: Float = 0.12f,
        val depth: Float = 0.85f,
        val headShadow: Float = 0.75f,
        val mix: Float = 1.0f,
    ) : FilterNodeState

    @Serializable
    @SerialName("ProximityPull")
    data class ProximityPull(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Proximity Pull",
        override val active: Boolean = true,
        val distance: Float = 0.25f,
        val warmth: Float = 0.65f,
        val motionRateHz: Float = 0.08f,
        val motionDepth: Float = 0.50f,
    ) : FilterNodeState

    @Serializable
    @SerialName("OrganicDrift")
    data class OrganicDrift(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Organic Drift",
        override val active: Boolean = true,
        val driftSpeed: Float = 0.35f,
        val spread: Float = 0.80f,
        val cloudMix: Float = 0.35f,
        val headShadow: Float = 0.60f,
    ) : FilterNodeState

    @Serializable
    @SerialName("DopplerSweep")
    data class DopplerSweep(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Doppler Brush",
        override val active: Boolean = true,
        val sweepRateHz: Float = 0.25f,
        val dopplerIntensity: Float = 0.55f,
        val sweepWidth: Float = 0.85f,
        val mix: Float = 0.85f,
    ) : FilterNodeState

    // --- Dimension II: Acoustic Occlusion & Physical Cavities ---

    @Serializable
    @SerialName("OcclusionFilter")
    data class Occlusion(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Occlusion Filter",
        override val active: Boolean = true,
        val depth: Float = 0.55f,
        val warmth: Float = 0.50f,
        val pressureRumble: Float = 0.15f,
        val mix: Float = 1.0f,
    ) : FilterNodeState

    @Serializable
    @SerialName("BoneConduction")
    data class BoneConduction(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Bone Conduction",
        override val active: Boolean = true,
        val cavitySize: Float = 0.45f,
        val bodyResonance: Float = 0.65f,
        val damping: Float = 0.60f,
        val mix: Float = 0.70f,
    ) : FilterNodeState

    @Serializable
    @SerialName("MicroSpaceReverb")
    data class MicroSpaceReverb(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Micro-Space IR",
        override val active: Boolean = true,
        val spaceType: Int = 0, // 0=Bedroom, 1=Tent, 2=RainyCar, 3=SmallBath, 4=WoodCabin
        val roomTightness: Float = 0.50f,
        val damping: Float = 0.65f,
        val wetMix: Float = 0.08f,
    ) : FilterNodeState

    // --- Dimension III: Micro-Texture & Tactile Sensation ---

    @Serializable
    @SerialName("ParallelIntimateComp")
    data class ParallelIntimateComp(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Parallel Intimate Comp",
        override val active: Boolean = true,
        val lift: Float = 0.55f,
        val detailMix: Float = 0.40f,
        val softness: Float = 0.50f,
        val noiseFloorGuard: Float = 0.60f,
    ) : FilterNodeState

    @Serializable
    @SerialName("SilkyDeEsser")
    data class SilkyDeEsser(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Silky De-Esser",
        override val active: Boolean = true,
        val silkAmount: Float = 0.55f,
        val sibilanceFreqHz: Float = 6200f,
        val airTilt: Float = 0.15f,
        val warmth: Float = 0.25f,
    ) : FilterNodeState

    @Serializable
    @SerialName("TactileSubBass")
    data class TactileSubBass(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Tactile Sub-Bass",
        override val active: Boolean = true,
        val subDepth: Float = 0.45f,
        val tubeWarmth: Float = 0.40f,
        val subFreqHz: Float = 65f,
        val mix: Float = 0.70f,
    ) : FilterNodeState

    // --- Dimension IV: Time, Layering & Hypnotic Rhythm ---

    @Serializable
    @SerialName("PingPongEcho")
    data class PingPongEcho(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Ping-Pong Echo",
        override val active: Boolean = true,
        val delayMs: Float = 380f,
        val feedback: Float = 0.34f,
        val dampingHz: Float = 2400f,
        val wetMix: Float = 0.32f,
    ) : FilterNodeState

    @Serializable
    @SerialName("GranularMelt")
    data class GranularMelt(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Granular Melt",
        override val active: Boolean = true,
        val pitchRatio: Float = 0.78f,
        val grainMs: Float = 120f,
        val meltWash: Float = 0.45f,
        val wetMix: Float = 0.55f,
    ) : FilterNodeState

    @Serializable
    @SerialName("BreathingModulator")
    data class BreathingModulator(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Breathing Modulator",
        override val active: Boolean = true,
        val breathsPerMin: Float = 6.0f,
        val inhaleRatio: Float = 0.40f,
        val depth: Float = 0.55f,
        val toneSweep: Float = 0.65f,
    ) : FilterNodeState

    @Serializable
    @SerialName("BinauralBeats")
    data class BinauralBeats(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Binaural Beats",
        override val active: Boolean = true,
        val carrierHz: Float = 180f,
        val beatHz: Float = 5.5f,
        val level: Float = 0.06f,
        val warmth: Float = 0.35f,
    ) : FilterNodeState

    @Serializable
    @SerialName("Whisperizer")
    data class Whisperizer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "Whisperizer",
        override val active: Boolean = true,
        val whisperMix: Float = 0.65f,
        val breathColor: Float = 0.45f,
        val articulation: Float = 0.60f,
        val airBoost: Float = 0.40f,
    ) : FilterNodeState

    companion object {
        val ALL_FILTER_TYPES: List<String> = listOf(
            "BinauralOrbit",
            "ProximityPull",
            "OrganicDrift",
            "DopplerSweep",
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
            "Whisperizer",
            "ReverbFilter",
            "LowpassFilter",
            "HighpassFilter",
            "StereoWidthFilter",
            "DelayFilter",
        )
    }
}

fun FilterNodeState.canonicalType(): String = when (this) {
    is FilterNodeState.Lowpass -> "LowpassFilter"
    is FilterNodeState.Highpass -> "HighpassFilter"
    is FilterNodeState.StereoWidth -> "StereoWidthFilter"
    is FilterNodeState.Delay -> "DelayFilter"
    is FilterNodeState.Reverb -> "ReverbFilter"
    is FilterNodeState.BinauralOrbit -> "BinauralOrbit"
    is FilterNodeState.ProximityPull -> "ProximityPull"
    is FilterNodeState.OrganicDrift -> "OrganicDrift"
    is FilterNodeState.DopplerSweep -> "DopplerSweep"
    is FilterNodeState.Occlusion -> "OcclusionFilter"
    is FilterNodeState.BoneConduction -> "BoneConduction"
    is FilterNodeState.MicroSpaceReverb -> "MicroSpaceReverb"
    is FilterNodeState.ParallelIntimateComp -> "ParallelIntimateComp"
    is FilterNodeState.SilkyDeEsser -> "SilkyDeEsser"
    is FilterNodeState.TactileSubBass -> "TactileSubBass"
    is FilterNodeState.PingPongEcho -> "PingPongEcho"
    is FilterNodeState.GranularMelt -> "GranularMelt"
    is FilterNodeState.BreathingModulator -> "BreathingModulator"
    is FilterNodeState.BinauralBeats -> "BinauralBeats"
    is FilterNodeState.Whisperizer -> "Whisperizer"
}

fun FilterNodeState.dimension(): FilterDimension = when (this) {
    is FilterNodeState.BinauralOrbit,
    is FilterNodeState.ProximityPull,
    is FilterNodeState.OrganicDrift,
    is FilterNodeState.DopplerSweep,
    -> FilterDimension.SPATIAL_MOTION

    is FilterNodeState.Occlusion,
    is FilterNodeState.BoneConduction,
    is FilterNodeState.MicroSpaceReverb,
    -> FilterDimension.OCCLUSION_CAVITY

    is FilterNodeState.ParallelIntimateComp,
    is FilterNodeState.SilkyDeEsser,
    is FilterNodeState.TactileSubBass,
    -> FilterDimension.MICRO_TEXTURE

    is FilterNodeState.PingPongEcho,
    is FilterNodeState.GranularMelt,
    is FilterNodeState.BreathingModulator,
    is FilterNodeState.BinauralBeats,
    is FilterNodeState.Whisperizer,
    -> FilterDimension.HYPNOTIC_RHYTHM

    is FilterNodeState.Lowpass,
    is FilterNodeState.Highpass,
    is FilterNodeState.StereoWidth,
    is FilterNodeState.Delay,
    is FilterNodeState.Reverb,
    -> FilterDimension.CLASSIC_STUDIO
}

fun FilterNodeState.withActive(nextActive: Boolean): FilterNodeState = when (this) {
    is FilterNodeState.Lowpass -> copy(active = nextActive)
    is FilterNodeState.Highpass -> copy(active = nextActive)
    is FilterNodeState.StereoWidth -> copy(active = nextActive)
    is FilterNodeState.Delay -> copy(active = nextActive)
    is FilterNodeState.Reverb -> copy(active = nextActive)
    is FilterNodeState.BinauralOrbit -> copy(active = nextActive)
    is FilterNodeState.ProximityPull -> copy(active = nextActive)
    is FilterNodeState.OrganicDrift -> copy(active = nextActive)
    is FilterNodeState.DopplerSweep -> copy(active = nextActive)
    is FilterNodeState.Occlusion -> copy(active = nextActive)
    is FilterNodeState.BoneConduction -> copy(active = nextActive)
    is FilterNodeState.MicroSpaceReverb -> copy(active = nextActive)
    is FilterNodeState.ParallelIntimateComp -> copy(active = nextActive)
    is FilterNodeState.SilkyDeEsser -> copy(active = nextActive)
    is FilterNodeState.TactileSubBass -> copy(active = nextActive)
    is FilterNodeState.PingPongEcho -> copy(active = nextActive)
    is FilterNodeState.GranularMelt -> copy(active = nextActive)
    is FilterNodeState.BreathingModulator -> copy(active = nextActive)
    is FilterNodeState.BinauralBeats -> copy(active = nextActive)
    is FilterNodeState.Whisperizer -> copy(active = nextActive)
}

fun FilterNodeState.resetToDefaults(): FilterNodeState = when (this) {
    is FilterNodeState.Lowpass -> FilterNodeState.Lowpass(id = id, name = name, active = true)
    is FilterNodeState.Highpass -> FilterNodeState.Highpass(id = id, name = name, active = true)
    is FilterNodeState.StereoWidth -> FilterNodeState.StereoWidth(id = id, name = name, active = true)
    is FilterNodeState.Delay -> FilterNodeState.Delay(id = id, name = name, active = true)
    is FilterNodeState.Reverb -> FilterNodeState.Reverb(id = id, name = name, active = true)
    is FilterNodeState.BinauralOrbit -> FilterNodeState.BinauralOrbit(id = id, name = name, active = true)
    is FilterNodeState.ProximityPull -> FilterNodeState.ProximityPull(id = id, name = name, active = true)
    is FilterNodeState.OrganicDrift -> FilterNodeState.OrganicDrift(id = id, name = name, active = true)
    is FilterNodeState.DopplerSweep -> FilterNodeState.DopplerSweep(id = id, name = name, active = true)
    is FilterNodeState.Occlusion -> FilterNodeState.Occlusion(id = id, name = name, active = true)
    is FilterNodeState.BoneConduction -> FilterNodeState.BoneConduction(id = id, name = name, active = true)
    is FilterNodeState.MicroSpaceReverb -> FilterNodeState.MicroSpaceReverb(id = id, name = name, active = true)
    is FilterNodeState.ParallelIntimateComp -> FilterNodeState.ParallelIntimateComp(id = id, name = name, active = true)
    is FilterNodeState.SilkyDeEsser -> FilterNodeState.SilkyDeEsser(id = id, name = name, active = true)
    is FilterNodeState.TactileSubBass -> FilterNodeState.TactileSubBass(id = id, name = name, active = true)
    is FilterNodeState.PingPongEcho -> FilterNodeState.PingPongEcho(id = id, name = name, active = true)
    is FilterNodeState.GranularMelt -> FilterNodeState.GranularMelt(id = id, name = name, active = true)
    is FilterNodeState.BreathingModulator -> FilterNodeState.BreathingModulator(id = id, name = name, active = true)
    is FilterNodeState.BinauralBeats -> FilterNodeState.BinauralBeats(id = id, name = name, active = true)
    is FilterNodeState.Whisperizer -> FilterNodeState.Whisperizer(id = id, name = name, active = true)
}

@Serializable
data class SoundscapeState(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val active: Boolean = true,
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val soloed: Boolean = false,
    val sources: List<SourceTrackState> = emptyList(),
    val filters: List<FilterNodeState> = emptyList(),
    val selectedSourceId: String? = null,
    val selectedFilterId: String? = null,
) {
    fun resolvedSelectedSourceIndex(): Int {
        if (sources.isEmpty()) return -1
        val sid = selectedSourceId ?: return 0
        return sources.indexOfFirst { it.id == sid }.takeIf { it >= 0 } ?: 0
    }

    fun resolvedSelectedSource(): SourceTrackState? {
        val idx = resolvedSelectedSourceIndex()
        return if (idx >= 0) sources.getOrNull(idx) else null
    }

    fun resolvedSelectedFilterIndex(): Int {
        if (filters.isEmpty()) return -1
        val fid = selectedFilterId
        if (fid != null) {
            val match = filters.indexOfFirst { it.id == fid }
            if (match >= 0) return match
        }
        val reverbIdx = filters.indexOfFirst { it is FilterNodeState.Reverb }
        return if (reverbIdx >= 0) reverbIdx else 0
    }

    fun resolvedSelectedFilter(): FilterNodeState? {
        val idx = resolvedSelectedFilterIndex()
        return if (idx >= 0) filters.getOrNull(idx) else null
    }
}

@Serializable
data class MixerSceneState(
    val soundscapes: List<SoundscapeState> = emptyList(),
    val masterVolume: Float = 1.0f,
    val multiLayerMixEnabled: Boolean = false,
    val selectedSoundscapeId: String? = null,
) {
    fun resolvedSelectedIndex(): Int {
        if (soundscapes.isEmpty()) return 0
        val sid = selectedSoundscapeId ?: return 0
        return soundscapes.indexOfFirst { it.id == sid }.takeIf { it >= 0 } ?: 0
    }

    fun resolvedSelectedSoundscape(): SoundscapeState? =
        soundscapes.getOrNull(resolvedSelectedIndex())

    /**
     * Strips transient UI selection pointers (`selectedSourceId`, `selectedFilterId`, and
     * `selectedSoundscapeId` when it does not affect audio routing) so pure inspection clicks
     * do not mark an active preset as having unsaved changes.
     */
    fun normalizedForConfigComparison(): MixerSceneState = copy(
        selectedSoundscapeId = if (multiLayerMixEnabled || soundscapes.size <= 1) {
            null
        } else {
            resolvedSelectedSoundscape()?.id
        },
        soundscapes = soundscapes.map { sc ->
            sc.copy(
                selectedSourceId = null,
                selectedFilterId = null,
            )
        },
    )

    fun isConfigEquivalentTo(other: MixerSceneState): Boolean =
        normalizedForConfigComparison() == other.normalizedForConfigComparison()
}

data class EffectiveMuteMap(
    val soundscapeMuted: Map<String, Boolean>,
    val sourceMuted: Map<String, Boolean>,
)

/**
 * Computes effective Mute & Solo states under either single-soundscape focus mode
 * or multi-layer parallel mixing mode.
 */
object SceneMixCalculator {
    fun computeEffectiveMutes(scene: MixerSceneState): EffectiveMuteMap {
        val scMuted = HashMap<String, Boolean>(scene.soundscapes.size)
        val srcMuted = HashMap<String, Boolean>()

        if (!scene.multiLayerMixEnabled) {
            val selectedId = scene.resolvedSelectedSoundscape()?.id
            for (sc in scene.soundscapes) {
                val effScMute = (sc.id != selectedId) || !sc.active || sc.muted
                scMuted[sc.id] = effScMute

                val anySourceSolo = sc.sources.any { it.active && it.soloed && !it.muted }
                for (src in sc.sources) {
                    val effSrcMute = effScMute || src.muted || (anySourceSolo && !src.soloed)
                    srcMuted[src.id] = effSrcMute
                }
            }
            return EffectiveMuteMap(soundscapeMuted = scMuted, sourceMuted = srcMuted)
        }

        val anySoundscapeSolo = scene.soundscapes.any { it.active && it.soloed && !it.muted }
        for (sc in scene.soundscapes) {
            val effScMute = !sc.active || sc.muted || (anySoundscapeSolo && !sc.soloed)
            scMuted[sc.id] = effScMute

            val anySourceSolo = sc.sources.any { it.active && it.soloed && !it.muted }
            for (src in sc.sources) {
                val effSrcMute = effScMute || src.muted || (anySourceSolo && !src.soloed)
                srcMuted[src.id] = effSrcMute
            }
        }
        return EffectiveMuteMap(soundscapeMuted = scMuted, sourceMuted = srcMuted)
    }
}

/**
 * Interoperates between native MixerSceneState and Dissolve web `#Base64` JSON preset format.
 */
object WebPermalinkCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun fromSoundPackDefaults(pack: SoundPack): MixerSceneState {
        return fromDtos(pack.defaultSoundscapes, pack)
    }

    fun fromDtos(dtos: List<SoundscapePresetDto>, pack: SoundPack): MixerSceneState {
        val setTypes = pack.soundSets.associate { it.id to it.sourceType }
        val soundscapes = dtos.mapIndexed { idx, dto ->
            val scName = dto.nameZh ?: "${dto.name} ${idx + 1}"
            val sources = dto.sources.mapIndexed { sIdx, s ->
                val setId = s.soundSet.name
                val isInterval = s.type == "IntervalSource" || setTypes[setId] == SoundSourceType.INTERVAL
                if (isInterval) {
                    val pArr = s.pitch as? JsonArray
                    SourceTrackState(
                        id = "sc${idx}_src$sIdx",
                        soundSetId = setId,
                        name = s.name,
                        isInterval = true,
                        volume = s.volume.coerceIn(0f, 1f),
                        pitch = 1.0f,
                        intervalMinSec = (s.interval?.getOrNull(0) ?: 4f).coerceIn(0.25f, 300f),
                        intervalMaxSec = (s.interval?.getOrNull(1) ?: 6f).coerceIn(0.25f, 300f),
                        pitchMin = (pArr?.getOrNull(0)?.jsonPrimitive?.float ?: 0.9f).coerceIn(0.25f, 4f),
                        pitchMax = (pArr?.getOrNull(1)?.jsonPrimitive?.float ?: 1.1f).coerceIn(0.25f, 4f),
                        panMin = (s.panning?.getOrNull(0) ?: -0.2f).coerceIn(-1f, 1f),
                        panMax = (s.panning?.getOrNull(1) ?: 0.2f).coerceIn(-1f, 1f),
                    )
                } else {
                    val pVal = when (val p = s.pitch) {
                        is JsonPrimitive -> p.float
                        is JsonArray -> p.firstOrNull()?.jsonPrimitive?.float ?: 1.0f
                        else -> 1.0f
                    }
                    SourceTrackState(
                        id = "sc${idx}_src$sIdx",
                        soundSetId = setId,
                        name = s.name,
                        isInterval = false,
                        volume = s.volume.coerceIn(0f, 1f),
                        pitch = pVal.coerceIn(0.25f, 4f),
                        intervalMinSec = (s.interval?.getOrNull(0) ?: 6f).coerceIn(0.25f, 300f),
                        intervalMaxSec = (s.interval?.getOrNull(1) ?: 12f).coerceIn(0.25f, 300f),
                        pitchMin = 1.0f,
                        pitchMax = 1.0f,
                        panMin = (s.panning?.getOrNull(0) ?: 0f).coerceIn(-1f, 1f),
                        panMax = (s.panning?.getOrNull(1) ?: 0f).coerceIn(-1f, 1f),
                    )
                }
            }

            val filters = dto.filters.mapIndexedNotNull { fIdx, f ->
                val fId = "sc${idx}_flt$fIdx"
                when (f.type) {
                    "LowpassFilter" -> FilterNodeState.Lowpass(
                        id = fId,
                        name = f.name,
                        cutoffHz = (f.cutoff ?: 1000f).coerceIn(10f, 10000f),
                    )
                    "HighpassFilter" -> FilterNodeState.Highpass(
                        id = fId,
                        name = f.name,
                        cutoffHz = (f.cutoff ?: 200f).coerceIn(10f, 10000f),
                    )
                    "StereoWidthFilter" -> FilterNodeState.StereoWidth(
                        id = fId,
                        name = f.name,
                        width = (f.width ?: 1f).coerceIn(0f, 1f),
                    )
                    "DelayFilter" -> FilterNodeState.Delay(
                        id = fId,
                        name = f.name,
                        leftDelayMs = (f.leftDelay ?: 1f).coerceIn(1f, 1000f),
                        rightDelayMs = (f.rightDelay ?: 50f).coerceIn(1f, 1000f),
                    )
                    "ReverbFilter" -> FilterNodeState.Reverb(
                        id = fId,
                        name = f.name,
                        timeSec = (f.time ?: 1f).coerceIn(0.1f, 5f),
                        decayRate = (f.decay ?: 1f).coerceIn(0.1f, 5f),
                        dryMix = (f.dry ?: 1f).coerceIn(0f, 1f),
                        wetMix = (f.wet ?: 0.5f).coerceIn(0f, 1f),
                    )
                    else -> null
                }
            }

            SoundscapeState(
                id = "sc$idx",
                name = scName,
                sources = sources,
                filters = filters,
            )
        }
        return MixerSceneState(
            soundscapes = soundscapes,
            multiLayerMixEnabled = false,
            selectedSoundscapeId = soundscapes.firstOrNull()?.id,
        )
    }

    fun encodeWebHash(scene: MixerSceneState): String {
        val dtos = scene.soundscapes.map { sc ->
            SoundscapePresetDto(
                name = "Soundscape",
                sources = sc.sources.map { src ->
                    if (src.isInterval) {
                        PresetSourceDto(
                            soundSet = SoundSetRefDto(src.soundSetId),
                            volume = src.volume,
                            interval = listOf(src.intervalMinSec, src.intervalMaxSec),
                            pitch = JsonArray(listOf(JsonPrimitive(src.pitchMin), JsonPrimitive(src.pitchMax))),
                            panning = listOf(src.panMin, src.panMax),
                            name = src.soundSetId,
                            type = "IntervalSource",
                        )
                    } else {
                        PresetSourceDto(
                            soundSet = SoundSetRefDto(src.soundSetId),
                            volume = src.volume,
                            pitch = JsonPrimitive(src.pitch),
                            panning = listOf(src.panMin, src.panMax),
                            name = src.soundSetId,
                            type = "LoopingSource",
                        )
                    }
                },
                filters = sc.filters.mapNotNull { f ->
                    when (f) {
                        is FilterNodeState.Lowpass -> PresetFilterDto(
                            name = "Lowpass Filter",
                            type = "LowpassFilter",
                            cutoff = f.cutoffHz,
                        )
                        is FilterNodeState.Highpass -> PresetFilterDto(
                            name = "Highpass Filter",
                            type = "HighpassFilter",
                            cutoff = f.cutoffHz,
                        )
                        is FilterNodeState.StereoWidth -> PresetFilterDto(
                            name = "Stereo Width",
                            type = "StereoWidthFilter",
                            width = f.width,
                        )
                        is FilterNodeState.Delay -> PresetFilterDto(
                            name = "Delay Filter",
                            type = "DelayFilter",
                            leftDelay = f.leftDelayMs,
                            rightDelay = f.rightDelayMs,
                        )
                        is FilterNodeState.Reverb -> PresetFilterDto(
                            name = "Reverb Filter",
                            type = "ReverbFilter",
                            time = f.timeSec,
                            decay = f.decayRate,
                            dry = f.dryMix,
                            wet = f.wetMix,
                        )
                        else -> null
                    }
                },
            )
        }
        val rawJson = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SoundscapePresetDto.serializer()), dtos)
        return "#" + Base64.getUrlEncoder().withoutPadding().encodeToString(rawJson.toByteArray(Charsets.UTF_8))
    }

    fun decodeWebHash(hashOrUrl: String, pack: SoundPack): MixerSceneState {
        val rawHash = hashOrUrl.substringAfter('#', hashOrUrl).trim()
        val padded = when (rawHash.length % 4) {
            2 -> "$rawHash=="
            3 -> "$rawHash="
            else -> rawHash
        }
        val decodedJson = try {
            String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
        }
        val dtos = json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(SoundscapePresetDto.serializer()),
            decodedJson,
        )
        return fromDtos(dtos, pack)
    }
}
