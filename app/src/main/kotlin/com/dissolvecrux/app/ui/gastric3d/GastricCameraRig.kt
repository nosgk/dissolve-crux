package com.dissolvecrux.app.ui.gastric3d

import com.dissolvecrux.app.ui.gastric3d.anatomy.AnatVec3
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM clinical endoscopic camera rig operating strictly in glTF/Filament Y-Up SI meters
 * against [GastricAnatomyContract].
 *
 * Maps all 6 canonical stations (`0=Cardia .. 5=Pylorus`), Body sub-zones (`UPPER/MID/LOWER`),
 * and 5 Body wall presets (`PANORAMIC/GREATER/LESSER/ANTERIOR/POSTERIOR`) 1:1 to blueprint §3.5
 * while guaranteeing `>= 0.008 m` wall clearance, dry eye position above `500 mL` (`Y > -0.0180 m`),
 * and smooth wall-safe Auto-Tour interpolation.
 *
 * Strictly zero `android.*` and zero `com.google.android.filament.*` imports.
 */
object GastricCameraRig {
    const val STATION_CARDIA = 0
    const val STATION_FUNDUS = 1
    const val STATION_BODY = 2
    const val STATION_ANGLE = 3
    const val STATION_ANTRUM = 4
    const val STATION_PYLORUS = 5
    const val STATION_DUODENUM = 6
    const val MAX_STATION_INDEX = STATION_DUODENUM

    const val WALL_PANORAMIC = 0
    const val WALL_GREATER = 1
    const val WALL_LESSER = 2
    const val WALL_ANTERIOR = 3
    const val WALL_POSTERIOR = 4

    const val DUOD_D1_BULB = 0
    const val DUOD_D2_PAPILLA = 1
    const val DUOD_D3_HORIZ = 2

    /** Locked Olympus GIF-H190 optics in SI meters (§3.4). */
    const val FOV_Y_DEG = 104.0f
    const val NEAR_PLANE_M = 0.002f
    const val FAR_PLANE_M = 0.80f

    /** Legacy alias constants preserved for transitional compatibility. */
    const val NEAR_PLANE = NEAR_PLANE_M
    const val FAR_PLANE = FAR_PLANE_M

    /** Minimum dry eye height in SI meters (strictly above 500 mL postprandial fluid `-0.0180 m`). */
    const val MIN_DRY_EYE_Y_M = -0.0175f

    /** Maximum handheld micro-tremor displacement in SI meters (`±1.2 mm`). */
    private const val MAX_HANDHELD_SHAKE_M = 0.0012f

    data class CameraPose(
        val eye: AnatVec3,
        val target: AnatVec3,
        val forward: AnatVec3,
        val right: AnatVec3,
        val up: AnatVec3,
        val fovYDeg: Float,
        val isRetroflexed: Boolean,
        val scopeVisible: Boolean,
    )

    private data class BaseStationPose(
        val eye: AnatVec3,
        val forward: AnatVec3,
        val up: AnatVec3,
        val targetDist: Float,
        val axialS: Float,
        val gOffset: Float,
        val aOffset: Float,
        val isRetroflexed: Boolean,
    )

    /** Evaluates the canonical off-center clinical pose (SI meters) for an integer station `0..6`. */
    fun evaluateStationPose(
        stationIndex: Int,
        bodyZone: Float = 0.50f,
        bodyWallPreset: Int = WALL_PANORAMIC,
        contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
        duodenumPreset: Int = -1,
    ): CameraPose {
        val clampedIdx = stationIndex.coerceIn(0, MAX_STATION_INDEX)
        val effectiveSubPreset = if (clampedIdx == STATION_DUODENUM) {
            if (duodenumPreset in 0..2) duodenumPreset else bodyWallPreset.coerceIn(0, 2)
        } else {
            bodyWallPreset
        }
        val base = buildBaseStationPose(clampedIdx, bodyZone, effectiveSubPreset, contract)
        return finalizePose(
            eye = base.eye,
            forward = base.forward,
            upHint = base.up,
            targetDist = base.targetDist,
            lookYaw = 0f,
            lookPitch = 0f,
            freeCamForwardM = 0f,
            shakeX = 0f,
            shakeY = 0f,
            rollRad = 0f,
            isRetroflexed = base.isRetroflexed,
            scopeVisible = false,
            fovYDeg = contract.optics.fovDeg,
            contract = contract,
            stationPos = clampedIdx.toFloat(),
        )
    }

