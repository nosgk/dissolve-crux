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
    fun bundledSoundPack_containsAll67VerifiedOggAssetsAndDefaultPreset() {
        val assetsDir = resolveAssetsDir()
        val catalogFile = File(assetsDir, "soundpack_default.json")
        assertTrue("Missing soundpack_default.json", catalogFile.isFile)

        val pack = catalogFile.inputStream().use { SoundPackCodec.decodeFromStream(it) }

        assertEquals("builtin-dissolve-v1", pack.packId)
        assertEquals(11, pack.soundSets.size)
        assertEquals(5, pack.soundSets.count { it.sourceType == SoundSourceType.INTERVAL })
        assertEquals(6, pack.soundSets.count { it.sourceType == SoundSourceType.LOOPING })
        assertEquals(67, pack.totalClipCount)
        assertEquals(7_144_840L, pack.totalAudioBytes)
        assertEquals(3, pack.defaultSoundscapes.size)

        pack.soundSets.forEach { set ->
            set.clips.forEach { clip ->
                val audioFile = File(assetsDir, clip.assetPath)
                assertTrue("Missing asset file: ${clip.assetPath}", audioFile.isFile)
                assertEquals(clip.sizeBytes, audioFile.length())
            }
        }
    }
}
