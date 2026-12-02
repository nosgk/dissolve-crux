package com.dissolvecrux.app.data

import android.content.Context
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream

/**
 * Decoupled sound pack domain model supporting bundled APK assets,
 * user-renamed/reorganized folders, and user-imported local audio materials.
 */
@Serializable
data class SoundPack(
    val packId: String,
    val packNameZh: String,
    val packNameEn: String,
    val version: String,
    val sourceOrigin: String,
    val soundSets: List<SoundSetDefinition>,
    val defaultSoundscapes: List<SoundscapePresetDto> = emptyList(),
) {
    val totalClipCount: Int
        get() = soundSets.sumOf { it.clips.size }

    val totalAudioBytes: Long
        get() = soundSets.sumOf { set -> set.clips.sumOf { it.sizeBytes } }
}

@Serializable
enum class SoundSourceType {
    @SerialName("IntervalSource")
    INTERVAL,

    @SerialName("LoopingSource")
    LOOPING,
}

@Serializable
data class SoundSetDefaults(
    val volume: Float = 1.0f,
    val pitch: Float? = null,
    val intervalMinSec: Float? = null,
    val intervalMaxSec: Float? = null,
    val pitchMin: Float? = null,
    val pitchMax: Float? = null,
    val panMin: Float? = null,
    val panMax: Float? = null,
)

/**
 * An individual audio material ("素材") — either bundled in APK assets or imported from device storage.
 */
@Serializable
data class AudioClipSpec(
    val key: String,
    val assetPath: String,
    val channels: Int,
    val sampleRateHz: Int,
    val durationSec: Double,
    val sizeBytes: Long,
    val titleEn: String = "",
    val titleZh: String = "",
    val groupTag: String = "",
    val localFilePath: String? = null,
    val isUserImported: Boolean = false,
) {
    fun displayTitle(isChinese: Boolean): String {
        val candidate = if (isChinese) titleZh else titleEn
        return candidate.ifBlank { titleEn.ifBlank { key.substringAfterLast('/') } }
    }
}

/**
 * A sound source folder ("音源文件夹") containing linked audio materials ("素材").
 */
@Serializable
data class SoundSetDefinition(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val sourceType: SoundSourceType,
    val defaults: SoundSetDefaults,
    val clips: List<AudioClipSpec>,
    val isUserCreated: Boolean = false,
    val customCategoryId: String? = null,
) {
    val totalDurationSec: Double
        get() = clips.sumOf { it.durationSec }
}

@Serializable
data class SoundSetRefDto(
    val name: String,
)

@Serializable
data class PresetSourceDto(
    val soundSet: SoundSetRefDto,
    val volume: Float = 1.0f,
    val pitch: kotlinx.serialization.json.JsonElement? = null,
    val interval: List<Float>? = null,
    val panning: List<Float>? = null,
    val kind: String = "source",
    val name: String,
    val type: String,
)

@Serializable
data class PresetFilterDto(
    val kind: String = "filter",
    val name: String,
    val type: String,
    val cutoff: Float? = null,
    val width: Float? = null,
    val time: Float? = null,
    val decay: Float? = null,
    val dry: Float? = null,
    val wet: Float? = null,
    val leftDelay: Float? = null,
    val rightDelay: Float? = null,
)

@Serializable
data class SoundscapePresetDto(
    val name: String,
    val nameZh: String? = null,
    val sources: List<PresetSourceDto> = emptyList(),
    val filters: List<PresetFilterDto> = emptyList(),
)

/**
 * Abstraction for loading offline sound packs from bundled assets or local storage.
 */
interface SoundPackRepository {
    fun loadDefaultPack(): SoundPack
}

object SoundPackCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decodeFromStream(input: InputStream): SoundPack {
        val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return json.decodeFromString(SoundPack.serializer(), raw)
    }
}

class BundledSoundPackRepository(
    private val context: Context,
) : SoundPackRepository {
    override fun loadDefaultPack(): SoundPack =
        context.assets.open("soundpack_default.json").use { SoundPackCodec.decodeFromStream(it) }
}
