package com.dissolvecrux.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.WebPermalinkCodec
import com.dissolvecrux.app.service.SavedPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.dissolveDataStore: DataStore<Preferences> by preferencesDataStore(name = "dissolve_prefs")

enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class StudioOrientationMode(val code: String) {
    AUTO("auto"),
    LANDSCAPE_CONSOLE("landscape"),
    PORTRAIT_DECK("portrait");

    companion object {
        fun fromCode(code: String?): StudioOrientationMode =
            entries.firstOrNull { it.code == code } ?: AUTO
    }
}

/**
 * Real gastroscopy anatomical inspection stations along the living gastric cavity:
 * 贲门 (Cardia) → 胃底 (Fundus) → 胃体 (Body) → 胃角 (Angle) → 胃窦 (Antrum) → 幽门 (Pylorus).
 */
enum class EndoscopyVisualizerMode(
    val code: String,
    val stationIndex: Int,
) {
    CARDIA("cardia", 0),
    FUNDUS("fundus", 1),
    BODY("body", 2),
    ANGLE("angle", 3),
    ANTRUM("antrum", 4),
    PYLORUS("pylorus", 5);

    fun nextStation(): EndoscopyVisualizerMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromCode(code: String?): EndoscopyVisualizerMode = when (code) {
            "cardia" -> CARDIA
            "fundus", "gastric_fluid" -> FUNDUS
            "body", "stomach_chamber", "endoscopy_scan", "probe_view", "tri_view" -> BODY
            "angle" -> ANGLE
            "antrum" -> ANTRUM
            "pylorus" -> PYLORUS
            else -> BODY
        }
    }
}

@Serializable
data class UserPreferencesSnapshot(
    val userPresets: List<SavedPreset> = emptyList(),
    val activePresetId: String? = null,
    val lastWorkspaceScene: MixerSceneState? = null,
    val oledPureBlack: Boolean = false,
    val languageCode: String = AppLanguage.SYSTEM.code,
    val lastCustomSleepMinutes: Int = 20,
    val favoriteSoundSetIds: Set<String> = emptySet(),
    val stereoBalanceLocked: Boolean = true,
    val leftTrimDb: Float = 0f,
    val rightTrimDb: Float = 0f,
    val orientationModeCode: String = StudioOrientationMode.AUTO.code,
    val userLibrary: UserLibraryState = UserLibraryState(),
    val randomizerConfig: RandomizerConfig = RandomizerConfig(),
    val randomAlgorithmCode: String = RandomAlgorithmMode.REDUCE_REPEAT.code,
    val nativePitchEnabled: Boolean = false,
    val endoscopyViewModeCode: String = EndoscopyVisualizerMode.BODY.code,
    val lightweightMode: Boolean = false,
)

@Serializable
data class PresetExportEnvelope(
    val format: String = "dissolve-crux-preset",
    val version: Int = 2,
    val name: String,
    val scene: MixerSceneState,
)

/**
 * Pure JSON/Base64 codec for importing and exporting Dissolve presets across native & web formats.
 */
object PresetShareCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun exportJson(name: String, scene: MixerSceneState): String =
        json.encodeToString(PresetExportEnvelope(name = name, scene = scene))

    fun exportWebLink(scene: MixerSceneState): String =
        "https://dissolve.crux.sexy/${WebPermalinkCodec.encodeWebHash(scene)}"

    fun importPreset(rawInput: String, pack: SoundPack, fallbackName: String): SavedPreset {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "Empty preset input" }

        // 1. Native envelope JSON
        if (trimmed.startsWith("{")) {
            runCatching {
                val env = json.decodeFromString(PresetExportEnvelope.serializer(), trimmed)
                if (env.scene.soundscapes.isNotEmpty()) {
                    return SavedPreset(
                        id = "user_${UUID.randomUUID()}",
                        name = env.name.ifBlank { fallbackName },
                        isBuiltIn = false,
                        scene = env.scene,
                    )
                }
            }
            // 2. Direct MixerSceneState JSON
            val scene = json.decodeFromString(MixerSceneState.serializer(), trimmed)
            require(scene.soundscapes.isNotEmpty()) { "No soundscapes in JSON" }
            return SavedPreset(
                id = "user_${UUID.randomUUID()}",
                name = fallbackName,
                isBuiltIn = false,
                scene = scene,
            )
        }

        // 3. Raw web preset JSON array ([{name, sources, filters}])
        if (trimmed.startsWith("[")) {
            val dtos = json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(SoundscapePresetDto.serializer()),
                trimmed,
            )
            val scene = WebPermalinkCodec.fromDtos(dtos, pack)
            return SavedPreset(
                id = "user_${UUID.randomUUID()}",
                name = fallbackName,
                isBuiltIn = false,
                scene = scene,
            )
        }

        // 4. Web permalink URL or #Base64 hash
        val scene = WebPermalinkCodec.decodeWebHash(trimmed, pack)
        return SavedPreset(
            id = "user_${UUID.randomUUID()}",
            name = fallbackName,
            isBuiltIn = false,
            scene = scene,
        )
    }
}

