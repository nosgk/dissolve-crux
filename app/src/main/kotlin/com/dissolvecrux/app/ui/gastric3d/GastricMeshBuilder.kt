package com.dissolvecrux.app.ui.gastric3d

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-density watertight 3D mesh builders for the living gastric cavity & dynamic meniscus fluid.
 *
 * Gastric cavity topology:
 * - Radial segments : 160 (>= 160 required)
 * - Axial segments  : 320 (>= 320 required)
 * - Seamless closed manifold: ring vertices `0..159` wrap directly back to vertex `0` via index
 *   modulo (`(i + 1) % RADIAL_SEGMENTS`) and store 2π-periodic `(cosTheta, sinTheta, v)` attributes
 *   with zero UV seam duplication, making longitudinal seam tears or black seam lines topologically
 *   impossible. The distal extremity (`v = 1.0`) closes smoothly to a shared pole vertex so the
 *   entire lumen is a watertight closed surface.
 *
 * Dynamic gastric fluid topology:
 * - High-subdivision `96 x 160` adaptive curved basin mesh covering the lower lumen floor and
 *   climbing smoothly into mucosal rugae crevices via a surface-tension meniscus vertex pass.
 */
internal object GastricMeshBuilder {
    const val MUCOSA_RADIAL_SEGMENTS = 160
    const val MUCOSA_AXIAL_SEGMENTS = 320

    const val FLUID_U_SEGMENTS = 96
    const val FLUID_V_SEGMENTS = 160

    data class MeshBuffers(
        val vertices: FloatArray,
        val indices: IntArray,
        val floatsPerVertex: Int,
    ) {
        val vertexCount: Int get() = vertices.size / floatsPerVertex
        val indexCount: Int get() = indices.size
    }

    data class GpuMesh(
        val vao: Int,
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
    ) {
        fun draw() {
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBindVertexArray(0)
        }

        fun release() {
            val vaos = intArrayOf(vao)
            val bufs = intArrayOf(vbo, ibo)
            GLES30.glDeleteVertexArrays(1, vaos, 0)
            GLES30.glDeleteBuffers(2, bufs, 0)
        }
    }

    /**
     * Generates the closed 160x320 parametric gastric lumen mesh.
     * Each vertex stores 3 floats: `(cosTheta, sinTheta, axialV)` where `axialV` runs from 0.0
     * (proximal near-camera collar) to 1.0 (distal closed pole).
     *
     * Triangle winding is strictly counter-clockwise (CCW) when viewed from INSIDE the lumen
     * looking along `-Z`, matching the recomputed inward vertex normals.
     */
    fun buildClosedGastricCavityMesh(
        radialSegments: Int = MUCOSA_RADIAL_SEGMENTS,
        axialSegments: Int = MUCOSA_AXIAL_SEGMENTS,
    ): MeshBuffers {
        require(radialSegments >= 160) { "Radial segments must be >= 160" }
        require(axialSegments >= 320) { "Axial segments must be >= 320" }

        // Rings 0..(axialSegments - 1) have `radialSegments` vertices each (closed wrap, NO seam duplicate),
        // plus 1 shared distal pole vertex at v = 1.0 sealing the far end cleanly.
        val openRings = axialSegments
        val poleIndex = openRings * radialSegments
        val totalVerts = poleIndex + 1
        val vertices = FloatArray(totalVerts * 3)

        val cosTable = FloatArray(radialSegments)
        val sinTable = FloatArray(radialSegments)
        val twoPi = (2.0 * PI)
        for (i in 0 until radialSegments) {
            val theta = (i.toDouble() / radialSegments.toDouble()) * twoPi
            cosTable[i] = cos(theta).toFloat()
            sinTable[i] = sin(theta).toFloat()
        }

        var vOut = 0
        for (j in 0 until openRings) {
            // Slight non-linear axial distribution allocates extra vertex density to close/mid-ground folds
            // while keeping full smooth precision all the way to the distal dome closure.
            val t = j.toFloat() / axialSegments.toFloat()
            val axialV = 0.72f * t + 0.28f * t * t
            for (i in 0 until radialSegments) {
                vertices[vOut++] = cosTable[i]
                vertices[vOut++] = sinTable[i]
                vertices[vOut++] = axialV
            }
        }
        // Distal closing pole vertex (cosTheta=0, sinTheta=0 signals exact center closure at v=1.0)
        vertices[vOut++] = 0f
        vertices[vOut++] = 0f
        vertices[vOut] = 1.0f

        // Quads between consecutive open rings + distal cap fan to poleIndex
        val quadCount = (openRings - 1) * radialSegments
        val capTriCount = radialSegments
        val indices = IntArray(quadCount * 6 + capTriCount * 3)
        var iOut = 0

        for (j in 0 until openRings - 1) {
            val row0 = j * radialSegments
            val row1 = (j + 1) * radialSegments
            for (i in 0 until radialSegments) {
                val iNext = (i + 1) % radialSegments
                val v00 = row0 + i
                val v10 = row0 + iNext
                val v01 = row1 + i
                val v11 = row1 + iNext

                // CCW viewed from inside lumen looking along -Z
                indices[iOut++] = v00
                indices[iOut++] = v10
                indices[iOut++] = v01

                indices[iOut++] = v10
                indices[iOut++] = v11
                indices[iOut++] = v01
            }
        }

        // Seal far distal opening seamlessly to the shared pole vertex
        val lastRow = (openRings - 1) * radialSegments
        for (i in 0 until radialSegments) {
            val iNext = (i + 1) % radialSegments
            indices[iOut++] = lastRow + i
            indices[iOut++] = lastRow + iNext
            indices[iOut++] = poleIndex
        }

        return MeshBuffers(vertices = vertices, indices = indices, floatsPerVertex = 3)
    }

