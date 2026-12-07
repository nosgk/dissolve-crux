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
    val collarCenter: List<Float> = listOf(-0.0170f, -0.0004f, -0.0579f),
    val esoAxis: List<Float> = listOf(-0.0976f, 0.5855f, -0.8047f),
    val esoLengthM: Float = 0.1518f,
    val esoRadiusM: Float = 0.0115f,
    val collarRestRadiusM: Float = 0.0052f,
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
    val fundusFloorY: Float = -0.0810f,
    val fastingFluidY: Float = -0.06589f,
    val fastingVolumeMl: Float = 25.0f,
    val duodenumMinWallY: Float? = null,
    val angulusCrestPos: List<Float> = listOf(0.0165f, 0.01857f, 0.07587f),
    val pylorusCenterPos: List<Float> = listOf(0.0002f, 0.0830f, 0.0408f),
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
        get() = landmarks.duodenumMinWallY ?: 0.00229f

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

        // Flat D-shaped Magenstrasse flattening along Lesser Curvature
        val magStart = if (isV2) 0.095f else 0.16f
        val magEnd = if (isV2) 0.355f else 0.60f
        if (c < -0.25f && sc in magStart..magEnd) {
            val sMask = if (isV2) {
                smoothstep(0.095f, 0.135f, sc) * (1f - smoothstep(0.320f, 0.355f, sc))
            } else {
                smoothstep(0.16f, 0.24f, sc) * (1f - smoothstep(0.52f, 0.60f, sc))
            }
            val angMask = smoothstep(-0.25f, -0.85f, c)
            r -= (if (isV2) 0.0025f else 0.0030f) * sMask * angMask
        }

        // Fleshy arched Angular Incisura crest protrusion
        val angSigma = if (isV2) 0.025f else 0.042f
        val dAng = (sc - landmarks.angulusS) / angSigma
        if (abs(dAng) < 3f && c < -0.5f) {
            val axialBell = exp(-dAng * dAng)
            val angBell = smoothstep(-0.7071f, -1.0f, c)
            r -= (if (isV2) 0.0068f else 0.0065f) * axialBell * angBell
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
     * Uses the curved 7-knot Catmull-Rom spline on v2 contracts, falling back to straight axis on v1.
     */
    fun evaluateEsophagusCenter(u: Float): AnatVec3 {
        val uc = u.coerceIn(0f, 1f)
        val knots = cardiaJunction.esoKnots
        if (knots.size >= 2) {
            var idx = 0
            while (idx < knots.lastIndex - 1 && knots[idx + 1].u < uc) idx++
            val k0 = knots[(idx - 1).coerceAtLeast(0)]
            val k1 = knots[idx]
            val k2 = knots[(idx + 1).coerceAtMost(knots.lastIndex)]
            val k3 = knots[(idx + 2).coerceAtMost(knots.lastIndex)]
            val span = (k2.u - k1.u).coerceAtLeast(1e-6f)
            val t = ((uc - k1.u) / span).coerceIn(0f, 1f)
            return catmullRomVec(
                AnatVec3.fromList(k0.pos),
                AnatVec3.fromList(k1.pos),
                AnatVec3.fromList(k2.pos),
                AnatVec3.fromList(k3.pos),
                t,
            )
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
        const val MIN_CAMERA_WALL_CLEARANCE_M: Float = 0.008f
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
            EsophagusKnotSpec(0.0000f, listOf(-0.0170f, -0.0004f, -0.0579f), 0.0052f),
            EsophagusKnotSpec(0.0811f, listOf(-0.0182f,  0.0068f, -0.0678f), 0.0108f),
            EsophagusKnotSpec(0.2102f, listOf(-0.0205f,  0.0195f, -0.0825f), 0.0084f),
            EsophagusKnotSpec(0.3481f, listOf(-0.0225f,  0.0280f, -0.1015f), 0.0118f),
            EsophagusKnotSpec(0.5477f, listOf(-0.0245f,  0.0315f, -0.1315f), 0.0115f),
            EsophagusKnotSpec(0.7723f, listOf(-0.0255f,  0.0330f, -0.1655f), 0.0114f),
            EsophagusKnotSpec(1.0000f, listOf(-0.0260f,  0.0340f, -0.2000f), 0.0112f),
        )

        val DEFAULT_CARDIA_JUNCTION: CardiaJunctionSpec = CardiaJunctionSpec(
            sCardia = 0.1088f,
            thetaRad = 3.2989f,
            collarCenter = listOf(-0.0170f, -0.0004f, -0.0579f),
            esoAxis = listOf(-0.0976f, 0.5855f, -0.8047f),
            esoLengthM = 0.1518f,
            esoRadiusM = 0.0115f,
            collarRestRadiusM = 0.0052f,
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
            fundusFloorY = -0.0810f,
            fastingFluidY = -0.06589f,
            fastingVolumeMl = 25.0f,
            duodenumMinWallY = 0.00229f,
            angulusCrestPos = listOf(0.0165f, 0.01857f, 0.07587f),
            pylorusCenterPos = listOf(0.0002f, 0.0830f, 0.0408f),
            majorPapillaPos = listOf(-0.06584f, 0.11007f, 0.09021f),
            minorPapillaPos = listOf(-0.05937f, 0.11080f, 0.07088f),
        )

        val DEFAULT_SPINE_KNOTS: List<SpineKnotSpec> = listOf(
            SpineKnotSpec(0.0000f, listOf(-0.0260f, -0.0320f, -0.1160f), 0.0380f, 0.0340f, 0.0350f, 0.0340f),
            SpineKnotSpec(0.0315f, listOf(-0.0240f, -0.0350f, -0.0980f), 0.0430f, 0.0380f, 0.0390f, 0.0360f),
            SpineKnotSpec(0.0741f, listOf(-0.0180f, -0.0330f, -0.0740f), 0.0440f, 0.0340f, 0.0390f, 0.0350f),
            SpineKnotSpec(0.1245f, listOf(-0.0100f, -0.0290f, -0.0460f), 0.0440f, 0.0290f, 0.0380f, 0.0340f),
            SpineKnotSpec(0.1954f, listOf( 0.0000f, -0.0260f, -0.0060f), 0.0430f, 0.0250f, 0.0360f, 0.0320f),
            SpineKnotSpec(0.2676f, listOf( 0.0080f, -0.0205f,  0.0350f), 0.0400f, 0.0220f, 0.0340f, 0.0300f),
            SpineKnotSpec(0.3314f, listOf( 0.0138f, -0.0055f,  0.0685f), 0.0360f, 0.0185f, 0.0310f, 0.0280f),
            SpineKnotSpec(0.3787f, listOf( 0.0165f,  0.0175f,  0.0835f), 0.0330f, 0.0145f, 0.0290f, 0.0270f),
            SpineKnotSpec(0.4271f, listOf( 0.0150f,  0.0445f,  0.0755f), 0.0270f, 0.0215f, 0.0250f, 0.0240f),
            SpineKnotSpec(0.4790f, listOf( 0.0095f,  0.0670f,  0.0560f), 0.0190f, 0.0170f, 0.0180f, 0.0175f),
            SpineKnotSpec(0.5059f, listOf( 0.0045f,  0.0770f,  0.0450f), 0.0108f, 0.0102f, 0.0100f, 0.0100f),
            SpineKnotSpec(0.5205f, listOf( 0.0002f,  0.0830f,  0.0408f), 0.0082f, 0.0078f, 0.0075f, 0.0075f),
            SpineKnotSpec(0.5350f, listOf(-0.0052f,  0.0890f,  0.0382f), 0.0084f, 0.0080f, 0.0078f, 0.0078f),
            SpineKnotSpec(0.5542f, listOf(-0.0128f,  0.0970f,  0.0365f), 0.0162f, 0.0158f, 0.0156f, 0.0154f),
            SpineKnotSpec(0.5804f, listOf(-0.0242f,  0.1072f,  0.0372f), 0.0154f, 0.0150f, 0.0148f, 0.0146f),
            SpineKnotSpec(0.6080f, listOf(-0.0365f,  0.1158f,  0.0430f), 0.0130f, 0.0128f, 0.0126f, 0.0124f),
            SpineKnotSpec(0.6376f, listOf(-0.0475f,  0.1215f,  0.0550f), 0.0128f, 0.0126f, 0.0124f, 0.0124f),
            SpineKnotSpec(0.6701f, listOf(-0.0552f,  0.1232f,  0.0722f), 0.0132f, 0.0130f, 0.0128f, 0.0128f),
            SpineKnotSpec(0.7067f, listOf(-0.0598f,  0.1216f,  0.0930f), 0.0134f, 0.0132f, 0.0130f, 0.0130f),
            SpineKnotSpec(0.7448f, listOf(-0.0625f,  0.1168f,  0.1145f), 0.0130f, 0.0130f, 0.0128f, 0.0128f),
            SpineKnotSpec(0.7831f, listOf(-0.0628f,  0.1035f,  0.1325f), 0.0126f, 0.0126f, 0.0124f, 0.0124f),
            SpineKnotSpec(0.8294f, listOf(-0.0615f,  0.0775f,  0.1395f), 0.0124f, 0.0124f, 0.0122f, 0.0122f),
            SpineKnotSpec(0.8784f, listOf(-0.0595f,  0.0490f,  0.1395f), 0.0122f, 0.0122f, 0.0120f, 0.0120f),
            SpineKnotSpec(0.9226f, listOf(-0.0565f,  0.0250f,  0.1305f), 0.0120f, 0.0120f, 0.0118f, 0.0118f),
            SpineKnotSpec(0.9608f, listOf(-0.0528f,  0.0150f,  0.1110f), 0.0116f, 0.0116f, 0.0114f, 0.0114f),
            SpineKnotSpec(1.0000f, listOf(-0.0450f,  0.0145f,  0.0895f), 0.0112f, 0.0112f, 0.0110f, 0.0110f),
        )

        val DEFAULT_FLUID_VOLUME_LUT: List<FluidVolumeLutEntry> = listOf(
            FluidVolumeLutEntry(  0.00f, -0.0810f), FluidVolumeLutEntry(  0.11f, -0.0785f),
            FluidVolumeLutEntry(  0.99f, -0.0760f), FluidVolumeLutEntry(  3.36f, -0.0735f),
            FluidVolumeLutEntry(  7.83f, -0.0710f), FluidVolumeLutEntry( 14.92f, -0.0685f),
            FluidVolumeLutEntry( 24.46f, -0.0660f), FluidVolumeLutEntry( 36.83f, -0.0635f),
            FluidVolumeLutEntry( 51.71f, -0.0610f), FluidVolumeLutEntry( 68.80f, -0.0585f),
            FluidVolumeLutEntry( 88.10f, -0.0560f), FluidVolumeLutEntry(109.75f, -0.0535f),
            FluidVolumeLutEntry(133.51f, -0.0510f), FluidVolumeLutEntry(158.88f, -0.0485f),
            FluidVolumeLutEntry(185.75f, -0.0460f), FluidVolumeLutEntry(213.93f, -0.0435f),
            FluidVolumeLutEntry(243.31f, -0.0410f), FluidVolumeLutEntry(273.82f, -0.0385f),
            FluidVolumeLutEntry(305.09f, -0.0360f), FluidVolumeLutEntry(336.79f, -0.0335f),
            FluidVolumeLutEntry(368.75f, -0.0310f), FluidVolumeLutEntry(401.03f, -0.0285f),
            FluidVolumeLutEntry(433.50f, -0.0260f), FluidVolumeLutEntry(466.11f, -0.0235f),
            FluidVolumeLutEntry(498.61f, -0.0210f), FluidVolumeLutEntry(530.95f, -0.0185f),
            FluidVolumeLutEntry(562.87f, -0.0160f), FluidVolumeLutEntry(593.79f, -0.0135f),
            FluidVolumeLutEntry(623.05f, -0.0110f),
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
            CameraStationSpec("S0_HIATUS", "cardia",          1, false, listOf(-0.0219f,  0.0317f, -0.1182f), listOf(-0.0212f,  0.0116f, -0.0752f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S0",        "cardia",         -1, false, listOf(-0.0203f,  0.0267f, -0.0944f), listOf(-0.0201f,  0.0029f, -0.0646f), listOf(-0.09f, 0.720f,  0.69f)),
            CameraStationSpec("S1",        "fundus",         -1, true,  listOf(-0.0050f, -0.0155f, -0.0060f), listOf(-0.0385f, -0.0255f, -0.0880f), listOf( 0.04f, 0.999f,  0.00f)),
            CameraStationSpec("S1_FLUID",  "qa_fundus_fluid",-1, true,  listOf(-0.0050f, -0.0155f, -0.0060f), listOf(-0.0320f, -0.0560f, -0.0840f), listOf( 0.04f, 0.999f,  0.00f)),
            CameraStationSpec("S2a",       "body",            0, false, listOf(-0.0095f, -0.0125f, -0.0310f), listOf(-0.0145f, -0.0440f,  0.0460f), listOf( 0.06f, 0.998f,  0.00f)),
            CameraStationSpec("S2b",       "body",            1, false, listOf(-0.0105f, -0.0095f, -0.0240f), listOf( 0.0065f, -0.0560f,  0.0220f), listOf( 0.04f, 0.999f,  0.00f)),
            CameraStationSpec("S2c",       "body",            2, false, listOf( 0.0030f, -0.0175f, -0.0260f), listOf(-0.0040f,  0.0040f,  0.0380f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S2d",       "body",            3, false, listOf(-0.0110f, -0.0165f, -0.0220f), listOf( 0.0340f, -0.0240f,  0.0280f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S2e",       "body",            4, false, listOf( 0.0120f, -0.0165f, -0.0220f), listOf(-0.0310f, -0.0260f,  0.0280f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S3",        "angle",          -1, true,  listOf( 0.0215f, -0.0060f,  0.0765f), listOf( 0.0195f,  0.0285f,  0.0795f), listOf(-0.12f, 0.970f, -0.21f)),
            CameraStationSpec("S4",        "antrum",         -1, false, listOf( 0.0205f,  0.0385f,  0.0780f), listOf( 0.0120f,  0.0770f,  0.0480f), listOf(-0.16f, 0.720f,  0.67f)),
            CameraStationSpec("S5",        "pylorus",        -1, false, listOf( 0.0148f,  0.0582f,  0.0618f), listOf(-0.0121f,  0.0983f,  0.0339f), listOf(-0.14f, 0.700f,  0.70f)),
            CameraStationSpec("S6a",       "duodenum",        0, false, listOf(-0.0076f,  0.0948f,  0.0345f), listOf(-0.0424f,  0.1156f,  0.0460f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S6b",       "duodenum",        1, false, listOf(-0.0450f,  0.1238f,  0.0542f), listOf(-0.0637f,  0.1155f,  0.0965f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S6c",       "duodenum",        2, false, listOf(-0.0605f,  0.0924f,  0.1390f), listOf(-0.0586f,  0.0295f,  0.1307f), listOf( 0.98f, 0.000f, -0.18f)),
            CameraStationSpec("QA_FORNIX", "qa_fornix",      -1, true,  listOf(-0.0227f,  0.1093f,  0.0353f), listOf( 0.0026f,  0.0792f,  0.0451f), listOf( 0.00f, 1.000f,  0.00f)),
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
                s < 0.108f -> "fundus"
                s < 0.125f -> "cardia"
                s < 0.355f -> "body"
                s < 0.405f -> "angulus"
                s < 0.5059f -> "antrum"
                s <= 0.535f -> "pylorus"
                s < 0.6376f -> "duodenum_d1"
                s < 0.7831f -> "duodenum_d2"
                s < 0.935f -> "duodenum_d3"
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
            val k0 = knots[(idx - 1).coerceAtLeast(0)]
            val k1 = knots[idx]
            val k2 = knots[(idx + 1).coerceAtMost(knots.lastIndex)]
            val k3 = knots[(idx + 2).coerceAtMost(knots.lastIndex)]

            val span = (k2.s - k1.s).coerceAtLeast(1e-6f)
            val t = ((s - k1.s) / span).coerceIn(0f, 1f)

            val p0 = AnatVec3.fromList(k0.pos)
            val p1 = AnatVec3.fromList(k1.pos)
            val p2 = AnatVec3.fromList(k2.pos)
            val p3 = AnatVec3.fromList(k3.pos)

            val pos = catmullRomVec(p0, p1, p2, p3, t)
            val tan = catmullRomDeriv(p0, p1, p2, p3, t).normalized()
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

            fun slopeAt(k: Int): Float {
                if (k <= 0) return (selector(knots[1]) - selector(knots[0])) / (knots[1].s - knots[0].s).coerceAtLeast(1e-6f)
                if (k >= last) return (selector(knots[last]) - selector(knots[last - 1])) / (knots[last].s - knots[last - 1].s).coerceAtLeast(1e-6f)
                val hL = (knots[k].s - knots[k - 1].s).coerceAtLeast(1e-6f)
                val hR = (knots[k + 1].s - knots[k].s).coerceAtLeast(1e-6f)
                val dL = (selector(knots[k]) - selector(knots[k - 1])) / hL
                val dR = (selector(knots[k + 1]) - selector(knots[k])) / hR
                if (dL * dR <= 0f) return 0f
                val w1 = 2f * hR + hL
                val w2 = hR + 2f * hL
                return (w1 + w2) / (w1 / dL + w2 / dR)
            }

            val m1 = if (i1 == 0) d1 else slopeAt(i1)
            val m2 = if (i2 == last) d1 else slopeAt(i2)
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

        private fun catmullRomScalar(v0: Float, v1: Float, v2: Float, v3: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * (
                (2f * v1) +
                    (-v0 + v2) * t +
                    (2f * v0 - 5f * v1 + 4f * v2 - v3) * t2 +
                    (-v0 + 3f * v1 - 3f * v2 + v3) * t3
                )
        }

        private fun catmullRomVec(p0: AnatVec3, p1: AnatVec3, p2: AnatVec3, p3: AnatVec3, t: Float): AnatVec3 =
            AnatVec3(
                catmullRomScalar(p0.x, p1.x, p2.x, p3.x, t),
                catmullRomScalar(p0.y, p1.y, p2.y, p3.y, t),
                catmullRomScalar(p0.z, p1.z, p2.z, p3.z, t),
            )

        private fun catmullRomDeriv(p0: AnatVec3, p1: AnatVec3, p2: AnatVec3, p3: AnatVec3, t: Float): AnatVec3 {
            val t2 = t * t
            fun d(v0: Float, v1: Float, v2: Float, v3: Float): Float = 0.5f * (
                (-v0 + v2) +
                    2f * (2f * v0 - 5f * v1 + 4f * v2 - v3) * t +
                    3f * (-v0 + 3f * v1 - 3f * v2 + v3) * t2
                )
            return AnatVec3(d(p0.x, p1.x, p2.x, p3.x), d(p0.y, p1.y, p2.y, p3.y), d(p0.z, p1.z, p2.z, p3.z))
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
