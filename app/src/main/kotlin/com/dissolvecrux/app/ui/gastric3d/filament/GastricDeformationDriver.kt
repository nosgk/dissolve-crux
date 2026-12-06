package com.dissolvecrux.app.ui.gastric3d.filament

import android.util.Log
import com.dissolvecrux.app.ui.gastric3d.GastricDeformationFrame
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import com.google.android.filament.gltfio.Animator
import kotlin.math.cos
import kotlin.math.sin

/**
 * Drives the 3-Tier runtime deformation pipeline on `SM_Stomach_Lumen_Runtime.glb` with zero
 * per-frame heap allocations:
 * - **Tier 1 (GPU Skinning)**: resolves all 28 `DEF_*` joint entities by exact name, captures rest
 *   local matrices, applies physiological radial/flex drives (keeping `DEF_Fundus_Base` &
 *   `DEF_Fundus_Dome` strictly free of peristalsis), and commits via `Animator.updateBoneMatrices()`.
 * - **Tier 2 (GPU Morph Targets)**: resolves all 11 `SK_*` Shape Key indices by exact name and
 *   uploads `<= 6` active morph weights per frame (including 9-pleat `SK_Pylorus_Closed_Stellate`).
 * - **Tier 3 (Vertex/Fragment Uniforms)**: pushes the 5 `FLOAT4` uniform packs onto `mucosaMatInst`.
 */
