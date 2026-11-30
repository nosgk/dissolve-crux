package com.dissolvecrux.app.service

import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.audio.WebPermalinkCodec
import com.dissolvecrux.app.data.SoundPack
import kotlinx.serialization.Serializable

@Serializable
data class SavedPreset(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean,
    val scene: MixerSceneState,
)

/**
 * Generates built-in offline presets from the loaded SoundPack, including exact parity
 * with the original Dissolve web default preset plus dedicated sleep presets.
 */
object BuiltInPresets {
    fun createAll(
        pack: SoundPack,
        defaultName: String,
        gentleName: String,
        deepName: String,
    ): List<SavedPreset> {
        val originalDefault = WebPermalinkCodec.fromSoundPackDefaults(pack)

        val gentleScene = MixerSceneState(
            masterVolume = 0.85f,
            multiLayerMixEnabled = false,
            selectedSoundscapeId = "gentle_sc0",
            soundscapes = listOf(
                SoundscapeState(
                    id = "gentle_sc0",
                    name = "轻柔呼吸",
                    sources = listOf(
                        SourceTrackState(
                            id = "gentle_breath",
                            soundSetId = "Breathing",
                            name = "Breathing",
                            isInterval = false,
                            volume = 0.55f,
                            pitch = 0.82f,
                        ),
                        SourceTrackState(
                            id = "gentle_heart",
                            soundSetId = "Heartbeat",
                            name = "Heartbeat",
                            isInterval = false,
                            volume = 0.80f,
                            pitch = 0.95f,
                        ),
                    ),
                    filters = listOf(
                        FilterNodeState.Lowpass(id = "gentle_lpf", cutoffHz = 900f),
                        FilterNodeState.Reverb(
                            id = "gentle_rev",
                            timeSec = 0.8f,
                            decayRate = 1.2f,
                            dryMix = 1.0f,
                            wetMix = 0.35f,
                        ),
                    ),
                ),
            ),
        )

        val deepScene = MixerSceneState(
            masterVolume = 0.85f,
            multiLayerMixEnabled = false,
            selectedSoundscapeId = "deep_sc0",
            soundscapes = listOf(
                SoundscapeState(
                    id = "deep_sc0",
                    name = "低频水声共鸣",
                    sources = listOf(
                        SourceTrackState(
                            id = "deep_rumble",
                            soundSetId = "Rumble",
                            name = "Rumble",
                            isInterval = false,
                            volume = 0.85f,
                            pitch = 0.78f,
                        ),
                        SourceTrackState(
                            id = "deep_burble",
                            soundSetId = "Burbling",
                            name = "Burbling",
                            isInterval = false,
                            volume = 0.75f,
                            pitch = 0.62f,
                        ),
                        SourceTrackState(
                            id = "deep_gurgles",
                            soundSetId = "Gurgles",
                            name = "Gurgles",
                            isInterval = true,
                            volume = 0.70f,
                            intervalMinSec = 3.5f,
                            intervalMaxSec = 9.0f,
                            pitchMin = 0.55f,
                            pitchMax = 0.85f,
                            panMin = -0.6f,
                            panMax = 0.6f,
                        ),
                    ),
                    filters = listOf(
                        FilterNodeState.Lowpass(id = "deep_lpf", cutoffHz = 1200f),
                        FilterNodeState.Delay(id = "deep_dly", leftDelayMs = 2.0f, rightDelayMs = 18.0f),
                        FilterNodeState.Reverb(
                            id = "deep_rev",
                            timeSec = 1.1f,
                            decayRate = 1.1f,
                            dryMix = 1.0f,
                            wetMix = 0.42f,
                        ),
                    ),
                ),
            ),
        )

        return listOf(
            SavedPreset(id = "builtin_default", name = defaultName, isBuiltIn = true, scene = originalDefault),
            SavedPreset(id = "builtin_gentle", name = gentleName, isBuiltIn = true, scene = gentleScene),
            SavedPreset(id = "builtin_deep", name = deepName, isBuiltIn = true, scene = deepScene),
        )
    }
}