    /**
     * Evaluates the live interpolated endoscopic camera pose (SI meters) for any continuous
     * `stationPos in [0..6]`, continuous `smoothDuodenumPreset in [0..2]` (D1 -> D2 -> D3 spline glide),
     * smooth Body wall-preset crossfade, additive look rotation (`lookYaw`, `lookPitch`),
     * and wall-safe free-camera forward/backward travel (`freeCamForwardM`).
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
        contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
        duodenumPreset: Int = DUOD_D2_PAPILLA,
        smoothDuodenumPreset: Float = duodenumPreset.toFloat(),
        prevBodyWallPreset: Int = bodyWallPreset,
        bodyWallTransitionT: Float = 1.0f,
        freeCamForwardM: Float = 0f,
        fovBoostDeg: Float = 0f,
    ): CameraPose {
        val clamped = stationPos.coerceIn(0f, MAX_STATION_INDEX.toFloat())
        val idx0 = min(clamped.toInt(), MAX_STATION_INDEX - 1)
        val idx1 = idx0 + 1
        val frac = (clamped - idx0.toFloat()).coerceIn(0f, 1f)
        val smoothT = frac * frac * (3f - 2f * frac)

        fun resolveBase(idx: Int): BaseStationPose = when (idx) {
            STATION_DUODENUM -> buildSmoothDuodenumPose(smoothDuodenumPreset.coerceIn(0f, 2f), contract)
            STATION_BODY -> buildSmoothBodyWallPose(bodyZone, prevBodyWallPreset, bodyWallPreset, bodyWallTransitionT, contract)
            else -> buildBaseStationPose(idx, bodyZone, bodyWallPreset, contract)
        }

        val p0 = resolveBase(idx0)
        val p1 = if (frac <= 1e-5f) p0 else resolveBase(idx1)

        // Wall-safe 3D camera path interpolation:
        // - S0 (Cardia) <-> S1 (Fundus): quadratic Bezier threading cleanly through Cardia collar
        // - S1 (Fundus) .. S6 (Duodenum): centerline-relative (s, gOff, aOff) around J-bend, Pyloric Canal & Flexures
        val eye = if (frac <= 1e-5f) {
            p0.eye
        } else if (frac >= 1f - 1e-5f) {
            p1.eye
        } else if (idx0 == STATION_CARDIA && idx1 == STATION_FUNDUS) {
            val viaCardia = contract.cardiaJunction.collarCenterVec
            val omt = 1f - smoothT
            p0.eye * (omt * omt) + viaCardia * (2f * omt * smoothT) + p1.eye * (smoothT * smoothT)
        } else {
            val sMid = p0.axialS + (p1.axialS - p0.axialS) * smoothT
            val gMid = p0.gOffset + (p1.gOffset - p0.gOffset) * smoothT
            val aMid = p0.aOffset + (p1.aOffset - p0.aOffset) * smoothT
            val fMid = contract.sampleCenterline(sMid)
            val rawEye = fMid.pos + fMid.greaterDir * gMid + fMid.anteriorDir * aMid
            clampEyeWallSafe(rawEye, sMid, contract)
        }

        val fwd = if (frac <= 1e-5f) p0.forward else slerpDirection(p0.forward, p1.forward, smoothT, hingeBias = AnatVec3(1f, 0.1f, 0f))
        val upHint = if (frac <= 1e-5f) p0.up else slerpDirection(p0.up, p1.up, smoothT, hingeBias = AnatVec3.UP)
        val targetDist = p0.targetDist + (p1.targetDist - p0.targetDist) * smoothT

        val isRetro = if (smoothT < 0.5f) p0.isRetroflexed else p1.isRetroflexed

        return finalizePose(
            eye = eye,
            forward = fwd,
            upHint = upHint,
            targetDist = targetDist,
            lookYaw = lookYaw,
            lookPitch = lookPitch,
            freeCamForwardM = freeCamForwardM,
            shakeX = shakeX,
            shakeY = shakeY,
            rollRad = rollRad,
            isRetroflexed = isRetro,
            scopeVisible = false,
            fovYDeg = (contract.optics.fovDeg + fovBoostDeg.coerceIn(0f, 7.0f)),
            contract = contract,
            stationPos = clamped,
        )
    }

    /** Convenience overload reading directly from a [GastricRenderState] snapshot. */
    fun evaluateLivePose(
        state: GastricRenderState,
        contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
    ): CameraPose = evaluateLivePose(
        stationPos = state.stationPos,
        bodyZone = state.bodyZone,
        bodyWallPreset = state.bodyWallPreset,
        lookYaw = state.lookYaw,
        lookPitch = state.lookPitch,
        shakeX = state.camShakeX,
        shakeY = state.camShakeY,
        rollRad = state.camRollRad,
        contract = contract,
        duodenumPreset = state.duodenumPreset,
        smoothDuodenumPreset = state.smoothDuodenumPreset,
        prevBodyWallPreset = state.prevBodyWallPreset,
        bodyWallTransitionT = state.bodyWallTransitionT,
        freeCamForwardM = state.freeCamForwardM,
        fovBoostDeg = state.transitionFovBoostDeg,
    )