class GastricDeformationDriver(
    private val scene: GastricFilamentScene,
) {
    private class BoundBone(
        val name: String,
        val entity: Int,
        val restLocalMatrix: FloatArray,
        val isFundus: Boolean,
        val isAngulus: Boolean,
    )

    private class BoundMorphTargetMesh(
        val entity: Int,
        val totalMorphCount: Int,
        val canonicalToGlbIndex: IntArray,
        val weightBuffer: FloatArray,
    )

    private val boundBones: List<BoundBone>
    private val boundMorphMeshes: List<BoundMorphTargetMesh>
    private val animator: Animator?

    // Pre-allocated 4x4 matrix scratch buffers (zero per-frame heap allocations)
    private val deltaMatrix = FloatArray(16)
    private val composedMatrix = FloatArray(16)

    val resolvedBoneCount: Int get() = boundBones.size
    val resolvedMorphKeyCount: Int

    init {
        val asset = scene.lumenAsset
        val instance = asset?.instance
        animator = instance?.animator

        if (asset == null || instance == null) {
            boundBones = emptyList()
            boundMorphMeshes = emptyList()
            resolvedMorphKeyCount = 0
        } else {
            val tm = scene.session.engine.transformManager
            val rm = scene.session.engine.renderableManager

            // Build name -> joint entity map from skin joints + asset node names (zero hardcoded indices)
            val jointEntityByName = HashMap<String, Int>(40)
            val skinCount = instance.skinCount
            for (skinIdx in 0 until skinCount) {
                val joints = instance.getJointsAt(skinIdx)
                for (jointEntity in joints) {
                    val jName = asset.getName(jointEntity)
                    if (!jName.isNullOrEmpty()) {
                        jointEntityByName[jName] = jointEntity
                    }
                }
            }

            val bones = ArrayList<BoundBone>(GastricAnatomyContract.BONE_COUNT)
            for (boneName in scene.contract.boneNames) {
                val entity = jointEntityByName[boneName]
                    ?: asset.getFirstEntityByName(boneName).takeIf { it != 0 }
                    ?: continue
                val tmi = tm.getInstance(entity)
                if (tmi == 0) continue
                val rest = FloatArray(16)
                tm.getTransform(tmi, rest)
                bones.add(
                    BoundBone(
                        name = boneName,
                        entity = entity,
                        restLocalMatrix = rest,
                        isFundus = boneName == "DEF_Fundus_Base" || boneName == "DEF_Fundus_Dome",
                        isAngulus = boneName == "DEF_Angulus",
                    ),
                )
            }
            boundBones = bones

            // Resolve all 11 SK_* morph targets strictly by name on each morphed renderable
            val morphMeshes = ArrayList<BoundMorphTargetMesh>(2)
            var matchedKeys = 0
            val canonicalNames = scene.contract.shapeKeyNames
            for (entity in asset.renderableEntities) {
                val ri = rm.getInstance(entity)
                if (ri == 0) continue
                val morphCount = rm.getMorphTargetCount(ri)
                if (morphCount <= 0) continue
                val glbNames = asset.getMorphTargetNames(entity) ?: emptyArray()
                val mapping = IntArray(canonicalNames.size) { -1 }
                for (cIdx in canonicalNames.indices) {
                    val targetName = canonicalNames[cIdx]
                    val found = glbNames.indexOfFirst { it == targetName }
                    if (found in 0 until morphCount) {
                        mapping[cIdx] = found
                        matchedKeys++
                    }
                }
                morphMeshes.add(
                    BoundMorphTargetMesh(
                        entity = entity,
                        totalMorphCount = morphCount,
                        canonicalToGlbIndex = mapping,
                        weightBuffer = FloatArray(morphCount),
                    ),
                )
            }
            boundMorphMeshes = morphMeshes
            resolvedMorphKeyCount = matchedKeys

            Log.i(
                TAG,
                "Resolved ${boundBones.size}/${scene.contract.boneNames.size} DEF_* bones and " +
                    "$resolvedMorphKeyCount/${canonicalNames.size} SK_* morph keys on SM_Stomach_Lumen_Runtime",
            )
        }
    }

    /** Applies Tier-1 skeletal transforms, Tier-2 morph weights, and Tier-3 shader uniforms for one frame. */
    fun applyFrame(frame: GastricDeformationFrame) {
        applyTier1Bones(frame)
        applyTier2MorphTargets(frame)
        applyTier3MucosaUniforms(frame)
    }

    private fun applyTier1Bones(frame: GastricDeformationFrame) {
        if (boundBones.isEmpty()) return
        val tm = scene.session.engine.transformManager
        val drives = frame.boneDrives

        tm.openLocalTransformTransaction()
        try {
            for (i in boundBones.indices) {
                val bone = boundBones[i]
                val tmi = tm.getInstance(bone.entity)
                if (tmi == 0) continue

                val radialScale = drives.radialScaleForBone(bone.name)
                val pitchRad = when {
                    // Hard physiological invariant: Fundus receives ONLY relaxation + breathing sway (0 peristalsis)
                    bone.isFundus -> if (bone.name == "DEF_Fundus_Dome") drives.fundusBreathPitchRad else drives.fundusBreathPitchRad * 0.55f
                    bone.isAngulus -> drives.angulusFlexRad
                    else -> 0f
                }

                // Blender bone local axis Y is longitudinal; X/Z are radial cross-section axes
                val axialScale = if (bone.isFundus) radialScale else 1.0f
                buildLocalScalePitchMatrix(
                    sx = radialScale,
                    sy = axialScale,
                    sz = radialScale,
                    pitchXRad = pitchRad,
                    out = deltaMatrix,
                )
                multiplyMat4ColMajor(bone.restLocalMatrix, deltaMatrix, composedMatrix)
                tm.setTransform(tmi, composedMatrix)
            }
        } finally {
            tm.commitLocalTransformTransaction()
        }

        // Propagate updated joint transforms into Filament GPU skinning bone matrices
        animator?.updateBoneMatrices()
    }

    private fun applyTier2MorphTargets(frame: GastricDeformationFrame) {
        if (boundMorphMeshes.isEmpty()) return
        val rm = scene.session.engine.renderableManager
        val weights = frame.shapeKeyWeights

        for (m in boundMorphMeshes.indices) {
            val mesh = boundMorphMeshes[m]
            val ri = rm.getInstance(mesh.entity)
            if (ri == 0) continue

            val buf = mesh.weightBuffer
            buf.fill(0f)
            val map = mesh.canonicalToGlbIndex
            val count = minOf(map.size, weights.size)
            for (cIdx in 0 until count) {
                val glbIdx = map[cIdx]
                if (glbIdx in buf.indices) {
                    buf[glbIdx] = weights[cIdx]
                }
            }
            rm.setMorphWeights(ri, buf, 0)
        }
    }

    private fun applyTier3MucosaUniforms(frame: GastricDeformationFrame) {
        val u = frame.uniforms
        val mat = scene.mucosaMatInst
        mat.setParameter("timeAudio", u.timeAudio[0], u.timeAudio[1], u.timeAudio[2], u.timeAudio[3])
        mat.setParameter(
            "peristalsisParams",
            u.peristalsisParams[0],
            u.peristalsisParams[1],
            u.peristalsisParams[2],
            u.peristalsisParams[3],
        )
        mat.setParameter(
            "sphincterParams",
            u.sphincterParams[0],
            u.sphincterParams[1],
            u.sphincterParams[2],
            u.sphincterParams[3],
        )
        mat.setParameter("fluidChem", u.fluidChem[0], u.fluidChem[1], u.fluidChem[2], u.fluidChem[3])
        mat.setParameter("scopeLight0", u.scopeLight0[0], u.scopeLight0[1], u.scopeLight0[2], u.scopeLight0[3])
    }

    companion object {
        private const val TAG = "GastricDeformDriver"

        /** Writes column-major `RotX(pitchXRad) * Scale(sx, sy, sz)` into [out] without allocations. */
        private fun buildLocalScalePitchMatrix(
            sx: Float,
            sy: Float,
            sz: Float,
            pitchXRad: Float,
            out: FloatArray,
        ) {
            val c = if (pitchXRad != 0f) cos(pitchXRad) else 1f
            val s = if (pitchXRad != 0f) sin(pitchXRad) else 0f
            out[0] = sx;  out[4] = 0f;      out[8] = 0f;       out[12] = 0f
            out[1] = 0f;  out[5] = c * sy;  out[9] = -s * sz;  out[13] = 0f
            out[2] = 0f;  out[6] = s * sy;  out[10] = c * sz;  out[14] = 0f
            out[3] = 0f;  out[7] = 0f;      out[11] = 0f;      out[15] = 1f
        }

        /** Column-major 4x4 matrix multiply `out = a * b` (assumes `out` does not alias `a` or `b`). */
        private fun multiplyMat4ColMajor(a: FloatArray, b: FloatArray, out: FloatArray) {
            for (col in 0 until 4) {
                val c4 = col * 4
                val b0 = b[c4]
                val b1 = b[c4 + 1]
                val b2 = b[c4 + 2]
                val b3 = b[c4 + 3]
                out[c4 + 0] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
                out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
                out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
                out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
            }
        }
    }
}