class PresetRepository(private val context: Context) {
    private object Keys {
        val USER_PRESETS_JSON = stringPreferencesKey("user_presets_json")
        val LAST_SCENE_JSON = stringPreferencesKey("last_scene_json")
        val ACTIVE_PRESET_ID = stringPreferencesKey("active_preset_id")
        val OLED_PURE_BLACK = booleanPreferencesKey("oled_pure_black")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val CUSTOM_SLEEP_MIN = intPreferencesKey("custom_sleep_min")
        val FAVORITE_SOUND_SETS = stringSetPreferencesKey("favorite_sound_sets")
        val STEREO_BALANCE_LOCKED = booleanPreferencesKey("stereo_balance_locked")
        val LEFT_TRIM_DB = floatPreferencesKey("left_trim_db")
        val RIGHT_TRIM_DB = floatPreferencesKey("right_trim_db")
        val ORIENTATION_MODE = stringPreferencesKey("orientation_mode")
        val USER_LIBRARY_JSON = stringPreferencesKey("user_library_json")
        val RANDOMIZER_CONFIG_JSON = stringPreferencesKey("randomizer_config_json")
        val RANDOM_ALGORITHM_CODE = stringPreferencesKey("random_algorithm_code")
        val NATIVE_PITCH_ENABLED = booleanPreferencesKey("native_pitch_enabled")
        val ENDOSCOPY_VIEW_MODE = stringPreferencesKey("endoscopy_view_mode")
        val LIGHTWEIGHT_MODE = booleanPreferencesKey("lightweight_mode")
    }

    val snapshotFlow: Flow<UserPreferencesSnapshot> = context.dissolveDataStore.data.map { prefs ->
        val userPresets = prefs[Keys.USER_PRESETS_JSON]?.let { raw ->
            runCatching {
                PresetShareCodec.json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(SavedPreset.serializer()),
                    raw,
                )
            }.getOrDefault(emptyList())
        } ?: emptyList()

        val lastScene = prefs[Keys.LAST_SCENE_JSON]?.let { raw ->
            runCatching {
                PresetShareCodec.json.decodeFromString(MixerSceneState.serializer(), raw)
            }.getOrNull()
        }

        val userLibrary = prefs[Keys.USER_LIBRARY_JSON]?.let { raw ->
            runCatching {
                PresetShareCodec.json.decodeFromString(UserLibraryState.serializer(), raw)
            }.getOrDefault(UserLibraryState())
        } ?: UserLibraryState()

        val randomizerConfig = prefs[Keys.RANDOMIZER_CONFIG_JSON]?.let { raw ->
            runCatching {
                PresetShareCodec.json.decodeFromString(RandomizerConfig.serializer(), raw)
            }.getOrDefault(RandomizerConfig())
        } ?: RandomizerConfig()

        val rawL = prefs[Keys.LEFT_TRIM_DB] ?: 0f
        val rawR = prefs[Keys.RIGHT_TRIM_DB] ?: 0f

