package com.dissolvecrux.app.ui.gastric3d

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import android.view.TextureView
import com.dissolvecrux.app.ui.gastric3d.GastricMeshBuilder.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Lock-free live physics & audio-reactive motility state bridged from `LivingGastricPhysicsEngine`
 * into the dedicated OpenGL ES 3.0 render thread with zero per-frame heap allocations.
 */
internal class GastricRenderState {
    // Existing core parameters (preserved for seamless compatibility)
    @Volatile var timeSec: Float = 0.6f
    @Volatile var clench: Float = 0.18f
    @Volatile var waveAmp: Float = 0.16f
    @Volatile var waveFreq: Float = 0.88f
    @Volatile var fluidLevel: Float = 0.35f
    @Volatile var sloshTilt: Float = 0.0f
    @Volatile var stationPos: Float = 2.0f       // 0=Cardia, 1=Fundus, 2=Body, 3=Angle, 4=Antrum, 5=Pylorus
    @Volatile var bodyZone: Float = 0.50f        // 0=Upper, 0.5=Mid, 1=Lower Gastric Body
    @Volatile var lookYaw: Float = 0.0f          // Additive touch-drag yaw offset (radians; 0=canonical off-center)
    @Volatile var lookPitch: Float = 0.0f        // Additive touch-drag pitch offset (radians)
    @Volatile var camShakeX: Float = 0.0f
    @Volatile var camShakeY: Float = 0.0f
    @Volatile var camRollRad: Float = 0.0f
    @Volatile var reverbWet: Float = 0.35f
    @Volatile var bubbleActivity: Float = 0.25f
    @Volatile var reducedMotion: Boolean = false
    @Volatile var isActiveSignal: Boolean = false

    // Medical-education audio-reactive dynamics & 4-wall preset parameters
    @Volatile var audioEnvelope: Float = 0.18f   // 0..1 smoothed broadband audio drive
    @Volatile var rugaeAmplitude: Float = 0.22f  // 0..1 audio-reactive rugae breathing/heaving amplitude
    @Volatile var peristalsisPhase: Float = 0.0f // Continuously advancing radians (~3 cpm slow wave + audio push)
    @Volatile var pylorusAperture: Float = 0.65f // 0.0=completely closed stellate rosette .. 1.0=wide open revealing duodenum
    @Volatile var bodyWallPreset: Int = 0        // 0=Panoramic, 1=Greater, 2=Lesser, 3=Anterior, 4=Posterior

    // Phase 2 Coupled Organ Motility (Esophagus/Cardia LES <-> Fundus Accommodation <-> Peristaltic Ring <-> Pylorus)
    @Volatile var rugaeContraction: Float = 0.16f       // 0..1 audio-synced rugae squeeze
    @Volatile var peristalsisWaveS: Float = 0.45f       // 0.20..0.855 traveling constriction wave axial position
    @Volatile var peristalsisWaveStrength: Float = 0.24f // 0.18..1.0 traveling contraction ring depth
    @Volatile var cardiaAperture: Float = 0.22f         // 0.05..1.0 LES dilation (opens wide during swallows)
    @Volatile var esophagusWaveU: Float = 0.85f         // 0..1 esophageal swallow peristalsis position (1=proximal..0=Cardia)
    @Volatile var esophagusWaveStrength: Float = 0.0f   // 0..1 esophageal swallow squeeze strength
    @Volatile var cavityDistension: Float = 0.0f        // 0..0.28 fundus/body receptive relaxation accommodation
    @Volatile var audioBeatPulse: Float = 0.0f          // 0..1 transient audio beat pulse

    // Phase 2 Dynamic Digestive Fluid Chemistry & Emptying Flow
    @Volatile var fluidLevelY: Float = Float.NaN        // Finite world Y (-1.08..-0.64), or NaN to auto-derive from fluidLevel
    @Volatile var fluidColorTintR: Float = 0.88f        // sRGB 0..1 (clear mucus -> amber cola -> creamy chyme)
    @Volatile var fluidColorTintG: Float = 0.90f
    @Volatile var fluidColorTintB: Float = 0.92f
    @Volatile var fluidTurbidity: Float = 0.08f         // 0.06..0.78 optical cloudiness
    @Volatile var fluidCarbonation: Float = 0.0f        // 0..1 CO2 fizz & effervescent foam (cola)
    @Volatile var fluidEmptyingFlow: Float = 0.0f       // 0..1 directional flow toward pylorus during emptying

    // Phase 2 Zero-Alloc Thread-Safe Instanced 3D Bolus / Chyme / Stream / CO2 Bubble Buffer (max 64 * 16 = 1024 floats)
    val bolusLock: Any = Any()
    val bolusRenderData: FloatArray = FloatArray(
        GastricMeshBuilder.MAX_BOLUS_PARTICLES * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS,
    )
    @Volatile var activeBolusCount: Int = 0

    /** Thread-safely packs live 3D bolus instances into [bolusRenderData] with zero heap allocations. */
    fun updateBolusInstances(packer: (FloatArray) -> Int) {
        synchronized(bolusLock) {
            activeBolusCount = packer(bolusRenderData).coerceIn(0, GastricMeshBuilder.MAX_BOLUS_PARTICLES)
        }
    }
}

/**
 * Pure-JVM clinical endoscopic camera rig computing off-center 3D poses inside the true J-shaped
 * gastric cavity across all 6 canonical stations (`0=CARDIA .. 5=PYLORUS`), Gastric Body sub-zones
 * (`UPPER/MID/LOWER`) and 4-wall views (`PANORAMIC/GREATER/LESSER/ANTERIOR/POSTERIOR`), plus
 * smooth wall-safe interpolation for Auto-Tour transitions.
 */
internal object GastricCameraRig {
    const val STATION_CARDIA = 0
    const val STATION_FUNDUS = 1
    const val STATION_BODY = 2
    const val STATION_ANGLE = 3
    const val STATION_ANTRUM = 4
    const val STATION_PYLORUS = 5

    const val WALL_PANORAMIC = 0
    const val WALL_GREATER = 1
    const val WALL_LESSER = 2
    const val WALL_ANTERIOR = 3
    const val WALL_POSTERIOR = 4

    /** Square 1:1 clinical wide-angle FOV (~104° H/V, ~126° diagonal before subtle lens barrel). */
    const val FOV_Y_DEG = 104.0f
    const val NEAR_PLANE = 0.05f
    const val FAR_PLANE = 18.0f

    data class CameraPose(
        val eye: Vec3,
        val target: Vec3,
        val forward: Vec3,
        val right: Vec3,
        val up: Vec3,
        val fovYDeg: Float,
        val isRetroflexed: Boolean,
        val scopeVisible: Boolean,
    )

    private data class BaseStationPose(
        val eye: Vec3,
        val forward: Vec3,
        val up: Vec3,
        val targetDist: Float,
        val axialS: Float,
        val gOffset: Float,
        val aOffset: Float,
        val isRetroflexed: Boolean,
    )

    /** Evaluates the canonical off-center clinical pose for an integer station `0..5`. */
    fun evaluateStationPose(
        stationIndex: Int,
        bodyZone: Float = 0.50f,
        bodyWallPreset: Int = WALL_PANORAMIC,
    ): CameraPose {
        val base = buildBaseStationPose(stationIndex.coerceIn(0, 5), bodyZone, bodyWallPreset)
        return finalizePose(
            eye = base.eye,
            forward = base.forward,
            upHint = base.up,
            targetDist = base.targetDist,
            lookYaw = 0f,
            lookPitch = 0f,
            shakeX = 0f,
            shakeY = 0f,
            rollRad = 0f,
            isRetroflexed = base.isRetroflexed,
            scopeVisible = (stationIndex == STATION_FUNDUS),
        )
    }

