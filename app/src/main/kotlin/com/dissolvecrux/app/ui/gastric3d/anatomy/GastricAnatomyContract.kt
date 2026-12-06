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
data class CardiaJunctionSpec(
    val sCardia: Float = 0.215f,
    val thetaRad: Float = 3.2816f,
    val collarCenter: List<Float> = listOf(-0.0170f, -0.0004f, -0.0579f),
    val esoAxis: List<Float> = listOf(-0.120f, 0.720f, -0.683f),
    val esoLengthM: Float = 0.0950f,
    val esoRadiusM: Float = 0.0115f,
    val collarRestRadiusM: Float = 0.0052f,
    val zLineU: Float = 0.15f,
    val angleOfHisDeg: Float = 41.7f,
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
    val cardiaS: Float = 0.215f,
    val angulusS: Float = 0.645f,
    val pylorusS: Float = 0.855f,
    val duodenumEndS: Float = 1.0f,
    val fundusFloorY: Float = -0.0779f,
    val fastingFluidY: Float = -0.0640f,
    val fastingVolumeMl: Float = 25.0f,
    val angulusCrestPos: List<Float> = listOf(0.0165f, 0.0141f, 0.0750f),
    val pylorusCenterPos: List<Float> = listOf(0.0035f, 0.0825f, 0.0400f),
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
    val schemaVersion: Int = 1,
    val units: String = "meters",
    val coordinateSystem: String = "gltf_yup_right_handed_left_lateral_decubitus",
    val gravityVector: List<Float> = listOf(0.0f, -1.0f, 0.0f),
    val optics: EndoscopeOpticsSpec = EndoscopeOpticsSpec(),
    val spineKnots: List<SpineKnotSpec> = DEFAULT_SPINE_KNOTS,
    val sampledNodes: List<SampledCenterlineNode> = DEFAULT_SAMPLED_NODES,
    val cardiaJunction: CardiaJunctionSpec = CardiaJunctionSpec(),
    val landmarks: AnatomyLandmarksSpec = AnatomyLandmarksSpec(),
    val fluidVolumeLut: List<FluidVolumeLutEntry> = DEFAULT_FLUID_VOLUME_LUT,
    val jTurnShaftControlPoints: List<List<Float>> = DEFAULT_JTURN_SHAFT_POINTS,
    val cameraStations: List<CameraStationSpec> = DEFAULT_CAMERA_STATIONS,
    val boneNames: List<String> = DEFAULT_BONE_NAMES,
    val shapeKeyNames: List<String> = DEFAULT_SHAPE_KEY_NAMES,
) {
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
                zoneId = zoneIdForS(sc),
            )
        }
        return evaluateSplineFromKnots(spineKnots, sc)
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

        // Fundus blind dome closure (s < 0.085)
        if (sc < FUNDUS_DOME_CLOSURE_S) {
            val u = 1f - (sc / FUNDUS_DOME_CLOSURE_S)
            val domeFactor = sqrt((1f - u * u).coerceAtLeast(0f))
            r *= domeFactor
        }

        // Flat D-shaped Magenstrasse flattening along Lesser Curvature (cos(theta) < -0.25, s in [0.18, 0.58])
        if (c < -0.25f && sc in 0.16f..0.60f) {
            val sMask = smoothstep(0.16f, 0.24f, sc) * (1f - smoothstep(0.52f, 0.60f, sc))
            val angMask = smoothstep(-0.25f, -0.85f, c)
            r -= 0.0030f * sMask * angMask
        }

        // Fleshy arched Angular Incisura crest protrusion at s = 0.645, theta in [135 deg, 225 deg]
        val dAng = (sc - landmarks.angulusS) / 0.042f
        if (abs(dAng) < 3f && c < -0.5f) {
            val axialBell = exp(-dAng * dAng)
            val angBell = smoothstep(-0.7071f, -1.0f, c)
            r -= 0.0065f * axialBell * angBell
        }

        return r.coerceAtLeast(0f)
    }

    /** Evaluates the 3D luminal wall surface point (SI meters) at axial [s] and angle [theta] rad. */
    fun wallPoint(s: Float, theta: Float): AnatVec3 {
        val sample = sampleCenterline(s)
        val r = evaluateRadius(s, theta)
        return sample.pos + sample.greaterDir * (r * cos(theta)) + sample.anteriorDir * (r * sin(theta))
    }

    /** Evaluates distal Esophagus centerline point for [u] in `[0, 1]` (`0` = Cardia collar, `1` = proximal inlet). */
    fun evaluateEsophagusCenter(u: Float): AnatVec3 {
        val uc = u.coerceIn(0f, 1f)
        return cardiaJunction.collarCenterVec + cardiaJunction.esoAxisUnit * (uc * cardiaJunction.esoLengthM)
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

    /** Looks up a clinical camera station by DataStore [modeCode] (`"cardia"`, `"fundus"`, `"body"`, `"angle"`, `"antrum"`, `"pylorus"`) and optional [bodyWallPreset] (`0..4`). */
    fun cameraStation(modeCode: String, bodyWallPreset: Int = -1): CameraStationSpec {
        val normalized = modeCode.lowercase()
        if (normalized == "body") {
            val preset = if (bodyWallPreset in 0..4) bodyWallPreset else 0
            cameraStations.firstOrNull { it.modeCode == "body" && it.bodyWallPreset == preset }?.let { return it }
        }
        return cameraStations.firstOrNull { it.modeCode == normalized }
            ?: DEFAULT_CAMERA_STATIONS.first { it.modeCode == "body" && it.bodyWallPreset == 0 }
    }

    /** Looks up a clinical camera station by integer index (`0=Cardia .. 5=Pylorus`) and [bodyWallPreset]. */
    fun cameraStationForIndex(stationIndex: Int, bodyWallPreset: Int = 0): CameraStationSpec {
        val code = MODE_CODES.getOrElse(stationIndex.coerceIn(0, 5)) { "body" }
        return cameraStation(code, if (code == "body") bodyWallPreset else -1)
    }

    /** Looks up a camera station by clinical ID (`"S0"`, `"S1"`, `"S2a"`..`"S2e"`, `"S3"`, `"S4"`, `"S5"`). */
    fun cameraStationById(id: String): CameraStationSpec? = cameraStations.firstOrNull { it.id == id }

    /**
     * Computes conservative positive radial clearance (SI meters) from [point] to the nearest luminal wall
     * (main J-stomach or distal Esophagus). Negative values indicate wall penetration.
     */
    fun wallClearanceM(point: AnatVec3, isEsophagus: Boolean = false): Float {
        if (isEsophagus) {
            val rel = point - cardiaJunction.collarCenterVec
            val proj = rel.dot(cardiaJunction.esoAxisUnit).coerceIn(0f, cardiaJunction.esoLengthM)
            val u = proj / cardiaJunction.esoLengthM.coerceAtLeast(1e-4f)
            val center = evaluateEsophagusCenter(u)
            val radialDist = (point - center).length()
            val collarBlend = smoothstep(0.0f, 0.18f, u)
            val wallR = lerp(cardiaJunction.collarRestRadiusM, cardiaJunction.esoRadiusM, collarBlend)
            return wallR - radialDist
        }

        // Find closest centerline node in main J-stomach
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
        // Refine locally with small step around bestS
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
     * Hard physiological invariant (§4.2): Esophagus (`s < 0`), Fundus (`0 <= s <= 0.21`), and
     * fixed Cardia collar have strictly `0.0f` peristaltic mobility!
     */
    fun peristalsisMobilityForS(s: Float): Float = when {
        s <= FUNDUS_NON_PERISTALTIC_MAX_S -> 0.0f
        s < 0.55f -> 0.75f * smoothstep(FUNDUS_NON_PERISTALTIC_MAX_S, 0.55f, s)
        s < 0.68f -> lerp(0.75f, 1.0f, smoothstep(0.55f, 0.68f, s))
        s <= 0.84f -> 1.0f
        s < 0.88f -> lerp(1.0f, 0.30f, smoothstep(0.84f, 0.88f, s))
        else -> 0.30f
    }

    companion object {
        const val SCHEMA_VERSION: Int = 1
        const val FUNDUS_DOME_CLOSURE_S: Float = 0.085f
        const val FUNDUS_NON_PERISTALTIC_MAX_S: Float = 0.21f
        const val MIN_CAMERA_WALL_CLEARANCE_M: Float = 0.008f
        const val MAX_SLOSH_TILT_DEG: Float = 2.5f
        const val MAX_SLOSH_TILT_RAD: Float = (MAX_SLOSH_TILT_DEG * PI / 180.0).toFloat()
        const val MAX_SLOSH_VERTICAL_M: Float = 0.002f
        const val JTURN_VISIBILITY_RADIUS: Float = 0.55f
        const val BONE_COUNT: Int = 28
        const val SHAPE_KEY_COUNT: Int = 11
        const val SAMPLED_NODE_COUNT: Int = 128

        val MODE_CODES: List<String> = listOf("cardia", "fundus", "body", "angle", "antrum", "pylorus")

        val DEFAULT_SPINE_KNOTS: List<SpineKnotSpec> = listOf(
            SpineKnotSpec(0.000f, listOf(-0.0260f, -0.0320f, -0.1160f), 0.0380f, 0.0340f, 0.0350f, 0.0340f),
            SpineKnotSpec(0.080f, listOf(-0.0240f, -0.0350f, -0.0980f), 0.0430f, 0.0380f, 0.0390f, 0.0360f),
            SpineKnotSpec(0.160f, listOf(-0.0180f, -0.0330f, -0.0740f), 0.0440f, 0.0340f, 0.0390f, 0.0350f),
            SpineKnotSpec(0.240f, listOf(-0.0100f, -0.0290f, -0.0460f), 0.0440f, 0.0290f, 0.0380f, 0.0340f),
            SpineKnotSpec(0.360f, listOf( 0.0000f, -0.0260f, -0.0060f), 0.0430f, 0.0250f, 0.0360f, 0.0320f),
            SpineKnotSpec(0.480f, listOf( 0.0080f, -0.0210f,  0.0350f), 0.0400f, 0.0220f, 0.0340f, 0.0300f),
            SpineKnotSpec(0.575f, listOf( 0.0140f, -0.0075f,  0.0715f), 0.0360f, 0.0185f, 0.0310f, 0.0280f),
            SpineKnotSpec(0.645f, listOf( 0.0165f,  0.0165f,  0.0835f), 0.0330f, 0.0145f, 0.0290f, 0.0270f),
            SpineKnotSpec(0.720f, listOf( 0.0150f,  0.0445f,  0.0755f), 0.0270f, 0.0215f, 0.0250f, 0.0240f),
            SpineKnotSpec(0.795f, listOf( 0.0100f,  0.0670f,  0.0565f), 0.0190f, 0.0170f, 0.0180f, 0.0175f),
            SpineKnotSpec(0.855f, listOf( 0.0035f,  0.0825f,  0.0400f), 0.0082f, 0.0078f, 0.0075f, 0.0075f),
            SpineKnotSpec(0.910f, listOf(-0.0095f,  0.0995f,  0.0250f), 0.0165f, 0.0160f, 0.0156f, 0.0152f),
            SpineKnotSpec(0.955f, listOf(-0.0315f,  0.1140f,  0.0310f), 0.0130f, 0.0126f, 0.0126f, 0.0124f),
            SpineKnotSpec(1.000f, listOf(-0.0490f,  0.1120f,  0.0680f), 0.0132f, 0.0132f, 0.0128f, 0.0128f),
        )

        val DEFAULT_FLUID_VOLUME_LUT: List<FluidVolumeLutEntry> = listOf(
            FluidVolumeLutEntry( 10.0f, -0.0700f),
            FluidVolumeLutEntry( 25.0f, -0.0640f),
            FluidVolumeLutEntry( 76.0f, -0.0560f),
            FluidVolumeLutEntry(158.0f, -0.0460f),
            FluidVolumeLutEntry(302.0f, -0.0320f),
            FluidVolumeLutEntry(494.0f, -0.0180f),
            FluidVolumeLutEntry(600.0f, -0.0120f),
        )

        val DEFAULT_JTURN_SHAFT_POINTS: List<List<Float>> = listOf(
            listOf(-0.0206f,  0.0212f, -0.0784f),
            listOf(-0.0170f, -0.0004f, -0.0579f),
            listOf(-0.0118f, -0.0155f, -0.0345f),
            listOf(-0.0065f, -0.0255f, -0.0080f),
            listOf(-0.0045f, -0.0275f,  0.0095f),
            listOf(-0.0048f, -0.0215f,  0.0045f),
        )

        val DEFAULT_CAMERA_STATIONS: List<CameraStationSpec> = listOf(
            CameraStationSpec("S0",  "cardia",  -1, false, listOf(-0.0205f,  0.0332f, -0.0862f), listOf(-0.0270f,  0.0046f, -0.0508f), listOf(-0.09f, 0.680f,  0.73f)),
            CameraStationSpec("S1",  "fundus",  -1, true,  listOf(-0.0050f, -0.0155f, -0.0060f), listOf(-0.0385f, -0.0255f, -0.0880f), listOf( 0.04f, 0.999f,  0.00f)),
            CameraStationSpec("S2a", "body",     0, false, listOf(-0.0095f, -0.0125f, -0.0310f), listOf(-0.0145f, -0.0440f,  0.0460f), listOf( 0.06f, 0.998f,  0.00f)),
            CameraStationSpec("S2b", "body",     1, false, listOf(-0.0105f, -0.0095f, -0.0240f), listOf( 0.0065f, -0.0560f,  0.0220f), listOf( 0.04f, 0.999f,  0.00f)),
            CameraStationSpec("S2c", "body",     2, false, listOf( 0.0030f, -0.0175f, -0.0260f), listOf(-0.0040f,  0.0040f,  0.0380f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S2d", "body",     3, false, listOf(-0.0110f, -0.0165f, -0.0220f), listOf( 0.0340f, -0.0240f,  0.0280f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S2e", "body",     4, false, listOf( 0.0120f, -0.0165f, -0.0220f), listOf(-0.0310f, -0.0260f,  0.0280f), listOf( 0.00f, 1.000f,  0.00f)),
            CameraStationSpec("S3",  "angle",   -1, true,  listOf( 0.0215f, -0.0060f,  0.0765f), listOf( 0.0195f,  0.0285f,  0.0795f), listOf(-0.12f, 0.970f, -0.21f)),
            CameraStationSpec("S4",  "antrum",  -1, false, listOf( 0.0205f,  0.0385f,  0.0780f), listOf( 0.0185f,  0.0795f,  0.0520f), listOf(-0.16f, 0.720f,  0.67f)),
            CameraStationSpec("S5",  "pylorus", -1, false, listOf( 0.0140f,  0.0615f,  0.0585f), listOf( 0.0105f,  0.0870f,  0.0430f), listOf(-0.14f, 0.700f,  0.70f)),
        )

        val DEFAULT_BONE_NAMES: List<String> = listOf(
            "DEF_Root", "DEF_Esoph_01", "DEF_Cardia",
            "DEF_Body_01", "DEF_Body_02", "DEF_Body_03", "DEF_Body_04",
            "DEF_Angulus", "DEF_Antrum_01", "DEF_Antrum_02", "DEF_Antrum_03",
            "DEF_Pylorus", "DEF_Duod_Bulb", "DEF_Duod_D2",
            "DEF_Fundus_Base", "DEF_Fundus_Dome",
            "DEF_GC_Body_02", "DEF_GC_Body_03", "DEF_GC_Body_04",
            "DEF_AntWall_Body_03", "DEF_PostWall_Body_03",
            "DEF_Ring_Antrum_01_GC", "DEF_Ring_Antrum_01_LC",
            "DEF_Ring_Antrum_02_GC", "DEF_Ring_Antrum_02_LC",
            "DEF_Ring_Antrum_03_GC", "DEF_Ring_Antrum_03_LC",
            "DEF_Pylorus_Ring",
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
        )

        val DEFAULT_SAMPLED_NODES: List<SampledCenterlineNode> = buildSampledNodes(DEFAULT_SPINE_KNOTS, SAMPLED_NODE_COUNT)

        /** Authoritative compile-time SI-meter anatomical contract matching blueprint §3.2–3.6 & §4.3–4.4. */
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

        fun zoneIdForS(s: Float): String = when {
            s < 0.0f -> "esophagus"
            s < 0.20f -> "fundus"
            s < 0.23f -> "cardia"
            s < 0.61f -> "body"
            s < 0.68f -> "angulus"
            s < 0.84f -> "antrum"
            s < 0.87f -> "pylorus"
            else -> "duodenum"
        }

        private fun buildSampledNodes(knots: List<SpineKnotSpec>, count: Int): List<SampledCenterlineNode> =
            List(count) { i ->
                val s = i.toFloat() / (count - 1).coerceAtLeast(1).toFloat()
                val sample = evaluateSplineFromKnots(knots, s)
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

        internal fun evaluateSplineFromKnots(knots: List<SpineKnotSpec>, sRaw: Float): CenterlineSample {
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
                rG = catmullRomScalar(k0.rG, k1.rG, k2.rG, k3.rG, t).coerceAtLeast(0.002f),
                rL = catmullRomScalar(k0.rL, k1.rL, k2.rL, k3.rL, t).coerceAtLeast(0.002f),
                rAnt = catmullRomScalar(k0.rAnt, k1.rAnt, k2.rAnt, k3.rAnt, t).coerceAtLeast(0.002f),
                rPost = catmullRomScalar(k0.rPost, k1.rPost, k2.rPost, k3.rPost, t).coerceAtLeast(0.002f),
                zoneId = zoneIdForS(s),
            )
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
