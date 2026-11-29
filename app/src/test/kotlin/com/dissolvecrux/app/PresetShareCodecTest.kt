package com.dissolvecrux.app

import com.dissolvecrux.app.audio.WebPermalinkCodec
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.SoundPackCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PresetShareCodecTest {
    private fun loadPack() = listOf(
        File("src/main/assets/soundpack_default.json"),
        File("app/src/main/assets/soundpack_default.json"),
    ).first { it.isFile }.inputStream().use { SoundPackCodec.decodeFromStream(it) }

    @Test
    fun jsonEnvelope_roundTripsPresetNameAndScene() {
        val pack = loadPack()
        val scene = WebPermalinkCodec.fromSoundPackDefaults(pack)
        val exported = PresetShareCodec.exportJson("Night Deep", scene)

        val imported = PresetShareCodec.importPreset(exported, pack, "Fallback")
        assertEquals("Night Deep", imported.name)
        assertFalse(imported.isBuiltIn)
        assertEquals(scene.soundscapes.size, imported.scene.soundscapes.size)
        assertEquals(
            scene.soundscapes[0].sources[0].soundSetId,
            imported.scene.soundscapes[0].sources[0].soundSetId,
        )
    }

    @Test
    fun directSceneJson_importsWithFallbackName() {
        val pack = loadPack()
        val scene = WebPermalinkCodec.fromSoundPackDefaults(pack)
        val rawSceneJson = PresetShareCodec.json.encodeToString(
            com.dissolvecrux.app.audio.MixerSceneState.serializer(),
            scene,
        )

        val imported = PresetShareCodec.importPreset(rawSceneJson, pack, "Direct Scene")
        assertEquals("Direct Scene", imported.name)
        assertEquals(scene.soundscapes.size, imported.scene.soundscapes.size)
    }

    @Test
    fun webPermalinkAndHash_importRoundTripsScene() {
        val pack = loadPack()
        val scene = WebPermalinkCodec.fromSoundPackDefaults(pack)
        val fullUrl = PresetShareCodec.exportWebLink(scene)
        assertTrue(fullUrl.startsWith("https://dissolve.crux.sexy/#"))

        val importedFromUrl = PresetShareCodec.importPreset(fullUrl, pack, "Web Link")
        assertEquals("Web Link", importedFromUrl.name)
        assertEquals(scene.soundscapes.size, importedFromUrl.scene.soundscapes.size)

        val hashOnly = fullUrl.substringAfter("dissolve.crux.sexy/")
        val importedFromHash = PresetShareCodec.importPreset(hashOnly, pack, "Hash Only")
        assertEquals(scene.soundscapes[1].filters.size, importedFromHash.scene.soundscapes[1].filters.size)
    }

    @Test
    fun invalidOrBlankInput_throwsException() {
        val pack = loadPack()
        assertThrows(IllegalArgumentException::class.java) {
            PresetShareCodec.importPreset("   ", pack, "Empty")
        }
        assertThrows(Exception::class.java) {
            PresetShareCodec.importPreset("not-valid-json-or-base64!!!", pack, "Bad")
        }
    }

    @Test
    fun appLanguage_fromCode_mapsKnownValuesAndDefaultsToSystem() {
        assertEquals(AppLanguage.ZH, AppLanguage.fromCode("zh"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode("system"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode("fr"))
    }
}
