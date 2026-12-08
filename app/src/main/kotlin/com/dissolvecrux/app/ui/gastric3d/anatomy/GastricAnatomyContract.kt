package com.dissolvecrux.app.ui.gastric3d.anatomy

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM 3D vector in glTF 2.0 / Filament Y-Up SI meters (Left Lateral Decubitus):
 * +X Anterior, -X Posterior, +Y Right (Gravity UP), -Y Left (Gravity DOWN), -Z Cranial, +Z Caudal.
 */
data class AnatVec3(
    val x: Float,
    val y: Float,
    val z: Float,
) {
    operator fun plus(o: AnatVec3): AnatVec3 = AnatVec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: AnatVec3): AnatVec3 = AnatVec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float): AnatVec3 = AnatVec3(x * s, y * s, z * s)
    operator fun unaryMinus(): AnatVec3 = AnatVec3(-x, -y, -z)

    fun dot(o: AnatVec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: AnatVec3): AnatVec3 = AnatVec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )

    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())

    fun normalized(): AnatVec3 {
        val len = length()
        return if (len > 1e-7f) AnatVec3(x / len, y / len, z / len) else AnatVec3(0f, 1f, 0f)
    }

    fun toFloatList(): List<Float> = listOf(x, y, z)

    companion object {
        val ZERO = AnatVec3(0f, 0f, 0f)
        val UP = AnatVec3(0f, 1f, 0f)
        val GRAVITY = AnatVec3(0f, -1f, 0f)
        val ANTERIOR = AnatVec3(1f, 0f, 0f)

        fun fromList(v: List<Float>): AnatVec3 = AnatVec3(
            v.getOrElse(0) { 0f },
            v.getOrElse(1) { 0f },
            v.getOrElse(2) { 0f },
        )
    }
}

@Serializable
data class EndoscopeOpticsSpec(
    val fovDeg: Float = 104.0f,
    val nearM: Float = 0.002f,
    val farM: Float = 0.80f,
    val ledOffsetM: List<Float> = listOf(0.0032f, 0.0015f, 0.0010f),
    val scopeOuterDiameterM: Float = 0.0094f,
) {
    val scopeRadiusM: Float get() = scopeOuterDiameterM * 0.5f
    val ledOffsetVec: AnatVec3 get() = AnatVec3.fromList(ledOffsetM)
}

@Serializable
data class SpineKnotSpec(
    val s: Float,
    val pos: List<Float>,
    val rG: Float,
    val rL: Float,
    val rAnt: Float,
    val rPost: Float,
)

@Serializable
data class SampledCenterlineNode(
    val s: Float,
    val pos: List<Float>,
    val tangent: List<Float>,
    val greaterDir: List<Float>,
    val anteriorDir: List<Float>,
    val rG: Float,
    val rL: Float,
    val rAnt: Float,
    val rPost: Float,
    val zoneId: String = "body",
)

@Serializable
data class EsophagusKnotSpec(
    val u: Float,
    val pos: List<Float>,
    val radiusM: Float,
)

@Serializable
data class CardiaJunctionSpec(
    val sCardia: Float = 0.1088f,
    val thetaRad: Float = 3.2989f,
    val collarCenter: List<Float> = listOf(-0.0190f, -0.0069f, -0.0651f),
    val esoAxis: List<Float> = listOf(-0.0976f, 0.5854f, -0.8049f),
    val esoLengthM: Float = 0.1518f,
    val esoRadiusM: Float = 0.0120f,
    val collarRestRadiusM: Float = 0.0068f,
    val zLineU: Float = 0.0811f,
    val hiatusU: Float = 0.2102f,
    val angleOfHisDeg: Float = 42.6f,
    val esoKnots: List<EsophagusKnotSpec> = emptyList(),
) {
    val collarCenterVec: AnatVec3 get() = AnatVec3.fromList(collarCenter)
    val esoAxisUnit: AnatVec3 get() = AnatVec3.fromList(esoAxis).normalized()

    /** Orthonormal esophagus cross-section basis (uAxis ~ anterior-right, vAxis ~ cranial-posterior). */
    fun esophagusBasis(): Pair<AnatVec3, AnatVec3> {
        val axis = esoAxisUnit
        val ref = if (abs(axis.dot(AnatVec3.ANTERIOR)) > 0.92f) AnatVec3.UP else AnatVec3.ANTERIOR
        val uAxis = (ref - axis * ref.dot(axis)).normalized()
        val vAxis = axis.cross(uAxis).normalized()
        return uAxis to vAxis
    }
}

@Serializable
data class AnatomyLandmarksSpec(
    val fundusPoleS: Float = 0.0f,
    val fundusDomeClosureS: Float? = null,
    val peristalsisStartS: Float? = null,
    val cardiaS: Float = 0.1088f,
    val angulusS: Float = 0.3787f,
    val pylorusEntryS: Float? = null,
    val pylorusQuiescentStartS: Float? = null,
    val pylorusS: Float = 0.5205f,
    val gdBorderS: Float? = null,
    val pylorusExitS: Float? = null,
    val fornixS: Float? = null,
    val superiorFlexureS: Float? = null,
    val minorPapillaS: Float? = null,
    val majorPapillaS: Float? = null,
    val inferiorFlexureS: Float? = null,
    val d3MidS: Float? = null,
    val duodenumEndS: Float = 1.0f,
    val fundusFloorY: Float = -0.10278f,
    val fastingFluidY: Float = -0.07488f,
    val fastingVolumeMl: Float = 85.0f,
    val duodenumMinWallY: Float? = null,
    val angulusCrestPos: List<Float> = listOf(0.01872f, 0.02036f, 0.08452f),
    val pylorusCenterPos: List<Float> = listOf(-0.0004f, 0.0842f, 0.0405f),
    val majorPapillaPos: List<Float>? = null,
    val minorPapillaPos: List<Float>? = null,
)

@Serializable
data class FluidVolumeLutEntry(
    val volumeMl: Float,
    val yFluidM: Float,
)

@Serializable
data class CameraStationSpec(
    val id: String,
    val modeCode: String,
    val bodyWallPreset: Int = -1,
    val retroflex: Boolean = false,
    val eye: List<Float>,
    val target: List<Float>,
    val up: List<Float>,
) {
    val eyeVec: AnatVec3 get() = AnatVec3.fromList(eye)
    val targetVec: AnatVec3 get() = AnatVec3.fromList(target)
    val upVec: AnatVec3 get() = AnatVec3.fromList(up).normalized()
}

/** Fast evaluated centerline frame & 4-quadrant radii in SI meters. */
data class CenterlineSample(
    val s: Float,
    val pos: AnatVec3,
    val tangent: AnatVec3,
    val greaterDir: AnatVec3,
    val anteriorDir: AnatVec3,
    val rG: Float,
    val rL: Float,
    val rAnt: Float,
    val rPost: Float,
    val zoneId: String,
)