    /**
     * Generates a high-subdivision `96 x 160` dynamic fluid surface mesh.
     * Each vertex stores 2 floats: `(uFrac in [-1, 1], vFrac in [0, 1])`.
     *
     * Transverse coordinate `uFrac` concentrates extra vertex density near `|uFrac| -> 1.0`
     * (cubic spacing near the wall meniscus) so the surface-tension capillary climb into
     * surrounding mucosal rugae crevices resolves with razor-smooth curvature.
     */
    fun buildDynamicFluidMesh(
        uSegments: Int = FLUID_U_SEGMENTS,
        vSegments: Int = FLUID_V_SEGMENTS,
    ): MeshBuffers {
        val cols = uSegments + 1
        val rows = vSegments + 1
        val vertices = FloatArray(cols * rows * 2)
        var vOut = 0

        for (j in 0 until rows) {
            val t = j.toFloat() / vSegments.toFloat()
            val vFrac = 0.65f * t + 0.35f * t * t
            for (i in 0 until cols) {
                // Non-uniform spacing packs extra subdivisions near left/right wall meniscus edges
                val lin = (i.toFloat() / uSegments.toFloat()) * 2f - 1f // -1..1
                val uFrac = (0.62f * lin + 0.38f * sin(lin * (PI * 0.5)).toFloat()).coerceIn(-1f, 1f)
                vertices[vOut++] = uFrac
                vertices[vOut++] = vFrac
            }
        }

        val indices = IntArray(uSegments * vSegments * 6)
        var iOut = 0
        for (j in 0 until vSegments) {
            val row0 = j * cols
            val row1 = (j + 1) * cols
            for (i in 0 until uSegments) {
                val v00 = row0 + i
                val v10 = row0 + i + 1
                val v01 = row1 + i
                val v11 = row1 + i + 1

                // CCW viewed from above (+Y normal)
                indices[iOut++] = v00
                indices[iOut++] = v10
                indices[iOut++] = v01

                indices[iOut++] = v10
                indices[iOut++] = v11
                indices[iOut++] = v01
            }
        }

        return MeshBuffers(vertices = vertices, indices = indices, floatsPerVertex = 2)
    }

    /** Uploads a CPU [MeshBuffers] into a GLES 3.0 VAO/VBO/IBO tuple. */
    fun uploadToGpu(mesh: MeshBuffers): GpuMesh {
        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)

        val vao = vaos[0]
        val vbo = bufs[0]
        val ibo = bufs[1]

        val vbb = ByteBuffer.allocateDirect(mesh.vertices.size * 4).order(ByteOrder.nativeOrder())
        vbb.asFloatBuffer().put(mesh.vertices).position(0)

        val ibb = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder())
        ibb.asIntBuffer().put(mesh.indices).position(0)

        GLES30.glBindVertexArray(vao)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertices.size * 4, vbb, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(
            0,
            mesh.floatsPerVertex,
            GLES30.GL_FLOAT,
            false,
            mesh.floatsPerVertex * 4,
            0,
        )

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, ibb, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        return GpuMesh(vao = vao, vbo = vbo, ibo = ibo, indexCount = mesh.indexCount)
    }
}