    private fun buildSmoothDuodenumPose(
        smoothPreset: Float,
        contract: GastricAnatomyContract,
    ): BaseStationPose {
        val c = smoothPreset.coerceIn(0f, 2f)
        val i0 = min(c.toInt(), 1)
        val i1 = i0 + 1
        val frac = (c - i0.toFloat()).coerceIn(0f, 1f)
        if (frac <= 1e-4f) return buildBaseStationPose(STATION_DUODENUM, 0.5f, i0, contract)
        if (frac >= 1f - 1e-4f) return buildBaseStationPose(STATION_DUODENUM, 0.5f, i1, contract)
        val t = frac * frac * (3f - 2f * frac)
        val p0 = buildBaseStationPose(STATION_DUODENUM, 0.5f, i0, contract)
        val p1 = buildBaseStationPose(STATION_DUODENUM, 0.5f, i1, contract)
        val sMid = p0.axialS + (p1.axialS - p0.axialS) * t
        val gMid = p0.gOffset + (p1.gOffset - p0.gOffset) * t
        val aMid = p0.aOffset + (p1.aOffset - p0.aOffset) * t
        val fMid = contract.sampleCenterline(sMid)
        val eye = clampEyeWallSafe(fMid.pos + fMid.greaterDir * gMid + fMid.anteriorDir * aMid, sMid, contract)
        return BaseStationPose(
            eye = eye,
            forward = slerpDirection(p0.forward, p1.forward, t, AnatVec3.UP),
            up = slerpDirection(p0.up, p1.up, t, AnatVec3.UP),
            targetDist = p0.targetDist + (p1.targetDist - p0.targetDist) * t,
            axialS = sMid,
            gOffset = gMid,
            aOffset = aMid,
            isRetroflexed = false,
        )
    }

    private fun buildSmoothBodyWallPose(
        bodyZone: Float,
        prevWall: Int,
        currWall: Int,
        rawT: Float,
        contract: GastricAnatomyContract,
    ): BaseStationPose {
        val t = rawT.coerceIn(0f, 1f)
        if (prevWall == currWall || t >= 1f - 1e-4f) {
            return buildBaseStationPose(STATION_BODY, bodyZone, currWall, contract)
        }
        if (t <= 1e-4f) {
            return buildBaseStationPose(STATION_BODY, bodyZone, prevWall, contract)
        }
        val st = t * t * (3f - 2f * t)
        val p0 = buildBaseStationPose(STATION_BODY, bodyZone, prevWall, contract)
        val p1 = buildBaseStationPose(STATION_BODY, bodyZone, currWall, contract)
        val sMid = p0.axialS + (p1.axialS - p0.axialS) * st
        val gMid = p0.gOffset + (p1.gOffset - p0.gOffset) * st
        val aMid = p0.aOffset + (p1.aOffset - p0.aOffset) * st
        val fMid = contract.sampleCenterline(sMid)
        val eye = clampEyeWallSafe(fMid.pos + fMid.greaterDir * gMid + fMid.anteriorDir * aMid, sMid, contract)
        return BaseStationPose(
            eye = eye,
            forward = slerpDirection(p0.forward, p1.forward, st, AnatVec3.UP),
            up = slerpDirection(p0.up, p1.up, st, AnatVec3.UP),
            targetDist = p0.targetDist + (p1.targetDist - p0.targetDist) * st,
            axialS = sMid,
            gOffset = gMid,
            aOffset = aMid,
            isRetroflexed = false,
        )
    }

