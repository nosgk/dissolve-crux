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
 * - **Tier 1 (GPU Skinning)**: resolves all 36 `DEF_*` joint entities by exact name, captures rest
 *   local matrices, applies physiological radial/flex drives with exact parent-chain scale
 *   compensation (keeping `DEF_Fundus_Base`/`DEF_Fundus_Dome` strictly free of peristalsis and
 *   preventing child-chain collapse across `DEF_Esoph_*`, `DEF_Pyloric_Canal`, and `DEF_Duod_*`),
 *   and commits via `Animator.updateBoneMatrices()`.
 * - **Tier 2 (GPU Morph Targets)**: resolves all 13 `SK_*` Shape Key indices by exact name and
 *   uploads `<= 6` active morph weights per frame (including `SK_Pylorus_Closed_Stellate`,
 *   `SK_Duodenum_Segmentation`, and `SK_Esophagus_Hiatus_Swallow`).
 * - **Tier 3 (Vertex/Fragment Uniforms)**: pushes all `FLOAT4` uniform packs onto `mucosaMatInst`.
 */
class GastricDeformationDriver(
    private val scene: GastricFilamentScene,
) {
    private class BoundBone(
        val name: String,
        val entity: Int,
        val restLocalMatrix: FloatArray,
        val isRoot: Boolean,
        val isFundus: Boolean,
        val isUpperBody: Boolean,
        val isAngulus: Boolean,
        val compensatedParentName: String?,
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
            val jointEntityByName = HashMap<String, Int>(48)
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

            val resolvedNames = HashSet<String>(48)
            val candidateBoneNames = if (scene.contract.boneNames.isNotEmpty()) {
                scene.contract.boneNames
            } else {
                GastricAnatomyContract.DEFAULT_BONE_NAMES
            }
            for (boneName in candidateBoneNames) {
                val entity = jointEntityByName[boneName]
                    ?: asset.getFirstEntityByName(boneName).takeIf { it != 0 }
                    ?: continue
                if (tm.getInstance(entity) != 0) {
                    resolvedNames.add(boneName)
                }
            }

            val bones = ArrayList<BoundBone>(candidateBoneNames.size)
            for (boneName in candidateBoneNames) {
                val entity = jointEntityByName[boneName]
                    ?: asset.getFirstEntityByName(boneName).takeIf { it != 0 }
                    ?: continue
                val tmi = tm.getInstance(entity)
                if (tmi == 0) continue
                val rest = FloatArray(16)
                tm.getTransform(tmi, rest)
                val parentName = PARENT_SCALE_COMPENSATION[boneName]?.takeIf { it in resolvedNames }
                bones.add(
                    BoundBone(
                        name = boneName,
                        entity = entity,
                        restLocalMatrix = rest,
                        isRoot = boneName == "DEF_Root",
                        isFundus = boneName == "DEF_Fundus_Base" || boneName == "DEF_Fundus_Dome",
                        isUpperBody = boneName == "DEF_Body_01" || boneName == "DEF_Body_02",
                        isAngulus = boneName == "DEF_Angulus",
                        compensatedParentName = parentName,
                    ),
                )
            }
            boundBones = bones

            // Resolve all 13 canonical SK_* morph targets strictly by name on each morphed renderable
            val morphMeshes = ArrayList<BoundMorphTargetMesh>(2)
            var matchedKeys = 0
            val canonicalNames = GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES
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
                "Resolved ${boundBones.size}/${candidateBoneNames.size} DEF_* bones and " +
                    "$resolvedMorphKeyCount/${scene.contract.shapeKeyNames.size} SK_* morph keys on SM_Stomach_Lumen_Runtime",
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

                val rawRadialScale = drives.radialScaleForBone(bone.name)
                // Preserve gentle spine-chain scale on DEF_Pyloric_Canal so downstream 91-deg/92-deg
                // duodenal flexures never receive anisotropic shear while DEF_Pylorus_Ring + SK_Pylorus_Closed_Stellate
                // drive full 4-stage zipper & stellate closure cleanly.
                val desiredScale = if (bone.name == "DEF_Pyloric_Canal") {
                    rawRadialScale.coerceIn(0.90f, 1.05f)
                } else {
                    rawRadialScale
                }

                // Compensate child bones whose parent applies non-1.0 radial/uniform scale so:
                // - Cardia LES pinch never collapses DEF_Esoph_01 -> DEF_Esoph_Hiatus -> DEF_Esoph_Thoracic onto S0/S0_HIATUS
                // - DEF_Fundus_Dome never double-scales on top of DEF_Fundus_Base
                // - DEF_Duod_Bulb..DEF_Duod_D4 achieve unrestrained alternating 25-55% accordion squeezing & pouch expansion
                //   without compounding parent scales or collapsing downstream chains!
                val parentName = bone.compensatedParentName
                val radialScale = if (parentName != null) {
                    val parentRaw = drives.radialScaleForBone(parentName)
                    val parentScale = if (parentName == "DEF_Pyloric_Canal") {
                        parentRaw.coerceIn(0.90f, 1.05f)
                    } else {
                        parentRaw.coerceAtLeast(0.42f)
                    }
                    (desiredScale / parentScale).coerceIn(0.32f, 3.10f)
                } else {
                    desiredScale
                }
                val pitchRad = when {
                    // Hard physiological invariant: Fundus receives ONLY relaxation + breathing heave + cardiac micro-pulse (0 peristalsis)
                    bone.isFundus -> if (bone.name == "DEF_Fundus_Dome") {
                        drives.fundusBreathPitchRad + drives.hrPulsePitchRad
                    } else {
                        drives.fundusBreathPitchRad * 0.62f + drives.hrPulsePitchRad * 0.72f
                    }
                    bone.isUpperBody -> drives.hrPulsePitchRad * 0.45f
                    bone.isAngulus -> drives.angulusFlexRad
                    else -> 0f
                }

                // Blender bone local axis Y is longitudinal; X/Z are radial cross-section axes
                val axialScale = if (bone.isFundus) radialScale else 1.0f
                val translateY = if (bone.isRoot) drives.organBreathHeaveY_m.coerceIn(-0.0032f, 0.0032f) else 0f
                buildLocalScalePitchTranslateMatrix(
                    sx = radialScale,
                    sy = axialScale,
                    sz = radialScale,
                    pitchXRad = pitchRad,
                    ty = translateY,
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
        mat.setParameter(
            "fluidDynamics",
            u.fluidDynamics[0],
            u.fluidDynamics[1],
            u.fluidDynamics[2],
            u.fluidDynamics[3],
        )
        mat.setParameter("scopeLight0", u.scopeLight0[0], u.scopeLight0[1], u.scopeLight0[2], u.scopeLight0[3])
        mat.setParameter("anatGates", u.anatGates[0], u.anatGates[1], u.anatGates[2], u.anatGates[3])
        mat.setParameter("livingMotion", u.livingMotion[0], u.livingMotion[1], u.livingMotion[2], u.livingMotion[3])
        // Shared livingMotion pack also drives gastricFluid breathing/systole ripple & foam surges
        scene.fluidMatInst.setParameter(
            "livingMotion",
            u.livingMotion[0],
            u.livingMotion[1],
            u.livingMotion[2],
            u.livingMotion[3],
        )
    }

    companion object {
        private const val TAG = "GastricDeformDriver"

        /** Parent-child radial scale compensation chains matching ARM_Stomach_Master v2 hierarchy. */
        private val PARENT_SCALE_COMPENSATION: Map<String, String> = mapOf(
            "DEF_Esoph_01" to "DEF_Cardia",
            "DEF_Esoph_Hiatus" to "DEF_Esoph_01",
            "DEF_Esoph_Thoracic" to "DEF_Esoph_Hiatus",
            "DEF_Fundus_Dome" to "DEF_Fundus_Base",
            "DEF_Duod_Bulb" to "DEF_Pyloric_Canal",
            "DEF_Duod_SupFlex" to "DEF_Duod_Bulb",
            "DEF_Duod_D2" to "DEF_Duod_SupFlex",
            "DEF_Duod_D2_Lower" to "DEF_Duod_D2",
            "DEF_Duod_InfFlex" to "DEF_Duod_D2_Lower",
            "DEF_Duod_D3" to "DEF_Duod_InfFlex",
            "DEF_Duod_D4" to "DEF_Duod_D3",
        )

        /** Writes column-major `T(0, ty, 0) * RotX(pitchXRad) * Scale(sx, sy, sz)` into [out] without allocations. */
        private fun buildLocalScalePitchTranslateMatrix(
            sx: Float,
            sy: Float,
            sz: Float,
            pitchXRad: Float,
            ty: Float,
            out: FloatArray,
        ) {
            val c = if (pitchXRad != 0f) cos(pitchXRad) else 1f
            val s = if (pitchXRad != 0f) sin(pitchXRad) else 0f
            out[0] = sx;  out[4] = 0f;      out[8] = 0f;       out[12] = 0f
            out[1] = 0f;  out[5] = c * sy;  out[9] = -s * sz;  out[13] = ty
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
