package com.dissolvecrux.app.ui.gastric3d.filament

import com.dissolvecrux.app.ui.gastric3d.GastricDeformationFrame
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.cos
import kotlin.math.sin

/**
 * Controls the horizontal gravity-locked gastric fluid surface (`SM_Gastric_FluidLake_Dynamic.glb`)
 * in exact glTF/Filament Y-Up SI meters (`-0.0779 .. -0.0120 m`).
 *
 * Applies strictly capped `±2.5°` (`±0.043633 rad`) audio/peristalsis slosh tilt pivoted around
 * the dependent Fundus/Body basin center so the horizontal meniscus stays anchored to the
 * calibrated volume-to-height table (`GastricAnatomyContract.fluidYForVolumeMl`) with zero
 * per-frame heap allocations.
 */
class GastricFluidController(
    private val scene: GastricFilamentScene,
) {
    private val transformScratch = FloatArray(16)

    /** Updates fluid plane world transform and pushes fluid chemistry/optics uniforms for one frame. */
    fun applyFrame(frame: GastricDeformationFrame) {
        val u = frame.uniforms
        val clampedTiltRad = frame.sloshTiltRad.coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
            GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
        )
        val clampedVertM = frame.sloshVerticalPerturbM.coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
            GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
        )
        val worldY = (frame.fluidY_m + clampedVertM).coerceIn(
            scene.contract.landmarks.fundusFloorY,
            -0.0110f,
        )

        // Position SM_Gastric_FluidLake_Dynamic at exact world Y with capped ±2.5 deg slosh tilt
        scene.fluidAsset?.let { asset ->
            val tm = scene.session.engine.transformManager
            val tmi = tm.getInstance(asset.root)
            if (tmi != 0) {
                buildFluidWorldMatrix(
                    worldY = worldY,
                    rollZRad = clampedTiltRad,
                    pitchXRad = clampedTiltRad * 0.35f,
                    out = transformScratch,
                )
                tm.setTransform(tmi, transformScratch)
            }
        }

        // Push chemistry, turbulence, carbonation, and 1.8-2.5 mm capillary meniscus height
        val mat = scene.fluidMatInst
        mat.setParameter("timeAudio", u.timeAudio[0], u.timeAudio[1], u.timeAudio[2], u.timeAudio[3])
        mat.setParameter("fluidChem", u.fluidChem[0], u.fluidChem[1], u.fluidChem[2], u.fluidChem[3])
        mat.setParameter(
            "fluidDynamics",
            worldY,
            clampedTiltRad,
            u.fluidDynamics[2],
            u.fluidDynamics[3],
        )

        // Capillary meniscus height locked strictly within 1.8 - 2.5 mm (0.0018 - 0.0025 m)
        val turbidity = u.fluidChem[3].coerceIn(0f, 1f)
        val carbonation = u.fluidDynamics[2].coerceIn(0f, 1f)
        val meniscusHeightM = (0.00190f + turbidity * 0.00035f + carbonation * 0.00025f)
            .coerceIn(0.0018f, 0.0025f)
        mat.setParameter(
            "depthConfig",
            if (scene.session.useLinearDepthFallback) 1f else 0f,
            scene.contract.optics.nearM,
            scene.contract.optics.farM,
            meniscusHeightM,
        )

        // Sync optional glistening mucus strands (SM_Mucus_Strands.glb) when bundled
        scene.updateMucusStrandUniforms(
            timeSec = u.timeAudio[0],
            audioEnv = u.timeAudio[1],
            rugaeAmp = u.timeAudio[2],
            hrPulse = u.timeAudio[3],
            tintR = u.fluidChem[0],
            tintG = u.fluidChem[1],
            tintB = u.fluidChem[2],
            turbidity = turbidity,
        )
    }

    companion object {
        // Dependent Fundus-Body mucus basin pivot in glTF Y-Up SI meters
        private const val POOL_PIVOT_X_M = -0.008f
        private const val POOL_PIVOT_Z_M = -0.030f

        /**
         * Builds column-major `T(pivotX, worldY, pivotZ) * Rz(rollZRad) * Rx(pitchXRad) * T(-pivotX, 0, -pivotZ)`
         * so small slosh tilts rock cleanly about the mucus lake centroid without shifting Y at center.
         */
        private fun buildFluidWorldMatrix(
            worldY: Float,
            rollZRad: Float,
            pitchXRad: Float,
            out: FloatArray,
        ) {
            val cz = cos(rollZRad)
            val sz = sin(rollZRad)
            val cx = cos(pitchXRad)
            val sx = sin(pitchXRad)

            // R = Rz * Rx
            val r00 = cz
            val r01 = -sz * cx
            val r02 = sz * sx
            val r10 = sz
            val r11 = cz * cx
            val r12 = -cz * sx
            val r20 = 0f
            val r21 = sx
            val r22 = cx

            // t = pivot + (0, worldY, 0) - R * (pivotX, 0, pivotZ)
            val tx = POOL_PIVOT_X_M - (r00 * POOL_PIVOT_X_M + r02 * POOL_PIVOT_Z_M)
            val ty = worldY - (r10 * POOL_PIVOT_X_M + r12 * POOL_PIVOT_Z_M)
            val tz = POOL_PIVOT_Z_M - (r20 * POOL_PIVOT_X_M + r22 * POOL_PIVOT_Z_M)

            out[0] = r00; out[4] = r01; out[8] = r02;  out[12] = tx
            out[1] = r10; out[5] = r11; out[9] = r12;  out[13] = ty
            out[2] = r20; out[6] = r21; out[10] = r22; out[14] = tz
            out[3] = 0f;  out[7] = 0f;  out[11] = 0f;  out[15] = 1f
        }
    }
}