    /**
     * Evaluates the live interpolated endoscopic camera pose for any continuous `stationPos in [0..5]`
     * (supporting both manual station viewing and smooth wall-safe Auto-Tour glides), then applies
     * additive touch-drag inspection offsets (`lookYaw`, `lookPitch`) and organic handheld micro-motion.
     */
    fun evaluateLivePose(
        stationPos: Float,
        bodyZone: Float = 0.50f,
        bodyWallPreset: Int = WALL_PANORAMIC,
        lookYaw: Float = 0f,
        lookPitch: Float = 0f,
        shakeX: Float = 0f,
        shakeY: Float = 0f,
        rollRad: Float = 0f,
    ): CameraPose {
        val clamped = stationPos.coerceIn(0f, 5f)
        val idx0 = min(clamped.toInt(), 4)
        val idx1 = idx0 + 1
        val frac = (clamped - idx0.toFloat()).coerceIn(0f, 1f)
        val smoothT = frac * frac * (3f - 2f * frac)

        val p0 = buildBaseStationPose(idx0, bodyZone, bodyWallPreset)
        val p1 = buildBaseStationPose(idx1, bodyZone, bodyWallPreset)

        // Wall-safe 3D camera path interpolation:
        // - Cardia (0) <-> Fundus (1): quadratic Bezier threading straight through the Cardia Orifice!
        // - Fundus (1) .. Pylorus (5): interpolate in J-stomach centerline-relative coordinates (s, gOff, aOff)
        //   so the scope stays strictly inside the curved J-lumen throughout the Angular Incisura bend!
        val eye = if (idx0 == STATION_CARDIA && idx1 == STATION_FUNDUS) {
            val cj = GastricMeshBuilder.cardiaJunctionInfo()
            val viaCardia = cj.center - cj.esoAxis * 0.24f
            val omt = 1f - smoothT
            p0.eye * (omt * omt) + viaCardia * (2f * omt * smoothT) + p1.eye * (smoothT * smoothT)
        } else {
            val sMid = p0.axialS + (p1.axialS - p0.axialS) * smoothT
            val gMid = p0.gOffset + (p1.gOffset - p0.gOffset) * smoothT
            val aMid = p0.aOffset + (p1.aOffset - p0.aOffset) * smoothT
            val fMid = GastricMeshBuilder.evaluateCenterline(sMid)
            fMid.pos + fMid.greaterDir * gMid + fMid.anteriorDir * aMid
        }

        // Spherical direction interpolation with anterior sweep hinge for the Fundus J-turn <-> Body swing
        val fwd = slerpDirection(p0.forward, p1.forward, smoothT, hingeBias = Vec3(1f, 0.1f, 0f))
        val upHint = slerpDirection(p0.up, p1.up, smoothT, hingeBias = Vec3(0f, 1f, 0f))
        val targetDist = p0.targetDist + (p1.targetDist - p0.targetDist) * smoothT

        val isRetro = if (smoothT < 0.5f) p0.isRetroflexed else p1.isRetroflexed
        // Show retroflexed dark endoscope shaft ONLY when framing the Fundus retroflexion view
        val scopeVisible = abs(clamped - STATION_FUNDUS.toFloat()) < 0.55f

        return finalizePose(
            eye = eye,
            forward = fwd,
            upHint = upHint,
            targetDist = targetDist,
            lookYaw = lookYaw,
            lookPitch = lookPitch,
            shakeX = shakeX,
            shakeY = shakeY,
            rollRad = rollRad,
            isRetroflexed = isRetro,
            scopeVisible = scopeVisible,
        )
    }

    /** Convenience overload reading directly from a [GastricRenderState] snapshot. */
    fun evaluateLivePose(state: GastricRenderState): CameraPose = evaluateLivePose(
        stationPos = state.stationPos,
        bodyZone = state.bodyZone,
        bodyWallPreset = state.bodyWallPreset,
        lookYaw = state.lookYaw,
        lookPitch = state.lookPitch,
        shakeX = state.camShakeX,
        shakeY = state.camShakeY,
        rollRad = state.camRollRad,
    )

    private fun buildBaseStationPose(
        stationIndex: Int,
        bodyZoneRaw: Float,
        bodyWallPreset: Int,
    ): BaseStationPose {
        val bodyZone = bodyZoneRaw.coerceIn(0f, 1f)
        return when (stationIndex) {
            // 0) CARDIA (贲门 - Forward): Off-center distal esophagus view showcasing plump overlapping
            //    fleshy squamous columns, organic scalloped Z-line, and thick converging Cardia/LES cushions.
            STATION_CARDIA -> {
                val cj = GastricMeshBuilder.cardiaJunctionInfo()
                val eyeCenter = GastricMeshBuilder.evaluateEsophagusCenter(0.54f)
                val eye = eyeCenter + cj.uAxis * 0.058f + cj.vAxis * 0.072f
                val targetCenter = GastricMeshBuilder.evaluateEsophagusCenter(0.10f)
                val target = targetCenter - cj.uAxis * 0.135f - cj.vAxis * 0.155f
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = cj.uAxis,
                    targetDist = delta.length(),
                    axialS = GastricMeshBuilder.CARDIA_AXIAL_S,
                    gOffset = -0.85f,
                    aOffset = 0.05f,
                    isRetroflexed = false,
                )
            }

            // 1) FUNDUS (胃底 - J-Turn Retroflexion): Classic clinical retroflexion inside Upper Body
            //    looking cranially into the CLOSED blind Fundus dome (zero tunnel hole!), with the
            //    strictly flat horizontal clear mucus lake pooling below and the dark retroflexed
            //    endoscope shaft emerging cleanly from the Cardia Orifice in upper-right!
            STATION_FUNDUS -> {
                val sCam = 0.355f
                val fCam = GastricMeshBuilder.evaluateCenterline(sCam)
                val gOff = -0.18f // Gently above centerline (y ≈ -0.16, 0.82 units above horizontal mucus lake!)
                val aOff = -0.20f // Slightly posterior so Cardia + scope frame cleanly in upper-right
                val eye = fCam.pos + fCam.greaterDir * gOff + fCam.anteriorDir * aOff
                val target = Vec3(-0.62f, -0.18f, -2.52f)
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = Vec3(0.06f, 0.998f, 0.0f).normalized(), // World +Y gravity up -> flat horizontal lake!
                    targetDist = delta.length(),
                    axialS = sCam,
                    gOffset = gOff,
                    aOffset = aOff,
                    isRetroflexed = true,
                )
            }

