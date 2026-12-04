package com.dissolvecrux.app.ui.gastric3d

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-math, watertight 3D anatomical mesh builders for a medical-education J-shaped human stomach,
 * a gravity-locked strictly horizontal fasting mucus lake, and a retroflexed gastroscope shaft.
 *
 * Coordinate system (Right-handed OpenGL ES 3.0, Left Lateral Decubitus clinical EGD posture):
 * - `-Y`: Gravity DOWN (Patient's Left: Fundus dependent mucus pool & bulging Greater Curvature)
 * - `+Y`: Gravity UP (Patient's Right: smoother Lesser Curvature, Angular Incisura, Antrum, Pylorus)
 * - `-Z`: Cranial (Head: closed blind Fundus dome pole `z = -3.30`, Distal Esophagus inlet)
 * - `+Z`: Caudal (Feet: Gastric Body sweeping down into the sharp J-bend at `z ≈ +2.68`)
 * - `+X`: Patient's Anterior wall (前壁); `-X`: Patient's Posterior wall (后壁)
 *
 * Mucosa & Retroflexed Scope vertex layout (22 floats = 88 bytes/vertex, 6 attributes):
 * - loc 0 `vec3 aPosition`     : Base 3D world-space position
 * - loc 1 `vec3 aNormal`       : Smooth area-weighted unit normal (inward for mucosa, outward for scope)
 * - loc 2 `vec4 aTangent`      : xyz = unit axial tangent (+s), w = local cross-sectional radius
 * - loc 3 `vec4 aInwardAndUV`  : xyz = unit radial vector toward centerline C(s), w = theta in [0..2π]
 * - loc 4 `vec4 aAnatomy`      : x = axialS, y = rugaeWeight, z = rugaeCrest, w = pylorusMask
 * - loc 5 `vec4 aHistology`    : x = zLineCoord, y = antrumWeight, z = duodenumWeight, w = scopeFlag
 *
 * Gravity-locked horizontal mucus lake vertex layout (4 floats = 16 bytes/vertex, 1 attribute):
 * - loc 0 `vec4 aFluidPosUV`   : x = world X, y = 0.0 (strictly flat horizontal), z = world Z, w = wallProxHint
 */
internal object GastricMeshBuilder {
    const val MUCOSA_RADIAL_SEGMENTS = 160
    const val MUCOSA_AXIAL_SEGMENTS = 320
    const val MUCOSA_FLOATS_PER_VERTEX = 22

    const val ESOPHAGUS_AXIAL_SEGMENTS = 56
    const val SCOPE_RADIAL_SEGMENTS = 24
    const val SCOPE_AXIAL_SEGMENTS = 52

    const val FLUID_U_SEGMENTS = 96
    const val FLUID_V_SEGMENTS = 128
    const val FLUID_FLOATS_PER_VERTEX = 4

    /** World-space Y height of the resting horizontal fasting mucus lake (gravity is -Y). */
    const val BASE_FLUID_LEVEL_Y = -0.98f

    /** Key normalized axial coordinates along the main J-stomach (Fundus pole=0 .. Duodenal cap=1). */
    const val CARDIA_AXIAL_S = 0.21875f     // j = 70 / 320
    const val ANGULAR_INCISURA_S = 0.645f
    const val PYLORUS_AXIAL_S = 0.855f
    const val PYLORUS_SIGMA = 0.038f        // Matches PYLORUS_SIGMA in GastricShaders.MUCOSA_VERT

    private const val TWO_PI = (2.0 * PI).toFloat()

    // Cutout patch on the Lesser Curvature (around theta = PI, s = CARDIA_AXIAL_S) for the manifold Esophagus inlet
    private const val CUTOUT_I_CENTER = 78  // Slightly anterior-lesser, anatomically faithful
    private const val CUTOUT_J_CENTER = 70
    private const val CUTOUT_HALF_I = 8     // 16 quads wide -> i in 70..86
    private const val CUTOUT_HALF_J = 8     // 16 quads tall -> j in 62..78
    private const val CUTOUT_RING_VERTS = 2 * (2 * CUTOUT_HALF_I + 2 * CUTOUT_HALF_J) // 64 vertices

    data class Vec3(val x: Float, val y: Float, val z: Float) {
        operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
        operator fun unaryMinus() = Vec3(-x, -y, -z)
        fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
        fun cross(o: Vec3): Vec3 = Vec3(
            y * o.z - z * o.y,
            z * o.x - x * o.z,
            x * o.y - y * o.x,
        )
        fun lengthSq(): Float = x * x + y * y + z * z
        fun length(): Float = sqrt(lengthSq())
        fun normalized(): Vec3 {
            val len = length()
            return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
        }
    }

    data class CenterlineFrame(
        val s: Float,
        val pos: Vec3,
        val tangent: Vec3,
        val greaterDir: Vec3,
        val anteriorDir: Vec3,
    )

    data class CrossSectionRadii(
        val rGreater: Float,
        val rLesser: Float,
        val rAntPost: Float,
        val incisuraLip: Float,
        val pylorusMask: Float,
    )

    data class RugaeSample(
        val weight: Float,
        val crest: Float,
        val radialDisp: Float,
    )

    data class CardiaJunction(
        val center: Vec3,
        val esoAxis: Vec3,
        val uAxis: Vec3,
        val vAxis: Vec3,
        val collarRadius: Float,
        val esoLength: Float,
    )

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

    // =========================================================================
    // 3D J-STOMACH ANATOMICAL SPLINE, CROSS-SECTION & RUGAE FIELD (PURE JVM)
    // =========================================================================

    private data class SpineKnot(val s: Float, val p: Vec3)

    // True asymmetric J-shaped human stomach centerline in Left Lateral Decubitus:
    // Fundus blind dome (s=0) -> Upper/Mid/Lower Body -> Sharp Angular Incisura bend (s=0.645)
    // -> Ascending Smooth Antrum (s=0.74) -> Pyloric Ring (s=0.855) -> Posteriorly curving Duodenal Bulb (s=1.0).
    // Curvature at the J-bend maintains R_curv >= 0.80 > rLesser(0.645)=0.46 to guarantee zero self-intersection.
    private val SPINE_KNOTS = arrayOf(
        SpineKnot(0.000f, Vec3(-0.26f, -0.38f, -3.30f)), // Fundus closed blind dome pole
        SpineKnot(0.100f, Vec3(-0.24f, -0.36f, -2.65f)), // Fundus vaulted chamber
        SpineKnot(0.220f, Vec3(-0.14f, -0.32f, -1.50f)), // Cardia level / Upper Body
        SpineKnot(0.360f, Vec3( 0.02f, -0.34f, -0.10f)), // Mid Gastric Body (peak rugae & pool)
        SpineKnot(0.480f, Vec3( 0.12f, -0.30f,  1.25f)), // Lower Gastric Body
        SpineKnot(0.580f, Vec3( 0.18f,  0.02f,  2.35f)), // Pre-Angular J-sweep
        SpineKnot(0.650f, Vec3( 0.24f,  0.68f,  2.68f)), // Angular Incisura elbow
        SpineKnot(0.720f, Vec3( 0.26f,  1.42f,  2.28f)), // Proximal Antrum (well above mucus lake)
        SpineKnot(0.800f, Vec3( 0.18f,  1.96f,  1.52f)), // Distal Pre-Pyloric Antrum
        SpineKnot(0.855f, Vec3( 0.10f,  2.20f,  1.10f)), // Pyloric Ring (orifice center)
        SpineKnot(0.925f, Vec3(-0.11f,  2.47f,  0.62f)), // Duodenal Bulb chamber (advances cleanly past pyloric plane)
        SpineKnot(1.000f, Vec3(-0.42f,  2.64f,  0.16f)), // Duodenal Bulb watertight closed distal cap (zero antral overlap)
    )

    private data class RadiusKnot(val s: Float, val rG: Float, val rL: Float, val rAP: Float)

    // Asymmetric cross-section radii (without end-cap dome scaling):
    // Greater Curvature bulges wide (-Y), Lesser Curvature is markedly tighter/flatter (+Y),
    // Antrum tapers smoothly, Pyloric Ring narrows to wide-open r=0.35 (closable to 0.008 in shader),
    // and Duodenal Bulb expands behind the ring to r=0.54.
    private val RADIUS_KNOTS = arrayOf(
        RadiusKnot(0.000f, 1.24f, 1.08f, 1.16f),
        RadiusKnot(0.110f, 1.28f, 1.10f, 1.18f), // Fundus widest dome (floor y ≈ -1.64)
        RadiusKnot(0.220f, 1.24f, 0.92f, 1.08f), // Cardia / Upper Body
        RadiusKnot(0.360f, 1.22f, 0.80f, 1.02f), // Mid Body (strong Greater vs Lesser asymmetry!)
        RadiusKnot(0.500f, 1.12f, 0.68f, 0.94f), // Lower Body
        RadiusKnot(0.600f, 1.04f, 0.54f, 0.88f), // Pre-Angular
        RadiusKnot(0.645f, 0.98f, 0.46f, 0.86f), // Angular Incisura (tight inner Lesser arch)
        RadiusKnot(0.720f, 0.82f, 0.72f, 0.78f), // Proximal Antrum
        RadiusKnot(0.800f, 0.58f, 0.54f, 0.56f), // Pre-Pyloric Antrum funnel
        RadiusKnot(0.855f, 0.35f, 0.34f, 0.34f), // Pyloric Ring (wide-open resting aperture)
        RadiusKnot(0.925f, 0.50f, 0.48f, 0.49f), // Duodenal Bulb expansion behind pylorus
        RadiusKnot(1.000f, 0.44f, 0.42f, 0.43f),
    )

    /** Computes the gravity-locked constant world-space Y height of the flat mucus lake. */
    fun computeFluidLevelY(fluidLevel: Float): Float {
        val clamped = fluidLevel.coerceIn(0.0f, 1.0f)
        return (BASE_FLUID_LEVEL_Y + (clamped - 0.35f) * 0.24f).coerceIn(-1.06f, -0.84f)
    }

    /** Evaluates the C1-smooth Catmull-Rom 3D centerline position `C(s)` for `s in [0, 1]`. */
    fun evaluateCenterlinePos(sRaw: Float): Vec3 {
        val s = sRaw.coerceIn(0f, 1f)
        val n = SPINE_KNOTS.size
        if (s <= SPINE_KNOTS[0].s) return SPINE_KNOTS[0].p
        if (s >= SPINE_KNOTS[n - 1].s) return SPINE_KNOTS[n - 1].p

        var seg = 0
        while (seg < n - 2 && s > SPINE_KNOTS[seg + 1].s) {
            seg++
        }
        val k1 = SPINE_KNOTS[seg]
        val k2 = SPINE_KNOTS[seg + 1]
        val k0 = SPINE_KNOTS[max(seg - 1, 0)]
        val k3 = SPINE_KNOTS[min(seg + 2, n - 1)]

        val ds = max(k2.s - k1.s, 1e-5f)
        val t = ((s - k1.s) / ds).coerceIn(0f, 1f)

        // Parameter-aware Catmull-Rom tangents scaled to segment interval [k1.s, k2.s]
        val m1 = if (seg == 0) {
            (k2.p - k1.p)
        } else {
            (k2.p - k0.p) * (ds / max(k2.s - k0.s, 1e-5f))
        }
        val m2 = if (seg == n - 2) {
            (k2.p - k1.p)
        } else {
            (k3.p - k1.p) * (ds / max(k3.s - k1.s, 1e-5f))
        }

        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2f * t3 - 3f * t2 + 1f
        val h10 = t3 - 2f * t2 + t
        val h01 = -2f * t3 + 3f * t2
        val h11 = t3 - t2

        return k1.p * h00 + m1 * h10 + k2.p * h01 + m2 * h11
    }

    /**
     * Evaluates the twist-free right-handed anatomical frame `(greaterDir, anteriorDir, tangent)`
     * at normalized axial parameter `s in [0, 1]`.
     *
     * Because the J-stomach sweeps primarily in the (Y, Z) coronal plane, anchoring `anteriorDir`
     * to world `+X` projected perpendicular to `tangent` produces a C-infinity smooth, zero-flip
     * frame where:
     * - `+greaterDir` (`theta = 0`) points to Greater Curvature (`-Y` in Body, `+Z` outside J-bend)
     * - `+anteriorDir` (`theta = π/2`) points to Anterior Wall (`+X`)
     * - `-greaterDir` (`theta = π`) points to Lesser Curvature (`+Y` in Body, `-Z` at Angular Incisura)
     */
    fun evaluateCenterline(sRaw: Float): CenterlineFrame {
        val s = sRaw.coerceIn(0f, 1f)
        val eps = 0.002f
        val pMinus = evaluateCenterlinePos((s - eps).coerceAtLeast(0f))
        val pPlus = evaluateCenterlinePos((s + eps).coerceAtMost(1f))
        val pos = evaluateCenterlinePos(s)
        val tangent = (pPlus - pMinus).normalized()

        // Project world Anterior (+X) perpendicular to tangent -> strictly non-degenerate everywhere
        val antRaw = Vec3(1f - tangent.x * tangent.x, -tangent.y * tangent.x, -tangent.z * tangent.x)
        val anteriorDir = antRaw.normalized()
        // cross(anteriorDir, tangent) gives -Y (Greater Curvature) when tangent = +Z (Body)
        val greaterDir = anteriorDir.cross(tangent).normalized()

        return CenterlineFrame(
            s = s,
            pos = pos,
            tangent = tangent,
            greaterDir = greaterDir,
            anteriorDir = anteriorDir,
        )
    }

    /** Evaluates asymmetric cross-section radii, closed end-cap scaling, incisura lip, and pylorus mask. */
    fun evaluateRadii(sRaw: Float): CrossSectionRadii {
        val s = sRaw.coerceIn(0f, 1f)
        val n = RADIUS_KNOTS.size
        var seg = 0
        while (seg < n - 2 && s > RADIUS_KNOTS[seg + 1].s) {
            seg++
        }
        val a = RADIUS_KNOTS[seg]
        val b = RADIUS_KNOTS[min(seg + 1, n - 1)]
        val span = max(b.s - a.s, 1e-5f)
        val u = smoothstep(0f, 1f, ((s - a.s) / span).coerceIn(0f, 1f))

        var rG = lerp(a.rG, b.rG, u)
        var rL = lerp(a.rL, b.rL, u)
        var rAP = lerp(a.rAP, b.rAP, u)

        // Smooth watertight hemispherical/ellipsoidal blind dome cap at Fundus (s -> 0)
        val fundusCapSpan = 0.115f
        val fundusScale = if (s < fundusCapSpan) {
            val q = 1f - s / fundusCapSpan
            sqrt(max(1f - q * q, 0f))
        } else {
            1f
        }

        // Smooth watertight closed distal cap at Duodenal Bulb (s -> 1)
        val duoCapStart = 0.935f
        val duoScale = if (s > duoCapStart) {
            val q = (s - duoCapStart) / (1f - duoCapStart)
            sqrt(max(1f - q * q, 0f))
        } else {
            1f
        }

        val endScale = fundusScale * duoScale
        rG *= endScale
        rL *= endScale
        rAP *= endScale

        // Sharp, smooth rounded crescent ridge of the Angular Incisura on the inner Lesser Curvature
        val incZ = (s - ANGULAR_INCISURA_S) / 0.036f
        val incisuraLip = 0.135f * exp(-incZ * incZ)

        // Muscular Pyloric Sphincter mask (1.0 at exact pyloric ring lip s=0.855, 0.0 in antrum/duodenum)
        val pylZ = (s - PYLORUS_AXIAL_S) / PYLORUS_SIGMA
        val pylorusMask = exp(-pylZ * pylZ)

        return CrossSectionRadii(
            rGreater = rG,
            rLesser = rL,
            rAntPost = rAP,
            incisuraLip = incisuraLip,
            pylorusMask = pylorusMask,
        )
    }

    /**
     * Evaluates anatomical gastric rugae relief at `(s, theta)`:
     * - Prominent, plump, tortuous, closely-packed parallel longitudinal folds (`迂曲宛转、互相平行靠拢`)
     *   with localized smooth Y-shaped branching (`偶见分支`) along the Fundus & Greater Curvature Body.
     * - Markedly suppressed & straighter along the Lesser Curvature (Magenstrasse).
     * - Smoothly narrows and vanishes completely before the Angular Incisura & Smooth Antrum
     *   (`自胃上部延伸至窦部时逐渐变细消失`), guaranteeing ZERO coarse rugae in Antrum/Pylorus/Duodenum.
     */
    fun evaluateRugae(sRaw: Float, theta: Float): RugaeSample {
        val s = sRaw.coerceIn(0f, 1f)
        val cosT = cos(theta)
        val sinT = sin(theta)

        // 1. Axial prominence envelope:
        //    Fades smoothly at Fundus blind pole (s < 0.045), peaks across Upper/Mid Body (0.14..0.46),
        //    smoothly tapers and vanishes completely into flat smooth mucosa before Angular Incisura (s >= 0.625).
        val poleFade = smoothstep(0.020f, 0.095f, s)
        val antrumTaper = 1f - smoothstep(0.450f, 0.620f, s)
        val axialEnv = poleFade * antrumTaper
        if (axialEnv <= 1e-4f) {
            return RugaeSample(weight = 0f, crest = 0.5f, radialDisp = 0f)
        }

        // 2. Circumferential asymmetry:
        //    Greater Curvature (cosT ≈ +1) carries thick cerebriform rugae; Anterior/Posterior (cosT ≈ 0)
        //    carry moderate parallel folds; Lesser Curvature Magenstrasse (cosT -> -1) is smooth/flat.
        val greaterBias = smoothstep(-0.82f, 0.35f, cosT)
        val magenstrasseFlat = 0.06f + 0.94f * greaterBias
        val rugaeWeight = (axialEnv * magenstrasseFlat).coerceIn(0f, 1f)

        // 3. Coherent tortuous meandering warp shared by adjacent folds so parallel rugae curve together
        val meanderScale = 0.25f + 0.75f * greaterBias
        val meander = (
            0.24f * sin(s * 22.0f + 0.75f * sin(theta * 2f) + 0.4f) +
                0.15f * cos(s * 35.0f - 1.25f * cos(theta) + 0.9f) +
                0.08f * sin(s * 54.0f + 1.8f * sin(theta * 3f))
            ) * meanderScale

        // Slight axial narrowing/convergence as folds approach the lower body/antrum
        val foldCount = 11.0f
        val basePhase = foldCount * (theta + meander) + 1.4f * sin(s * 14.0f)

        // 4. Localized smooth Y-branching (bifurcation):
        //    At 3 anatomical Body zones along the Greater/Anterior/Posterior walls, a single plump ridge
        //    smoothly splits into two parallel closely-packed daughter ridges via smooth-max!
        val branchA = exp(-((s - 0.27f) / 0.055f).let { it * it }) * smoothstep(0.10f, 0.75f, cosT * 0.8f + sinT * 0.6f)
        val branchB = exp(-((s - 0.40f) / 0.060f).let { it * it }) * smoothstep(0.10f, 0.75f, cosT * 0.85f - sinT * 0.52f)
        val branchC = exp(-((s - 0.51f) / 0.048f).let { it * it }) * smoothstep(0.25f, 0.85f, cosT)
        val branchFactor = (branchA + branchB + branchC).coerceIn(0f, 1f)

        fun plumpRidge(phi: Float): Float {
            // Rounded fleshy crest with narrow inter-rugal groove (authentic mucosa fold cross-section)
            val c = (0.5f + 0.5f * cos(phi)).coerceIn(0f, 1f)
            return c.pow(0.72f)
        }

        val splitOffset = 0.78f * branchFactor
        val rLeft = plumpRidge(basePhase - splitOffset)
        val rRight = plumpRidge(basePhase + splitOffset)
        val primaryRidge = smoothMax(rLeft, rRight, 0.16f)

        // Subtle organic axial fullness modulation so ridges feel living, never extruded plastic tubes
        val organicSwell = 0.82f + 0.18f * sin(s * 29.0f + cosT * 2.1f) * cos(s * 17.0f - sinT * 1.9f)
        val crestRaw = (primaryRidge * organicSwell).coerceIn(0f, 1f)
        val crest = lerp(0.5f, crestRaw, rugaeWeight)

        // Inward displacement into lumen (positive = ridge protrudes inward; valley sits at base wall)
        val maxRugaeDepth = 0.115f
        val radialDisp = rugaeWeight * (crestRaw - 0.22f) * maxRugaeDepth

        return RugaeSample(
            weight = rugaeWeight,
            crest = crest,
            radialDisp = radialDisp,
        )
    }

    /** Evaluates the base 3D world-space position on the main J-stomach cavity (before Cardia collar cutout). */
    fun evaluateSurfacePoint(sRaw: Float, theta: Float): Vec3 {
        val s = sRaw.coerceIn(0f, 1f)
        val frame = evaluateCenterline(s)
        val radii = evaluateRadii(s)
        val rugae = evaluateRugae(s, theta)

        val cosT = cos(theta)
        val sinT = sin(theta)

        // Smooth C-infinity asymmetric cross-section: Greater (theta=0) bulges to rG, Lesser (theta=PI) sits at -rL
        val halfMajor = 0.5f * (radii.rGreater + radii.rLesser)
        val centerShift = 0.5f * (radii.rGreater - radii.rLesser)
        var gCoord = centerShift + halfMajor * cosT
        val aCoord = radii.rAntPost * sinT

        // Flatten Lesser Curvature Magenstrasse gently in Gastric Body
        val bodyMask = smoothstep(0.16f, 0.26f, s) * (1f - smoothstep(0.52f, 0.62f, s))
        val lesserWallMask = smoothstep(-0.20f, -0.88f, cosT)
        gCoord += lesserWallMask * bodyMask * 0.055f

        // Sculpt smooth crescent Angular Incisura ridge protruding inward on inner Lesser Curvature at s=0.645
        val incWallMask = smoothstep(-0.12f, -0.90f, cosT)
        gCoord += incWallMask * radii.incisuraLip

        // Subtle muscular torus lip thickening right at the Pyloric Ring (s=0.855)
        val pylorusTorus = 0.032f * radii.pylorusMask

        val rawOffset = frame.greaterDir * gCoord + frame.anteriorDir * aCoord
        val localR = rawOffset.length()
        if (localR < 1e-5f) {
            return frame.pos
        }
        val radialOut = rawOffset * (1f / localR)

        // Clamp inward rugae + torus displacement safely to <= 16% of local lumen radius (zero self-intersection!)
        val maxAllowedInward = 0.16f * localR
        val inwardTotal = (rugae.radialDisp + pylorusTorus).coerceIn(-0.04f * localR, maxAllowedInward)

        return frame.pos + radialOut * (localR - inwardTotal)
    }

    /** Returns the exact 3D position and oblique esophageal inlet axis for the Cardia / Angle of His junction. */
    fun cardiaJunctionInfo(): CardiaJunction {
        val thetaCenter = TWO_PI * (CUTOUT_I_CENTER.toFloat() / MUCOSA_RADIAL_SEGMENTS.toFloat())
        val center = evaluateSurfacePoint(CARDIA_AXIAL_S, thetaCenter)
        // Distal esophagus enters obliquely cranially (-Z) and from patient's right (+Y), creating the acute Angle of His
        val esoAxis = Vec3(-0.06f, 0.64f, -0.766f).normalized()
        // Anchor vAxis to Anterior (+X) perpendicular to esoAxis -> right-handed (uAxis, vAxis, esoAxis)
        val vAxis = Vec3(1f - esoAxis.x * esoAxis.x, -esoAxis.y * esoAxis.x, -esoAxis.z * esoAxis.x).normalized()
        val uAxis = vAxis.cross(esoAxis).normalized()
        return CardiaJunction(
            center = center,
            esoAxis = esoAxis,
            uAxis = uAxis,
            vAxis = vAxis,
            collarRadius = 0.39f,
            esoLength = 2.05f,
        )
    }

    /** Evaluates the gently curved Distal Esophagus centerline at `u in [0, 1]` (0=Cardia collar, 1=proximal cap). */
    fun evaluateEsophagusCenter(uRaw: Float): Vec3 {
        val u = uRaw.coerceIn(0f, 1f)
        val cj = cardiaJunctionInfo()
        // Very subtle organic curvature so the distal esophagus never looks like a rigid CAD pipe
        val bendU = -0.09f * u * u
        val bendV = 0.06f * sin(u * PI.toFloat())
        return cj.center + cj.esoAxis * (0.07f + u * cj.esoLength) + cj.uAxis * bendU + cj.vAxis * bendV
    }

    // =========================================================================
    // 1. WATERTIGHT 3D J-STOMACH + ESOPHAGUS-CARDIA MANIFOLD MESH BUILDER
    // =========================================================================

    /**
     * Generates the unified watertight 3D J-shaped gastric cavity + manifold Distal Esophagus sleeve:
     * - Main J-cavity: `radialSegments x axialSegments` with welded UV seam (`theta` strictly `0..2π`),
     *   closed Fundus blind dome pole (`s = 0`), and closed Duodenal Bulb pole (`s = 1`).
     * - Esophagus-Cardia side branch: smoothly cut & lofted from a 64-vertex circular collar on the
     *   Upper Lesser Curvature with shared averaged normals (C1 seamless across the Angle of His),
     *   carrying signed `zLineCoord` for the serrated squamocolumnar Z-line and sealed by a proximal cap.
     */
    fun buildClosedGastricCavityMesh(
        radialSegments: Int = MUCOSA_RADIAL_SEGMENTS,
        axialSegments: Int = MUCOSA_AXIAL_SEGMENTS,
    ): MeshBuffers {
        require(radialSegments >= 160) { "Radial segments must be >= 160" }
        require(axialSegments >= 320) { "Axial segments must be >= 320" }

        val cols = radialSegments + 1 // Welded seam: i=0 (theta=0) and i=radialSegments (theta=2*PI) share exact pos & normal
        val openRings = axialSegments - 1 // j = 1..(axialSegments - 1)
        val mainRingVerts = openRings * cols
        val fundusPoleIdx = mainRingVerts
        val duodenumPoleIdx = mainRingVerts + 1

        // Esophagus side-branch vertex layout: (ESOPHAGUS_AXIAL_SEGMENTS) rings of (CUTOUT_RING_VERTS + 1) + 1 proximal pole
        val esoCols = CUTOUT_RING_VERTS + 1 // 65 welded seam columns (phi = 0..2*PI)
        val esoStartIdx = duodenumPoleIdx + 1
        val esoRingVerts = ESOPHAGUS_AXIAL_SEGMENTS * esoCols
        val esoPoleIdx = esoStartIdx + esoRingVerts
        val totalVerts = esoPoleIdx + 1

        val verts = FloatArray(totalVerts * MUCOSA_FLOATS_PER_VERTEX)

        // Precompute cutout bounds scaled proportionally if caller passes non-default density
        val iCenter = (CUTOUT_I_CENTER * radialSegments) / MUCOSA_RADIAL_SEGMENTS
        val jCenter = (CUTOUT_J_CENTER * axialSegments) / MUCOSA_AXIAL_SEGMENTS
        val iMin = iCenter - CUTOUT_HALF_I
        val iMax = iCenter + CUTOUT_HALF_I
        val jMin = jCenter - CUTOUT_HALF_J
        val jMax = jCenter + CUTOUT_HALF_J

        val cj = cardiaJunctionInfo()

        fun mainIdx(j: Int, i: Int): Int = (j - 1) * cols + i

        // Helper to write non-normal attributes for a vertex (normals computed globally from triangles afterward!)
        fun writeVertex(
            idx: Int,
            pos: Vec3,
            tangent: Vec3,
            localR: Float,
            inward: Vec3,
            theta: Float,
            axialS: Float,
            rugaeWeight: Float,
            rugaeCrest: Float,
            pylorusMask: Float,
            zLineCoord: Float,
            antrumWeight: Float,
            duodenumWeight: Float,
            scopeFlag: Float,
        ) {
            val base = idx * MUCOSA_FLOATS_PER_VERTEX
            verts[base + 0] = pos.x
            verts[base + 1] = pos.y
            verts[base + 2] = pos.z
            // Normal slots [3..5] populated after global area-weighted triangle accumulation
            verts[base + 6] = tangent.x
            verts[base + 7] = tangent.y
            verts[base + 8] = tangent.z
            verts[base + 9] = localR
            verts[base + 10] = inward.x
            verts[base + 11] = inward.y
            verts[base + 12] = inward.z
            verts[base + 13] = theta
            verts[base + 14] = axialS
            verts[base + 15] = rugaeWeight
            verts[base + 16] = rugaeCrest
            verts[base + 17] = pylorusMask
            verts[base + 18] = zLineCoord
            verts[base + 19] = antrumWeight
            verts[base + 20] = duodenumWeight
            verts[base + 21] = scopeFlag
        }

        // Map boundary loop of the Cardia cutout in strictly monotonic phi order (0..2*PI) around (uAxis, vAxis)
        val boundaryMainIndices = IntArray(CUTOUT_RING_VERTS)
        run {
            var k = 0
            // 1. Bottom/caudal edge (j = jMax): iCenter down to iMin + 1
            for (i in iCenter downTo iMin + 1) boundaryMainIndices[k++] = mainIdx(jMax, i)
            // 2. Left/anterior edge (i = iMin): jMax down to jMin + 1
            for (j in jMax downTo jMin + 1) boundaryMainIndices[k++] = mainIdx(j, iMin)
            // 3. Top/cranial (Angle of His) edge (j = jMin): iMin up to iMax - 1
            for (i in iMin until iMax) boundaryMainIndices[k++] = mainIdx(jMin, i)
            // 4. Right/posterior edge (i = iMax): jMin up to jMax - 1
            for (j in jMin until jMax) boundaryMainIndices[k++] = mainIdx(j, iMax)
            // 5. Remainder of bottom edge (j = jMax): iMax down to iCenter + 1
            for (i in iMax downTo iCenter + 1) boundaryMainIndices[k++] = mainIdx(jMax, i)
            check(k == CUTOUT_RING_VERTS) { "Expected $CUTOUT_RING_VERTS Cardia boundary verts, got $k" }
        }

        // Lookup from main vertex index -> exact uniform collar angle phi if it lies on the cutout boundary
        val boundaryPhiMap = HashMap<Int, Float>(CUTOUT_RING_VERTS * 2)
        for (k in 0 until CUTOUT_RING_VERTS) {
            boundaryPhiMap[boundaryMainIndices[k]] = TWO_PI * (k.toFloat() / CUTOUT_RING_VERTS.toFloat())
        }

        // ---------------------------------------------------------------------
        // 1A. Populate Main J-Stomach open rings j = 1..(axialSegments - 1)
        // ---------------------------------------------------------------------
        for (j in 1 until axialSegments) {
            val s = j.toFloat() / axialSegments.toFloat()
            val frame = evaluateCenterline(s)
            val radii = evaluateRadii(s)

            // Smooth histological zone weights along main J-stomach
            val antrumWeight = smoothstep(0.605f, 0.670f, s) * (1f - smoothstep(0.848f, 0.872f, s))
            val duodenumWeight = smoothstep(0.858f, 0.882f, s)

            for (i in 0..radialSegments) {
                val theta = if (i == radialSegments) TWO_PI else (TWO_PI * i.toFloat() / radialSegments.toFloat())
                val evalTheta = if (i == radialSegments) 0f else theta

                val vIdx = mainIdx(j, i)
                var pos = evaluateSurfacePoint(s, evalTheta)
                val rugae = evaluateRugae(s, evalTheta)
                var rugaeWeight = rugae.weight
                var rugaeCrest = rugae.crest
                var zLineCoord = 5.0f

                // Smooth Cardia Collar fillet & exact circular collar placement around the Lesser Curvature cutout
                val di = (i - iCenter).toFloat() / CUTOUT_HALF_I.toFloat()
                val dj = (j - jCenter).toFloat() / CUTOUT_HALF_J.toFloat()
                val boxD = max(abs(di), abs(dj))

                val exactBoundaryPhi = boundaryPhiMap[vIdx]
                if (exactBoundaryPhi != null) {
                    val cP = cos(exactBoundaryPhi)
                    val sP = sin(exactBoundaryPhi)
                    pos = cj.center +
                        cj.uAxis * (cj.collarRadius * cP) +
                        cj.vAxis * (cj.collarRadius * sP) +
                        cj.esoAxis * 0.07f
                    rugaeWeight = 0f
                    rugaeCrest = 0.5f
                    zLineCoord = 0.70f // Pure gastric cardia mucosa at collar lip (matches u=0 on esophagus sleeve)
                } else if (boxD > 1.0f && boxD < 2.15f) {
                    val phi = atan2(-di, dj)
                    val cP = cos(phi)
                    val sP = sin(phi)
                    val blend = smoothstep(2.15f, 1.0f, boxD)
                    val haloRadius = cj.collarRadius * (1.0f + (boxD - 1.0f) * 0.92f)
                    val lift = 0.07f * (1f - smoothstep(1.0f, 1.65f, boxD))
                    val targetPos = cj.center +
                        cj.uAxis * (haloRadius * cP) +
                        cj.vAxis * (haloRadius * sP) +
                        cj.esoAxis * lift
                    pos = pos * (1f - blend) + targetPos * blend
                    val calmMask = smoothstep(1.0f, 1.85f, boxD)
                    rugaeWeight *= calmMask
                    rugaeCrest = lerp(0.5f, rugaeCrest, calmMask)
                    zLineCoord = lerp(0.70f, 5.0f, smoothstep(1.0f, 1.65f, boxD))
                } else if (boxD < 1.0f) {
                    // Unused interior cutout vertex: keep finite valid values at collar center
                    pos = cj.center + cj.esoAxis * 0.07f
                    rugaeWeight = 0f
                    rugaeCrest = 0.5f
                    zLineCoord = 0.70f
                }

                val toCenter = frame.pos - pos
                val localR = max(toCenter.length(), 0.005f)
                val inward = toCenter * (1f / localR)

                writeVertex(
                    idx = vIdx,
                    pos = pos,
                    tangent = frame.tangent,
                    localR = localR,
                    inward = inward,
                    theta = theta,
                    axialS = s,
                    rugaeWeight = rugaeWeight,
                    rugaeCrest = rugaeCrest,
                    pylorusMask = radii.pylorusMask,
                    zLineCoord = zLineCoord,
                    antrumWeight = antrumWeight,
                    duodenumWeight = duodenumWeight,
                    scopeFlag = 0f,
                )
            }
        }

        // Fundus closed blind dome pole (s = 0.0)
        run {
            val f0 = evaluateCenterline(0f)
            writeVertex(
                idx = fundusPoleIdx,
                pos = f0.pos,
                tangent = f0.tangent,
                localR = 0.005f,
                inward = f0.tangent,
                theta = 0f,
                axialS = 0f,
                rugaeWeight = 0f,
                rugaeCrest = 0.5f,
                pylorusMask = 0f,
                zLineCoord = 5.0f,
                antrumWeight = 0f,
                duodenumWeight = 0f,
                scopeFlag = 0f,
            )
        }

        // Duodenal Bulb watertight closed distal cap pole (s = 1.0)
        run {
            val f1 = evaluateCenterline(1f)
            writeVertex(
                idx = duodenumPoleIdx,
                pos = f1.pos,
                tangent = f1.tangent,
                localR = 0.005f,
                inward = -f1.tangent,
                theta = 0f,
                axialS = 1f,
                rugaeWeight = 0f,
                rugaeCrest = 0.5f,
                pylorusMask = 0f,
                zLineCoord = 5.0f,
                antrumWeight = 0f,
                duodenumWeight = 1f,
                scopeFlag = 0f,
            )
        }

        // ---------------------------------------------------------------------
        // 1B. Populate Manifold Distal Esophagus + Cardia Rosette + Z-Line Sleeve
        // ---------------------------------------------------------------------
        for (ring in 0 until ESOPHAGUS_AXIAL_SEGMENTS) {
            val u = ring.toFloat() / ESOPHAGUS_AXIAL_SEGMENTS.toFloat() // 0 = Cardia collar .. <1 = proximal cap
            val center = evaluateEsophagusCenter(u)
            val nextCenter = evaluateEsophagusCenter((u + 0.01f).coerceAtMost(1f))
            val esoTan = (nextCenter - center).normalized()
            val vLocal = Vec3(1f - esoTan.x * esoTan.x, -esoTan.y * esoTan.x, -esoTan.z * esoTan.x).normalized()
            val uLocal = vLocal.cross(esoTan).normalized()

            // Radius profile: smooth flare from Cardia collar (0.39) -> gentle LES pinch (0.29) -> Z-line (0.35)
            // -> distal esophageal lumen (0.36) -> smooth watertight proximal closing cap (u > 0.88)
            val pinch = exp(-((u - 0.14f) / 0.095f).let { it * it })
            val baseR = lerp(cj.collarRadius, 0.36f, smoothstep(0.0f, 0.24f, u)) - 0.085f * pinch
            val capScale = if (u > 0.88f) {
                val q = (u - 0.88f) / 0.12f
                sqrt(max(1f - q * q, 0f))
            } else {
                1f
            }
            val rx = baseR * 1.04f * capScale
            val ry = baseR * 0.96f * capScale

            // Signed Z-line coordinate calibrated to GastricShaders.MUCOSA_FRAG flame serration (±0.12):
            //   u < 0.28 -> positive (+0.70 at collar: salmon-orange gastric cardia mucosa)
            //   u == 0.28 -> 0.0 (crisp jagged flame/tongue-shaped serrated squamocolumnar Z-line!)
            //   u > 0.28 -> negative (-0.05..-0.55 palisade vessels, down to -1.80 pale squamous esophagus)
            val zLineCoord = (0.28f - u) * 2.5f
            val axialS = -0.30f * u

            // Subtle longitudinal cardiac rosette pleats near the LES pinch (vanishing cleanly at collar & cap)
            val rosetteEnv = max(0f, sin(u.coerceIn(0f, 0.55f) / 0.55f * PI.toFloat())).pow(1.2f) * (1f - smoothstep(0.45f, 0.72f, u))

            for (k in 0..CUTOUT_RING_VERTS) {
                val phi = if (k == CUTOUT_RING_VERTS) TWO_PI else (TWO_PI * k.toFloat() / CUTOUT_RING_VERTS.toFloat())
                val evalPhi = if (k == CUTOUT_RING_VERTS) 0f else phi
                val idx = esoStartIdx + ring * esoCols + k

                val pos = if (ring == 0) {
                    // BIT-IDENTICAL 3D position to the Main J-Stomach cutout boundary ring!
                    val mIdx = boundaryMainIndices[k % CUTOUT_RING_VERTS]
                    val mb = mIdx * MUCOSA_FLOATS_PER_VERTEX
                    Vec3(verts[mb], verts[mb + 1], verts[mb + 2])
                } else {
                    val pleat = 0.024f * rosetteEnv * (0.65f * cos(evalPhi * 5f + 0.4f) + 0.35f * sin(evalPhi * 3f - 0.7f))
                    val cP = cos(evalPhi)
                    val sP = sin(evalPhi)
                    val off = uLocal * ((rx - pleat) * cP) + vLocal * ((ry - pleat) * sP)
                    center + off
                }

                val toCenter = center - pos
                val localR = max(toCenter.length(), 0.005f)
                val inward = toCenter * (1f / localR)
                val crest = (0.5f + 0.26f * rosetteEnv * cos(evalPhi * 5f + 0.4f)).coerceIn(0f, 1f)

                writeVertex(
                    idx = idx,
                    pos = pos,
                    tangent = -esoTan, // Points distally from Esophagus into Stomach (+flow direction)
                    localR = localR,
                    inward = inward,
                    theta = phi,
                    axialS = axialS,
                    rugaeWeight = 0f, // Esophagus & Cardia rosette have no coarse gastric Body rugae
                    rugaeCrest = crest,
                    pylorusMask = 0f,
                    zLineCoord = zLineCoord,
                    antrumWeight = 0f,
                    duodenumWeight = 0f,
                    scopeFlag = 0f,
                )
            }
        }

        // Esophagus watertight proximal closing pole
        run {
            val pEnd = evaluateEsophagusCenter(1f)
            val pPrev = evaluateEsophagusCenter(0.98f)
            val esoTan = (pEnd - pPrev).normalized()
            writeVertex(
                idx = esoPoleIdx,
                pos = pEnd,
                tangent = -esoTan,
                localR = 0.005f,
                inward = -esoTan,
                theta = 0f,
                axialS = -0.30f,
                rugaeWeight = 0f,
                rugaeCrest = 0.5f,
                pylorusMask = 0f,
                zLineCoord = -1.80f,
                antrumWeight = 0f,
                duodenumWeight = 0f,
                scopeFlag = 0f,
            )
        }

        // ---------------------------------------------------------------------
        // 1C. Build Indexed Triangles (Strictly Inward-Facing CCW Everywhere!)
        // ---------------------------------------------------------------------
        val cutoutQuads = (iMax - iMin) * (jMax - jMin)
        val mainQuadCount = (openRings - 1) * radialSegments - cutoutQuads
        val mainCapTris = radialSegments * 2 // Fundus pole + Duodenal pole
        val esoQuadCount = (ESOPHAGUS_AXIAL_SEGMENTS - 1) * CUTOUT_RING_VERTS
        val esoCapTris = CUTOUT_RING_VERTS

        val indices = IntArray((mainQuadCount + esoQuadCount) * 6 + (mainCapTris + esoCapTris) * 3)
        var iOut = 0

        // Main J-Stomach Fundus blind dome cap (inward +T winding)
        for (i in 0 until radialSegments) {
            indices[iOut++] = fundusPoleIdx
            indices[iOut++] = mainIdx(1, i)
            indices[iOut++] = mainIdx(1, i + 1)
        }

        // Main J-Stomach wall quads (skipping interior Cardia cutout quads)
        for (j in 1 until axialSegments - 1) {
            for (i in 0 until radialSegments) {
                if (i in iMin until iMax && j in jMin until jMax) continue
                val v00 = mainIdx(j, i)
                val v10 = mainIdx(j, i + 1)
                val v01 = mainIdx(j + 1, i)
                val v11 = mainIdx(j + 1, i + 1)

                // Verified inward CCW: (v01 - v00) x (v10 - v00) points strictly into lumen
                indices[iOut++] = v00
                indices[iOut++] = v01
                indices[iOut++] = v10

                indices[iOut++] = v10
                indices[iOut++] = v01
                indices[iOut++] = v11
            }
        }

        // Main J-Stomach Duodenal Bulb distal closed cap (inward -T winding)
        val lastMainJ = axialSegments - 1
        for (i in 0 until radialSegments) {
            indices[iOut++] = mainIdx(lastMainJ, i)
            indices[iOut++] = duodenumPoleIdx
            indices[iOut++] = mainIdx(lastMainJ, i + 1)
        }

        // Distal Esophagus sleeve quads (verified inward CCW around (uAxis, vAxis, esoAxis))
        for (ring in 0 until ESOPHAGUS_AXIAL_SEGMENTS - 1) {
            val row0 = esoStartIdx + ring * esoCols
            val row1 = esoStartIdx + (ring + 1) * esoCols
            for (k in 0 until CUTOUT_RING_VERTS) {
                val v00 = row0 + k
                val v10 = row0 + k + 1
                val v01 = row1 + k
                val v11 = row1 + k + 1

                indices[iOut++] = v00
                indices[iOut++] = v01
                indices[iOut++] = v10

                indices[iOut++] = v10
                indices[iOut++] = v01
                indices[iOut++] = v11
            }
        }

        // Esophagus proximal closing cap (inward -esoAxis winding)
        val lastEsoRow = esoStartIdx + (ESOPHAGUS_AXIAL_SEGMENTS - 1) * esoCols
        for (k in 0 until CUTOUT_RING_VERTS) {
            indices[iOut++] = lastEsoRow + k
            indices[iOut++] = esoPoleIdx
            indices[iOut++] = lastEsoRow + k + 1
        }
        check(iOut == indices.size) { "Index fill mismatch: $iOut vs ${indices.size}" }

        // ---------------------------------------------------------------------
        // 1D. Global Area-Weighted Smooth Normals + Seamless Seam & Collar Welding
        // ---------------------------------------------------------------------
        val nx = FloatArray(totalVerts)
        val ny = FloatArray(totalVerts)
        val nz = FloatArray(totalVerts)

        for (t in 0 until indices.size step 3) {
            val ia = indices[t]
            val ib = indices[t + 1]
            val ic = indices[t + 2]
            val ba = ia * MUCOSA_FLOATS_PER_VERTEX
            val bb = ib * MUCOSA_FLOATS_PER_VERTEX
            val bc = ic * MUCOSA_FLOATS_PER_VERTEX

            val e1x = verts[bb] - verts[ba]
            val e1y = verts[bb + 1] - verts[ba + 1]
            val e1z = verts[bb + 2] - verts[ba + 2]
            val e2x = verts[bc] - verts[ba]
            val e2y = verts[bc + 1] - verts[ba + 1]
            val e2z = verts[bc + 2] - verts[ba + 2]

            val cx = e1y * e2z - e1z * e2y
            val cy = e1z * e2x - e1x * e2z
            val cz = e1x * e2y - e1y * e2x

            nx[ia] += cx; ny[ia] += cy; nz[ia] += cz
            nx[ib] += cx; ny[ib] += cy; nz[ib] += cz
            nx[ic] += cx; ny[ic] += cy; nz[ic] += cz
        }

        // Weld Main J-Stomach UV seam normals (i=0 and i=radialSegments become bit-identical)
        for (j in 1 until axialSegments) {
            val i0 = mainIdx(j, 0)
            val iEnd = mainIdx(j, radialSegments)
            val sx = nx[i0] + nx[iEnd]
            val sy = ny[i0] + ny[iEnd]
            val sz = nz[i0] + nz[iEnd]
            nx[i0] = sx; ny[i0] = sy; nz[i0] = sz
            nx[iEnd] = sx; ny[iEnd] = sy; nz[iEnd] = sz
        }

        // Weld Esophagus UV seam normals (k=0 and k=CUTOUT_RING_VERTS become bit-identical)
        for (ring in 0 until ESOPHAGUS_AXIAL_SEGMENTS) {
            val k0 = esoStartIdx + ring * esoCols
            val kEnd = k0 + CUTOUT_RING_VERTS
            val sx = nx[k0] + nx[kEnd]
            val sy = ny[k0] + ny[kEnd]
            val sz = nz[k0] + nz[kEnd]
            nx[k0] = sx; ny[k0] = sy; nz[k0] = sz
            nx[kEnd] = sx; ny[kEnd] = sy; nz[kEnd] = sz
        }

        // Weld Main J-Stomach Cardia boundary loop normals WITH Esophagus Ring 0 normals (100% C1 seamless!)
        for (k in 0 until CUTOUT_RING_VERTS) {
            val mIdx = boundaryMainIndices[k]
            val eIdx = esoStartIdx + k
            val sx = nx[mIdx] + nx[eIdx]
            val sy = ny[mIdx] + ny[eIdx]
            val sz = nz[mIdx] + nz[eIdx]
            nx[mIdx] = sx; ny[mIdx] = sy; nz[mIdx] = sz
            nx[eIdx] = sx; ny[eIdx] = sy; nz[eIdx] = sz
            if (k == 0) {
                val eWrap = esoStartIdx + CUTOUT_RING_VERTS
                nx[eWrap] = sx; ny[eWrap] = sy; nz[eWrap] = sz
            }
        }

        // Normalize and commit to vertex buffer
        for (v in 0 until totalVerts) {
            val b = v * MUCOSA_FLOATS_PER_VERTEX
            val len = sqrt(nx[v] * nx[v] + ny[v] * ny[v] + nz[v] * nz[v])
            if (len > 1e-7f) {
                verts[b + 3] = nx[v] / len
                verts[b + 4] = ny[v] / len
                verts[b + 5] = nz[v] / len
            } else {
                // Fallback to stored inward radial direction (only applies to unreferenced interior cutout vertices)
                verts[b + 3] = verts[b + 10]
                verts[b + 4] = verts[b + 11]
                verts[b + 5] = verts[b + 12]
            }
        }

        return MeshBuffers(
            vertices = verts,
            indices = indices,
            floatsPerVertex = MUCOSA_FLOATS_PER_VERTEX,
        )
    }

    // =========================================================================
    // 2. GRAVITY-LOCKED STRICTLY FLAT HORIZONTAL MUCUS LAKE MESH BUILDER
    // =========================================================================

    /**
     * Generates a high-subdivision `96 x 128` **strictly flat horizontal** (`y == 0.0f` identically!)
     * mucus lake mesh conforming smoothly in `(X, Z)` to the dependent Fundus & Upper/Mid Body footprint.
     *
     * In `FLUID_VERT`, every vertex is placed at `worldY = uFluidInfo.x + microRipple` (`|microRipple| <= 0.012`),
     * guaranteeing a gravity-locked horizontal horizon with ZERO convex upward bulge or tunnel strip!
     * Exact depth-tested intersection against the 3D rugose cavity wall carves the natural shoreline.
     */
    fun buildDynamicFluidMesh(
        uSegments: Int = FLUID_U_SEGMENTS,
        vSegments: Int = FLUID_V_SEGMENTS,
    ): MeshBuffers {
        val cols = uSegments + 1
        val rows = vSegments + 1
        val vertices = FloatArray(cols * rows * FLUID_FLOATS_PER_VERTEX)
        var vOut = 0

        // Axial span covers ONLY the dependent Fundus & Gastric Body pool (s in [0.004, 0.575]).
        // Antrum, Pylorus, and Cardia lie far above BASE_FLUID_LEVEL_Y and outside this pool.
        val sStart = 0.004f
        val sEnd = 0.575f

        for (j in 0 until rows) {
            val vT = j.toFloat() / vSegments.toFloat()
            val s = lerp(sStart, sEnd, vT)
            val frame = evaluateCenterline(s)
            val radii = evaluateRadii(s)

            // Generous horizontal half-width covering the Fundus/Body X span with +0.20 wall tuck margin
            // so the depth-tested intersection cleanly seals into every curved Greater Curvature rugae crevice!
            val halfWidthX = max(0.35f, radii.rAntPost * 1.18f + 0.16f)
            val centerX = frame.pos.x
            val zWorld = frame.pos.z

            val axialEdgeProx = max(
                exp(-vT / 0.09f),
                exp(-(1f - vT) / 0.09f),
            )

            for (i in 0 until cols) {
                // Non-uniform spacing packs extra subdivisions near left/right wall shorelines
                val lin = (i.toFloat() / uSegments.toFloat()) * 2f - 1f // -1..1
                val uFrac = (0.64f * lin + 0.36f * sin(lin * (PI * 0.5)).toFloat()).coerceIn(-1f, 1f)
                val xWorld = centerX + uFrac * halfWidthX
                val sideProx = exp(-(1f - abs(uFrac)) / 0.18f)
                val wallProxHint = max(sideProx, axialEdgeProx).coerceIn(0f, 1f)

                vertices[vOut++] = xWorld
                vertices[vOut++] = 0.0f // STRICTLY FLAT HORIZONTAL CONSTANT Y == 0.0f!
                vertices[vOut++] = zWorld
                vertices[vOut++] = wallProxHint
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

                // CCW viewed from above (+Y normal): +X = right, +Z = toward viewer -> (v01 - v00) x (v10 - v00) = +Y
                indices[iOut++] = v00
                indices[iOut++] = v01
                indices[iOut++] = v10

                indices[iOut++] = v10
                indices[iOut++] = v01
                indices[iOut++] = v11
            }
        }

        return MeshBuffers(
            vertices = vertices,
            indices = indices,
            floatsPerVertex = FLUID_FLOATS_PER_VERTEX,
        )
    }

    // =========================================================================
    // 3. RETROFLEXED DARK ENDOSCOPE SHAFT MESH (FUNDUS J-TURN AUTHENTICITY)
    // =========================================================================

    /**
     * Generates a dark flexible gastroscope insertion tube passing cleanly through the Cardia Orifice
     * and sweeping in a gentle J-turn toward the retroflexed Fundus observer.
     *
     * Uses the EXACT same 22-float vertex layout as the mucosa mesh (`aHistology.w = 1.0f` scopeFlag)
     * with outward-facing CCW winding so it renders directly in Pass 1 with `mucosaProgram` and
     * receives authentic coaxial LED speculars & depth occlusion!
     */
    fun buildEndoscopeShaftMesh(
        radialSegments: Int = SCOPE_RADIAL_SEGMENTS,
        axialSegments: Int = SCOPE_AXIAL_SEGMENTS,
    ): MeshBuffers {
        val cj = cardiaJunctionInfo()
        val p0 = evaluateEsophagusCenter(0.75f)
        val p1 = evaluateEsophagusCenter(0.18f)
        val p2 = cj.center - cj.esoAxis * 0.05f               // Passes snugly through exact Cardia Orifice!
        val p3 = Vec3(0.24f, 0.04f, -0.96f)                   // Sweeps anterior-right out of Cardia
        val p4 = Vec3(0.36f, -0.44f, -0.34f)                  // Curves toward lower-right of Fundus view
        val p5 = Vec3(0.16f, -0.58f, 0.22f)                   // Terminates cleanly below/behind Fundus camera

        val knots = arrayOf(p0, p1, p2, p3, p4, p5)

        fun evalShaft(tRaw: Float): Vec3 {
            val t = tRaw.coerceIn(0f, 1f) * (knots.size - 1)
            val seg = min(t.toInt(), knots.size - 2)
            val u = (t - seg).coerceIn(0f, 1f)
            val k0 = knots[max(seg - 1, 0)]
            val k1 = knots[seg]
            val k2 = knots[seg + 1]
            val k3 = knots[min(seg + 2, knots.size - 1)]
            val m1 = (k2 - k0) * 0.5f
            val m2 = (k3 - k1) * 0.5f
            val u2 = u * u
            val u3 = u2 * u
            return k1 * (2f * u3 - 3f * u2 + 1f) +
                m1 * (u3 - 2f * u2 + u) +
                k2 * (-2f * u3 + 3f * u2) +
                m2 * (u3 - u2)
        }

        val cols = radialSegments + 1
        val rows = axialSegments + 1
        val totalVerts = rows * cols
        val verts = FloatArray(totalVerts * MUCOSA_FLOATS_PER_VERTEX)
        val shaftRadius = 0.135f // ~9.8 mm clinical Olympus GIF-HQ190 gastroscope scale

        for (j in 0 until rows) {
            val t = j.toFloat() / axialSegments.toFloat()
            val c = evalShaft(t)
            val cPrev = evalShaft((t - 0.008f).coerceAtLeast(0f))
            val cNext = evalShaft((t + 0.008f).coerceAtMost(1f))
            val tan = (cNext - cPrev).normalized()
            val ref = if (abs(tan.x) < 0.85f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
            val uDir = ref.cross(tan).normalized()
            val vDir = tan.cross(uDir).normalized() // Right-handed (uDir, vDir, tan)

            for (i in 0..radialSegments) {
                val theta = if (i == radialSegments) TWO_PI else (TWO_PI * i.toFloat() / radialSegments.toFloat())
                val evalTheta = if (i == radialSegments) 0f else theta
                val outDir = (uDir * cos(evalTheta) + vDir * sin(evalTheta)).normalized()
                val pos = c + outDir * shaftRadius

                val b = (j * cols + i) * MUCOSA_FLOATS_PER_VERTEX
                verts[b + 0] = pos.x
                verts[b + 1] = pos.y
                verts[b + 2] = pos.z
                verts[b + 3] = outDir.x // Outward normal (viewed from outside!)
                verts[b + 4] = outDir.y
                verts[b + 5] = outDir.z
                verts[b + 6] = tan.x
                verts[b + 7] = tan.y
                verts[b + 8] = tan.z
                verts[b + 9] = shaftRadius
                verts[b + 10] = -outDir.x
                verts[b + 11] = -outDir.y
                verts[b + 12] = -outDir.z
                verts[b + 13] = theta
                verts[b + 14] = t       // 0..1 along scope length for endoscopic cm depth bands
                verts[b + 15] = 0f
                verts[b + 16] = 0.5f
                verts[b + 17] = 0f
                verts[b + 18] = 5.0f
                verts[b + 19] = 0f
                verts[b + 20] = 0f
                verts[b + 21] = 1.0f    // scopeFlag = 1.0 -> dark flexible polymer shader branch
            }
        }

        val indices = IntArray(axialSegments * radialSegments * 6)
        var iOut = 0
        for (j in 0 until axialSegments) {
            val row0 = j * cols
            val row1 = (j + 1) * cols
            for (i in 0 until radialSegments) {
                val v00 = row0 + i
                val v10 = row0 + i + 1
                val v01 = row1 + i
                val v11 = row1 + i + 1

                // Outward-facing CCW (opposite of inward cavity!): (v10 - v00) x (v01 - v00) = +outDir
                indices[iOut++] = v00
                indices[iOut++] = v10
                indices[iOut++] = v01

                indices[iOut++] = v10
                indices[iOut++] = v11
                indices[iOut++] = v01
            }
        }

        return MeshBuffers(
            vertices = verts,
            indices = indices,
            floatsPerVertex = MUCOSA_FLOATS_PER_VERTEX,
        )
    }

    // =========================================================================
    // OPENGL ES 3.0 VAO / VBO / IBO UPLOADERS
    // =========================================================================

    /** Uploads a 22-float mucosa or retroflexed endoscope mesh into a GLES 3.0 VAO (locations 0..5). */
    fun uploadMucosaMesh(mesh: MeshBuffers): GpuMesh {
        require(mesh.floatsPerVertex == MUCOSA_FLOATS_PER_VERTEX) {
            "Expected $MUCOSA_FLOATS_PER_VERTEX floats/vertex, got ${mesh.floatsPerVertex}"
        }
        val (vao, vbo, ibo) = uploadRawBuffers(mesh)
        val strideBytes = MUCOSA_FLOATS_PER_VERTEX * 4

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)

        // loc 0: vec3 aPosition (offset 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        // loc 1: vec3 aNormal (offset 3 floats = 12 bytes)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 3 * 4)
        // loc 2: vec4 aTangent (offset 6 floats = 24 bytes)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, strideBytes, 6 * 4)
        // loc 3: vec4 aInwardAndUV (offset 10 floats = 40 bytes)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, strideBytes, 10 * 4)
        // loc 4: vec4 aAnatomy (offset 14 floats = 56 bytes)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, strideBytes, 14 * 4)
        // loc 5: vec4 aHistology (offset 18 floats = 72 bytes)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, strideBytes, 18 * 4)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return GpuMesh(vao = vao, vbo = vbo, ibo = ibo, indexCount = mesh.indexCount)
    }

    /** Uploads a 4-float horizontal mucus lake mesh into a GLES 3.0 VAO (location 0: `vec4 aFluidPosUV`). */
    fun uploadFluidMesh(mesh: MeshBuffers): GpuMesh {
        require(mesh.floatsPerVertex == FLUID_FLOATS_PER_VERTEX) {
            "Expected $FLUID_FLOATS_PER_VERTEX floats/vertex, got ${mesh.floatsPerVertex}"
        }
        val (vao, vbo, ibo) = uploadRawBuffers(mesh)
        val strideBytes = FLUID_FLOATS_PER_VERTEX * 4

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, strideBytes, 0)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return GpuMesh(vao = vao, vbo = vbo, ibo = ibo, indexCount = mesh.indexCount)
    }

    /** Convenience dispatcher uploading mucosa/scope (22 floats) or fluid (4 floats) meshes. */
    fun uploadToGpu(mesh: MeshBuffers): GpuMesh = when (mesh.floatsPerVertex) {
        MUCOSA_FLOATS_PER_VERTEX -> uploadMucosaMesh(mesh)
        FLUID_FLOATS_PER_VERTEX -> uploadFluidMesh(mesh)
        else -> {
            val (vao, vbo, ibo) = uploadRawBuffers(mesh)
            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, mesh.floatsPerVertex, GLES30.GL_FLOAT, false, mesh.floatsPerVertex * 4, 0)
            GLES30.glBindVertexArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GpuMesh(vao = vao, vbo = vbo, ibo = ibo, indexCount = mesh.indexCount)
        }
    }

    private fun uploadRawBuffers(mesh: MeshBuffers): Triple<Int, Int, Int> {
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
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, ibb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        return Triple(vao, vbo, ibo)
    }

    // =========================================================================
    // PURE MATH UTILITIES
    // =========================================================================

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = edge1 - edge0
        if (abs(denom) < 1e-6f) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / denom).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun smoothMax(a: Float, b: Float, k: Float): Float {
        val h = max(k - abs(a - b), 0f) / max(k, 1e-5f)
        return max(a, b) + h * h * k * 0.25f
    }
}
