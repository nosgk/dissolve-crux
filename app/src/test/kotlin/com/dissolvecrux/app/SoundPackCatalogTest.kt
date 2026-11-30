package com.dissolvecrux.app

import com.dissolvecrux.app.data.SoundPackCodec
import com.dissolvecrux.app.data.SoundSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundPackCatalogTest {
    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app assets directory from ${File(".").absolutePath}")
    }

    @Test
    fun bundledSoundPack_containsAll1485VerifiedOggAssetsAndDefaultPreset() {
        val assetsDir = resolveAssetsDir()
        val catalogFile = File(assetsDir, "soundpack_default.json")
        assertTrue("Missing soundpack_default.json", catalogFile.isFile)

        val pack = catalogFile.inputStream().use { SoundPackCodec.decodeFromStream(it) }

        assertEquals("builtin-dissolve-v1", pack.packId)
        assertEquals("1.2.0", pack.version)
        assertEquals(35, pack.soundSets.size)
        assertEquals(25, pack.soundSets.count { it.sourceType == SoundSourceType.INTERVAL })
        assertEquals(10, pack.soundSets.count { it.sourceType == SoundSourceType.LOOPING })
        assertEquals(1485, pack.totalClipCount)
        assertEquals(69_230_179L, pack.totalAudioBytes)
        assertEquals(3, pack.defaultSoundscapes.size)
        assertEquals(25, pack.soundSets.first { it.id == "VSP_Burps_Rapax_2026" }.clips.size)

        pack.soundSets.forEach { set ->
            assertTrue("Empty clips in ${set.id}", set.clips.isNotEmpty())
            set.clips.forEach { clip ->
                val audioFile = File(assetsDir, clip.assetPath)
                assertTrue("Missing asset file: ${clip.assetPath}", audioFile.isFile)
                assertEquals(clip.sizeBytes, audioFile.length())
                assertTrue("Blank titleEn in ${clip.key}", clip.displayTitle(false).isNotBlank())
                assertTrue("Blank titleZh in ${clip.key}", clip.displayTitle(true).isNotBlank())
            }
        }
    }
}