            // 2) GASTRIC BODY (胃体 - Forward Oblique J-Curve):
            //    Moves along real Upper/Mid/Lower Body (`bodyZone`) and genuinely aims at all 4 walls
            //    (Panoramic, Greater Curvature rugae, Lesser Curvature Magenstrasse, Anterior, Posterior).
            STATION_BODY -> {
                val sCam = 0.245f + 0.205f * bodyZone // Upper=0.274, Mid=0.348, Lower=0.425
                val fCam = GastricMeshBuilder.evaluateCenterline(sCam)

                val gOff: Float
                val aOff: Float
                val target: Vec3
                val up: Vec3

                when (bodyWallPreset) {
                    WALL_GREATER -> {
                        val fAim = GastricMeshBuilder.evaluateCenterline((sCam + 0.135f).coerceAtMost(0.62f))
                        gOff = -0.34f // Back toward Lesser-Posterior to view Greater Curvature rugae obliquely
                        aOff = -0.30f // Clearly off-center (shifts distant arch to upper-right, never left-right symmetric!)
                        target = fAim.pos + fAim.greaterDir * 0.92f + fAim.anteriorDir * 0.62f
                        up = (-fCam.greaterDir + fCam.anteriorDir * 0.08f + fCam.tangent * 0.18f).normalized()
                    }
                    WALL_LESSER -> {
                        val fAim = GastricMeshBuilder.evaluateCenterline((sCam + 0.155f).coerceAtMost(0.64f))
                        gOff = 0.16f // Keeps lens dry (y ≈ -0.50) even when postprandial fluid rises to -0.66!
                        aOff = 0.10f
                        target = fAim.pos - fAim.greaterDir * 0.84f - fAim.anteriorDir * 0.06f
                        up = (-fCam.greaterDir - fCam.tangent * 0.14f).normalized()
                    }
                    WALL_ANTERIOR -> {
                        val fAim = GastricMeshBuilder.evaluateCenterline((sCam + 0.135f).coerceAtMost(0.62f))
                        gOff = -0.08f
                        aOff = -0.28f // Back toward Posterior wall to frame Anterior wall (+X)
                        target = fAim.pos + fAim.anteriorDir * 0.92f + fAim.greaterDir * 0.14f
                        up = (-fCam.greaterDir).normalized()
                    }
                    WALL_POSTERIOR -> {
                        val fAim = GastricMeshBuilder.evaluateCenterline((sCam + 0.135f).coerceAtMost(0.62f))
                        gOff = -0.08f
                        aOff = 0.28f // Back toward Anterior wall to frame Posterior wall (-X) & dependent pool
                        target = fAim.pos - fAim.anteriorDir * 0.92f + fAim.greaterDir * 0.18f
                        up = (-fCam.greaterDir).normalized()
                    }
                    else -> { // WALL_PANORAMIC: authentic off-center oblique J-sweep (NOT centered tunnel!)
                        val fAim = GastricMeshBuilder.evaluateCenterline((sCam + 0.165f).coerceAtMost(0.64f))
                        gOff = -0.26f // Off-center toward Lesser-Posterior quadrant
                        aOff = -0.28f // Sweeps obliquely across bulging Greater-Anterior rugae; distal lumen sits upper-right!
                        target = fAim.pos + fAim.greaterDir * 0.32f + fAim.anteriorDir * 0.68f
                        up = (-fCam.greaterDir + fCam.anteriorDir * 0.10f).normalized()
                    }
                }

                val eye = fCam.pos + fCam.greaterDir * gOff + fCam.anteriorDir * aOff
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = up,
                    targetDist = delta.length(),
                    axialS = sCam,
                    gOffset = gOff,
                    aOffset = aOff,
                    isRetroflexed = false,
                )
            }

            // 3) ANGULAR INCISURA (胃角切迹 - Clinical J-View / Crescent Arch):
            //    Positioned in the Greater-Curvature pocket opposite the sharp J-bend looking obliquely
            //    across the smooth rounded crescent Incisura arch that cleanly divides rugose Body from
            //    smooth pale Antrum!
            STATION_ANGLE -> {
                val sCam = 0.615f
                val fCam = GastricMeshBuilder.evaluateCenterline(sCam)
                val gOff = 0.42f // Outward into Greater-Curvature J-elbow pocket
                val aOff = 0.22f // Slightly Anterior for classic off-center diagonal crescent framing
                val eye = fCam.pos + fCam.greaterDir * gOff + fCam.anteriorDir * aOff
                val archLip = GastricMeshBuilder.evaluateSurfacePoint(GastricMeshBuilder.ANGULAR_INCISURA_S, PI.toFloat())
                val target = archLip + Vec3(-0.08f, 0.22f, -0.18f)
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = Vec3(-0.18f, 0.95f, -0.25f).normalized(),
                    targetDist = delta.length(),
                    axialS = sCam,
                    gOffset = gOff,
                    aOffset = aOff,
                    isRetroflexed = true,
                )
            }

            // 4) ANTRUM (胃窦 - Forward Off-Center Funnel):
            //    Smooth, flat pale peach-orange antral mucosa (ZERO coarse rugae, ZERO mucus lake)
            //    with concentric annular peristaltic rings sweeping toward the off-center Pyloric Ring.
            STATION_ANTRUM -> {
                val sCam = 0.705f
                val fCam = GastricMeshBuilder.evaluateCenterline(sCam)
                val gOff = 0.18f
                val aOff = 0.16f
                val eye = fCam.pos + fCam.greaterDir * gOff + fCam.anteriorDir * aOff
                val fAim = GastricMeshBuilder.evaluateCenterline(0.845f)
                val target = fAim.pos - fAim.greaterDir * 0.22f - fAim.anteriorDir * 0.18f
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = (-fCam.greaterDir + fCam.anteriorDir * 0.22f).normalized(),
                    targetDist = delta.length(),
                    axialS = sCam,
                    gOffset = gOff,
                    aOffset = aOff,
                    isRetroflexed = false,
                )
            }

            // 5) PYLORUS (幽门 / 幽门口·幽门环 - Close Off-Center Sphincter & Lit Duodenal Bulb):
            //    Frames smooth distal antrum + off-center muscular Pyloric Ring that opens wide to expose
            //    the illuminated pale velvety Duodenal Bulb chamber and contracts completely closed into
            //    a tight stellate rosette in sync with audio!
            else -> {
                val sCam = 0.795f
                val fCam = GastricMeshBuilder.evaluateCenterline(sCam)
                val gOff = 0.11f
                val aOff = 0.09f
                val eye = fCam.pos + fCam.greaterDir * gOff + fCam.anteriorDir * aOff
                val fAim = GastricMeshBuilder.evaluateCenterline(0.878f)
                val target = fAim.pos - fAim.greaterDir * 0.13f - fAim.anteriorDir * 0.10f
                val delta = target - eye
                BaseStationPose(
                    eye = eye,
                    forward = delta.normalized(),
                    up = (-fCam.greaterDir + fCam.anteriorDir * 0.18f).normalized(),
                    targetDist = delta.length(),
                    axialS = sCam,
                    gOffset = gOff,
                    aOffset = aOff,
                    isRetroflexed = false,
                )
            }
        }
    }

    private fun finalizePose(
        eye: Vec3,
        forward: Vec3,
        upHint: Vec3,
        targetDist: Float,
        lookYaw: Float,
        lookPitch: Float,
        shakeX: Float,
        shakeY: Float,
        rollRad: Float,
        isRetroflexed: Boolean,
        scopeVisible: Boolean,
    ): CameraPose {
        val baseFwd = forward.normalized()
        val safeUpHint = if (abs(baseFwd.dot(upHint.normalized())) > 0.985f) {
            Vec3(0f, 0f, 1f)
        } else {
            upHint.normalized()
        }
        val baseRight = baseFwd.cross(safeUpHint).normalized()
        val baseUp = baseRight.cross(baseFwd).normalized()

        // Apply additive user touch-drag yaw (around local up) and pitch (around local right)
        val clampedYaw = lookYaw.coerceIn(-0.65f, 0.65f)
        val clampedPitch = lookPitch.coerceIn(-0.48f, 0.48f)
        val cy = cos(clampedYaw)
        val sy = sin(clampedYaw)
        val cp = cos(clampedPitch)
        val sp = sin(clampedPitch)

        val yawFwd = (baseFwd * cy + baseRight * sy).normalized()
        val yawRight = (baseRight * cy - baseFwd * sy).normalized()
        val finalFwd = (yawFwd * cp + baseUp * sp).normalized()
        val pitchedUp = (baseUp * cp - yawFwd * sp).normalized()

        // Apply subtle handheld endoscope roll around final forward axis
        val cr = cos(rollRad)
        val sr = sin(rollRad)
        val finalRight = (yawRight * cr + pitchedUp * sr).normalized()
        val finalUp = finalRight.cross(finalFwd).normalized()

        // Tiny handheld micro-tremor clamped safely so the lens never clips nearby mucosa
        val sx = shakeX.coerceIn(-0.035f, 0.035f)
        val syOff = shakeY.coerceIn(-0.035f, 0.035f)
        val finalEye = eye + finalRight * sx + finalUp * syOff
        val finalTarget = finalEye + finalFwd * max(targetDist, 0.35f)

        return CameraPose(
            eye = finalEye,
            target = finalTarget,
            forward = finalFwd,
            right = finalRight,
            up = finalUp,
            fovYDeg = FOV_Y_DEG,
            isRetroflexed = isRetroflexed,
            scopeVisible = scopeVisible,
        )
    }

    private fun slerpDirection(aRaw: Vec3, bRaw: Vec3, t: Float, hingeBias: Vec3): Vec3 {
        val a = aRaw.normalized()
        val b = bRaw.normalized()
        val d = a.dot(b).coerceIn(-1f, 1f)
        if (d > 0.9995f) return (a * (1f - t) + b * t).normalized()
        if (d < -0.92f) {
            // Smooth 180-degree J-turn un-retroflexion hinge across the Anterior wall
            val ortho = (hingeBias - a * hingeBias.dot(a)).normalized()
            val angle = t * PI.toFloat()
            return (a * cos(angle) + ortho * sin(angle)).normalized()
        }
        val theta = acos(d)
        val sinTheta = max(sin(theta), 1e-5f)
        val wA = sin((1f - t) * theta) / sinTheta
        val wB = sin(t * theta) / sinTheta
        return (a * wA + b * wB).normalized()
    }
}