        UserPreferencesSnapshot(
            userPresets = userPresets,
            activePresetId = prefs[Keys.ACTIVE_PRESET_ID],
            lastWorkspaceScene = lastScene,
            oledPureBlack = prefs[Keys.OLED_PURE_BLACK] ?: false,
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: AppLanguage.SYSTEM.code,
            lastCustomSleepMinutes = prefs[Keys.CUSTOM_SLEEP_MIN] ?: 20,
            favoriteSoundSetIds = prefs[Keys.FAVORITE_SOUND_SETS] ?: emptySet(),
            stereoBalanceLocked = prefs[Keys.STEREO_BALANCE_LOCKED] ?: true,
            leftTrimDb = if (rawL.isFinite()) rawL else 0f,
            rightTrimDb = if (rawR.isFinite()) rawR else 0f,
            orientationModeCode = prefs[Keys.ORIENTATION_MODE] ?: StudioOrientationMode.AUTO.code,
            userLibrary = userLibrary,
            randomizerConfig = randomizerConfig,
            randomAlgorithmCode = prefs[Keys.RANDOM_ALGORITHM_CODE] ?: RandomAlgorithmMode.REDUCE_REPEAT.code,
            nativePitchEnabled = prefs[Keys.NATIVE_PITCH_ENABLED] ?: false,
            endoscopyViewModeCode = prefs[Keys.ENDOSCOPY_VIEW_MODE] ?: EndoscopyVisualizerMode.BODY.code,
            lightweightMode = prefs[Keys.LIGHTWEIGHT_MODE] ?: false,
        )
    }

    suspend fun loadSnapshot(): UserPreferencesSnapshot = snapshotFlow.first()

    suspend fun saveWorkspace(scene: MixerSceneState, activePresetId: String?) {
        val encoded = PresetShareCodec.json.encodeToString(MixerSceneState.serializer(), scene)
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.LAST_SCENE_JSON] = encoded
            if (activePresetId != null) {
                prefs[Keys.ACTIVE_PRESET_ID] = activePresetId
            } else {
                prefs.remove(Keys.ACTIVE_PRESET_ID)
            }
        }
    }

    suspend fun saveUserPresets(presets: List<SavedPreset>) {
        val encoded = PresetShareCodec.json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(SavedPreset.serializer()),
            presets,
        )
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.USER_PRESETS_JSON] = encoded
        }
    }

    suspend fun setOledPureBlack(enabled: Boolean) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.OLED_PURE_BLACK] = enabled
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.LANGUAGE_CODE] = language.code
        }
    }

    suspend fun setCustomSleepMinutes(minutes: Int) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_SLEEP_MIN] = minutes.coerceIn(1, 480)
        }
    }

    suspend fun setFavoriteSoundSets(ids: Set<String>) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.FAVORITE_SOUND_SETS] = ids
        }
    }

    suspend fun setStereoBalance(locked: Boolean, leftDb: Float, rightDb: Float) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.STEREO_BALANCE_LOCKED] = locked
            prefs[Keys.LEFT_TRIM_DB] = if (leftDb.isFinite()) leftDb else 0f
            prefs[Keys.RIGHT_TRIM_DB] = if (rightDb.isFinite()) rightDb else 0f
        }
    }

    suspend fun setOrientationMode(mode: StudioOrientationMode) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.ORIENTATION_MODE] = mode.code
        }
    }

    suspend fun saveUserLibrary(library: UserLibraryState) {
        val encoded = PresetShareCodec.json.encodeToString(UserLibraryState.serializer(), library)
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.USER_LIBRARY_JSON] = encoded
        }
    }

    suspend fun saveRandomizerConfig(config: RandomizerConfig) {
        val encoded = PresetShareCodec.json.encodeToString(RandomizerConfig.serializer(), config)
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.RANDOMIZER_CONFIG_JSON] = encoded
        }
    }

    suspend fun setRandomAlgorithm(mode: RandomAlgorithmMode) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.RANDOM_ALGORITHM_CODE] = mode.code
        }
    }

    suspend fun setNativePitchEnabled(enabled: Boolean) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.NATIVE_PITCH_ENABLED] = enabled
        }
    }

    suspend fun setEndoscopyViewMode(mode: EndoscopyVisualizerMode) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.ENDOSCOPY_VIEW_MODE] = mode.code
        }
    }

    suspend fun setLightweightMode(enabled: Boolean) {
        context.dissolveDataStore.edit { prefs ->
            prefs[Keys.LIGHTWEIGHT_MODE] = enabled
        }
    }
}
