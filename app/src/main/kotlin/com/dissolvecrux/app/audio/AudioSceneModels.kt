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
        return if (isInterval) {
            chosen.ifEmpty { clips.map { it.key } }
        } else {
            listOf(chosen.firstOrNull() ?: clips.first().key)
        }
    }
}

@Serializable
sealed interface FilterNodeState {
    val id: String
    val name: String
    val active: Boolean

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
        // Prefer Reverb by default to match the 3D Spatial Reverb hero rack when available.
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
}

data class EffectiveMuteMap(
    val soundscapeMuted: Map<String, Boolean>,
    val sourceMuted: Map<String, Boolean>,
)

/**
 * Computes effective Mute & Solo states under either single-soundscape focus mode (Plan B default)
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
                            name = src.soundSetId,
                            type = "LoopingSource",
                        )
                    }
                },
                filters = sc.filters.map { f ->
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