    private fun buildBaseStationPose(
        stationIndex: Int,
        bodyZoneRaw: Float,
        bodyWallPreset: Int,
        contract: GastricAnatomyContract,
    ): BaseStationPose {
        val bodyZone = bodyZoneRaw.coerceIn(0f, 1f)
        val spec = contract.cameraStationForIndex(stationIndex, bodyWallPreset)
        var eye = spec.eyeVec
        var target = spec.targetVec
        val up = spec.upVec

        val nominalS = closestCenterlineS(eye, contract)
        if (stationIndex == STATION_BODY && abs(bodyZone - 0.50f) > 1e-4f) {
            // Slide S2a-S2e smoothly along Gastric Body (v2: [0.135, 0.255], v1: [0.24, 0.44])
            val minBodyS = if (contract.isV2) 0.135f else 0.24f
            val maxBodyS = if (contract.isV2) 0.255f else 0.44f
            val spanS = maxBodyS - minBodyS
            val shiftedS = (nominalS + (bodyZone - 0.50f) * spanS).coerceIn(minBodyS, maxBodyS)
            val fOrig = contract.sampleCenterline(nominalS)
            val fNew = contract.sampleCenterline(shiftedS)
            val shift = fNew.pos - fOrig.pos
            val shiftedEye = eye + shift
            val dryEye = if (shiftedEye.y < MIN_DRY_EYE_Y_M) {
                AnatVec3(shiftedEye.x, MIN_DRY_EYE_Y_M, shiftedEye.z)
            } else {
                shiftedEye
            }
            eye = clampEyeWallSafe(dryEye, shiftedS, contract)
            target += shift
        }

        val axialS = if (stationIndex == STATION_CARDIA) contract.landmarks.cardiaS else closestCenterlineS(eye, contract)
        if (stationIndex != STATION_CARDIA) {
            eye = clampEyeWallSafe(eye, axialS, contract)
        }
        val frame = contract.sampleCenterline(axialS)
        val rel = eye - frame.pos
        val gOff = rel.dot(frame.greaterDir)
        val aOff = rel.dot(frame.anteriorDir)
        val delta = target - eye

        return BaseStationPose(
            eye = eye,
            forward = delta.normalized(),
            up = up,
            targetDist = max(delta.length(), 0.015f),
            axialS = axialS,
            gOffset = gOff,
            aOffset = aOff,
            isRetroflexed = spec.retroflex,
        )
    }