/**
 * Single source of truth pure-JVM anatomical contract shared between Blender 5.2.5 LTS asset
 * exports (`SM_Stomach_Centerline_Spline.json`), camera rig, digestion physics, and Filament 1.75.1.
 *
 * Strictly zero `android.*` and zero `com.google.android.filament.*` imports.
 */
@Serializable
data class GastricAnatomyContract(
    val schemaVersion: Int = SCHEMA_VERSION,
    val units: String = "meters",
    val coordinateSystem: String = "gltf_yup_right_handed_left_lateral_decubitus",
    val gravityVector: List<Float> = listOf(0.0f, -1.0f, 0.0f),
    val optics: EndoscopeOpticsSpec = EndoscopeOpticsSpec(),
    val spineKnots: List<SpineKnotSpec> = DEFAULT_SPINE_KNOTS,
    val sampledNodes: List<SampledCenterlineNode> = DEFAULT_SAMPLED_NODES,
    val cardiaJunction: CardiaJunctionSpec = DEFAULT_CARDIA_JUNCTION,
    val landmarks: AnatomyLandmarksSpec = DEFAULT_LANDMARKS,
    val fluidVolumeLut: List<FluidVolumeLutEntry> = DEFAULT_FLUID_VOLUME_LUT,
    val jTurnShaftControlPoints: List<List<Float>> = DEFAULT_JTURN_SHAFT_POINTS,
    val cameraStations: List<CameraStationSpec> = DEFAULT_CAMERA_STATIONS,
    val boneNames: List<String> = DEFAULT_BONE_NAMES,
    val shapeKeyNames: List<String> = DEFAULT_SHAPE_KEY_NAMES,
) {
    /** True when operating on Stage 4 complete 73.82 cm Upper GI (`schemaVersion >= 2`) geometry. */
    val isV2: Boolean get() = schemaVersion >= 2 || landmarks.pylorusS < 0.70f

    val effectiveFundusDomeClosureS: Float
        get() = landmarks.fundusDomeClosureS ?: if (isV2) FUNDUS_DOME_CLOSURE_S else 0.085f

    val effectivePeristalsisStartS: Float
        get() = landmarks.peristalsisStartS ?: if (isV2) FUNDUS_NON_PERISTALTIC_MAX_S else 0.21f

    val effectivePylorusEntryS: Float
        get() = landmarks.pylorusEntryS ?: if (isV2) 0.5059f else (landmarks.pylorusS - 0.030f)

    val effectivePylorusQuiescentStartS: Float
        get() = landmarks.pylorusQuiescentStartS ?: if (isV2) 0.5140f else landmarks.pylorusS

    val effectiveGdBorderS: Float
        get() = landmarks.gdBorderS ?: if (isV2) 0.5280f else landmarks.pylorusS

    val effectivePylorusExitS: Float
        get() = landmarks.pylorusExitS ?: if (isV2) 0.5350f else (landmarks.pylorusS + 0.025f)

    val effectiveFornixS: Float
        get() = landmarks.fornixS ?: if (isV2) 0.5442f else (landmarks.pylorusS + 0.035f)

    val effectiveSuperiorFlexureS: Float
        get() = landmarks.superiorFlexureS ?: if (isV2) 0.6376f else 0.955f

    val effectiveMinorPapillaS: Float
        get() = landmarks.minorPapillaS ?: if (isV2) 0.6701f else 0.975f

    val effectiveMajorPapillaS: Float
        get() = landmarks.majorPapillaS ?: if (isV2) 0.7067f else 0.990f

    val effectiveInferiorFlexureS: Float
        get() = landmarks.inferiorFlexureS ?: if (isV2) 0.7831f else 1.0f

    val effectiveD3MidS: Float
        get() = landmarks.d3MidS ?: if (isV2) 0.8784f else 1.0f

    val effectiveDuodenumMinWallY: Float
        get() = landmarks.duodenumMinWallY ?: 0.00260f

    /** Evaluates the centerline position, twist-free orthonormal frame, and 4-quadrant radii at [s] in `[0, 1]`. */
    fun sampleCenterline(s: Float): CenterlineSample {
        val sc = s.coerceIn(0f, 1f)
        val nodes = sampledNodes
        if (nodes.size >= 2) {
            var lo = 0
            var hi = nodes.lastIndex
            while (lo + 1 < hi) {
                val mid = (lo + hi) ushr 1
                if (nodes[mid].s <= sc) lo = mid else hi = mid
            }
            val n0 = nodes[lo]
            val n1 = nodes[hi]
            val span = (n1.s - n0.s).coerceAtLeast(1e-6f)
            val t = ((sc - n0.s) / span).coerceIn(0f, 1f)
            val pos = lerpVec(AnatVec3.fromList(n0.pos), AnatVec3.fromList(n1.pos), t)
            val tan = lerpVec(AnatVec3.fromList(n0.tangent), AnatVec3.fromList(n1.tangent), t).normalized()
            val (antDir, grDir) = twistFreeFrame(tan)
            return CenterlineSample(
                s = sc,
                pos = pos,
                tangent = tan,
                greaterDir = grDir,
                anteriorDir = antDir,
                rG = lerp(n0.rG, n1.rG, t),
                rL = lerp(n0.rL, n1.rL, t),
                rAnt = lerp(n0.rAnt, n1.rAnt, t),
                rPost = lerp(n0.rPost, n1.rPost, t),
                zoneId = zoneIdForS(sc, isV2),
            )
        }
        return evaluateSplineFromKnots(spineKnots, sc, isV2)
    }

    /** Evaluates the smooth 4-quadrant anatomical lumen radius (SI meters) at axial [s] and angle [theta] rad. */
    fun evaluateRadius(s: Float, theta: Float): Float {
        val sc = s.coerceIn(0f, 1f)
        val sample = sampleCenterline(sc)
        val c = cos(theta)
        val sn = sin(theta)
        val rx = if (c >= 0f) sample.rG else sample.rL
        val ry = if (sn >= 0f) sample.rAnt else sample.rPost
        val denom = sqrt((ry * c) * (ry * c) + (rx * sn) * (rx * sn)).coerceAtLeast(1e-6f)
        var r = (rx * ry) / denom

        // Fundus blind dome closure (s < 0.050 on v2, s < 0.085 on v1)
        val domeS = effectiveFundusDomeClosureS
        if (sc < domeS) {
            val u = 1f - (sc / domeS)
            val domeFactor = sqrt((1f - u * u).coerceAtLeast(0f))
            r *= domeFactor
        }

        if (isV2) {
            // 1. Flat D-shaped Magenstrasse flattening along Lesser Curvature (2.6 mm on s in [0.088, 0.355])
            if (c < -0.25f && sc in 0.088f..0.355f) {
                val sMask = smoothstep(0.088f, 0.135f, sc) * (1f - smoothstep(0.305f, 0.355f, sc))
                val angMask = smoothstep(-0.25f, -0.88f, c)
                r -= 0.0026f * sMask * angMask
            }

            // 2. Prominent fleshy arched Angular Incisura horseshoe ridge (v4: smooth 11.5 mm inward at s=0.3787, r_min=7.0 mm)
            val dAngSharp = (sc - landmarks.angulusS) / 0.0195f
            val dAngBroad = (sc - landmarks.angulusS) / 0.0320f
            if (abs(dAngBroad) < 3.5f) {
                val negCosShift = -cos(theta - 0.11f)
                if (negCosShift > 0.28f) {
                    val angBell = smoothstep(0.28f, 0.92f, negCosShift)
                    val ridge = 0.0072f * exp(-dAngSharp * dAngSharp) + 0.0043f * exp(-dAngBroad * dAngBroad)
                    r -= ridge * angBell
                }
            }

            // 3. True 4-segment Pyloric Ring muscular torus lip & distal canal exit lip (v4)
            val dPylTorus = (sc - 0.5085f) / 0.0066f
            if (abs(dPylTorus) < 3.5f) {
                r -= 0.0026f * exp(-dPylTorus * dPylTorus)
            }
            val dExitLip = (sc - 0.5345f) / 0.0052f
            if (abs(dExitLip) < 3.5f) {
                r -= 0.0012f * exp(-dExitLip * dExitLip)
            }
        } else {
            // Legacy v1 backward-compatible Magenstrasse & Angulus profile
            if (c < -0.25f && sc in 0.16f..0.60f) {
                val sMask = smoothstep(0.16f, 0.24f, sc) * (1f - smoothstep(0.52f, 0.60f, sc))
                val angMask = smoothstep(-0.25f, -0.85f, c)
                r -= 0.0030f * sMask * angMask
            }
            val dAng = (sc - landmarks.angulusS) / 0.042f
            if (abs(dAng) < 3f && c < -0.5f) {
                val axialBell = exp(-dAng * dAng)
                val angBell = smoothstep(-0.7071f, -1.0f, c)
                r -= 0.0065f * axialBell * angBell
            }
        }

        return r.coerceAtLeast(0f)
    }

    /** Evaluates the 3D luminal wall surface point (SI meters) at axial [s] and angle [theta] rad. */
    fun wallPoint(s: Float, theta: Float): AnatVec3 {
        val sample = sampleCenterline(s)
        val r = evaluateRadius(s, theta)
        return sample.pos + sample.greaterDir * (r * cos(theta)) + sample.anteriorDir * (r * sin(theta))
    }

    /**
     * Evaluates Esophagus centerline point for [u] in `[0, 1]` (`0` = Cardia collar, `1` = thoracic inlet).
     * Uses non-uniform Hermite interpolation over the curved 7-knot spline on v2 contracts,
     * falling back to straight axis on v1.
     */
    fun evaluateEsophagusCenter(u: Float): AnatVec3 {
        val uc = u.coerceIn(0f, 1f)
        val knots = cardiaJunction.esoKnots
        if (knots.size >= 2) {
            var idx = 0
            while (idx < knots.lastIndex - 1 && knots[idx + 1].u < uc) idx++
            val i1 = idx
            val i2 = (idx + 1).coerceAtMost(knots.lastIndex)
            val h = (knots[i2].u - knots[i1].u).coerceAtLeast(1e-6f)
            val t = ((uc - knots[i1].u) / h).coerceIn(0f, 1f)
            val p1 = AnatVec3.fromList(knots[i1].pos)
            val p2 = AnatVec3.fromList(knots[i2].pos)
            val m1 = esoKnotTangent(knots, i1) * h
            val m2 = esoKnotTangent(knots, i2) * h
            val t2 = t * t
            val t3 = t2 * t
            return p1 * (2f * t3 - 3f * t2 + 1f) +
                m1 * (t3 - 2f * t2 + t) +
                p2 * (-2f * t3 + 3f * t2) +
                m2 * (t3 - t2)
        }
        return cardiaJunction.collarCenterVec + cardiaJunction.esoAxisUnit * (uc * cardiaJunction.esoLengthM)
    }

    /** Evaluates the smooth anatomical Esophagus lumen radius (SI meters) at [u] in `[0, 1]`. */
    fun evaluateEsophagusRadius(u: Float): Float {
        val uc = u.coerceIn(0f, 1f)
        val knots = cardiaJunction.esoKnots
        if (knots.size >= 2) {
            var idx = 0
            while (idx < knots.lastIndex - 1 && knots[idx + 1].u < uc) idx++
            val k1 = knots[idx]
            val k2 = knots[(idx + 1).coerceAtMost(knots.lastIndex)]
            val span = (k2.u - k1.u).coerceAtLeast(1e-6f)
            val t = ((uc - k1.u) / span).coerceIn(0f, 1f)
            val st = t * t * (3f - 2f * t)
            return lerp(k1.radiusM, k2.radiusM, st).coerceAtLeast(0.002f)
        }
        val collarBlend = smoothstep(0.0f, 0.18f, uc)
        return lerp(cardiaJunction.collarRestRadiusM, cardiaJunction.esoRadiusM, collarBlend)
    }

    /** Maps gastric pool volume in mL to exact horizontal gravity-locked world Y (SI meters). */
    fun fluidYForVolumeMl(volumeMl: Float): Float {
        val lut = fluidVolumeLut
        if (lut.isEmpty()) return landmarks.fastingFluidY
        if (volumeMl <= lut.first().volumeMl) {
            val t = (volumeMl / lut.first().volumeMl.coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
            return lerp(landmarks.fundusFloorY, lut.first().yFluidM, t)
        }
        if (volumeMl >= lut.last().volumeMl) return lut.last().yFluidM
        for (i in 0 until lut.lastIndex) {
            val a = lut[i]
            val b = lut[i + 1]
            if (volumeMl <= b.volumeMl) {
                val span = (b.volumeMl - a.volumeMl).coerceAtLeast(1e-4f)
                val t = ((volumeMl - a.volumeMl) / span).coerceIn(0f, 1f)
                return lerp(a.yFluidM, b.yFluidM, t)
            }
        }
        return lut.last().yFluidM
    }

    /**
     * Looks up a clinical camera station by DataStore [modeCode] (`"cardia"`, `"fundus"`, `"body"`,
     * `"angle"`, `"antrum"`, `"pylorus"`, `"duodenum"`) and optional [subPreset]:
     * - `"body"`: `0..4` (`PANORAMIC`, `GREATER`, `LESSER`, `ANTERIOR`, `POSTERIOR`)
     * - `"duodenum"`: `0=D1_BULB`, `1=D2_PAPILLA` (default), `2=D3_HORIZ`
     * - `"cardia"`: `<= 0` = `S0` Z-Line/Cardia (default), `1` = `S0_HIATUS`
     */
    fun cameraStation(modeCode: String, bodyWallPreset: Int = -1): CameraStationSpec {
        val normalized = modeCode.lowercase()
        when (normalized) {
            "body" -> {
                val preset = if (bodyWallPreset in 0..4) bodyWallPreset else 0
                cameraStations.firstOrNull { it.modeCode == "body" && it.bodyWallPreset == preset }?.let { return it }
                DEFAULT_CAMERA_STATIONS.firstOrNull { it.modeCode == "body" && it.bodyWallPreset == preset }?.let { return it }
            }
            "duodenum" -> {
                val preset = if (bodyWallPreset in 0..2) bodyWallPreset else 1
                cameraStations.firstOrNull { it.modeCode == "duodenum" && it.bodyWallPreset == preset }?.let { return it }
                DEFAULT_CAMERA_STATIONS.firstOrNull { it.modeCode == "duodenum" && it.bodyWallPreset == preset }?.let { return it }
            }
            "cardia" -> {
                if (bodyWallPreset == 1) {
                    cameraStations.firstOrNull { it.modeCode == "cardia" && it.bodyWallPreset == 1 }?.let { return it }
                    DEFAULT_CAMERA_STATIONS.firstOrNull { it.modeCode == "cardia" && it.bodyWallPreset == 1 }?.let { return it }
                }
                cameraStations.firstOrNull { it.modeCode == "cardia" && it.bodyWallPreset <= 0 }?.let { return it }
                cameraStations.firstOrNull { it.modeCode == "cardia" }?.let { return it }
            }
        }
        return cameraStations.firstOrNull { it.modeCode == normalized }
            ?: DEFAULT_CAMERA_STATIONS.firstOrNull { it.modeCode == normalized }
            ?: DEFAULT_CAMERA_STATIONS.first { it.modeCode == "body" && it.bodyWallPreset == 0 }
    }

    /** Looks up a clinical camera station by integer index (`0=Cardia .. 6=Duodenum`) and [subPreset]. */
    fun cameraStationForIndex(stationIndex: Int, bodyWallPreset: Int = 0): CameraStationSpec {
        val code = MODE_CODES.getOrElse(stationIndex.coerceIn(0, MODE_CODES.lastIndex)) { "body" }
        val effectivePreset = when (code) {
            "body", "duodenum" -> bodyWallPreset
            else -> -1
        }
        return cameraStation(code, effectivePreset)
    }

    /** Looks up a camera station by clinical ID (`"S0_HIATUS"`, `"S0"`, `"S1"`, `"S2a"`..`"S2e"`, `"S3"`, `"S4"`, `"S5"`, `"S6a"`..`"S6c"`). */
    fun cameraStationById(id: String): CameraStationSpec? =
        cameraStations.firstOrNull { it.id == id } ?: DEFAULT_CAMERA_STATIONS.firstOrNull { it.id == id }

    /**
     * Computes conservative positive radial clearance (SI meters) from [point] to the nearest luminal wall
     * (main Stomach–Duodenum or curved 7-knot Esophagus). Negative values indicate wall penetration.
     */
    fun wallClearanceM(point: AnatVec3, isEsophagus: Boolean = false): Float {
        if (isEsophagus) {
            if (cardiaJunction.esoKnots.size >= 2) {
                var bestU = 0.25f
                var bestDistSq = Float.POSITIVE_INFINITY
                val coarseSteps = 48
                for (i in 0..coarseSteps) {
                    val uCand = i.toFloat() / coarseSteps.toFloat()
                    val dSq = (point - evaluateEsophagusCenter(uCand)).lengthSq()
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        bestU = uCand
                    }
                }
                var refinedU = bestU
                var refinedDistSq = bestDistSq
                for (k in -5..5) {
                    val uCand = (bestU + k * 0.004f).coerceIn(0f, 1f)
                    val dSq = (point - evaluateEsophagusCenter(uCand)).lengthSq()
                    if (dSq < refinedDistSq) {
                        refinedDistSq = dSq
                        refinedU = uCand
                    }
                }
                val center = evaluateEsophagusCenter(refinedU)
                val radialDist = (point - center).length()
                val wallR = evaluateEsophagusRadius(refinedU)
                return wallR - radialDist
            }
            val rel = point - cardiaJunction.collarCenterVec
            val proj = rel.dot(cardiaJunction.esoAxisUnit).coerceIn(0f, cardiaJunction.esoLengthM)
            val u = proj / cardiaJunction.esoLengthM.coerceAtLeast(1e-4f)
            val center = evaluateEsophagusCenter(u)
            val radialDist = (point - center).length()
            val wallR = evaluateEsophagusRadius(u)
            return wallR - radialDist
        }

        // Find closest centerline node in main Stomach-Duodenum
        var bestS = 0.35f
        var bestDistSq = Float.POSITIVE_INFINITY
        val nodes = sampledNodes
        if (nodes.isNotEmpty()) {
            for (n in nodes) {
                val p = AnatVec3.fromList(n.pos)
                val dSq = (point - p).lengthSq()
                if (dSq < bestDistSq) {
                    bestDistSq = dSq
                    bestS = n.s
                }
            }
        }
        var refinedS = bestS
        var refinedDistSq = bestDistSq
        for (k in -4..4) {
            val sCand = (bestS + k * 0.002f).coerceIn(0.01f, 0.99f)
            val dSq = (point - sampleCenterline(sCand).pos).lengthSq()
            if (dSq < refinedDistSq) {
                refinedDistSq = dSq
                refinedS = sCand
            }
        }
        val frame = sampleCenterline(refinedS)
        val delta = point - frame.pos
        val gCoord = delta.dot(frame.greaterDir)
        val aCoord = delta.dot(frame.anteriorDir)
        val radialDist = sqrt(gCoord * gCoord + aCoord * aCoord)
        val theta = kotlin.math.atan2(aCoord, gCoord)
        val wallR = evaluateRadius(refinedS, theta)
        return wallR - radialDist
    }

    /**
     * Hard physiological invariant: Esophagus (`s < 0`), Fundus (`0 <= s <= effectivePeristalsisStartS`),
     * AND Pyloric Electrical Insulator Barrier (`[0.514, 0.528]` on v2) have strictly `0.0f` mobility!
     */
    fun peristalsisMobilityForS(s: Float): Float {
        val fundMax = effectivePeristalsisStartS
        if (s <= fundMax) return 0.0f
        if (!isV2) {
            return when {
                s < 0.55f -> 0.75f * smoothstep(fundMax, 0.55f, s)
                s < 0.68f -> lerp(0.75f, 1.0f, smoothstep(0.55f, 0.68f, s))
                s <= 0.84f -> 1.0f
                s < 0.88f -> lerp(1.0f, 0.30f, smoothstep(0.84f, 0.88f, s))
                else -> 0.30f
            }
        }
        val pylEntry = effectivePylorusEntryS
        val pylQuiescent = effectivePylorusQuiescentStartS
        val gdBorder = effectiveGdBorderS
        return when {
            s < 0.330f -> 0.75f * smoothstep(fundMax, 0.330f, s)
            s < 0.410f -> lerp(0.75f, 1.0f, smoothstep(0.330f, 0.410f, s))
            s <= pylEntry -> 1.0f
            s < pylQuiescent -> lerp(1.0f, 0.0f, smoothstep(pylEntry, pylQuiescent, s))
            s <= gdBorder -> 0.0f // Pyloric quiescent electrical insulator barrier!
            s < 0.555f -> 0.45f * smoothstep(gdBorder, 0.555f, s)
            s < 0.640f -> lerp(0.45f, 0.85f, smoothstep(0.555f, 0.640f, s))
            else -> 0.85f
        }
    }

    /** Strictly gastric `3.0 cpm` ICC mobility (`0.0f` on Esophagus, Fundus, Pyloric barrier & all Duodenum). */
    fun gastricPeristalsisMobilityForS(s: Float): Float {
        val pylQuiescent = effectivePylorusQuiescentStartS
        if (s >= pylQuiescent) return 0.0f
        return peristalsisMobilityForS(s)
    }

    /** Strictly duodenal `11.5 cpm` motility (`0.0f` on Esophagus, Stomach & Pyloric barrier). */
    fun duodenalMotilityMobilityForS(s: Float): Float {
        val gdBorder = effectiveGdBorderS
        if (s <= gdBorder) return 0.0f
        return peristalsisMobilityForS(s)
    }

    companion object {
        const val SCHEMA_VERSION: Int = 2
        const val FUNDUS_DOME_CLOSURE_S: Float = 0.050f
        const val FUNDUS_NON_PERISTALTIC_MAX_S: Float = 0.108f
        /** Wall-intimate safe clearance floor (`4.5 mm`, strictly `> 2.25 * nearM = 0.002 m` -> zero near-plane clipping!). */
        const val MIN_CAMERA_WALL_CLEARANCE_M: Float = 0.0045f
        const val MAX_SLOSH_TILT_DEG: Float = 2.5f
        const val MAX_SLOSH_TILT_RAD: Float = (MAX_SLOSH_TILT_DEG * PI / 180.0).toFloat()
        const val MAX_SLOSH_VERTICAL_M: Float = 0.002f
        const val JTURN_VISIBILITY_RADIUS: Float = 0.55f
        const val BONE_COUNT: Int = 36
        const val SHAPE_KEY_COUNT: Int = 13
        const val SAMPLED_NODE_COUNT: Int = 192
        const val V1_BONE_COUNT: Int = 28
        const val V1_SHAPE_KEY_COUNT: Int = 11

        val MODE_CODES: List<String> = listOf("cardia", "fundus", "body", "angle", "antrum", "pylorus", "duodenum")

        val DEFAULT_ESOPHAGUS_KNOTS: List<EsophagusKnotSpec> = listOf(
            EsophagusKnotSpec(0.0000f, listOf(-0.0190f, -0.0069f, -0.0651f), 0.0068f),
            EsophagusKnotSpec(0.0811f, listOf(-0.0202f,  0.0003f, -0.0750f), 0.0114f),
            EsophagusKnotSpec(0.2102f, listOf(-0.0225f,  0.0130f, -0.0897f), 0.0092f),
            EsophagusKnotSpec(0.3481f, listOf(-0.0245f,  0.0215f, -0.1087f), 0.0124f),
            EsophagusKnotSpec(0.5477f, listOf(-0.0265f,  0.0250f, -0.1387f), 0.0122f),
            EsophagusKnotSpec(0.7723f, listOf(-0.0275f,  0.0265f, -0.1727f), 0.0120f),
            EsophagusKnotSpec(1.0000f, listOf(-0.0280f,  0.0275f, -0.2072f), 0.0118f),
        )

        val DEFAULT_CARDIA_JUNCTION: CardiaJunctionSpec = CardiaJunctionSpec(
            sCardia = 0.1088f,
            thetaRad = 3.2989f,
            collarCenter = listOf(-0.0190f, -0.0069f, -0.0651f),
            esoAxis = listOf(-0.0976f, 0.5854f, -0.8049f),
            esoLengthM = 0.1518f,
            esoRadiusM = 0.0120f,
            collarRestRadiusM = 0.0068f,
            zLineU = 0.0811f,
            hiatusU = 0.2102f,
            angleOfHisDeg = 42.6f,
            esoKnots = DEFAULT_ESOPHAGUS_KNOTS,
        )

        val DEFAULT_LANDMARKS: AnatomyLandmarksSpec = AnatomyLandmarksSpec(
            fundusPoleS = 0.0f,
            fundusDomeClosureS = 0.050f,
            peristalsisStartS = 0.108f,
            cardiaS = 0.1088f,
            angulusS = 0.3787f,
            pylorusEntryS = 0.5059f,
            pylorusQuiescentStartS = 0.5140f,
            pylorusS = 0.5205f,
            gdBorderS = 0.5280f,
            pylorusExitS = 0.5350f,
            fornixS = 0.5442f,
            superiorFlexureS = 0.6376f,
            minorPapillaS = 0.6701f,
            majorPapillaS = 0.7067f,
            inferiorFlexureS = 0.7831f,
            d3MidS = 0.8784f,
            duodenumEndS = 1.0f,
            fundusFloorY = -0.10278f,
            fastingFluidY = -0.07488f,
            fastingVolumeMl = 85.0f,
            duodenumMinWallY = 0.00260f,
            angulusCrestPos = listOf(0.01872f, 0.02036f, 0.08452f),
            pylorusCenterPos = listOf(-0.0004f, 0.0842f, 0.0405f),
            majorPapillaPos = listOf(-0.07466f, 0.12620f, 0.09113f),
            minorPapillaPos = listOf(-0.06681f, 0.13304f, 0.06849f),
        )

        val DEFAULT_SPINE_KNOTS: List<SpineKnotSpec> = listOf(
            SpineKnotSpec(0.0000f, listOf(-0.0280f, -0.0440f, -0.1280f), 0.0480f, 0.0410f, 0.0440f, 0.0430f),
            SpineKnotSpec(0.0315f, listOf(-0.0260f, -0.0480f, -0.1080f), 0.0560f, 0.0450f, 0.0490f, 0.0460f),
            SpineKnotSpec(0.0741f, listOf(-0.0200f, -0.0450f, -0.0820f), 0.0570f, 0.0400f, 0.0485f, 0.0450f),
            SpineKnotSpec(0.1245f, listOf(-0.0110f, -0.0390f, -0.0500f), 0.0550f, 0.0340f, 0.0465f, 0.0425f),
            SpineKnotSpec(0.1954f, listOf( 0.0000f, -0.0330f, -0.0060f), 0.0530f, 0.0300f, 0.0445f, 0.0405f),
            SpineKnotSpec(0.2676f, listOf( 0.0090f, -0.0250f,  0.0380f), 0.0485f, 0.0255f, 0.0410f, 0.0370f),
            SpineKnotSpec(0.3314f, listOf( 0.0160f, -0.0070f,  0.0740f), 0.0435f, 0.0210f, 0.0365f, 0.0335f),
            SpineKnotSpec(0.3787f, listOf( 0.0195f,  0.0195f,  0.0915f), 0.0405f, 0.0185f, 0.0335f, 0.0315f),
            SpineKnotSpec(0.4271f, listOf( 0.0170f,  0.0465f,  0.0805f), 0.0320f, 0.0255f, 0.0295f, 0.0285f),
            SpineKnotSpec(0.4790f, listOf( 0.0105f,  0.0680f,  0.0585f), 0.0235f, 0.0215f, 0.0225f, 0.0220f),
            SpineKnotSpec(0.5059f, listOf( 0.0046f,  0.0772f,  0.0460f), 0.0102f, 0.0098f, 0.0096f, 0.0096f),
            SpineKnotSpec(0.5205f, listOf(-0.0004f,  0.0842f,  0.0405f), 0.0092f, 0.0090f, 0.0088f, 0.0088f),
            SpineKnotSpec(0.5350f, listOf(-0.0056f,  0.0912f,  0.0372f), 0.0094f, 0.0092f, 0.0090f, 0.0090f),
            SpineKnotSpec(0.5542f, listOf(-0.0135f,  0.0992f,  0.0358f), 0.0195f, 0.0190f, 0.0188f, 0.0186f),
            SpineKnotSpec(0.5804f, listOf(-0.0248f,  0.1088f,  0.0368f), 0.0182f, 0.0178f, 0.0176f, 0.0174f),
            SpineKnotSpec(0.6080f, listOf(-0.0368f,  0.1168f,  0.0428f), 0.0155f, 0.0152f, 0.0150f, 0.0148f),
            SpineKnotSpec(0.6376f, listOf(-0.0475f,  0.1220f,  0.0550f), 0.0152f, 0.0150f, 0.0148f, 0.0148f),
            SpineKnotSpec(0.6701f, listOf(-0.0552f,  0.1235f,  0.0722f), 0.0158f, 0.0156f, 0.0154f, 0.0154f),
            SpineKnotSpec(0.7067f, listOf(-0.0598f,  0.1218f,  0.0930f), 0.0160f, 0.0158f, 0.0156f, 0.0156f),
            SpineKnotSpec(0.7448f, listOf(-0.0625f,  0.1168f,  0.1145f), 0.0154f, 0.0152f, 0.0150f, 0.0150f),
            SpineKnotSpec(0.7831f, listOf(-0.0628f,  0.1035f,  0.1325f), 0.0148f, 0.0148f, 0.0146f, 0.0146f),
            SpineKnotSpec(0.8294f, listOf(-0.0615f,  0.0775f,  0.1395f), 0.0146f, 0.0146f, 0.0144f, 0.0144f),
            SpineKnotSpec(0.8784f, listOf(-0.0595f,  0.0490f,  0.1395f), 0.0144f, 0.0144f, 0.0142f, 0.0142f),
            SpineKnotSpec(0.9226f, listOf(-0.0565f,  0.0250f,  0.1305f), 0.0138f, 0.0138f, 0.0136f, 0.0136f),
            SpineKnotSpec(0.9608f, listOf(-0.0528f,  0.0158f,  0.1110f), 0.0132f, 0.0132f, 0.0130f, 0.0130f),
            SpineKnotSpec(1.0000f, listOf(-0.0450f,  0.0155f,  0.0895f), 0.0124f, 0.0124f, 0.0122f, 0.0122f),
        )

        val DEFAULT_FLUID_VOLUME_LUT: List<FluidVolumeLutEntry> = listOf(
            FluidVolumeLutEntry(   0.00f, -0.10278f), FluidVolumeLutEntry(   0.12f, -0.09951f),
            FluidVolumeLutEntry(   1.18f, -0.09623f), FluidVolumeLutEntry(   4.47f, -0.09295f),
            FluidVolumeLutEntry(  11.05f, -0.08967f), FluidVolumeLutEntry(  20.37f, -0.08639f),
            FluidVolumeLutEntry(  33.39f, -0.08312f), FluidVolumeLutEntry(  50.52f, -0.07984f),
            FluidVolumeLutEntry(  71.89f, -0.07656f), FluidVolumeLutEntry(  97.46f, -0.07328f),
            FluidVolumeLutEntry( 126.37f, -0.07000f), FluidVolumeLutEntry( 158.91f, -0.06673f),
            FluidVolumeLutEntry( 194.77f, -0.06345f), FluidVolumeLutEntry( 232.99f, -0.06017f),
            FluidVolumeLutEntry( 273.49f, -0.05689f), FluidVolumeLutEntry( 316.20f, -0.05361f),
            FluidVolumeLutEntry( 360.73f, -0.05034f), FluidVolumeLutEntry( 407.11f, -0.04706f),
            FluidVolumeLutEntry( 455.38f, -0.04378f), FluidVolumeLutEntry( 505.17f, -0.04050f),
            FluidVolumeLutEntry( 556.27f, -0.03722f), FluidVolumeLutEntry( 608.36f, -0.03395f),
            FluidVolumeLutEntry( 660.89f, -0.03067f), FluidVolumeLutEntry( 712.74f, -0.02739f),
            FluidVolumeLutEntry( 762.96f, -0.02411f), FluidVolumeLutEntry( 811.41f, -0.02083f),
            FluidVolumeLutEntry( 858.05f, -0.01756f), FluidVolumeLutEntry( 902.02f, -0.01428f),
            FluidVolumeLutEntry( 940.50f, -0.01100f),
        )

        val DEFAULT_JTURN_SHAFT_POINTS: List<List<Float>> = listOf(
            listOf(-0.0222f,  0.0265f, -0.0980f),
            listOf(-0.0205f,  0.0195f, -0.0825f),
            listOf(-0.0170f, -0.0004f, -0.0579f),
            listOf(-0.0118f, -0.0155f, -0.0345f),
            listOf(-0.0065f, -0.0255f, -0.0080f),
            listOf(-0.0045f, -0.0275f,  0.0095f),
            listOf(-0.0048f, -0.0215f,  0.0045f),
            listOf(-0.0050f, -0.0155f, -0.0060f),
        )

        val DEFAULT_CAMERA_STATIONS: List<CameraStationSpec> = listOf(
            CameraStationSpec("S0_HIATUS", "cardia",          1, false, listOf(-0.0239f,  0.0252f, -0.1254f), listOf(-0.0232f,  0.0051f, -0.0824f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S0",        "cardia",         -1, false, listOf(-0.0226f,  0.0218f, -0.1032f), listOf(-0.0210f, -0.0040f, -0.0695f), listOf(-0.090f,  0.720f,  0.690f)),
            CameraStationSpec("S1",        "fundus",         -1, false, listOf(-0.0055f, -0.0170f, -0.0080f), listOf(-0.0290f, -0.0595f, -0.1020f), listOf( 0.040f,  0.999f,  0.000f)),
            CameraStationSpec("S1_FLUID",  "qa_fundus_fluid",-1, false, listOf(-0.0055f, -0.0180f, -0.0080f), listOf(-0.0285f, -0.0690f, -0.0950f), listOf( 0.040f,  0.999f,  0.000f)),
            CameraStationSpec("S2a",       "body",            0, false, listOf(-0.0110f, -0.0175f, -0.0360f), listOf(-0.0080f, -0.0540f,  0.0520f), listOf( 0.050f,  0.998f,  0.000f)),
            CameraStationSpec("S2b",       "body",            1, false, listOf(-0.0115f, -0.0155f, -0.0260f), listOf( 0.0075f, -0.0740f,  0.0280f), listOf( 0.040f,  0.999f,  0.000f)),
            CameraStationSpec("S2c",       "body",            2, false, listOf( 0.0040f, -0.0175f, -0.0280f), listOf(-0.0050f,  0.0040f,  0.0420f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S2d",       "body",            3, false, listOf(-0.0080f, -0.0175f, -0.0240f), listOf( 0.0440f, -0.0320f,  0.0300f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S2e",       "body",            4, false, listOf( 0.0090f, -0.0175f, -0.0240f), listOf(-0.0420f, -0.0340f,  0.0300f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S3",        "angle",          -1, true,  listOf( 0.0220f, -0.0040f,  0.1075f), listOf( 0.0135f,  0.0245f,  0.0640f), listOf(-0.100f,  0.970f, -0.220f)),
            CameraStationSpec("S4",        "antrum",         -1, false, listOf( 0.0220f,  0.0365f,  0.0830f), listOf( 0.0065f,  0.0775f,  0.0465f), listOf(-0.160f,  0.720f,  0.670f)),
            CameraStationSpec("S5",        "pylorus",        -1, false, listOf( 0.0155f,  0.0565f,  0.0680f), listOf(-0.0020f,  0.0885f,  0.0390f), listOf(-0.140f,  0.700f,  0.700f)),
            CameraStationSpec("S6a",       "duodenum",        0, false, listOf(-0.0095f,  0.0970f,  0.0345f), listOf(-0.0435f,  0.1165f,  0.0465f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S6b",       "duodenum",        1, false, listOf(-0.0480f,  0.1235f,  0.0565f), listOf(-0.0630f,  0.1145f,  0.0980f), listOf( 0.000f,  1.000f,  0.000f)),
            CameraStationSpec("S6c",       "duodenum",        2, false, listOf(-0.0610f,  0.0928f,  0.1392f), listOf(-0.0586f,  0.0295f,  0.1307f), listOf( 0.980f,  0.000f, -0.180f)),
            CameraStationSpec("QA_FORNIX", "qa_fornix",      -1, true,  listOf(-0.0235f,  0.1105f,  0.0355f), listOf( 0.0020f,  0.0815f,  0.0425f), listOf( 0.000f,  1.000f,  0.000f)),
        )

        val DEFAULT_BONE_NAMES: List<String> = listOf(
            "DEF_Root", "DEF_Cardia", "DEF_Esoph_01", "DEF_Esoph_Hiatus", "DEF_Esoph_Thoracic",
            "DEF_Fundus_Base", "DEF_Fundus_Dome",
            "DEF_Body_01", "DEF_Body_02", "DEF_Body_03", "DEF_Body_04",
            "DEF_Angulus", "DEF_Antrum_01", "DEF_Antrum_02", "DEF_Antrum_03",
            "DEF_GC_Body_02", "DEF_GC_Body_03", "DEF_GC_Body_04",
            "DEF_AntWall_Body_03", "DEF_PostWall_Body_03",
            "DEF_Ring_Antrum_01_GC", "DEF_Ring_Antrum_01_LC",
            "DEF_Ring_Antrum_02_GC", "DEF_Ring_Antrum_02_LC",
            "DEF_Ring_Antrum_03_GC", "DEF_Ring_Antrum_03_LC",
            "DEF_Pylorus_Ring", "DEF_Pylorus", "DEF_Pyloric_Canal",
            "DEF_Duod_Bulb", "DEF_Duod_SupFlex", "DEF_Duod_D2", "DEF_Duod_D2_Lower",
            "DEF_Duod_InfFlex", "DEF_Duod_D3", "DEF_Duod_D4",
        )

        val DEFAULT_SHAPE_KEY_NAMES: List<String> = listOf(
            "SK_Fundus_ReceptiveRelax",
            "SK_Cardia_BolusExpand",
            "SK_Peristalsis_PhaseA_UpperBody",
            "SK_Peristalsis_PhaseB_LowerBody",
            "SK_Peristalsis_PhaseC_MidAntrum",
            "SK_Peristalsis_PhaseD_PrePyloric",
            "SK_Rugae_Compress_Pinch",
            "SK_Rugae_Dilate_Stretch",
            "SK_Fold_MicroStagger_A",
            "SK_Fold_MicroStagger_B",
            "SK_Pylorus_Closed_Stellate",
            "SK_Duodenum_Segmentation",
            "SK_Esophagus_Hiatus_Swallow",
        )

        val DEFAULT_SAMPLED_NODES: List<SampledCenterlineNode> = buildSampledNodes(DEFAULT_SPINE_KNOTS, SAMPLED_NODE_COUNT, isV2 = true)

        /** Authoritative compile-time SI-meter anatomical contract matching Stage 4 `schemaVersion = 2`. */
        val DEFAULT: GastricAnatomyContract = GastricAnatomyContract()

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }

        fun parseJson(jsonString: String): GastricAnatomyContract =
            jsonCodec.decodeFromString(serializer(), jsonString)

        fun toJson(contract: GastricAnatomyContract): String =
            jsonCodec.encodeToString(serializer(), contract)

        fun zoneIdForS(s: Float, isV2: Boolean = true): String = if (isV2) {
            when {
                s < 0.0f -> "esophagus"
                s < 0.1088f -> "fundus"
                s < 0.3550f -> "body"
                s < 0.4050f -> "angulus"
                s < 0.5059f -> "antrum"
                s <= 0.5350f -> "pylorus"
                s < 0.6250f -> "duodenum_d1"
                s < 0.7700f -> "duodenum_d2"
                s < 0.9350f -> "duodenum_d3"
                else -> "duodenum_d4"
            }
        } else {
            when {
                s < 0.0f -> "esophagus"
                s < 0.20f -> "fundus"
                s < 0.23f -> "cardia"
                s < 0.61f -> "body"
                s < 0.68f -> "angulus"
                s < 0.84f -> "antrum"
                s < 0.87f -> "pylorus"
                else -> "duodenum"
            }
        }

        private fun buildSampledNodes(
            knots: List<SpineKnotSpec>,
            count: Int,
            isV2: Boolean = true,
        ): List<SampledCenterlineNode> =
            List(count) { i ->
                val s = i.toFloat() / (count - 1).coerceAtLeast(1).toFloat()
                val sample = evaluateSplineFromKnots(knots, s, isV2)
                SampledCenterlineNode(
                    s = s,
                    pos = sample.pos.toFloatList(),
                    tangent = sample.tangent.toFloatList(),
                    greaterDir = sample.greaterDir.toFloatList(),
                    anteriorDir = sample.anteriorDir.toFloatList(),
                    rG = sample.rG,
                    rL = sample.rL,
                    rAnt = sample.rAnt,
                    rPost = sample.rPost,
                    zoneId = sample.zoneId,
                )
            }

        internal fun evaluateSplineFromKnots(
            knots: List<SpineKnotSpec>,
            sRaw: Float,
            isV2: Boolean = true,
        ): CenterlineSample {
            val s = sRaw.coerceIn(0f, 1f)
            var idx = 0
            while (idx < knots.lastIndex - 1 && knots[idx + 1].s < s) idx++
            val i1 = idx
            val i2 = (idx + 1).coerceAtMost(knots.lastIndex)
            val k1 = knots[i1]
            val k2 = knots[i2]

            val h = (k2.s - k1.s).coerceAtLeast(1e-6f)
            val t = ((s - k1.s) / h).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t

            val p1 = AnatVec3.fromList(k1.pos)
            val p2 = AnatVec3.fromList(k2.pos)
            val m1 = spineKnotTangent(knots, i1) * h
            val m2 = spineKnotTangent(knots, i2) * h

            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            val pos = p1 * h00 + m1 * h10 + p2 * h01 + m2 * h11

            val dh00 = 6f * t2 - 6f * t
            val dh10 = 3f * t2 - 4f * t + 1f
            val dh01 = -6f * t2 + 6f * t
            val dh11 = 3f * t2 - 2f * t
            val tan = ((p1 * dh00 + m1 * dh10 + p2 * dh01 + m2 * dh11) * (1f / h)).normalized()
            val (antDir, grDir) = twistFreeFrame(tan)

            return CenterlineSample(
                s = s,
                pos = pos,
                tangent = tan,
                greaterDir = grDir,
                anteriorDir = antDir,
                rG = pchipScalar(knots, idx, t) { it.rG }.coerceAtLeast(0.002f),
                rL = pchipScalar(knots, idx, t) { it.rL }.coerceAtLeast(0.002f),
                rAnt = pchipScalar(knots, idx, t) { it.rAnt }.coerceAtLeast(0.002f),
                rPost = pchipScalar(knots, idx, t) { it.rPost }.coerceAtLeast(0.002f),
                zoneId = zoneIdForS(s, isV2),
            )
        }

        private fun spineKnotTangent(knots: List<SpineKnotSpec>, k: Int): AnatVec3 {
            val last = knots.lastIndex
            if (last <= 0) return AnatVec3(0f, 0f, 1f)
            return when {
                k <= 0 -> {
                    val ds = (knots[1].s - knots[0].s).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[1].pos) - AnatVec3.fromList(knots[0].pos)) * (1f / ds)
                }
                k >= last -> {
                    val ds = (knots[last].s - knots[last - 1].s).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[last].pos) - AnatVec3.fromList(knots[last - 1].pos)) * (1f / ds)
                }
                else -> {
                    val ds = (knots[k + 1].s - knots[k - 1].s).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[k + 1].pos) - AnatVec3.fromList(knots[k - 1].pos)) * (1f / ds)
                }
            }
        }

        private fun esoKnotTangent(knots: List<EsophagusKnotSpec>, k: Int): AnatVec3 {
            val last = knots.lastIndex
            if (last <= 0) return AnatVec3(0f, 1f, 0f)
            return when {
                k <= 0 -> {
                    val du = (knots[1].u - knots[0].u).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[1].pos) - AnatVec3.fromList(knots[0].pos)) * (1f / du)
                }
                k >= last -> {
                    val du = (knots[last].u - knots[last - 1].u).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[last].pos) - AnatVec3.fromList(knots[last - 1].pos)) * (1f / du)
                }
                else -> {
                    val du = (knots[k + 1].u - knots[k - 1].u).coerceAtLeast(1e-6f)
                    (AnatVec3.fromList(knots[k + 1].pos) - AnatVec3.fromList(knots[k - 1].pos)) * (1f / du)
                }
            }
        }

        private fun pchipScalar(
            knots: List<SpineKnotSpec>,
            idx: Int,
            t: Float,
            selector: (SpineKnotSpec) -> Float,
        ): Float {
            val last = knots.lastIndex
            if (last <= 0) return selector(knots[0])
            val i1 = idx.coerceIn(0, last - 1)
            val i2 = i1 + 1
            val h = (knots[i2].s - knots[i1].s).coerceAtLeast(1e-6f)
            val y1 = selector(knots[i1])
            val y2 = selector(knots[i2])
            val d1 = (y2 - y1) / h

            fun endSlope(h0: Float, h1: Float, d0: Float, dNext: Float): Float {
                var v = ((2f * h0 + h1) * d0 - h0 * dNext) / (h0 + h1).coerceAtLeast(1e-6f)
                if (v * d0 <= 0f) {
                    v = 0f
                } else if (abs(v) > 3f * abs(d0)) {
                    v = 3f * d0
                }
                return v
            }

            fun slopeAt(k: Int): Float {
                if (k <= 0) {
                    if (last < 2) return d1
                    val h0 = (knots[1].s - knots[0].s).coerceAtLeast(1e-6f)
                    val h1 = (knots[2].s - knots[1].s).coerceAtLeast(1e-6f)
                    val d0 = (selector(knots[1]) - selector(knots[0])) / h0
                    val dNext = (selector(knots[2]) - selector(knots[1])) / h1
                    return endSlope(h0, h1, d0, dNext)
                }
                if (k >= last) {
                    if (last < 2) return d1
                    val h0 = (knots[last].s - knots[last - 1].s).coerceAtLeast(1e-6f)
                    val h1 = (knots[last - 1].s - knots[last - 2].s).coerceAtLeast(1e-6f)
                    val d0 = (selector(knots[last]) - selector(knots[last - 1])) / h0
                    val dPrev = (selector(knots[last - 1]) - selector(knots[last - 2])) / h1
                    return endSlope(h0, h1, d0, dPrev)
                }
                val hL = (knots[k].s - knots[k - 1].s).coerceAtLeast(1e-6f)
                val hR = (knots[k + 1].s - knots[k].s).coerceAtLeast(1e-6f)
                val dL = (selector(knots[k]) - selector(knots[k - 1])) / hL
                val dR = (selector(knots[k + 1]) - selector(knots[k])) / hR
                if (dL * dR <= 0f) return 0f
                val w1 = 2f * hR + hL
                val w2 = hR + 2f * hL
                return (w1 + w2) / (w1 / dL + w2 / dR)
            }

            val m1 = slopeAt(i1)
            val m2 = slopeAt(i2)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            return h00 * y1 + h10 * h * m1 + h01 * y2 + h11 * h * m2
        }

        private fun twistFreeFrame(tangent: AnatVec3): Pair<AnatVec3, AnatVec3> {
            val t = tangent.normalized()
            val ref = if (abs(t.dot(AnatVec3.ANTERIOR)) > 0.95f) AnatVec3.UP else AnatVec3.ANTERIOR
            val anteriorDir = (ref - t * ref.dot(t)).normalized()
            val greaterDir = anteriorDir.cross(t).normalized()
            return anteriorDir to greaterDir
        }

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        private fun lerpVec(a: AnatVec3, b: AnatVec3, t: Float): AnatVec3 =
            AnatVec3(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t))

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val denom = edge1 - edge0
            if (abs(denom) < 1e-6f) return if (x >= edge1) 1f else 0f
            val u = ((x - edge0) / denom).coerceIn(0f, 1f)
            return u * u * (3f - 2f * u)
        }
    }
}
