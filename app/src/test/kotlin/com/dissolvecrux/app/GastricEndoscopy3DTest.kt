package com.dissolvecrux.app

import com.dissolvecrux.app.ui.gastric3d.GastricMeshBuilder
import com.dissolvecrux.app.ui.gastric3d.GastricShaders
import com.dissolvecrux.app.ui.gastric3d.GastricTextureLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class GastricEndoscopy3DTest {

    @Test
    fun closedGastricMesh_meetsHighSubdivisionAndWatertightInvariants() {
        assertTrue(GastricMeshBuilder.MUCOSA_RADIAL_SEGMENTS >= 160)
        assertTrue(GastricMeshBuilder.MUCOSA_AXIAL_SEGMENTS >= 320)

        val mesh = GastricMeshBuilder.buildClosedGastricCavityMesh()
        val expectedVerts = GastricMeshBuilder.MUCOSA_RADIAL_SEGMENTS * GastricMeshBuilder.MUCOSA_AXIAL_SEGMENTS + 1
        assertEquals(expectedVerts, mesh.vertexCount)
        assertEquals(3, mesh.floatsPerVertex)
        assertEquals(0, mesh.indexCount % 3)

        // Verify all open ring vertices lie strictly on the unit circle (cos^2 + sin^2 == 1)
        val poleIdx = expectedVerts - 1
        for (v in 0 until poleIdx) {
            val c = mesh.vertices[v * 3]
            val s = mesh.vertices[v * 3 + 1]
            val axialV = mesh.vertices[v * 3 + 2]
            assertEquals(1.0f, hypot(c, s), 1e-4f)
            assertTrue(axialV in 0.0f..1.0f)
        }
        // Distal closing pole sits at exact (0, 0, 1.0)
        assertEquals(0f, mesh.vertices[poleIdx * 3], 1e-6f)
        assertEquals(0f, mesh.vertices[poleIdx * 3 + 1], 1e-6f)
        assertEquals(1f, mesh.vertices[poleIdx * 3 + 2], 1e-6f)

        // Verify every triangle index is in bounds, non-degenerate, and seals the distal pole
        var poleFanCount = 0
        for (t in 0 until mesh.indexCount step 3) {
            val a = mesh.indices[t]
            val b = mesh.indices[t + 1]
            val c = mesh.indices[t + 2]
            assertTrue(a in 0 until expectedVerts)
            assertTrue(b in 0 until expectedVerts)
            assertTrue(c in 0 until expectedVerts)
            assertTrue("Degenerate triangle at $t", a != b && b != c && c != a)
            if (c == poleIdx) poleFanCount++
        }
        assertEquals(GastricMeshBuilder.MUCOSA_RADIAL_SEGMENTS, poleFanCount)
    }

    @Test
    fun dynamicFluidMesh_isHighSubdivisionWithDenseMeniscusEdges() {
        val mesh = GastricMeshBuilder.buildDynamicFluidMesh()
        val expectedCols = GastricMeshBuilder.FLUID_U_SEGMENTS + 1
        val expectedRows = GastricMeshBuilder.FLUID_V_SEGMENTS + 1
        assertEquals(expectedCols * expectedRows, mesh.vertexCount)
        assertEquals(GastricMeshBuilder.FLUID_U_SEGMENTS * GastricMeshBuilder.FLUID_V_SEGMENTS * 6, mesh.indexCount)

        // Spacing near outer wall meniscus (u -> -1) must be strictly finer than center spacing
        val edgeStep = abs(mesh.vertices[2] - mesh.vertices[0])
        val midCol = expectedCols / 2
        val midStep = abs(mesh.vertices[(midCol + 1) * 2] - mesh.vertices[midCol * 2])
        assertTrue("Expected meniscus edge step ($edgeStep) < center step ($midStep)", edgeStep < midStep)
    }

    @Test
    fun generatedPbrTextureAssets_existAndAreValidPngFiles() {
        val assetsRoot = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.exists() }
        assertTrue("Expected Android assets directory to exist", assetsRoot != null)

        val required = listOf(
            GastricTextureLoader.ASSET_ALBEDO,
            GastricTextureLoader.ASSET_NORMAL,
            GastricTextureLoader.ASSET_HEIGHT,
            GastricTextureLoader.ASSET_ROUGHNESS,
            GastricTextureLoader.ASSET_FOAM,
        )
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (rel in required) {
            val f = File(assetsRoot!!, rel)
            assertTrue("Missing generated PBR asset: ${f.path}", f.isFile && f.length() > 10_000L)
            val head = f.inputStream().use { inp -> ByteArray(8).also { inp.read(it) } }
            assertTrue("Invalid PNG signature in $rel", head.contentEquals(pngMagic))
        }
    }

    @Test
    fun glslShaders_enforceVersion300EsSafetyClampAndLowAmbient() {
        val allShaders = listOf(
            GastricShaders.MUCOSA_VERT,
            GastricShaders.MUCOSA_FRAG,
            GastricShaders.FLUID_VERT,
            GastricShaders.FLUID_FRAG,
            GastricShaders.POST_VERT,
            GastricShaders.BLOOM_EXTRACT_FRAG,
            GastricShaders.BLOOM_BLUR_FRAG,
            GastricShaders.LENS_COMPOSITE_FRAG,
        )
        for (s in allShaders) {
            assertTrue("Every shader must declare #version 300 es", s.startsWith("#version 300 es"))
        }
        assertTrue("Mucosa vertex shader must clamp max inward displacement to <= 20% local radius",
            GastricShaders.MUCOSA_VERT.contains("0.20 * localR"))
        assertTrue("Mucosa fragment shader must sample Triplanar mucosa_normal",
            GastricShaders.MUCOSA_FRAG.contains("sampleTriplanarNormal"))
        assertTrue("Fluid fragment shader must sample real foam_bubble texture",
            GastricShaders.FLUID_FRAG.contains("uFoamTex"))
    }
}