/**
 * Compose-friendly `TextureView` hosting a dedicated EGL 1.4 / OpenGL ES 3.0 multi-pass
 * clinical gastroscopy renderer:
 *
 *   Pass 1: Watertight asymmetric 3D J-stomach mucosa (+ conditional retroflexed dark endoscope shaft)
 *           -> offscreen `sceneFbo` (Color + 24-bit Depth)
 *   Copy  : Fast `glBlitFramebuffer` of `sceneColorTex` -> `compositeColorTex`
 *   Pass 2: Gravity-locked strictly horizontal clear mucus lake -> blends over `compositeFbo`
 *           reading `sceneColorTex` + `sceneDepthTex` with zero FBO feedback loop
 *   Pass 3: Quarter-res gentle biological specular bloom (extract + H/V separable Gaussian blur)
 *   Pass 4: Square 1:1 clinical rounded-octagon endoscopic objective composite + filmic tone map
 */
internal class GastricEndoscopyTextureView(
    context: Context,
    private val renderState: GastricRenderState,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderThread: GastricGlRenderThread? = null
    @Volatile private var hostPaused: Boolean = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun setHostPaused(paused: Boolean) {
        hostPaused = paused
        renderThread?.setPaused(paused)
    }

    /** Wakes the GL thread immediately (e.g. after returning from Fullscreen modal). */
    fun requestImmediateRefresh() {
        renderThread?.requestImmediateRefresh()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        stopRenderThread()
        val thread = GastricGlRenderThread(
            appContext = context.applicationContext,
            surfaceTexture = surface,
            initialWidth = width,
            initialHeight = height,
            renderState = renderState,
        ).also {
            it.setPaused(hostPaused)
            it.start()
        }
        renderThread = thread
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onDetachedFromWindow() {
        stopRenderThread()
        super.onDetachedFromWindow()
    }

    private fun stopRenderThread() {
        val thread = renderThread ?: return
        renderThread = null
        thread.requestExitAndWait()
    }
}

private class GastricGlRenderThread(
    private val appContext: Context,
    private val surfaceTexture: SurfaceTexture,
    initialWidth: Int,
    initialHeight: Int,
    private val renderState: GastricRenderState,
) : Thread("GastricEndoscopyGL3") {

    companion object {
        private const val TAG = "GastricGlRenderThread"
        // Cap internal offscreen FBO dimension to dramatically cut mobile GPU fragment load & heat
        // while keeping the final lens composite crisp at native TextureView resolution.
        private const val MAX_INTERNAL_RT_DIM = 512
        private const val ACTIVE_FRAME_INTERVAL_MS = 33L   // ~30 FPS during active audio / digestion
        private const val IDLE_FRAME_INTERVAL_MS = 110L    // ~9 FPS when paused & fasting
        private const val REDUCED_FRAME_INTERVAL_MS = 110L
    }

    private val lock = Object()
    @Volatile private var running = true
    @Volatile private var paused = false
    @Volatile private var pendingWidth = max(initialWidth, 1)
    @Volatile private var pendingHeight = max(initialHeight, 1)
    @Volatile private var sizeDirty = true

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    // GPU Meshes & 8-Texture Histological PBR Atlas
    private var mucosaMesh: GastricMeshBuilder.GpuMesh? = null
    private var scopeMesh: GastricMeshBuilder.GpuMesh? = null
    private var fluidMesh: GastricMeshBuilder.GpuMesh? = null
    private var bolusMesh: GastricMeshBuilder.InstancedGpuMesh? = null
    private var emptyVao: Int = 0
    private var textures: GastricTextureLoader.GastricPbrTextures? = null

    // Compiled GLSL ES 3.00 Shader Programs
    private var mucosaProgram = 0
    private var bolusProgram = 0
    private var fluidProgram = 0
    private var bloomExtractProgram = 0
    private var bloomBlurProgram = 0
    private var lensCompositeProgram = 0

    // Cached Uniform Locations — Pass 1a (Mucosa & Retroflexed Scope)
    private var mLocViewProj = -1
    private var mLocTimeAudio = -1
    private var mLocMotility = -1
    private var mLocFluidInfo = -1
    private var mLocPeristalsis = -1
    private var mLocCardiaWave = -1
    private var mLocFluidChem = -1
    private var mLocCamPos = -1
    private var mLocCamRight = -1
    private var mLocCamUp = -1
    private var mLocCamForward = -1

    // Cached Uniform Locations — Pass 1b (Instanced 3D Bolus / Chyme / Stream / CO2 Bubbles)
    private var bLocViewProj = -1
    private var bLocTimeAudio = -1
    private var bLocFluidInfo = -1
    private var bLocCamPos = -1
    private var bLocCamRight = -1
    private var bLocCamUp = -1
    private var bLocCamForward = -1

    // Cached Uniform Locations — Pass 2 (Gravity-Locked Dynamic Digestive Mucus Lake)
    private var fLocViewProj = -1
    private var fLocTimeAudio = -1
    private var fLocFluidInfo = -1
    private var fLocFluidChem = -1
    private var fLocFluidFlow = -1
    private var fLocCamPos = -1
    private var fLocCamRight = -1
    private var fLocCamUp = -1
    private var fLocCamForward = -1
    private var fLocViewport = -1
    private var fLocNearFar = -1
    private var fLocBubbleAct = -1

    // Pre-allocated zero-GC instanced bolus staging buffers
    private val bolusLocalCopy = FloatArray(
        GastricMeshBuilder.MAX_BOLUS_PARTICLES * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS,
    )
    private val bolusInstanceBuf: FloatBuffer = ByteBuffer
        .allocateDirect(GastricMeshBuilder.MAX_BOLUS_PARTICLES * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    @Volatile private var immediateRefreshRequested = true

    // Cached Uniform Locations — Passes 3 & 4 (Bloom & Clinical Lens Composite)
    private var beLocTexelSize = -1
    private var bbLocDirection = -1
    private var lcLocViewport = -1
    private var lcLocLensParams = -1

    // Offscreen Render Targets (Scene Color+Depth, Composite Copy, Quarter-Res Bloom Ping-Pong)
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var rtWidth = 0
    private var rtHeight = 0
    private var bloomWidth = 0
    private var bloomHeight = 0
    private var useHalfFloatColor = false

    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthTex = 0
    private var compositeFbo = 0
    private var compositeColorTex = 0
    private var bloomFboA = 0
    private var bloomTexA = 0
    private var bloomFboB = 0
    private var bloomTexB = 0

    // Pre-allocated camera matrices (zero GC churn per frame)
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)

    // Smoothly damped camera pose for silky wall-preset switches inside Gastric Body
    private var hasSmoothedPose = false
    private var smoothEye = Vec3(0f, 0f, 0f)
    private var smoothFwd = Vec3(0f, 0f, 1f)
    private var smoothUp = Vec3(0f, 1f, 0f)
    private var lastFrameNanos = 0L
    private var lastTrackedStationPos = Float.NaN
    private var lastTrackedYaw = Float.NaN
    private var lastTrackedPitch = Float.NaN
    private var lastTrackedBodyZone = Float.NaN
    private var lastTrackedWallPreset = -1

    fun setPaused(isPaused: Boolean) {
        synchronized(lock) {
            paused = isPaused
            if (!isPaused) {
                immediateRefreshRequested = true
                hasSmoothedPose = false // Snap immediately on resume / fullscreen return (zero stale drift!)
                lock.notifyAll()
            }
        }
    }

    fun requestImmediateRefresh() {
        synchronized(lock) {
            immediateRefreshRequested = true
            lock.notifyAll()
        }
    }

    fun onResize(width: Int, height: Int) {
        synchronized(lock) {
            pendingWidth = max(width, 1)
            pendingHeight = max(height, 1)
            sizeDirty = true
            immediateRefreshRequested = true
            lock.notifyAll()
        }
    }

    fun requestExitAndWait() {
        synchronized(lock) {
            running = false
            paused = false
            lock.notifyAll()
        }
        try {
            join(1500L)
        } catch (_: InterruptedException) {
            interrupt()
        }
    }

    override fun run() {
        if (!initEgl()) {
            Log.e(TAG, "Failed to initialize EGL / OpenGL ES 3.0 context.")
            releaseEgl()
            return
        }

        try {
            if (!initGlResources()) {
                Log.e(TAG, "Failed to initialize OpenGL ES 3.0 gastric resources.")
                return
            }

            while (running) {
                var w = 0
                var h = 0
                var needResize = false
                var shouldContinue = true
                synchronized(lock) {
                    while (running && paused) {
                        try {
                            lock.wait(200L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                    if (!running) {
                        shouldContinue = false
                    } else {
                        w = pendingWidth
                        h = pendingHeight
                        needResize = sizeDirty
                        sizeDirty = false
                    }
                }
                if (!shouldContinue) break

                val frameStartMs = android.os.SystemClock.elapsedRealtime()
                if (needResize || w != surfaceWidth || h != surfaceHeight) {
                    rebuildFramebuffers(w, h)
                }

                if (rtWidth > 1 && rtHeight > 1 && surfaceWidth > 1 && surfaceHeight > 1 && sceneFbo != 0) {
                    renderFrame(rtWidth, rtHeight, surfaceWidth, surfaceHeight)
                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                }

                val wasImmediate = immediateRefreshRequested
                immediateRefreshRequested = false
                val curStation = renderState.stationPos
                val curYaw = renderState.lookYaw
                val curPitch = renderState.lookPitch
                val curZone = renderState.bodyZone
                val curWall = renderState.bodyWallPreset
                val cameraMoving = (curStation != lastTrackedStationPos) ||
                    (curYaw != lastTrackedYaw) ||
                    (curPitch != lastTrackedPitch) ||
                    (curZone != lastTrackedBodyZone) ||
                    (curWall != lastTrackedWallPreset)
                lastTrackedStationPos = curStation
                lastTrackedYaw = curYaw
                lastTrackedPitch = curPitch
                lastTrackedBodyZone = curZone
                lastTrackedWallPreset = curWall

                if (!wasImmediate) {
                    val isActive = renderState.isActiveSignal || renderState.activeBolusCount > 0 || cameraMoving
                    val targetIntervalMs = when {
                        renderState.reducedMotion -> REDUCED_FRAME_INTERVAL_MS
                        isActive -> ACTIVE_FRAME_INTERVAL_MS
                        else -> IDLE_FRAME_INTERVAL_MS
                    }
                    val elapsedMs = android.os.SystemClock.elapsedRealtime() - frameStartMs
                    val sleepMs = targetIntervalMs - elapsedMs
                    if (sleepMs > 2L) {
                        synchronized(lock) {
                            if (running && !paused && !sizeDirty && !immediateRefreshRequested) {
                                try {
                                    lock.wait(sleepMs)
                                } catch (_: InterruptedException) {
                                    // ignore
                                }
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error in GastricGlRenderThread", t)
        } finally {
            releaseGlResources()
            releaseEgl()
        }
    }

    // =========================================================================
    // EGL 1.4 + OPENGL ES 3.0 INITIALIZATION
    // =========================================================================

    private fun initEgl(): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false

        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        var ok = EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
        if (!ok) {
            val fallbackAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            ok = EGL14.eglChooseConfig(eglDisplay, fallbackAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
        }
        if (!ok) return false
        val config = configs[0] ?: return false

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, surfaceAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
        EGL14.eglSwapInterval(eglDisplay, 1)
        return true
    }

    private fun releaseEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    // =========================================================================
    // SHADERS, MESHES, 8-TEXTURE HISTOLOGICAL ATLAS & OFFSCREEN FBO PIPELINE
    // =========================================================================

    private fun initGlResources(): Boolean {
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        useHalfFloatColor = ext.contains("GL_EXT_color_buffer_half_float") || ext.contains("GL_EXT_color_buffer_float")

        mucosaProgram = buildProgram(GastricShaders.MUCOSA_VERT, GastricShaders.MUCOSA_FRAG, "Mucosa")
        bolusProgram = buildProgram(GastricShaders.BOLUS_VERT, GastricShaders.BOLUS_FRAG, "Bolus")
        fluidProgram = buildProgram(GastricShaders.FLUID_VERT, GastricShaders.FLUID_FRAG, "Fluid")
        bloomExtractProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_EXTRACT_FRAG, "BloomExtract")
        bloomBlurProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_BLUR_FRAG, "BloomBlur")
        lensCompositeProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.LENS_COMPOSITE_FRAG, "LensComposite")

        if (mucosaProgram == 0 || bolusProgram == 0 || fluidProgram == 0 || bloomExtractProgram == 0 || bloomBlurProgram == 0 || lensCompositeProgram == 0) {
            return false
        }

        // Cache uniform locations & bind fixed texture sampler slots once (strictly matching Contract #8 & #50)
        GLES30.glUseProgram(mucosaProgram)
        mLocViewProj = GLES30.glGetUniformLocation(mucosaProgram, "uViewProj")
        mLocTimeAudio = GLES30.glGetUniformLocation(mucosaProgram, "uTimeAudio")
        mLocMotility = GLES30.glGetUniformLocation(mucosaProgram, "uMotility")
        mLocFluidInfo = GLES30.glGetUniformLocation(mucosaProgram, "uFluidInfo")
        mLocPeristalsis = GLES30.glGetUniformLocation(mucosaProgram, "uPeristalsis")
        mLocCardiaWave = GLES30.glGetUniformLocation(mucosaProgram, "uCardiaWave")
        mLocFluidChem = GLES30.glGetUniformLocation(mucosaProgram, "uFluidChem")
        mLocCamPos = GLES30.glGetUniformLocation(mucosaProgram, "uCamPos")
        mLocCamRight = GLES30.glGetUniformLocation(mucosaProgram, "uCamRight")
        mLocCamUp = GLES30.glGetUniformLocation(mucosaProgram, "uCamUp")
        mLocCamForward = GLES30.glGetUniformLocation(mucosaProgram, "uCamForward")
        setSamplerIfPresent(mucosaProgram, "uAlbedoTex", 0)
        setSamplerIfPresent(mucosaProgram, "uNormalTex", 1)
        setSamplerIfPresent(mucosaProgram, "uHeightTex", 2)
        setSamplerIfPresent(mucosaProgram, "uRoughnessTex", 3)
        setSamplerIfPresent(mucosaProgram, "uFoamTex", 4)
        setSamplerIfPresent(mucosaProgram, "uAntrumAlbedoTex", 7)
        setSamplerIfPresent(mucosaProgram, "uEsophagusAlbedoTex", 8)
        setSamplerIfPresent(mucosaProgram, "uDuodenumAlbedoTex", 9)

        GLES30.glUseProgram(bolusProgram)
        bLocViewProj = GLES30.glGetUniformLocation(bolusProgram, "uViewProj")
        bLocTimeAudio = GLES30.glGetUniformLocation(bolusProgram, "uTimeAudio")
        bLocFluidInfo = GLES30.glGetUniformLocation(bolusProgram, "uFluidInfo")
        bLocCamPos = GLES30.glGetUniformLocation(bolusProgram, "uCamPos")
        bLocCamRight = GLES30.glGetUniformLocation(bolusProgram, "uCamRight")
        bLocCamUp = GLES30.glGetUniformLocation(bolusProgram, "uCamUp")
        bLocCamForward = GLES30.glGetUniformLocation(bolusProgram, "uCamForward")

        GLES30.glUseProgram(fluidProgram)
        fLocViewProj = GLES30.glGetUniformLocation(fluidProgram, "uViewProj")
        fLocTimeAudio = GLES30.glGetUniformLocation(fluidProgram, "uTimeAudio")
        fLocFluidInfo = GLES30.glGetUniformLocation(fluidProgram, "uFluidInfo")
        fLocFluidChem = GLES30.glGetUniformLocation(fluidProgram, "uFluidChem")
        fLocFluidFlow = GLES30.glGetUniformLocation(fluidProgram, "uFluidFlow")
        fLocCamPos = GLES30.glGetUniformLocation(fluidProgram, "uCamPos")
        fLocCamRight = GLES30.glGetUniformLocation(fluidProgram, "uCamRight")
        fLocCamUp = GLES30.glGetUniformLocation(fluidProgram, "uCamUp")
        fLocCamForward = GLES30.glGetUniformLocation(fluidProgram, "uCamForward")
        fLocViewport = GLES30.glGetUniformLocation(fluidProgram, "uViewportSize")
        fLocNearFar = GLES30.glGetUniformLocation(fluidProgram, "uNearFar")
        fLocBubbleAct = GLES30.glGetUniformLocation(fluidProgram, "uBubbleActivity")
        setSamplerIfPresent(fluidProgram, "uFoamTex", 4)
        setSamplerIfPresent(fluidProgram, "uSceneColorTex", 5)
        setSamplerIfPresent(fluidProgram, "uSceneDepthTex", 6)

        GLES30.glUseProgram(bloomExtractProgram)
        beLocTexelSize = GLES30.glGetUniformLocation(bloomExtractProgram, "uTexelSize")
        setSamplerIfPresent(bloomExtractProgram, "uSceneTex", 0)

        GLES30.glUseProgram(bloomBlurProgram)
        bbLocDirection = GLES30.glGetUniformLocation(bloomBlurProgram, "uDirection")
        setSamplerIfPresent(bloomBlurProgram, "uInputTex", 0)

        GLES30.glUseProgram(lensCompositeProgram)
        lcLocViewport = GLES30.glGetUniformLocation(lensCompositeProgram, "uViewportSize")
        lcLocLensParams = GLES30.glGetUniformLocation(lensCompositeProgram, "uLensParams")
        setSamplerIfPresent(lensCompositeProgram, "uSceneTex", 0)
        setSamplerIfPresent(lensCompositeProgram, "uBloomTex", 1)
        GLES30.glUseProgram(0)

        // Upload cached immutable CPU meshes into this EGL context (<2 ms on Inline <-> Fullscreen toggle!)
        mucosaMesh = GastricMeshBuilder.uploadMucosaMesh(GastricMeshBuilder.getCachedMucosaMesh())
        scopeMesh = GastricMeshBuilder.uploadMucosaMesh(GastricMeshBuilder.getCachedScopeMesh())
        fluidMesh = GastricMeshBuilder.uploadFluidMesh(GastricMeshBuilder.getCachedFluidMesh())
        bolusMesh = GastricMeshBuilder.uploadInstancedBolusMesh(GastricMeshBuilder.getCachedBolusMesh())

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        emptyVao = vaos[0]

        // Load all 8 multi-zone histological PBR textures from assets/textures/
        textures = GastricTextureLoader.loadAll(appContext)
        return true
    }

    private fun setSamplerIfPresent(program: Int, name: String, unit: Int) {
        val loc = GLES30.glGetUniformLocation(program, name)
        if (loc >= 0) GLES30.glUniform1i(loc, unit)
    }

    private fun rebuildFramebuffers(width: Int, height: Int) {
        releaseFramebuffers()
        surfaceWidth = max(width, 2)
        surfaceHeight = max(height, 2)
        val maxDim = max(surfaceWidth, surfaceHeight)
        val scale = if (maxDim > MAX_INTERNAL_RT_DIM) {
            MAX_INTERNAL_RT_DIM.toFloat() / maxDim.toFloat()
        } else {
            1f
        }
        rtWidth = max((surfaceWidth * scale).toInt(), 2)
        rtHeight = max((surfaceHeight * scale).toInt(), 2)
        bloomWidth = max(rtWidth / 4, 2)
        bloomHeight = max(rtHeight / 4, 2)

        if (useHalfFloatColor) {
            if (!createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = true)) {
                releaseFramebuffers()
                useHalfFloatColor = false
                createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = false)
            }
        } else {
            createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = false)
        }
    }

    private fun createFboSet(w: Int, h: Int, bw: Int, bh: Int, halfFloat: Boolean): Boolean {
        val internalFmt = if (halfFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val dataType = if (halfFloat) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE

        fun allocColorTex(tw: Int, th: Int): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, tw, th, 0, GLES30.GL_RGBA, dataType, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun allocDepthTex(tw: Int, th: Int): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_DEPTH_COMPONENT24,
                tw,
                th,
                0,
                GLES30.GL_DEPTH_COMPONENT,
                GLES30.GL_UNSIGNED_INT,
                null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun makeFbo(colorTex: Int, depthTex: Int): Int {
            val fbos = IntArray(1)
            GLES30.glGenFramebuffers(1, fbos, 0)
            val fbo = fbos[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, colorTex, 0)
            if (depthTex != 0) {
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, depthTex, 0)
            }
            val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            return if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) fbo else 0
        }

        sceneColorTex = allocColorTex(w, h)
        sceneDepthTex = allocDepthTex(w, h)
        sceneFbo = makeFbo(sceneColorTex, sceneDepthTex)

        // Color-only composite FBO prevents GLES 3.0 depth-texture feedback loop during Fluid Pass
        compositeColorTex = allocColorTex(w, h)
        compositeFbo = makeFbo(compositeColorTex, 0)

        bloomTexA = allocColorTex(bw, bh)
        bloomFboA = makeFbo(bloomTexA, 0)

        bloomTexB = allocColorTex(bw, bh)
        bloomFboB = makeFbo(bloomTexB, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return sceneFbo != 0 && compositeFbo != 0 && bloomFboA != 0 && bloomFboB != 0
    }

    private fun releaseFramebuffers() {
        val fbos = intArrayOf(sceneFbo, compositeFbo, bloomFboA, bloomFboB).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
        val texs = intArrayOf(sceneColorTex, sceneDepthTex, compositeColorTex, bloomTexA, bloomTexB).filter { it != 0 }.toIntArray()
        if (texs.isNotEmpty()) GLES30.glDeleteTextures(texs.size, texs, 0)
        sceneFbo = 0; compositeFbo = 0; bloomFboA = 0; bloomFboB = 0
        sceneColorTex = 0; sceneDepthTex = 0; compositeColorTex = 0; bloomTexA = 0; bloomTexB = 0
    }

    private fun releaseGlResources() {
        releaseFramebuffers()
        mucosaMesh?.release(); mucosaMesh = null
        scopeMesh?.release(); scopeMesh = null
        fluidMesh?.release(); fluidMesh = null
        bolusMesh?.release(); bolusMesh = null
        if (emptyVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(emptyVao), 0)
            emptyVao = 0
        }
        textures?.release(); textures = null
        listOf(mucosaProgram, bolusProgram, fluidProgram, bloomExtractProgram, bloomBlurProgram, lensCompositeProgram)
            .filter { it != 0 }
            .forEach { GLES30.glDeleteProgram(it) }
        mucosaProgram = 0; bolusProgram = 0; fluidProgram = 0
        bloomExtractProgram = 0; bloomBlurProgram = 0; lensCompositeProgram = 0
    }

    // =========================================================================
    // 4-PASS CLINICAL WHITE-LIGHT ENDOSCOPY PIPELINE
    // =========================================================================

    private fun renderFrame(w: Int, h: Int, outW: Int, outH: Int) {
        val tex = textures ?: return
        val mMesh = mucosaMesh ?: return
        val fMesh = fluidMesh ?: return

        val timeSec = renderState.timeSec
        val audioEnv = renderState.audioEnvelope.coerceIn(0f, 1f)
        val rugaeAmp = renderState.rugaeAmplitude.coerceIn(0f, 1f)
        val rugaeContraction = renderState.rugaeContraction.coerceIn(0f, 1f)
        val periPhase = renderState.peristalsisPhase
        val periWaveS = renderState.peristalsisWaveS.coerceIn(0.15f, 0.90f)
        val periWaveStr = renderState.peristalsisWaveStrength.coerceIn(0f, 1f)
        val cardiaAperture = renderState.cardiaAperture.coerceIn(0.05f, 1f)
        val esoWaveU = renderState.esophagusWaveU.coerceIn(0f, 1f)
        val esoWaveStr = renderState.esophagusWaveStrength.coerceIn(0f, 1f)
        val cavityDistension = renderState.cavityDistension.coerceIn(0f, 0.28f)
        val audioBeatPulse = renderState.audioBeatPulse.coerceIn(0f, 1f)
        val pylorusAperture = renderState.pylorusAperture.coerceIn(0f, 1f)
        val clench = renderState.clench.coerceIn(0f, 1f)
        val waveFreq = renderState.waveFreq
        val reverbWet = renderState.reverbWet.coerceIn(0f, 1f)
        val fluidLevel = renderState.fluidLevel.coerceIn(0f, 1f)
        val rawFluidY = renderState.fluidLevelY
        val fluidLevelY = if (rawFluidY.isFinite()) {
            rawFluidY.coerceIn(GastricMeshBuilder.MIN_FLUID_LEVEL_Y, GastricMeshBuilder.MAX_FLUID_LEVEL_Y)
        } else {
            GastricMeshBuilder.computeFluidLevelY(fluidLevel)
        }
        val fluidTintR = renderState.fluidColorTintR.coerceIn(0f, 1f)
        val fluidTintG = renderState.fluidColorTintG.coerceIn(0f, 1f)
        val fluidTintB = renderState.fluidColorTintB.coerceIn(0f, 1f)
        val fluidTurbidity = renderState.fluidTurbidity.coerceIn(0f, 1f)
        val fluidCarbonation = renderState.fluidCarbonation.coerceIn(0f, 1f)
        val fluidEmptyingFlow = renderState.fluidEmptyingFlow.coerceIn(0f, 1f)
        val sloshTilt = renderState.sloshTilt.coerceIn(-0.16f, 0.16f)
        val stationPos = renderState.stationPos.coerceIn(0f, 5f)
        val bodyZone = renderState.bodyZone.coerceIn(0f, 1f)
        val shakeX = renderState.camShakeX
        val shakeY = renderState.camShakeY
        val bubbleAct = renderState.bubbleActivity.coerceIn(0f, 1f)

        // Compute target off-center 3D endoscopic camera pose and softly damp wall-preset changes
        val targetPose = GastricCameraRig.evaluateLivePose(renderState)
        val nowNs = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((nowNs - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
        lastFrameNanos = nowNs

        val camEye: Vec3
        val camFwd: Vec3
        val camUp: Vec3
        val camRight: Vec3
        if (!hasSmoothedPose || renderState.reducedMotion || (targetPose.eye - smoothEye).length() > 1.35f) {
            smoothEye = targetPose.eye
            smoothFwd = targetPose.forward
            smoothUp = targetPose.up
            hasSmoothedPose = true
            camEye = targetPose.eye
            camFwd = targetPose.forward
            camRight = targetPose.right
            camUp = targetPose.up
        } else {
            val alpha = (1f - kotlin.math.exp(-dt * 12f)).coerceIn(0.05f, 1f)
            smoothEye = smoothEye * (1f - alpha) + targetPose.eye * alpha
            smoothFwd = (smoothFwd * (1f - alpha) + targetPose.forward * alpha).normalized()
            val rawUp = (smoothUp * (1f - alpha) + targetPose.up * alpha).normalized()
            camRight = smoothFwd.cross(rawUp).normalized()
            camUp = camRight.cross(smoothFwd).normalized()
            smoothUp = camUp
            camEye = smoothEye
            camFwd = smoothFwd
        }

        val aspect = w.toFloat() / max(h, 1).toFloat()
        Matrix.perspectiveM(
            projMatrix,
            0,
            GastricCameraRig.FOV_Y_DEG,
            aspect,
            GastricCameraRig.NEAR_PLANE,
            GastricCameraRig.FAR_PLANE,
        )
        Matrix.setLookAtM(
            viewMatrix,
            0,
            camEye.x, camEye.y, camEye.z,
            camEye.x + camFwd.x, camEye.y + camFwd.y, camEye.z + camFwd.z,
            camUp.x, camUp.y, camUp.z,
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // Bind all 8 multi-zone histological PBR textures to their exact contract units (0..4, 7..9)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.albedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.normalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.heightTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.roughnessTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.foamTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE7); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.antrumAlbedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE8); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.esophagusAlbedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE9); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.duodenumAlbedoTex)

        // ---------------------------------------------------------------------
        // PASS 1: 3D Asymmetric J-Stomach Mucosa + Optional Retroflexed Scope -> sceneFbo
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glClearColor(0.024f, 0.010f, 0.010f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        GLES30.glUseProgram(mucosaProgram)
        GLES30.glUniformMatrix4fv(mLocViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform4f(mLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
        GLES30.glUniform4f(mLocMotility, pylorusAperture, clench, waveFreq, reverbWet)
        GLES30.glUniform4f(mLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
        if (mLocPeristalsis >= 0) GLES30.glUniform4f(mLocPeristalsis, periWaveS, periWaveStr, cavityDistension, rugaeContraction)
        if (mLocCardiaWave >= 0) GLES30.glUniform4f(mLocCardiaWave, cardiaAperture, esoWaveU, esoWaveStr, audioBeatPulse)
        if (mLocFluidChem >= 0) GLES30.glUniform4f(mLocFluidChem, fluidTintR, fluidTintG, fluidTintB, fluidTurbidity)
        GLES30.glUniform3f(mLocCamPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(mLocCamRight, camRight.x, camRight.y, camRight.z)
        GLES30.glUniform3f(mLocCamUp, camUp.x, camUp.y, camUp.z)
        GLES30.glUniform3f(mLocCamForward, camFwd.x, camFwd.y, camFwd.z)
        mMesh.draw()

        // Draw dark flexible retroflexed endoscope insertion shaft emerging from Cardia during Fundus J-turn
        if (targetPose.scopeVisible) {
            scopeMesh?.draw()
        }

        // ---------------------------------------------------------------------
        // PASS 1b: Instanced 3D Bolus / Chyme / Liquid Stream / CO2 Bubbles -> sceneFbo
        //          Depth test+write ON so streams in air occlude fluid, submerged food/chyme refracts
        //          beneath Pass 2 fluid, and boluses depth-clip cleanly through Cardia & Pylorus!
        // ---------------------------------------------------------------------
        val bMesh = bolusMesh
        if (bMesh != null && bolusProgram != 0) {
            var bolusCount = 0
            synchronized(renderState.bolusLock) {
                bolusCount = renderState.activeBolusCount.coerceIn(0, GastricMeshBuilder.MAX_BOLUS_PARTICLES)
                if (bolusCount > 0) {
                    System.arraycopy(
                        renderState.bolusRenderData,
                        0,
                        bolusLocalCopy,
                        0,
                        bolusCount * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS,
                    )
                }
            }
            if (bolusCount > 0) {
                bolusInstanceBuf.position(0)
                bolusInstanceBuf.put(bolusLocalCopy, 0, bolusCount * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS)
                bolusInstanceBuf.position(0)

                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthMask(true)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
                GLES30.glFrontFace(GLES30.GL_CCW)

                GLES30.glUseProgram(bolusProgram)
                if (bLocViewProj >= 0) GLES30.glUniformMatrix4fv(bLocViewProj, 1, false, viewProjMatrix, 0)
                if (bLocTimeAudio >= 0) GLES30.glUniform4f(bLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
                if (bLocFluidInfo >= 0) GLES30.glUniform4f(bLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
                if (bLocCamPos >= 0) GLES30.glUniform3f(bLocCamPos, camEye.x, camEye.y, camEye.z)
                if (bLocCamRight >= 0) GLES30.glUniform3f(bLocCamRight, camRight.x, camRight.y, camRight.z)
                if (bLocCamUp >= 0) GLES30.glUniform3f(bLocCamUp, camUp.x, camUp.y, camUp.z)
                if (bLocCamForward >= 0) GLES30.glUniform3f(bLocCamForward, camFwd.x, camFwd.y, camFwd.z)
                bMesh.drawInstanced(bolusInstanceBuf, bolusCount)
            }
        }

        // ---------------------------------------------------------------------
        // SNAPSHOT COPY: Blit sceneFbo color -> compositeFbo (zero depth-feedback loop!)
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, sceneFbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, compositeFbo)
        GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)

        // ---------------------------------------------------------------------
        // PASS 2: Strictly Horizontal Gravity-Locked Clear Mucus Lake -> compositeFbo
        //         Reads sceneColorTex(5) + sceneDepthTex(6) cleanly for exact 3D wall intersection!
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, compositeFbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneDepthTex)

        GLES30.glUseProgram(fluidProgram)
        GLES30.glUniformMatrix4fv(fLocViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform4f(fLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
        GLES30.glUniform4f(fLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
        if (fLocFluidChem >= 0) GLES30.glUniform4f(fLocFluidChem, fluidTintR, fluidTintG, fluidTintB, fluidTurbidity)
        if (fLocFluidFlow >= 0) GLES30.glUniform4f(fLocFluidFlow, fluidCarbonation, fluidEmptyingFlow, sloshTilt, audioBeatPulse)
        GLES30.glUniform3f(fLocCamPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(fLocCamRight, camRight.x, camRight.y, camRight.z)
        GLES30.glUniform3f(fLocCamUp, camUp.x, camUp.y, camUp.z)
        GLES30.glUniform3f(fLocCamForward, camFwd.x, camFwd.y, camFwd.z)
        GLES30.glUniform2f(fLocViewport, w.toFloat(), h.toFloat())
        GLES30.glUniform2f(fLocNearFar, GastricCameraRig.NEAR_PLANE, GastricCameraRig.FAR_PLANE)
        GLES30.glUniform1f(fLocBubbleAct, bubbleAct)
        fMesh.draw()

        // Unbind scene textures before bloom & lens composite passes
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        // ---------------------------------------------------------------------
        // PASS 3: Quarter-Res Gentle Biological Specular Bloom (Extract -> H -> V)
        // ---------------------------------------------------------------------
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(emptyVao)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES30.glUseProgram(bloomExtractProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, compositeColorTex)
        GLES30.glUniform2f(beLocTexelSize, 1.0f / w.toFloat(), 1.0f / h.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
        GLES30.glUseProgram(bloomBlurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform2f(bbLocDirection, 1.85f / bloomWidth.toFloat(), 0.0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glUseProgram(bloomBlurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB)
        GLES30.glUniform2f(bbLocDirection, 0.0f, 1.85f / bloomHeight.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // ---------------------------------------------------------------------
        // PASS 4: Square 1:1 Clinical Rounded-Octagon Endoscopic Lens Composite
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, outW, outH)
        GLES30.glUseProgram(lensCompositeProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, compositeColorTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform2f(lcLocViewport, outW.toFloat(), outH.toFloat())
        GLES30.glUniform4f(lcLocLensParams, timeSec, fluidLevel, shakeX, shakeY)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
    }

    // =========================================================================
    // SHADER COMPILATION & LINKING
    // =========================================================================

    private fun compileShader(type: Int, source: String, label: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) return 0
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            Log.e(TAG, "Shader compile error [$label]:\n$log")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun buildProgram(vertSrc: String, fragSrc: String, label: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc, "$label.vert")
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc, "$label.frag")
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        if (prog == 0) {
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return 0
        }
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        val linked = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            Log.e(TAG, "Program link error [$label]:\n$log")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }
}