    private fun closestCenterlineS(point: AnatVec3, contract: GastricAnatomyContract): Float {
        var bestS = 0.35f
        var bestDistSq = Float.POSITIVE_INFINITY
        for (node in contract.sampledNodes) {
            val dSq = (point - AnatVec3.fromList(node.pos)).lengthSq()
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestS = node.s
            }
        }
        var refinedS = bestS
        var refinedDistSq = bestDistSq
        for (k in -4..4) {
            val sCand = (bestS + k * 0.002f).coerceIn(0.01f, 0.99f)
            val dSq = (point - contract.sampleCenterline(sCand).pos).lengthSq()
            if (dSq < refinedDistSq) {
                refinedDistSq = dSq
                refinedS = sCand
            }
        }
        return refinedS.coerceIn(0.05f, 0.96f)
    }

    private fun clampEyeWallSafe(
        rawEye: AnatVec3,
        s: Float,
        contract: GastricAnatomyContract,
    ): AnatVec3 {
        val frame = contract.sampleCenterline(s)
        val rel = rawEye - frame.pos
        val g = rel.dot(frame.greaterDir)
        val a = rel.dot(frame.anteriorDir)
        val rDist = sqrt(g * g + a * a)
        if (rDist < 1e-6f) return rawEye
        val theta = atan2(a, g)
        val wallR = contract.evaluateRadius(s, theta)
        val maxAllowedR = (wallR - (GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M + 0.0004f)).coerceAtLeast(0.001f)
        if (rDist <= maxAllowedR) return rawEye
        val scale = maxAllowedR / rDist
        val axialProj = rel.dot(frame.tangent)
        return frame.pos + frame.tangent * axialProj + frame.greaterDir * (g * scale) + frame.anteriorDir * (a * scale)
    }

    private fun finalizePose(
        eye: AnatVec3,
        forward: AnatVec3,
        upHint: AnatVec3,
        targetDist: Float,
        lookYaw: Float,
        lookPitch: Float,
        freeCamForwardM: Float,
        shakeX: Float,
        shakeY: Float,
        rollRad: Float,
        isRetroflexed: Boolean,
        scopeVisible: Boolean,
        fovYDeg: Float,
        contract: GastricAnatomyContract,
        stationPos: Float,
    ): CameraPose {
        val baseFwd = forward.normalized()
        val safeUpHint = if (abs(baseFwd.dot(upHint.normalized())) > 0.985f) {
            AnatVec3(0f, 0f, 1f)
        } else {
            upHint.normalized()
        }
        val baseRight = baseFwd.cross(safeUpHint).normalized()
        val baseUp = baseRight.cross(baseFwd).normalized()

        // Generous free-camera look range (supports touch-drag + Fullscreen Up/Down/Left/Right controls!)
        val clampedYaw = lookYaw.coerceIn(-1.25f, 1.25f)
        val clampedPitch = lookPitch.coerceIn(-0.85f, 0.85f)
        val cy = cos(clampedYaw)
        val sy = sin(clampedYaw)
        val cp = cos(clampedPitch)
        val sp = sin(clampedPitch)

        val yawFwd = (baseFwd * cy + baseRight * sy).normalized()
        val yawRight = (baseRight * cy - baseFwd * sy).normalized()
        val finalFwd = (yawFwd * cp + baseUp * sp).normalized()
        val pitchedUp = (baseUp * cp - yawFwd * sp).normalized()

        val cr = cos(rollRad)
        val sr = sin(rollRad)
        val finalRight = (yawRight * cr + pitchedUp * sr).normalized()
        val finalUp = finalRight.cross(finalFwd).normalized()

        // Wall-safe free-camera forward/backward travel along active view vector (strictly clamped inside lumen!)
        val movedEye = if (abs(freeCamForwardM) > 1e-5f) {
            val stepM = freeCamForwardM.coerceIn(-0.065f, 0.065f)
            val candidate = eye + finalFwd * stepM
            if (stationPos < 0.45f) {
                // In Esophagus: clamp radially to esophagus tube
                val esoCenter = contract.evaluateEsophagusCenter(0.16f)
                val esoAxis = contract.cardiaJunction.esoAxisUnit
                val relE = candidate - esoCenter
                val axE = relE.dot(esoAxis).coerceIn(-0.045f, 0.045f)
                val perpE = relE - esoAxis * relE.dot(esoAxis)
                val maxR = 0.0045f
                val pLen = perpE.length()
                val safePerp = if (pLen > maxR) perpE * (maxR / pLen) else perpE
                esoCenter + esoAxis * axE + safePerp
            } else {
                val candS = closestCenterlineS(candidate, contract)
                clampEyeWallSafe(candidate, candS, contract)
            }
        } else {
            eye
        }

        // Scale handheld micro-tremor capped strictly at ±1.2 mm
        val sx = (shakeX * 0.03f).coerceIn(-MAX_HANDHELD_SHAKE_M, MAX_HANDHELD_SHAKE_M)
        val syOff = (shakeY * 0.03f).coerceIn(-MAX_HANDHELD_SHAKE_M, MAX_HANDHELD_SHAKE_M)
        val finalEye = movedEye + finalRight * sx + finalUp * syOff
        val finalTarget = finalEye + finalFwd * max(targetDist, 0.015f)

        return CameraPose(
            eye = finalEye,
            target = finalTarget,
            forward = finalFwd,
            right = finalRight,
            up = finalUp,
            fovYDeg = fovYDeg,
            isRetroflexed = isRetroflexed,
            scopeVisible = scopeVisible,
        )
    }

    private fun slerpDirection(aRaw: AnatVec3, bRaw: AnatVec3, t: Float, hingeBias: AnatVec3): AnatVec3 {
        val a = aRaw.normalized()
        val b = bRaw.normalized()
        val d = a.dot(b).coerceIn(-1f, 1f)
        if (d > 0.9995f) return (a * (1f - t) + b * t).normalized()
        if (d < -0.92f) {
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
