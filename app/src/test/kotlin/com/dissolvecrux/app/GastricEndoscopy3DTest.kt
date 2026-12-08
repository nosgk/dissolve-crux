package com.dissolvecrux.app

import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.ui.components.ClinicalHudBarSnapshot
import com.dissolvecrux.app.ui.components.EndoscopyScopeMode
import com.dissolvecrux.app.ui.components.GastricClinicalPhysiology
import com.dissolvecrux.app.ui.components.GastricMotilityState
import com.dissolvecrux.app.ui.components.LivingGastricPhysicsEngine
import com.dissolvecrux.app.ui.gastric3d.GastricBolusKind
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionEngine
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionPhase
import com.dissolvecrux.app.ui.gastric3d.GastricIngestAction
import com.dissolvecrux.app.ui.gastric3d.GastricMeshBuilder
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.dissolvecrux.app.ui.gastric3d.GastricShaders
import com.dissolvecrux.app.ui.gastric3d.GastricTextureLoader
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.Inflater
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class GastricEndoscopy3DTest {

    private fun resolveAppDir(): File {
        val candidates = listOf(File("."), File("app"))
        return candidates.first { File(it, "src/main/assets").exists() }
    }

    // =========================================================================
    // 1. WATERTIGHT 3D J-STOMACH + ESOPHAGUS-CARDIA MANIFOLD MESH INVARIANTS
    // =========================================================================

    @Test
    fun closedGastricMesh_meetsHighSubdivisionWatertightAndSeamInvariants() {
        assertTrue(GastricMeshBuilder.MUCOSA_RADIAL_SEGMENTS >= 160)
        assertTrue(GastricMeshBuilder.MUCOSA_AXIAL_SEGMENTS >= 320)
        assertEquals(22, GastricMeshBuilder.MUCOSA_FLOATS_PER_VERTEX)

        val mesh = GastricMeshBuilder.buildClosedGastricCavityMesh()
        val fpv = mesh.floatsPerVertex
        assertEquals(22, fpv)
        assertEquals(0, mesh.indexCount % 3)

        val radial = GastricMeshBuilder.MUCOSA_RADIAL_SEGMENTS
        val axial = GastricMeshBuilder.MUCOSA_AXIAL_SEGMENTS
        val cols = radial + 1
        val openRings = axial - 1
        val mainRingVerts = openRings * cols
        val fundusPoleIdx = mainRingVerts
        val duodenumPoleIdx = mainRingVerts + 1

        // Every vertex must have finite attributes and unit-length smooth normal
        var minZLine = Float.POSITIVE_INFINITY
        var maxZLine = Float.NEGATIVE_INFINITY
        var hasEsophagusSquamous = false
        var hasGastricCardia = false
        var hasDuodenum = false

        for (v in 0 until mesh.vertexCount) {
            val b = v * fpv
            for (k in 0 until fpv) {
                assertTrue("Non-finite float at vertex $v slot $k", mesh.vertices[b + k].isFinite())
            }
            val nx = mesh.vertices[b + 3]
            val ny = mesh.vertices[b + 4]
            val nz = mesh.vertices[b + 5]
            assertEquals("Non-unit normal at vertex $v", 1.0f, sqrt(nx * nx + ny * ny + nz * nz), 1e-3f)

            val zLine = mesh.vertices[b + 18]
            val duodW = mesh.vertices[b + 20]
            val scopeFlag = mesh.vertices[b + 21]
            assertEquals("Mucosa mesh vertex must have scopeFlag == 0", 0f, scopeFlag, 1e-6f)
            if (zLine < 4.5f) {
                minZLine = min(minZLine, zLine)
                maxZLine = max(maxZLine, zLine)
            }
            if (zLine < -0.5f) hasEsophagusSquamous = true
            if (zLine in 0.25f..0.85f) hasGastricCardia = true
            if (duodW > 0.95f) hasDuodenum = true
        }
        assertTrue("Expected squamous esophagus vertices below Z-line (minZLine=$minZLine)", hasEsophagusSquamous)
        assertTrue("Expected gastric cardia vertices above Z-line (maxZLine=$maxZLine)", hasGastricCardia)
        assertTrue("Expected Duodenal Bulb vertices behind pylorus", hasDuodenum)

        // Welded UV seam along Main J-Stomach: i=0 and i=radialSegments have bit-identical position & normal
        for (j in 1 until axial) {
            val i0 = ((j - 1) * cols) * fpv
            val iEnd = ((j - 1) * cols + radial) * fpv
            for (c in 0..5) {
                assertEquals("Seam mismatch at ring $j attr $c", mesh.vertices[i0 + c], mesh.vertices[iEnd + c], 1e-5f)
            }
        }

        // Verify every triangle index is in bounds, non-degenerate, and seals BOTH Fundus blind dome & Duodenal cap
        var fundusFanCount = 0
        var duodenumFanCount = 0
        for (t in 0 until mesh.indexCount step 3) {
            val a = mesh.indices[t]
            val b = mesh.indices[t + 1]
            val c = mesh.indices[t + 2]
            assertTrue(a in 0 until mesh.vertexCount)
            assertTrue(b in 0 until mesh.vertexCount)
            assertTrue(c in 0 until mesh.vertexCount)
            assertTrue("Degenerate triangle at $t", a != b && b != c && c != a)
            if (a == fundusPoleIdx || b == fundusPoleIdx || c == fundusPoleIdx) fundusFanCount++
            if (a == duodenumPoleIdx || b == duodenumPoleIdx || c == duodenumPoleIdx) duodenumFanCount++
        }
        assertEquals("Fundus blind dome must be sealed by $radial fan triangles", radial, fundusFanCount)
        assertEquals("Duodenal bulb cap must be sealed by $radial fan triangles", radial, duodenumFanCount)

        // Verify Fundus pole closes cleanly to zero radius (no open tunnel exit)
        val fundusPoleRadii = GastricMeshBuilder.evaluateRadii(0.0f)
        assertEquals(0f, fundusPoleRadii.rGreater, 1e-5f)
        assertEquals(0f, fundusPoleRadii.rLesser, 1e-5f)
        assertEquals(0f, fundusPoleRadii.rAntPost, 1e-5f)
    }

    // =========================================================================
    // 2. TRUE ASYMMETRIC J-SHAPED ANATOMY, RUGAE TAPER, INCISURA & PYLORUS
    // =========================================================================

    @Test
    fun asymmetricJShapedAnatomy_hasCurvaturesIncisuraSmoothAntrumAndPylorus() {
        // True J-shaped centerline in Left Lateral Decubitus (-Z cranial Fundus, +Z caudal Body/J-bend, +Y ascending Antrum/Pylorus)
        val pFundus = GastricMeshBuilder.evaluateCenterline(0.0f).pos
        val pMidBody = GastricMeshBuilder.evaluateCenterline(0.36f).pos
        val pIncisura = GastricMeshBuilder.evaluateCenterline(GastricMeshBuilder.ANGULAR_INCISURA_S).pos
        val pAntrum = GastricMeshBuilder.evaluateCenterline(0.76f).pos
        val pPylorus = GastricMeshBuilder.evaluateCenterline(GastricMeshBuilder.PYLORUS_AXIAL_S).pos
        val pDuodCap = GastricMeshBuilder.evaluateCenterline(1.0f).pos

        assertTrue("Fundus pole must be cranial (-Z): ${pFundus.z}", pFundus.z < -2.5f)
        assertTrue("J-bend elbow must sweep caudally (+Z): ${pIncisura.z}", pIncisura.z > 2.0f)
        assertTrue("Antrum/Pylorus must ascend significantly toward +Y relative to Mid Body", pPylorus.y > pMidBody.y + 2.0f)
        assertTrue("Pylorus must curve cranially back from J-elbow (true J-hook)", pPylorus.z < pIncisura.z - 1.0f)
        assertTrue("Duodenal Bulb must curve posteriorly (-X) behind Pylorus", pDuodCap.x < pPylorus.x - 0.4f)
        assertTrue("Antrum must lie strictly above Body centerline", pAntrum.y > pMidBody.y + 1.5f)

        // Strong Greater vs Lesser Curvature asymmetry across Gastric Body
        val midBodyRadii = GastricMeshBuilder.evaluateRadii(0.36f)
        assertTrue(
            "Greater Curvature (${midBodyRadii.rGreater}) must bulge wider than Lesser (${midBodyRadii.rLesser})",
            midBodyRadii.rGreater > midBodyRadii.rLesser * 1.35f,
        )

        // Full-coverage prominent rugae (~75-80% Body circumference: Greater, Anterior, Posterior & Fundus dome)
        // vs markedly flatter Lesser Curvature Magenstrasse
        val greaterRugae = GastricMeshBuilder.evaluateRugae(0.36f, 0.0f)
        val anteriorRugae = GastricMeshBuilder.evaluateRugae(0.36f, (PI * 0.5).toFloat())
        val posteriorRugae = GastricMeshBuilder.evaluateRugae(0.36f, (PI * 1.5).toFloat())
        val fundusDomeRugae = GastricMeshBuilder.evaluateRugae(0.14f, (PI * 0.5).toFloat())
        val lesserRugae = GastricMeshBuilder.evaluateRugae(0.36f, PI.toFloat())
        assertTrue("Greater Curvature Body must carry bold rugae (${greaterRugae.weight})", greaterRugae.weight > 0.75f)
        assertTrue("Anterior Body wall must carry full-coverage rugae (${anteriorRugae.weight})", anteriorRugae.weight > 0.50f)
        assertTrue("Posterior Body wall must carry full-coverage rugae (${posteriorRugae.weight})", posteriorRugae.weight > 0.50f)
        assertTrue("Fundus dome must carry full-coverage rugae (${fundusDomeRugae.weight})", fundusDomeRugae.weight > 0.45f)
        assertTrue("Lesser Curvature Magenstrasse must remain markedly flatter (${lesserRugae.weight})", lesserRugae.weight < 0.25f)

        // Rugae smoothly taper and vanish completely before Angular Incisura & Smooth Antrum
        for (s in listOf(0.645f, 0.70f, 0.76f, 0.82f, 0.855f, 0.92f)) {
            for (k in 0 until 8) {
                val theta = (2.0 * PI * k / 8.0).toFloat()
                val r = GastricMeshBuilder.evaluateRugae(s, theta)
                assertEquals("Smooth zone s=$s must have zero rugaeWeight", 0f, r.weight, 1e-5f)
                assertEquals("Smooth zone s=$s must have zero rugae radialDisp", 0f, r.radialDisp, 1e-5f)
            }
        }

        // Deep folded Duodenum carries baked circular Kerckring folds in rugaeCrest (while rugaeWeight == 0)
        val mesh = GastricMeshBuilder.buildClosedGastricCavityMesh()
        var duodMinCrest = 1f
        var duodMaxCrest = 0f
        for (v in 0 until mesh.vertexCount) {
            val b = v * mesh.floatsPerVertex
            val axS = mesh.vertices[b + 14]
            val duodW = mesh.vertices[b + 20]
            if (duodW > 0.90f && axS in 0.89f..0.97f) {
                assertEquals("Duodenal vertex must have gastric rugaeWeight == 0", 0f, mesh.vertices[b + 15], 1e-5f)
                val crest = mesh.vertices[b + 16]
                duodMinCrest = min(duodMinCrest, crest)
                duodMaxCrest = max(duodMaxCrest, crest)
            }
        }
        assertTrue(
            "Duodenum must exhibit 3D circular Kerckring fold relief (crest range ${duodMinCrest}..${duodMaxCrest})",
            duodMaxCrest - duodMinCrest > 0.35f,
        )

        // Instanced 3D Bolus/Chyme blob mesh invariants
        val bolusBlob = GastricMeshBuilder.buildBolusBlobMesh()
        assertEquals(6, bolusBlob.floatsPerVertex)
        assertTrue(bolusBlob.vertexCount >= 100)
        assertEquals(0, bolusBlob.indexCount % 3)
        for (v in 0 until bolusBlob.vertexCount) {
            val b = v * 6
            val nx = bolusBlob.vertices[b + 3]
            val ny = bolusBlob.vertices[b + 4]
            val nz = bolusBlob.vertices[b + 5]
            assertEquals(1f, sqrt(nx * nx + ny * ny + nz * nz), 1e-3f)
        }

        // Distinct sharp Angular Incisura arch lip peaking at ANGULAR_INCISURA_S
        val incRadii = GastricMeshBuilder.evaluateRadii(GastricMeshBuilder.ANGULAR_INCISURA_S)
        val antRadii = GastricMeshBuilder.evaluateRadii(0.78f)
        assertTrue("Angular Incisura must form distinct inner crescent lip (${incRadii.incisuraLip})", incRadii.incisuraLip > 0.11f)
        assertTrue("Incisura lip must subside in Mid Body", midBodyRadii.incisuraLip < 0.01f)
        assertTrue("Incisura lip must subside in Antrum", antRadii.incisuraLip < 0.01f)

        // Pyloric Ring wide-open base aperture + expansion into Duodenal Bulb behind it
        val pylRadii = GastricMeshBuilder.evaluateRadii(GastricMeshBuilder.PYLORUS_AXIAL_S)
        val duodRadii = GastricMeshBuilder.evaluateRadii(0.925f)
        assertEquals("Pylorus mask must peak at 1.0 at PYLORUS_AXIAL_S", 1.0f, pylRadii.pylorusMask, 1e-3f)
        assertTrue("Wide-open Pylorus radius should be ~0.30..0.40 (${pylRadii.rGreater})", pylRadii.rGreater in 0.30f..0.40f)
        assertTrue(
            "Duodenal Bulb (${duodRadii.rGreater}) must expand behind Pyloric Ring (${pylRadii.rGreater})",
            duodRadii.rGreater > pylRadii.rGreater * 1.30f,
        )
    }

    @Test
    fun phase3SculpturalAnatomy_hasInterlacedGroovesSmoothWallBillowsAndAsymmetricCrescenticDuodenum() {
        // 1. Interlaced cerebriform Fundus & Body grooves vary across BOTH theta AND axialS (not parallel straight ribs!)
        var fundusMin = 1f
        var fundusMax = 0f
        for (k in 0 until 24) {
            val theta = (2.0 * PI * k / 24.0).toFloat()
            val c = GastricMeshBuilder.evaluateRugae(0.14f, theta).crest
            fundusMin = min(fundusMin, c)
            fundusMax = max(fundusMax, c)
        }
        assertTrue("Fundus dome must exhibit strong cerebriform groove contrast (${fundusMin}..${fundusMax})",
            fundusMax - fundusMin > 0.50f)

        var bodyAxialMin = 1f
        var bodyAxialMax = 0f
        for (step in 0..28) {
            val s = 0.24f + step * 0.01f
            val c = GastricMeshBuilder.evaluateRugae(s, 0.25f).crest
            bodyAxialMin = min(bodyAxialMin, c)
            bodyAxialMax = max(bodyAxialMax, c)
        }
        assertTrue("Body interlacing grooves must vary strongly along axialS at fixed theta (${bodyAxialMin}..${bodyAxialMax})",
            bodyAxialMax - bodyAxialMin > 0.30f)

        // 2. Smooth-wall asymmetric muscular billows break Angle/Antrum/Lesser flatness without bumpy noise
        var antMinBillow = Float.POSITIVE_INFINITY
        var antMaxBillow = Float.NEGATIVE_INFINITY
        var antMinCrestOff = Float.POSITIVE_INFINITY
        var antMaxCrestOff = Float.NEGATIVE_INFINITY
        for (s in listOf(0.62f, 0.68f, 0.74f, 0.78f)) {
            for (k in 0 until 16) {
                val theta = (2.0 * PI * k / 16.0).toFloat()
                val (crestOff, inwardFrac) = GastricMeshBuilder.evaluateSmoothWallBillow(s, theta)
                assertTrue("Smooth-wall billow must stay gentle C2 (|inwardFrac| <= 0.06): $inwardFrac", abs(inwardFrac) <= 0.06f)
                antMinBillow = min(antMinBillow, inwardFrac)
                antMaxBillow = max(antMaxBillow, inwardFrac)
                antMinCrestOff = min(antMinCrestOff, crestOff)
                antMaxCrestOff = max(antMaxCrestOff, crestOff)
            }
        }
        assertTrue("Antrum/Angle smooth-wall billows must break cone flatness (${antMinBillow}..${antMaxBillow})",
            antMaxBillow - antMinBillow > 0.04f)
        assertTrue("Antrum/Angle smooth-wall crest modulation must be non-zero (${antMinCrestOff}..${antMaxCrestOff})",
            antMaxCrestOff - antMinCrestOff > 0.10f)
        // Smooth billows taper cleanly to 0 at Pyloric Ring & Duodenum
        assertEquals(0f, GastricMeshBuilder.evaluateSmoothWallBillow(GastricMeshBuilder.PYLORUS_AXIAL_S, 0.5f).second, 1e-5f)
        assertEquals(0f, GastricMeshBuilder.evaluateSmoothWallBillow(0.92f, 0.5f).second, 1e-5f)

        // 3. Asymmetric tilted overlapping crescentic Duodenal folds (NOT symmetric bullseye rings!)
        var maxRingAsymSpan = 0f
        var duodGlobalMin = 1f
        var duodGlobalMax = 0f
        for (s in listOf(0.895f, 0.915f, 0.935f, 0.955f)) {
            var ringMin = 1f
            var ringMax = 0f
            for (k in 0 until 24) {
                val theta = (2.0 * PI * k / 24.0).toFloat()
                val (crest, _) = GastricMeshBuilder.evaluateKerckringFold(s, theta)
                ringMin = min(ringMin, crest)
                ringMax = max(ringMax, crest)
                duodGlobalMin = min(duodGlobalMin, crest)
                duodGlobalMax = max(duodGlobalMax, crest)
            }
            maxRingAsymSpan = max(maxRingAsymSpan, ringMax - ringMin)
        }
        assertTrue("Duodenal crescentic folds must be asymmetric around theta on individual rings (maxRingSpan=$maxRingAsymSpan)",
            maxRingAsymSpan > 0.25f)
        assertTrue("Duodenal crescentic folds must have rich overall crest relief (${duodGlobalMin}..${duodGlobalMax})",
            duodGlobalMax - duodGlobalMin > 0.45f)
        assertEquals(0f, GastricMeshBuilder.evaluateKerckringFold(0.75f, 0f).second, 1e-5f)
    }

    @Test
    fun duodenalBulb_hasStrictPlaneSeparationAndZeroAntralWallIntersection() {
        val pylFrame = GastricMeshBuilder.evaluateCenterline(GastricMeshBuilder.PYLORUS_AXIAL_S)
        val pylPos = pylFrame.pos
        val pylTan = pylFrame.tangent

        val antralPoints = ArrayList<GastricMeshBuilder.Vec3>()
        val duodenalPoints = ArrayList<GastricMeshBuilder.Vec3>()
        var maxAntralProj = Float.NEGATIVE_INFINITY
        var minDuodenalProj = Float.POSITIVE_INFINITY

        val samples = 32
        for (step in 0..17) {
            val s = 0.68f + step * 0.01f // 0.68..0.85
            for (k in 0 until samples) {
                val theta = (2.0 * PI * k / samples).toFloat()
                val p = GastricMeshBuilder.evaluateSurfacePoint(s, theta)
                val proj = (p - pylPos).dot(pylTan)
                maxAntralProj = max(maxAntralProj, proj)
                if (s <= 0.835f) antralPoints.add(p)
            }
        }
        for (step in 0..14) {
            val s = (0.86f + step * 0.01f).coerceAtMost(1.0f) // 0.86..1.00
            for (k in 0 until samples) {
                val theta = (2.0 * PI * k / samples).toFloat()
                val p = GastricMeshBuilder.evaluateSurfacePoint(s, theta)
                val proj = (p - pylPos).dot(pylTan)
                minDuodenalProj = min(minDuodenalProj, proj)
                if (s >= 0.88f) duodenalPoints.add(p)
            }
        }

        assertTrue("All pre-pyloric antrum points (s<=0.85) must lie strictly behind pyloric plane ($maxAntralProj)", maxAntralProj < -0.01f)
        assertTrue("All duodenal bulb points (s>=0.86) must lie strictly ahead of pyloric plane ($minDuodenalProj)", minDuodenalProj > 0.01f)
        assertTrue("Expected clear hyperplane separation across pyloric ring", minDuodenalProj - maxAntralProj > 0.04f)

        var minDistSq = Float.POSITIVE_INFINITY
        for (a in antralPoints) {
            for (d in duodenalPoints) {
                val dsq = (a - d).lengthSq()
                if (dsq < minDistSq) minDistSq = dsq
            }
        }
        val minDist = sqrt(minDistSq)
        assertTrue("Duodenal bulb must maintain >= 0.25 clearance from pre-pyloric antral wall (minDist=$minDist)", minDist >= 0.25f)
    }

    @Test
    fun motilityStateResolution_isStrictlyZoneAccurateAcrossAll6Stations() {
        val sampleValues = listOf(0.05f, 0.25f, 0.50f, 0.75f, 0.95f)
        val cardiaStates = mutableSetOf<GastricMotilityState>()
        val fundusStates = mutableSetOf<GastricMotilityState>()
        val bodyStates = mutableSetOf<GastricMotilityState>()
        val angleStates = mutableSetOf<GastricMotilityState>()
        val antrumStates = mutableSetOf<GastricMotilityState>()
        val pylorusStates = mutableSetOf<GastricMotilityState>()

        for (c in sampleValues) {
            for (r in sampleValues) {
                for (b in sampleValues) {
                    for (ap in sampleValues) {
                        cardiaStates += GastricClinicalPhysiology.resolveMotilityState(0, c, r, b, ap)
                        fundusStates += GastricClinicalPhysiology.resolveMotilityState(1, c, r, b, ap)
                        bodyStates += GastricClinicalPhysiology.resolveMotilityState(2, c, r, b, ap)
                        angleStates += GastricClinicalPhysiology.resolveMotilityState(3, c, r, b, ap)
                        antrumStates += GastricClinicalPhysiology.resolveMotilityState(4, c, r, b, ap)
                        pylorusStates += GastricClinicalPhysiology.resolveMotilityState(5, c, r, b, ap)
                    }
                }
            }
        }

        // Smooth / junctional zones must NEVER show RUGAE_MOTION or MUCUS_RIPPLE
        assertFalse("Cardia must never show RUGAE_MOTION", GastricMotilityState.RUGAE_MOTION in cardiaStates)
        assertFalse("Cardia must never show MUCUS_RIPPLE", GastricMotilityState.MUCUS_RIPPLE in cardiaStates)
        assertTrue("Cardia must support CARDIA_TONE", GastricMotilityState.CARDIA_TONE in cardiaStates)

        assertFalse("Angle must never show RUGAE_MOTION", GastricMotilityState.RUGAE_MOTION in angleStates)
        assertFalse("Angle must never show MUCUS_RIPPLE", GastricMotilityState.MUCUS_RIPPLE in angleStates)

        assertFalse("Antrum must never show RUGAE_MOTION", GastricMotilityState.RUGAE_MOTION in antrumStates)
        assertFalse("Antrum must never show MUCUS_RIPPLE", GastricMotilityState.MUCUS_RIPPLE in antrumStates)
        assertTrue("Antrum must support ANTRAL_CONTRACTION", GastricMotilityState.ANTRAL_CONTRACTION in antrumStates)

        assertFalse("Pylorus must never show RUGAE_MOTION", GastricMotilityState.RUGAE_MOTION in pylorusStates)
        assertTrue("Pylorus must support PYLORUS_CLOSED & PYLORUS_OPEN",
            GastricMotilityState.PYLORUS_CLOSED in pylorusStates && GastricMotilityState.PYLORUS_OPEN in pylorusStates)

        // Rugose / pool zones DO support RUGAE_MOTION and MUCUS_RIPPLE
        assertTrue("Fundus must support RUGAE_MOTION & MUCUS_RIPPLE",
            GastricMotilityState.RUGAE_MOTION in fundusStates && GastricMotilityState.MUCUS_RIPPLE in fundusStates)
        assertTrue("Body must support RUGAE_MOTION & MUCUS_RIPPLE",
            GastricMotilityState.RUGAE_MOTION in bodyStates && GastricMotilityState.MUCUS_RIPPLE in bodyStates)

        // Switching station on LivingGastricPhysicsEngine refreshes motilityState immediately without stale Rugae Motion
        val engine = LivingGastricPhysicsEngine(initialStation = 2f, isPreview = false)
        engine.latestIsPlaying = true
        engine.latestBands = AudioBandEnergies(0.35f, 0.80f, 0.25f, 0.72f, 0.45f, 0f)
        for (i in 0 until 50) engine.step(0.03f)
        assertEquals(GastricMotilityState.RUGAE_MOTION, engine.motilityState)

        engine.targetStationIndex = 4f // Switch Body -> Antrum
        for (i in 0 until 40) engine.step(0.04f)
        assertFalse("Antrum must not inherit stale RUGAE_MOTION after switching from Body",
            engine.motilityState == GastricMotilityState.RUGAE_MOTION)
        assertTrue("Portrait viewport max width tightened to prevent Body knob clipping",
            GastricClinicalPhysiology.MAX_VIEWPORT_WIDTH_PORTRAIT_DP <= 325f)
    }

    // =========================================================================
    // 3. STRICTLY HORIZONTAL GRAVITY-LOCKED MUCUS LAKE & RETROFLEXED SCOPE
    // =========================================================================

    @Test
    fun dynamicFluidMesh_isStrictlyFlatHorizontalAndAnatomicallyDependent() {
        val mesh = GastricMeshBuilder.buildDynamicFluidMesh()
        val cols = GastricMeshBuilder.FLUID_U_SEGMENTS + 1
        val rows = GastricMeshBuilder.FLUID_V_SEGMENTS + 1
        assertEquals(GastricMeshBuilder.FLUID_FLOATS_PER_VERTEX, mesh.floatsPerVertex)
        assertEquals(cols * rows, mesh.vertexCount)
        assertEquals(GastricMeshBuilder.FLUID_U_SEGMENTS * GastricMeshBuilder.FLUID_V_SEGMENTS * 6, mesh.indexCount)

        // EVERY vertex in the fluid mesh must have strictly constant Y == 0.0f (zero convex upward bulge!)
        for (v in 0 until mesh.vertexCount) {
            val b = v * 4
            assertTrue(mesh.vertices[b].isFinite())
            assertEquals("Fluid mesh must be strictly flat horizontal (y==0) at vert $v", 0.0f, mesh.vertices[b + 1], 1e-6f)
            assertTrue(mesh.vertices[b + 2].isFinite())
            assertTrue("wallProxHint must lie in [0,1]", mesh.vertices[b + 3] in 0.0f..1.0f)
        }

        // Meniscus edge spacing strictly finer than center spacing
        val edgeStep = abs(mesh.vertices[4] - mesh.vertices[0])
        val midCol = cols / 2
        val midStep = abs(mesh.vertices[(midCol + 1) * 4] - mesh.vertices[midCol * 4])
        assertTrue("Expected meniscus edge step ($edgeStep) < center step ($midStep)", edgeStep < midStep)

        // Gravity-locked world Y level rises smoothly from low (-1.08) -> fasting (-0.98) -> full (-0.64)
        // while staying strictly below Cardia/Angle/Antrum/Pylorus and below all camera eyes!
        val restingFluidY = GastricMeshBuilder.computeFluidLevelY(0.35f)
        val fullFluidY = GastricMeshBuilder.computeFluidLevelY(0.95f)
        assertEquals(GastricMeshBuilder.BASE_FLUID_LEVEL_Y, restingFluidY, 1e-5f)
        assertTrue("Low fluidLevelY expected in -1.10..-1.02", GastricMeshBuilder.computeFluidLevelY(0.0f) in -1.10f..-1.02f)
        assertTrue("Full postprandial fluidLevelY ($fullFluidY) should rise to -0.70..-0.62", fullFluidY in -0.70f..-0.62f)
        assertTrue("Fluid height must rise monotonically with fluidLevel", fullFluidY > restingFluidY + 0.25f)

        // Every station & Body wall camera stays dry even at 500 mL postprandial SI fluid level (-0.0180 m)
        val fullFluidYM = GastricAnatomyContract.DEFAULT.fluidYForVolumeMl(494f)
        for (w in 0..4) {
            val pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, w)
            assertTrue("Body wall $w camera eye (${pose.eye.y} m) must stay above full fluid ($fullFluidYM m)", pose.eye.y > fullFluidYM)
        }

        val fundusFloor = GastricMeshBuilder.evaluateSurfacePoint(0.14f, 0.0f)
        val bodyFloor = GastricMeshBuilder.evaluateSurfacePoint(0.36f, 0.0f)
        val antrumLowest = GastricMeshBuilder.evaluateSurfacePoint(0.76f, 0.0f)
        val pylorusLowest = GastricMeshBuilder.evaluateSurfacePoint(GastricMeshBuilder.PYLORUS_AXIAL_S, 0.0f)
        val cardiaCenter = GastricMeshBuilder.cardiaJunctionInfo().center

        assertTrue("Mucus lake ($restingFluidY) must submerge Fundus floor (${fundusFloor.y})", restingFluidY > fundusFloor.y + 0.35f)
        assertTrue("Mucus lake ($restingFluidY) must submerge Body Greater Curvature (${bodyFloor.y})", restingFluidY > bodyFloor.y + 0.25f)
        assertTrue("Antrum floor (${antrumLowest.y}) must sit strictly above mucus lake ($restingFluidY)", antrumLowest.y > restingFluidY + 1.0f)
        assertTrue("Pylorus (${pylorusLowest.y}) must sit strictly above mucus lake ($restingFluidY)", pylorusLowest.y > restingFluidY + 2.0f)
        assertTrue("Cardia (${cardiaCenter.y}) must sit strictly above mucus lake ($restingFluidY)", cardiaCenter.y > restingFluidY + 1.0f)
    }

    @Test
    fun retroflexedEndoscopeShaftMesh_isValidOutwardPolymerMesh() {
        val shaft = GastricMeshBuilder.buildEndoscopeShaftMesh()
        assertEquals(22, shaft.floatsPerVertex)
        assertTrue(shaft.vertexCount > 500)
        assertEquals(0, shaft.indexCount % 3)

        for (v in 0 until shaft.vertexCount) {
            val b = v * 22
            val nx = shaft.vertices[b + 3]
            val ny = shaft.vertices[b + 4]
            val nz = shaft.vertices[b + 5]
            assertEquals(1.0f, sqrt(nx * nx + ny * ny + nz * nz), 1e-3f)
            assertEquals("Scope shaft must set rugaeWeight=0", 0f, shaft.vertices[b + 15], 1e-6f)
            assertEquals("Scope shaft must set scopeFlag=1", 1f, shaft.vertices[b + 21], 1e-6f)
        }
        for (t in 0 until shaft.indexCount step 3) {
            val a = shaft.indices[t]
            val b = shaft.indices[t + 1]
            val c = shaft.indices[t + 2]
            assertTrue(a in 0 until shaft.vertexCount && b in 0 until shaft.vertexCount && c in 0 until shaft.vertexCount)
            assertTrue(a != b && b != c && c != a)
        }
    }

    // =========================================================================
    // 4. OFF-CENTER 6-STATION ENDOSCOPIC CAMERA FRAMING & WALL PRESETS
    // =========================================================================

    @Test
    fun endoscopicCameraRig_framesAll6StationsOffCenterWithValidBasesAndScopeModes() {
        assertTrue("Wide-angle clinical FOV expected in 95..125 deg", GastricCameraRig.FOV_Y_DEG in 95f..125f)

        // Verify all 7 stations (Cardia .. Duodenum) have orthonormal right-handed bases and match HUD scopeMode
        for (st in 0..GastricCameraRig.MAX_STATION_INDEX) {
            val pose = GastricCameraRig.evaluateStationPose(st)
            assertEquals(1f, pose.forward.length(), 1e-3f)
            assertEquals(1f, pose.right.length(), 1e-3f)
            assertEquals(1f, pose.up.length(), 1e-3f)
            assertEquals(0f, pose.forward.dot(pose.right), 1e-3f)
            assertEquals(0f, pose.forward.dot(pose.up), 1e-3f)
            assertEquals(0f, pose.right.dot(pose.up), 1e-3f)

            val hudProfile = GastricClinicalPhysiology.profileForStation(st)
            val expectedHudDomeOrRetro = st == GastricCameraRig.STATION_FUNDUS || st == GastricCameraRig.STATION_ANGLE
            assertEquals("Station $st HUD scopeMode mismatch", expectedHudDomeOrRetro, hudProfile.scopeMode == EndoscopyScopeMode.RETROFLEXION)
            assertEquals(
                "Station $st camera retroflex flag must match contract",
                GastricAnatomyContract.DEFAULT.cameraStationForIndex(st).retroflex,
                pose.isRetroflexed,
            )
            assertFalse("Black J-turn scope shaft must remain permanently disabled on station $st", pose.scopeVisible)
        }

        // Verify off-center framing in SI meters against GastricAnatomyContract v2
        val contract = GastricAnatomyContract.DEFAULT
        val cardiaPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_CARDIA)
        assertTrue("Cardia view must look distally toward Z-line/Cardia (+Z, -Y)",
            cardiaPose.forward.z > 0.5f && cardiaPose.forward.y < -0.4f)

        val fundusPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_FUNDUS)
        assertTrue("Fundus camera must look cranially (-Z) into closed blind dome", fundusPose.forward.z < -0.7f)
        assertTrue("Fundus camera eye must sit safely above flat horizontal mucus lake",
            fundusPose.eye.y > contract.landmarks.fastingFluidY + 0.040f)

        val bodyPanPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_PANORAMIC)
        val bodyMidFrame = contract.sampleCenterline(0.165f)
        assertTrue("Body Panoramic eye must be off-center from centerline", (bodyPanPose.eye - bodyMidFrame.pos).length() > 0.008f)
        assertTrue("Body Panoramic view must look obliquely across J-curve", abs(bodyPanPose.forward.dot(bodyMidFrame.tangent)) < 0.985f)

        // Verify Body Upper/Mid/Lower zones move caudally along the stomach and 4 walls aim distinctly
        val bodyUpper = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.14f, GastricCameraRig.WALL_PANORAMIC)
        val bodyLower = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.88f, GastricCameraRig.WALL_PANORAMIC)
        assertTrue("Lower Body camera must advance caudally (+Z) past Upper Body", bodyLower.eye.z > bodyUpper.eye.z + 0.025f)

        val wGreater = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_GREATER)
        val wLesser = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_LESSER)
        val wAnterior = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_ANTERIOR)
        val wPosterior = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_POSTERIOR)
        assertTrue("Greater wall view must aim downward (-Y) toward greater curvature", wGreater.forward.y < -0.35f)
        assertTrue("Lesser wall view must aim upward (+Y) toward lesser curvature", wLesser.forward.y > 0.25f)
        assertTrue("Anterior wall view must aim toward +X", wAnterior.forward.x > 0.45f)
        assertTrue("Posterior wall view must aim toward -X", wPosterior.forward.x < -0.45f)

        // Antrum, Pylorus & Duodenum (D1/D2/D3) off-center framing
        val antrumPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_ANTRUM)
        val antrumFrame = contract.sampleCenterline(0.427f)
        assertTrue("Antrum camera must be off-center", (antrumPose.eye - antrumFrame.pos).length() > 0.004f)

        val pylorusPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_PYLORUS)
        val pylFrame = contract.sampleCenterline(0.479f)
        assertTrue("Pylorus camera must be off-center", (pylorusPose.eye - pylFrame.pos).length() > 0.003f)
        assertTrue("Pylorus camera must frame obliquely rather than dead-center tunnel",
            abs(pylorusPose.forward.dot(pylFrame.tangent)) < 0.995f)

        for (duodPreset in 0..2) {
            val dPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_DUODENUM, 0.50f, duodPreset)
            assertTrue("Duodenum preset $duodPreset must sit strictly dry (+Y > 0.08 m)", dPose.eye.y > 0.08f)
            assertEquals(1f, dPose.forward.length(), 1e-3f)
        }

        // Continuous Auto-Tour interpolation stays finite and orthonormal across [0..6]
        for (step in 0..24) {
            val sp = step * 0.25f
            val live = GastricCameraRig.evaluateLivePose(sp)
            assertTrue(live.eye.x.isFinite() && live.eye.y.isFinite() && live.eye.z.isFinite())
            assertEquals(1f, live.forward.length(), 1e-3f)
            assertEquals(0f, live.forward.dot(live.up), 1e-3f)
        }
    }

    // =========================================================================
    // 5. SQUARE 1:1 VIEWPORT, CLINICAL HUD PHYSIOLOGY, AUDIO PHYSICS & STRINGS
    // =========================================================================

    @Test
    fun clinicalHudPhysiologyAndAudioPhysics_meetStrictMedicalBounds() {
        // 1:1 square clinical viewport ratio
        assertEquals(1.0f, GastricClinicalPhysiology.VIEWPORT_ASPECT_RATIO, 1e-6f)

        // Spatial pH gradient across all 6 stations + transition formatting
        val phCardiaStr = GastricClinicalPhysiology.formatLuminalPh(0, 2.2f)
        assertTrue("Cardia must display esophageal->gastric transition pH ($phCardiaStr)", phCardiaStr.contains("4.8→2.2"))
        val phFundus = GastricClinicalPhysiology.computeZoneLuminalPh(1, 0.7f, 0f)
        val phBody = GastricClinicalPhysiology.computeZoneLuminalPh(2, 0.7f, 0f)
        val phAngle = GastricClinicalPhysiology.computeZoneLuminalPh(3, 0.7f, 0f)
        val phAntrum = GastricClinicalPhysiology.computeZoneLuminalPh(4, 0.7f, 0f)
        val phPylorus = GastricClinicalPhysiology.computeZoneLuminalPh(5, 0.8f, 0f)
        val phDuodenum = GastricClinicalPhysiology.computeZoneLuminalPh(6, 0.8f, 0f)
        assertTrue("Fundus pH should be ~1.7 ($phFundus)", phFundus in 1.6f..1.85f)
        assertTrue("Body pH should be ~1.8 ($phBody)", phBody in 1.7f..1.95f)
        assertTrue("Angle pH should be ~2.0 ($phAngle)", phAngle in 1.9f..2.15f)
        assertTrue("Antrum pH should be ~2.4 ($phAntrum)", phAntrum in 2.25f..2.55f)
        assertTrue("Pylorus/Duodenal junction pH must reflect duodenal neutralization ($phPylorus)", phPylorus in 4.0f..4.5f)
        assertTrue("Duodenum pH must reflect alkaline neutralization ($phDuodenum)", phDuodenum in 6.0f..6.85f)
        assertTrue("Luminal pH must rise monotonically from Fundus -> Antrum -> Pylorus -> Duodenum",
            phFundus < phBody && phBody < phAngle && phAngle < phAntrum && phAntrum < phPylorus && phPylorus < phDuodenum)

        // Context-aware mucus lake presence (ONLY Fundus & Body; Duodenum strictly dry!) + enlarged fasting lake ~85 mL
        assertFalse(GastricClinicalPhysiology.profileForStation(0).hasDependentMucusPool)
        assertTrue(GastricClinicalPhysiology.profileForStation(1).hasDependentMucusPool)
        assertTrue(GastricClinicalPhysiology.profileForStation(2).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(3).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(4).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(5).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(6).hasDependentMucusPool)
        assertEquals(GastricMotilityState.DUODENAL_SEGMENTATION,
            GastricClinicalPhysiology.resolveMotilityState(6, 0.5f, 0.5f, 0.2f, 0.6f))
        assertEquals(85, GastricClinicalPhysiology.FASTING_MUCUS_LAKE_NOMINAL_ML)
        assertEquals(85, ClinicalHudBarSnapshot().mucusLakeMl)
        val restingMl = GastricClinicalPhysiology.computeMucusLakeVolumeMl(0.35f)
        assertTrue("Resting fasting fluid lake volume should be ~85 mL ($restingMl)", restingMl in 82..88)

        // Intraluminal contraction pressure in mmHg
        val pBodyBasal = GastricClinicalPhysiology.computeIntraluminalPressureMmHg(2, 0.05f, 0.10f, 0.7f)
        val pAntrumPeak = GastricClinicalPhysiology.computeIntraluminalPressureMmHg(4, 0.95f, 0.80f, 0.7f)
        val pPylorusOpen = GastricClinicalPhysiology.computeIntraluminalPressureMmHg(5, 0.1f, 0.1f, 1.0f)
        val pPylorusClosed = GastricClinicalPhysiology.computeIntraluminalPressureMmHg(5, 0.9f, 0.8f, 0.0f)
        assertTrue("Basal body pressure ($pBodyBasal) expected ~5..10 mmHg", pBodyBasal in 5f..10f)
        assertTrue("Active antral peristaltic peak ($pAntrumPeak) expected 35..50 mmHg", pAntrumPeak in 35f..52f)
        assertTrue("Open pylorus pressure ($pPylorusOpen) expected ~6..12 mmHg", pPylorusOpen in 6f..12f)
        assertTrue("Closed pyloric sphincter peak ($pPylorusClosed) expected 120..180 mmHg", pPylorusClosed in 120f..180f)

        // LivingGastricPhysicsEngine: audio-reactive rugae undulation + full pylorus open/close + normothermic temp & 3-cpm slow wave
        val engine = LivingGastricPhysicsEngine(initialStation = 5f, isPreview = false)
        val state = GastricRenderState()
        engine.latestIsPlaying = false
        for (i in 0 until 60) engine.step(0.03f)
        val idleRugae = engine.rugaeAmplitude

        engine.latestIsPlaying = true
        var minAperture = 1f
        var maxAperture = 0f
        var peakRugae = 0f
        for (step in 0 until 320) {
            // Alternating audio bass surge & quiet release to drive realistic open/close cycles
            val burst = if ((step / 55) % 2 == 0) 0.92f else 0.06f
            engine.latestBands = AudioBandEnergies(
                lowBass = burst,
                midPeristalsis = 0.25f + 0.65f * burst,
                highBubble = 0.20f + 0.45f * burst,
                overallEnergy = 0.15f + 0.75f * burst,
                spectralCentroid = 0.45f,
                stereoTilt = 0f,
            )
            engine.step(0.04f)
            engine.publishTo(state)

            assertTrue("Core temp must stay normothermic 36.9..37.1C (${engine.bodyTempC})", engine.bodyTempC in 36.9f..37.1f)
            assertTrue("Gastric slow wave must stay 2.8..3.2 cpm (${engine.slowWaveCpm})", engine.slowWaveCpm in 2.8f..3.2f)
            assertTrue("Heart rate must stay physiological 60..82 bpm (${engine.heartRateBpm})", engine.heartRateBpm in 60..82)
            assertTrue("Slow wave cpm must remain strictly distinct from HR bpm", engine.heartRateBpm > engine.slowWaveCpm * 15f)
            assertEquals(engine.pylorusAperture, state.pylorusAperture, 1e-6f)
            assertEquals(engine.rugaeAmplitude, state.rugaeAmplitude, 1e-6f)

            minAperture = min(minAperture, engine.pylorusAperture)
            maxAperture = max(maxAperture, engine.pylorusAperture)
            peakRugae = max(peakRugae, engine.rugaeAmplitude)
        }
        assertTrue("Audio playback must elevate rugae undulation ($peakRugae > $idleRugae)", peakRugae > idleRugae + 0.25f)
        assertTrue("Pylorus must contract strongly via organic antral-linked spring during audio peaks (minAperture=$minAperture)", minAperture < 0.25f)
        assertTrue("Pylorus must relax wide open exposing duodenal bulb (maxAperture=$maxAperture)", maxAperture > 0.78f)
    }

    @Test
    fun clinicalTerminologyStrings_areBilingualConsistentAndFreeOfLegacyErrors() {
        val appDir = resolveAppDir()
        val zhXml = File(appDir, "src/main/res/values/strings.xml").readText()
        val enXml = File(appDir, "src/main/res/values-en/strings.xml").readText()

        // Zero legacy terminology errors & removed Fundus J-turn shaft wording
        assertFalse("Chinese strings.xml must NOT contain deprecated '幽门瓣口'", zhXml.contains("幽门瓣口"))
        assertFalse("English strings.xml must NOT contain deprecated 'Pyloric Valve'", enXml.contains("Pyloric Valve", ignoreCase = true))
        assertFalse("Chinese strings.xml must NOT contain deprecated Fundus '倒镜反转'", zhXml.contains("倒镜反转"))
        assertFalse("English strings.xml must NOT contain deprecated Fundus 'J-Turn'", enXml.contains("J-Turn"))
        assertFalse("Chinese strings.xml must NOT contain stale '~25 mL' fasting text", zhXml.contains("~25 mL"))
        assertFalse("English strings.xml must NOT contain stale '~25 mL' fasting text", enXml.contains("~25 mL"))

        // Required clinical terminology present
        assertTrue("Chinese strings must use 幽门环/幽门口", zhXml.contains("幽门环") && zhXml.contains("幽门口"))
        assertTrue("English strings must use Pyloric Ring", enXml.contains("Pyloric Ring"))
        assertTrue("Chinese strings must include 左侧卧位, 穹顶视角, ~85 mL, 慢波, mmHg, mL",
            zhXml.contains("左侧卧位") && zhXml.contains("穹顶视角") && zhXml.contains("~85 mL") &&
                zhXml.contains("慢波") && zhXml.contains("mmHg") && zhXml.contains("mL"))
        assertTrue("English strings must include Left Lateral, Dome View, ~85 mL, Slow Wave, mmHg, mL",
            enXml.contains("Left Lateral") && enXml.contains("Dome View") && enXml.contains("~85 mL") &&
                enXml.contains("Slow Wave") && enXml.contains("mmHg") && enXml.contains("mL"))

        // Bilingual Free Camera & Audio Motion fullscreen control labels
        assertTrue("Chinese strings must include free camera & audio motility labels",
            zhXml.contains("自由镜头与音频动态") && zhXml.contains("音频蠕动强度") &&
                zhXml.contains("上仰") && zhXml.contains("下俯") && zhXml.contains("左转") &&
                zhXml.contains("右转") && zhXml.contains("前进") && zhXml.contains("后退") && zhXml.contains("复位"))
        assertTrue("English strings must include free camera & audio motility labels",
            enXml.contains("Free Camera &amp; Audio Motion") && enXml.contains("Audio Motility") &&
                enXml.contains("Tilt Up") && enXml.contains("Tilt Down") && enXml.contains("Pan Left") &&
                enXml.contains("Pan Right") && enXml.contains("Advance") && enXml.contains("Retreat") && enXml.contains("Reset"))

        // Every endo_* key matches 1:1 between Chinese and English resources
        val keyRegex = Regex("""name="(endo_[^"]+)"""")
        val zhKeys = keyRegex.findAll(zhXml).map { it.groupValues[1] }.toSet()
        val enKeys = keyRegex.findAll(enXml).map { it.groupValues[1] }.toSet()
        assertTrue("Expected >= 98 endo_* keys, found ${zhKeys.size}", zhKeys.size >= 98)
        assertEquals("Mismatch between Chinese and English endo_* string keys", zhKeys, enKeys)
        assertTrue("Chinese strings must include fullscreen & digestion actions",
            zhXml.contains("喝水") && zhXml.contains("喝可乐") && zhXml.contains("吃米饭") && zhXml.contains("吃食物") && zhXml.contains("全屏"))
        assertTrue("English strings must include fullscreen & digestion actions",
            enXml.contains("Water") && enXml.contains("Cola") && enXml.contains("Rice") && enXml.contains("Meal") && enXml.contains("Full"))
    }

    @Test
    fun livingPhysicsEngine_smoothDuodenumAndBodyWallTransitionsAndRapidClickInterruption() {
        val contract = GastricAnatomyContract.DEFAULT
        val state = GastricRenderState()

        // 1. Smooth D1 <-> D2 <-> D3 Duodenum spline glide + rapid-click interruption
        val duodEngine = LivingGastricPhysicsEngine(initialStation = 6f, isPreview = false)
        assertEquals(1.0f, duodEngine.smoothDuodenumPreset, 1e-4f)

        duodEngine.targetDuodenumPreset = GastricCameraRig.DUOD_D1_BULB
        var prevSmooth = duodEngine.smoothDuodenumPreset
        for (i in 0 until 6) {
            duodEngine.step(0.03f)
            duodEngine.publishTo(state)
            assertTrue("D2->D1 glide must decrease smoothly without jumping", duodEngine.smoothDuodenumPreset <= prevSmooth + 1e-4f)
            assertEquals(duodEngine.smoothDuodenumPreset, state.smoothDuodenumPreset, 1e-5f)
            val pose = GastricCameraRig.evaluateLivePose(state, contract)
            assertTrue(pose.eye.x.isFinite() && pose.eye.y.isFinite() && pose.eye.z.isFinite())
            assertEquals(1f, pose.forward.length(), 1e-3f)
            prevSmooth = duodEngine.smoothDuodenumPreset
        }
        assertTrue("Mid-glide smoothDuodenumPreset must lie smoothly between D1 and D2 ($prevSmooth)",
            prevSmooth in 0.08f..0.96f)

        // Rapid-click interruption mid-flight: D1 -> D3 without snap!
        val beforeInterrupt = duodEngine.smoothDuodenumPreset
        duodEngine.targetDuodenumPreset = GastricCameraRig.DUOD_D3_HORIZ
        duodEngine.step(0.02f)
        val afterOneFrame = duodEngine.smoothDuodenumPreset
        assertTrue("Rapid D1->D3 interruption must NOT snap (delta=${abs(afterOneFrame - beforeInterrupt)})",
            abs(afterOneFrame - beforeInterrupt) < 0.15f)
        for (i in 0 until 100) {
            duodEngine.step(0.03f)
        }
        duodEngine.publishTo(state)
        assertTrue("Duodenum glide must converge cleanly to D3 (2.0): ${duodEngine.smoothDuodenumPreset}",
            duodEngine.smoothDuodenumPreset in 1.95f..2.0f)

        // 2. Smooth Body 5-wall transition (~450 ms) + rapid-click reversal continuity
        val bodyEngine = LivingGastricPhysicsEngine(initialStation = 2f, isPreview = false)
        assertEquals(0, bodyEngine.bodyWallPreset)
        assertEquals(1.0f, bodyEngine.bodyWallTransitionT, 1e-4f)

        bodyEngine.targetBodyWallPreset = GastricCameraRig.WALL_GREATER
        for (i in 0 until 4) {
            bodyEngine.step(0.045f)
        }
        bodyEngine.publishTo(state)
        assertEquals(0, bodyEngine.prevBodyWallPreset)
        assertEquals(GastricCameraRig.WALL_GREATER, bodyEngine.bodyWallPreset)
        assertTrue("Body wall transition mid-flight should be in (0.25..0.60): ${bodyEngine.bodyWallTransitionT}",
            bodyEngine.bodyWallTransitionT in 0.25f..0.60f)
        assertEquals(bodyEngine.bodyWallTransitionT, state.bodyWallTransitionT, 1e-5f)
        assertEquals(bodyEngine.prevBodyWallPreset, state.prevBodyWallPreset)
        assertTrue("Transition lens breath FOV boost should activate gently", bodyEngine.transitionFovBoostDeg > 0f)
        assertTrue("Transition lens breath vignette boost should activate gently", bodyEngine.transitionVignetteBoost > 0f)

        // Rapid reversal back to Panoramic (0) must continue from exact pose without snap!
        val poseBeforeReverse = GastricCameraRig.evaluateLivePose(state, contract)
        bodyEngine.targetBodyWallPreset = GastricCameraRig.WALL_PANORAMIC
        bodyEngine.publishTo(state)
        val poseAtReverse = GastricCameraRig.evaluateLivePose(state, contract)
        val reverseJumpM = (poseAtReverse.eye - poseBeforeReverse.eye).length()
        assertTrue("Body wall reversal must preserve exact interpolated pose (jump=$reverseJumpM m)",
            reverseJumpM < 1e-4f)

        // Redirect to 3rd wall (Anterior) and settle cleanly over 600 ms
        bodyEngine.targetBodyWallPreset = GastricCameraRig.WALL_ANTERIOR
        for (i in 0 until 20) {
            bodyEngine.step(0.03f)
        }
        bodyEngine.publishTo(state)
        assertEquals(GastricCameraRig.WALL_ANTERIOR, bodyEngine.bodyWallPreset)
        assertEquals(GastricCameraRig.WALL_ANTERIOR, bodyEngine.prevBodyWallPreset)
        assertEquals(1.0f, bodyEngine.bodyWallTransitionT, 1e-4f)

        // 3. Multi-station rapid-click interruption (Cardia -> Duodenum -> Fundus) + reducedMotion lens breath off
        val stationEngine = LivingGastricPhysicsEngine(initialStation = 0f, isPreview = false)
        stationEngine.targetStationIndex = 6f
        for (i in 0 until 10) stationEngine.step(0.03f)
        val posMidJump = stationEngine.stationPos
        assertTrue("Mid-flight station glide should be well inside (0.2..5.8): $posMidJump", posMidJump in 0.2f..5.8f)
        assertTrue("Active multi-station glide must lift transitionFovBoostDeg", stationEngine.transitionFovBoostDeg > 0.2f)
        assertTrue("Active multi-station glide must lift transitionVignetteBoost", stationEngine.transitionVignetteBoost > 0.005f)

        stationEngine.targetStationIndex = 1f
        stationEngine.step(0.02f)
        assertTrue("Rapid station interruption must not snap (delta=${abs(stationEngine.stationPos - posMidJump)})",
            abs(stationEngine.stationPos - posMidJump) < 0.25f)
        for (i in 0 until 140) stationEngine.step(0.03f)
        stationEngine.publishTo(state)
        assertEquals(1.0f, stationEngine.stationPos, 0.05f)
        assertTrue("Settled camera must relax transitionFovBoostDeg to ~0", state.transitionFovBoostDeg < 0.1f)
        assertTrue("Settled camera must relax transitionVignetteBoost to ~0", state.transitionVignetteBoost < 0.005f)
    }

    @Test
    fun livingPhysicsEngine_clampsMotionIntensityAndFreeCameraWallSafeBounds() {
        val contract = GastricAnatomyContract.DEFAULT
        val engine = LivingGastricPhysicsEngine(initialStation = 2f, isPreview = false)
        val state = GastricRenderState()

        // 1. motionIntensity clamping strictly within [0.0f .. 2.5f] with deep-immersion 1.40f default
        assertEquals(LivingGastricPhysicsEngine.DEFAULT_MOTION_INTENSITY, engine.motionIntensity, 1e-6f)
        engine.motionIntensity = -1.5f
        assertEquals(0.0f, engine.motionIntensity, 1e-6f)
        engine.step(0.03f)
        engine.publishTo(state)
        assertEquals(0.0f, state.motionIntensity, 1e-6f)
        assertEquals(0.0f, engine.camShakeX, 1e-6f)
        assertEquals(0.0f, engine.camShakeY, 1e-6f)
        assertEquals(0.0f, engine.camRollRad, 1e-6f)
        assertEquals(0.0f, engine.camBreathHeaveM, 1e-6f)
        assertEquals(0.0f, engine.camOrganPitchRad, 1e-6f)
        assertEquals(0.0f, engine.camOrganYawRad, 1e-6f)
        assertEquals(0.0f, engine.camOrganFovDeltaDeg, 1e-6f)

        engine.motionIntensity = 4.25f
        assertEquals(2.5f, engine.motionIntensity, 1e-6f)
        for (i in 0 until 15) engine.step(0.03f)
        engine.publishTo(state)
        assertEquals(2.5f, state.motionIntensity, 1e-6f)
        assertTrue("hrPulseWave must stay finite in [-1..1]", state.hrPulseWave in -1f..1f)
        assertTrue("breathPhaseWave must stay finite in [-1..1]", state.breathPhaseWave in -1f..1f)
        assertTrue("Organ-carried camera heave/tilt must engage actively at high intensity",
            abs(engine.camBreathHeaveM) > 1e-4f || abs(engine.camOrganPitchRad) > 1e-3f)

        // 2. freeCamForwardM clamping strictly within [-0.065f .. +0.065f] m
        for (i in 0 until 12) engine.nudgeFreeForward(+0.02f)
        assertEquals(0.065f, engine.freeCamForwardTarget, 1e-6f)
        for (i in 0 until 90) engine.step(0.03f)
        engine.publishTo(state)
        assertTrue("freeCamForwardM must reach near +0.065 m without exceeding bound (${engine.freeCamForwardM})",
            engine.freeCamForwardM in 0.060f..0.065f)
        assertEquals(engine.freeCamForwardM, state.freeCamForwardM, 1e-6f)

        for (i in 0 until 24) engine.nudgeFreeForward(-0.02f)
        assertEquals(-0.065f, engine.freeCamForwardTarget, 1e-6f)
        for (i in 0 until 100) engine.step(0.03f)
        engine.publishTo(state)
        assertTrue("freeCamForwardM must reach near -0.065 m without exceeding bound (${engine.freeCamForwardM})",
            engine.freeCamForwardM in -0.065f..-0.060f)

        // 3. Free look yaw/pitch clamping + wall-safe camera evaluation across all 7 stations at extremes
        for (i in 0 until 12) engine.nudgeFreeLook(+0.35f, +0.25f)
        assertEquals(LivingGastricPhysicsEngine.MAX_LOOK_YAW_RAD, engine.targetLookYaw, 1e-6f)
        assertEquals(LivingGastricPhysicsEngine.MAX_LOOK_PITCH_RAD, engine.targetLookPitch, 1e-6f)
        for (i in 0 until 90) engine.step(0.03f)
        engine.publishTo(state)
        assertTrue(engine.lookYaw in 1.15f..1.25f)
        assertTrue(engine.lookPitch in 0.78f..0.85f)

        val esoAnchor = contract.evaluateEsophagusCenter(0.16f)
        for (st in 0..GastricCameraRig.MAX_STATION_INDEX) {
            for (fwd in listOf(-0.065f, 0.0f, 0.065f)) {
                val pose = GastricCameraRig.evaluateLivePose(
                    stationPos = st.toFloat(),
                    lookYaw = 1.25f,
                    lookPitch = -0.85f,
                    freeCamForwardM = fwd,
                    contract = contract,
                )
                assertTrue("Pose eye must remain finite at st=$st fwd=$fwd",
                    pose.eye.x.isFinite() && pose.eye.y.isFinite() && pose.eye.z.isFinite())
                assertEquals(1f, pose.forward.length(), 1e-3f)
                assertEquals(0f, pose.forward.dot(pose.up), 1e-3f)
                if (st == GastricCameraRig.STATION_CARDIA) {
                    if (fwd == 0f) {
                        val clearance = contract.wallClearanceM(pose.eye, isEsophagus = true)
                        assertTrue("Cardia base pose must have positive esophagus clearance ($clearance m)", clearance > 0f)
                    } else {
                        val distFromEsoAnchor = (pose.eye - esoAnchor).length()
                        assertTrue("Cardia free-camera travel must stay clamped inside esophagus cylinder ($distFromEsoAnchor m)",
                            distFromEsoAnchor <= 0.050f)
                    }
                } else {
                    val clearance = contract.wallClearanceM(pose.eye, isEsophagus = false)
                    assertTrue("Free-camera travel must remain wall-safe inside lumen at st=$st fwd=$fwd (clearance=$clearance m)",
                        clearance > 0.004f)
                }
            }
        }

        // 4. resetFreeCamera smoothly returns yaw, pitch, and forward offset to 0
        engine.resetFreeCamera()
        assertEquals(0f, engine.targetLookYaw, 1e-6f)
        assertEquals(0f, engine.targetLookPitch, 1e-6f)
        assertEquals(0f, engine.freeCamForwardTarget, 1e-6f)
        for (i in 0 until 100) engine.step(0.03f)
        assertTrue("lookYaw must settle to ~0 after reset (${engine.lookYaw})", abs(engine.lookYaw) < 0.01f)
        assertTrue("lookPitch must settle to ~0 after reset (${engine.lookPitch})", abs(engine.lookPitch) < 0.01f)
        assertTrue("freeCamForwardM must settle to ~0 after reset (${engine.freeCamForwardM})", abs(engine.freeCamForwardM) < 0.002f)
    }

    @Test
    fun composeUi90FpsDecoupling_eliminatesPerFrameFrameTickRecomposition() {
        val appDir = resolveAppDir()
        val visSrc = File(appDir, "src/main/kotlin/com/dissolvecrux/app/ui/components/GastricEndoscopyVisualizer.kt").readText()
        val dlgSrc = File(appDir, "src/main/kotlin/com/dissolvecrux/app/ui/components/GastricFullscreenDialog.kt").readText()

        assertFalse("GastricEndoscopyVisualizer must NOT pass per-frame frameTick into composables",
            visSrc.contains("frameTick: Long") || visSrc.contains("frameTick = nowNs"))
        assertFalse("GastricFullscreenDialog must NOT accept per-frame frameTick",
            dlgSrc.contains("frameTick: Long"))
        assertTrue("GastricEndoscopyVisualizer must decouple OSD via draw-phase osdTickState",
            visSrc.contains("osdTickState = remember { mutableLongStateOf(0L) }") &&
                visSrc.contains("osdTickState.longValue"))
        assertTrue("GastricFullscreenDialog must include FreeCameraAndMotionDeck & Slider",
            dlgSrc.contains("FreeCameraAndMotionDeck") && dlgSrc.contains("Slider("))
    }

    // =========================================================================
    // 5B. COUPLED GASTRIC DIGESTION ENGINE (BOLUS -> CHYME -> DUODENUM) TESTS
    // =========================================================================

    @Test
    fun gastricDigestionEngine_executesFullCoupledIngestionDigestionAndEmptyingPipeline() {
        val engine = GastricDigestionEngine()
        val packBuf = FloatArray(GastricDigestionEngine.BOLUS_BUFFER_FLOATS)
        val activeAudio = AudioBandEnergies(
            lowBass = 0.72f,
            midPeristalsis = 0.65f,
            highBubble = 0.45f,
            overallEnergy = 0.68f,
            spectralCentroid = 0.50f,
            stereoTilt = 0.1f,
        )

        // 1. Healthy fasting baseline (~85 mL deepened Fundus clear fluid lake, pH ~1.8, 0 solid/liquid boluses, subtle ambient living saliva bubbles/mucus droplets!)
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        val fasting = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false)
        assertEquals(GastricDigestionPhase.FASTING_REST, fasting.phase)
        assertTrue("Fasting fluid expected ~85 mL (${fasting.fluidVolumeMl})", fasting.fluidVolumeMl in 80f..90f)
        assertTrue("Fasting pH expected ~1.8 (${fasting.luminalPh})", fasting.luminalPh in 1.65f..1.95f)
        assertEquals(0, fasting.bolusCount)
        assertEquals(0, fasting.chymeCount)
        assertTrue("Fasting rest should retain subtle living saliva bubbles/clinging mucus droplets (actual=${fasting.activeParticleCount})",
            fasting.activeParticleCount in 1..12)

        // 2. DRINK_WATER: raises fluid volume & fluidLevelY, dilutes/buffers pH, spawns Esophagus->Cardia stream, empties rapidly
        engine.triggerAction(GastricIngestAction.DRINK_WATER)
        var sawEsophagusWater = false
        var peakCardiaWater = 0f
        var waterPeakFluid = 0f
        for (i in 0 until 150) {
            // Alternating audio cadence allows physiological pyloric relaxation & transpyloric liquid emptying
            val bands = if ((i / 25) % 2 == 0) activeAudio else AudioBandEnergies.Silent
            val snap = engine.step(0.10f, bands, isAudioPlaying = (i / 25) % 2 == 0, stationIndex = 0)
            waterPeakFluid = max(waterPeakFluid, snap.fluidVolumeMl)
            peakCardiaWater = max(peakCardiaWater, snap.cardiaAperture)
            if (engine.activeParticles().any { it.kind == GastricBolusKind.WATER_STREAM && it.s < 0.05f }) {
                sawEsophagusWater = true
            }
        }
        val afterWater = engine.snapshot(2)
        assertTrue("DRINK_WATER must spawn water stream through Esophagus/Cardia", sawEsophagusWater)
        assertTrue("Swallowing water must dilate Cardia LES aperture ($peakCardiaWater)", peakCardiaWater > 0.45f)
        assertTrue("DRINK_WATER must raise fluid volume above fasting ($waterPeakFluid)", waterPeakFluid > 150f)
        assertTrue("DRINK_WATER must empty liquid into duodenum (${afterWater.emptiedVolumeMl})", afterWater.emptiedVolumeMl > 1f)
        assertTrue("Fluid volume must drop as water empties (${afterWater.fluidVolumeMl} < $waterPeakFluid)", afterWater.fluidVolumeMl < waterPeakFluid)

        // 3. DRINK_COLA: raises CO2 carbonation, fundic gas distension, spawns CO2 bubbles & dark amber tint
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        engine.triggerAction(GastricIngestAction.DRINK_COLA)
        var peakCarbonation = 0f
        var peakGas = 0f
        var peakDistension = 0f
        var sawCo2Bubble = false
        for (i in 0 until 60) {
            val snap = engine.step(0.08f, activeAudio, isAudioPlaying = true, stationIndex = 1)
            peakCarbonation = max(peakCarbonation, snap.fluidCarbonation)
            peakGas = max(peakGas, snap.intragastricGasMl)
            peakDistension = max(peakDistension, snap.cavityDistension)
            if (engine.activeParticles().any { it.kind == GastricBolusKind.CO2_BUBBLE || it.kind == GastricBolusKind.COLA_FIZZ }) {
                sawCo2Bubble = true
            }
        }
        val afterCola = engine.snapshot(1)
        assertTrue("DRINK_COLA must spike carbonation ($peakCarbonation)", peakCarbonation > 0.55f)
        assertTrue("DRINK_COLA must trigger CO2 fundic gas distension (gas=$peakGas, dist=$peakDistension)", peakGas > 65f && peakDistension > 0.03f)
        assertTrue("DRINK_COLA must spawn fizzy/CO2 particles", sawCo2Bubble)
        assertTrue("Cola fluid tint must shift warm amber (R=${afterCola.fluidColorTintR} > B=${afterCola.fluidColorTintB})",
            afterCola.fluidColorTintR > afterCola.fluidColorTintB + 0.08f)

        // 4. EAT_RICE + EAT_MEAL + SECRETE_ACID + TRIGGER_EMPTYING: full Esophagus -> Pool -> Chyme -> Pylorus -> Duodenum!
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        engine.triggerAction(GastricIngestAction.EAT_RICE)
        engine.triggerAction(GastricIngestAction.EAT_MEAL)
        var sawSolidEntry = false
        var peakSecrete = 0f
        var sawChymeDissolve = false
        var sawDuodenalCrossing = false
        var minWaveS = 1f
        var maxWaveS = 0f
        var peakAudioSync = 0
        for (step in 0 until 320) {
            if (step == 35) engine.triggerAction(GastricIngestAction.SECRETE_ACID)
            if (step == 140 || step == 210) engine.triggerAction(GastricIngestAction.TRIGGER_EMPTYING)
            val snap = engine.step(0.10f, activeAudio, isAudioPlaying = true, stationIndex = 5)
            peakSecrete = max(peakSecrete, snap.acidSecretionMlPerMin)
            minWaveS = min(minWaveS, snap.peristalsisWaveS)
            maxWaveS = max(maxWaveS, snap.peristalsisWaveS)
            peakAudioSync = max(peakAudioSync, snap.audioSyncPercent)

            val parts = engine.activeParticles()
            val packedCount = engine.packBolusRenderData(packBuf)
            assertEquals("packBolusRenderData count must match activeParticleCount", snap.activeParticleCount, packedCount)
            for (pIdx in 0 until packedCount) {
                val base = pIdx * GastricDigestionEngine.BOLUS_INSTANCE_FLOATS
                for (f in 0 until GastricDigestionEngine.BOLUS_INSTANCE_FLOATS) {
                    assertTrue("Non-finite bolus pack float", packBuf[base + f].isFinite())
                }
                assertTrue("Bolus radius must be > 0", packBuf[base + 3] > 0f)
                assertTrue("Bolus kindId must be in 0..6", packBuf[base + 8] in 0f..6f)
            }

            if (parts.any { (it.kind == GastricBolusKind.RICE_BOLUS || it.kind == GastricBolusKind.MEAL_BOLUS) && it.s < 0.25f }) {
                sawSolidEntry = true
            }
            if (parts.any { it.kind == GastricBolusKind.CHYME_GLOB || it.dissolve >= 0.65f }) {
                sawChymeDissolve = true
            }
            if (parts.any { it.s >= engine.contract.landmarks.pylorusS }) {
                sawDuodenalCrossing = true
            }
        }
        val finalSnap = engine.snapshot(5)
        assertTrue("EAT_RICE/EAT_MEAL must spawn solid boluses entering via Esophagus/Cardia", sawSolidEntry)
        assertTrue("Meal + SECRETE_ACID must elevate HCl secretion rate ($peakSecrete mL/min)", peakSecrete > 2.5f)
        assertTrue("Boluses must break down into dissolving chyme under acid + grinding", sawChymeDissolve)
        assertTrue("Dissolved chyme/fluid must cross Pylorus into Duodenum (crossed=$sawDuodenalCrossing, emptied=${finalSnap.emptiedVolumeMl})",
            sawDuodenalCrossing || finalSnap.emptiedVolumeMl > 15f)
        assertTrue("Peristaltic ring must sweep across gastric body into antrum ($minWaveS..$maxWaveS)", maxWaveS - minWaveS > 0.32f)
        assertTrue("Audio playback must drive real audioSyncPercent ($peakAudioSync%)", peakAudioSync >= 25)
    }

    // =========================================================================
    // 6. HISTOLOGICAL PBR TEXTURE ASSETS & HEALTHY COLOR / CHANNEL AUDIT
    // =========================================================================

    @Test
    fun generatedPbrTextureAssets_existHaveHealthyClinicalColorsAndValidChannels() {
        val assetsRoot = File(resolveAppDir(), "src/main/assets")
        assertTrue("Expected Android assets directory to exist", assetsRoot.exists())
        assertEquals(8, GastricTextureLoader.ALL_ASSETS.size)

        data class DecodedPng(val width: Int, val height: Int, val colorType: Int, val rgba: ByteArray)
        fun decodePng8Bit(file: File): DecodedPng {
            val bytes = file.readBytes()
            val bb = ByteBuffer.wrap(bytes)
            bb.position(8) // skip 8-byte PNG signature
            var width = 0
            var height = 0
            var bitDepth = 0
            var colorType = 0
            val idat = ByteArrayOutputStream()
            while (bb.remaining() >= 12) {
                val len = bb.int
                val type = ByteArray(4).also { bb.get(it) }.toString(Charsets.US_ASCII)
                val chunkPos = bb.position()
                when (type) {
                    "IHDR" -> {
                        width = bb.int
                        height = bb.int
                        bitDepth = bb.get().toInt() and 0xFF
                        colorType = bb.get().toInt() and 0xFF
                    }
                    "IDAT" -> idat.write(bytes, chunkPos, len)
                    "IEND" -> break
                }
                bb.position(chunkPos + len + 4) // skip data + CRC
            }
            assertEquals("Expected 8-bit PNG in ${file.name}", 8, bitDepth)
            val bpp = when (colorType) {
                0 -> 1 // Grayscale
                2 -> 3 // RGB
                6 -> 4 // RGBA
                else -> error("Unsupported PNG colorType=$colorType in ${file.name}")
            }
            val rowBytes = width * bpp
            val inflated = ByteArray(height * (rowBytes + 1))
            val inflater = Inflater()
            try {
                inflater.setInput(idat.toByteArray())
                var off = 0
                while (!inflater.finished() && off < inflated.size) {
                    val n = inflater.inflate(inflated, off, inflated.size - off)
                    if (n == 0) break
                    off += n
                }
                assertEquals("Unexpected inflated length in ${file.name}", inflated.size, off)
            } finally {
                inflater.end()
            }
            fun paeth(a: Int, b: Int, c: Int): Int {
                val p = a + b - c
                val pa = abs(p - a)
                val pb = abs(p - b)
                val pc = abs(p - c)
                return when {
                    pa <= pb && pa <= pc -> a
                    pb <= pc -> b
                    else -> c
                }
            }
            val raw = ByteArray(height * rowBytes)
            for (y in 0 until height) {
                val filter = inflated[y * (rowBytes + 1)].toInt() and 0xFF
                val srcRow = y * (rowBytes + 1) + 1
                val dstRow = y * rowBytes
                val prevRow = (y - 1) * rowBytes
                for (i in 0 until rowBytes) {
                    val x = inflated[srcRow + i].toInt() and 0xFF
                    val left = if (i >= bpp) raw[dstRow + i - bpp].toInt() and 0xFF else 0
                    val up = if (y > 0) raw[prevRow + i].toInt() and 0xFF else 0
                    val upLeft = if (y > 0 && i >= bpp) raw[prevRow + i - bpp].toInt() and 0xFF else 0
                    val recon = when (filter) {
                        0 -> x
                        1 -> (x + left) and 0xFF
                        2 -> (x + up) and 0xFF
                        3 -> (x + ((left + up) ushr 1)) and 0xFF
                        4 -> (x + paeth(left, up, upLeft)) and 0xFF
                        else -> error("Invalid PNG filter $filter in ${file.name}")
                    }
                    raw[dstRow + i] = recon.toByte()
                }
            }
            val rgba = ByteArray(width * height * 4)
            for (p in 0 until width * height) {
                val dst = p * 4
                when (colorType) {
                    0 -> {
                        val v = raw[p]
                        rgba[dst] = v; rgba[dst + 1] = v; rgba[dst + 2] = v; rgba[dst + 3] = 0xFF.toByte()
                    }
                    2 -> {
                        val s = p * 3
                        rgba[dst] = raw[s]; rgba[dst + 1] = raw[s + 1]; rgba[dst + 2] = raw[s + 2]; rgba[dst + 3] = 0xFF.toByte()
                    }
                    6 -> {
                        val s = p * 4
                        rgba[dst] = raw[s]; rgba[dst + 1] = raw[s + 1]; rgba[dst + 2] = raw[s + 2]; rgba[dst + 3] = raw[s + 3]
                    }
                }
            }
            return DecodedPng(width, height, colorType, rgba)
        }

        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val decodedMap = HashMap<String, DecodedPng>()
        for (rel in GastricTextureLoader.ALL_ASSETS) {
            val f = File(assetsRoot, rel)
            assertTrue("Missing generated PBR asset: ${f.path}", f.isFile && f.length() > 8_000L)
            val head = f.inputStream().use { inp -> ByteArray(8).also { inp.read(it) } }
            assertTrue("Invalid PNG signature in $rel", head.contentEquals(pngMagic))
            val img = decodePng8Bit(f)
            assertNotNull("Failed to decode PNG $rel", img)
            assertTrue("Texture $rel must be >= 512x512", img.width >= 512 && img.height >= 512)
            decodedMap[rel] = img
        }

        data class ChannelStats(val r: Double, val g: Double, val b: Double, val aMin: Int, val aMax: Int)
        fun sampleStats(rel: String, alphaThreshold: Int = 0): ChannelStats {
            val img = decodedMap.getValue(rel)
            var sr = 0.0; var sg = 0.0; var sb = 0.0; var cnt = 0
            var aMin = 255; var aMax = 0
            val step = max(1, img.width / 128)
            for (y in 0 until img.height step step) {
                for (x in 0 until img.width step step) {
                    val idx = (y * img.width + x) * 4
                    val r = img.rgba[idx].toInt() and 0xFF
                    val g = img.rgba[idx + 1].toInt() and 0xFF
                    val b = img.rgba[idx + 2].toInt() and 0xFF
                    val a = img.rgba[idx + 3].toInt() and 0xFF
                    aMin = min(aMin, a)
                    aMax = max(aMax, a)
                    if (a >= alphaThreshold) {
                        sr += r; sg += g; sb += b; cnt++
                    }
                }
            }
            val denom = max(cnt, 1).toDouble()
            return ChannelStats(sr / denom, sg / denom, sb / denom, aMin, aMax)
        }

        fun hsvSaturation(r: Double, g: Double, b: Double): Double {
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            return if (maxC <= 1e-6) 0.0 else (maxC - minC) / maxC
        }

        // 1. Phase 3 Natural Desaturated Rosy-Flesh Body/Fundus mucosa (HSV S <= 0.44, ZERO oversaturated bloody red!)
        val body = sampleStats(GastricTextureLoader.ASSET_ALBEDO)
        val bodySat = hsvSaturation(body.r, body.g, body.b)
        assertTrue("Body albedo must be natural desaturated rosy-flesh (R=${body.r}, G=${body.g}, B=${body.b}, S=$bodySat)",
            body.r in 155.0..215.0 && body.g in 115.0..165.0 && body.b in 110.0..160.0 &&
                body.r > body.g + 25.0 && bodySat in 0.16..0.42)

        // 2. Silky rosy-peach Antrum mucosa (RGBA, HSV S <= 0.44, ZERO Voronoi scales!) + smooth muscle swell in Alpha
        val antrumPng = decodedMap.getValue(GastricTextureLoader.ASSET_ANTRUM_ALBEDO)
        assertEquals("antrum_albedo.png must be RGBA (colorType=6) carrying smooth muscle swell height in Alpha", 6, antrumPng.colorType)
        val antrum = sampleStats(GastricTextureLoader.ASSET_ANTRUM_ALBEDO)
        val antrumSat = hsvSaturation(antrum.r, antrum.g, antrum.b)
        assertTrue("Antrum albedo must be silky desaturated rosy-peach (R=${antrum.r}, G=${antrum.g}, B=${antrum.b}, S=$antrumSat)",
            antrum.r in 175.0..225.0 && antrum.g in 125.0..175.0 && antrum.b in 115.0..165.0 && antrumSat in 0.16..0.44)
        assertTrue("Antrum alpha must carry smooth undulating muscular swell height (${antrum.aMin}..${antrum.aMax})",
            antrum.aMax - antrum.aMin > 140)

        // 3. Silky translucent blush-rose Esophagus mucosa (RGBA, HSV S <= 0.34) + soft fleshy pleat undulation in Alpha
        val esophPng = decodedMap.getValue(GastricTextureLoader.ASSET_ESOPHAGUS_ALBEDO)
        assertEquals("esophagus_albedo.png must be RGBA (colorType=6) carrying fleshy pleat height in Alpha", 6, esophPng.colorType)
        val esoph = sampleStats(GastricTextureLoader.ASSET_ESOPHAGUS_ALBEDO)
        val esophSat = hsvSaturation(esoph.r, esoph.g, esoph.b)
        assertTrue("Esophagus squamous albedo must be pale silky blush-rose (R=${esoph.r}, G=${esoph.g}, B=${esoph.b}, S=$esophSat)",
            esoph.r in 185.0..235.0 && esoph.g > body.g + 15.0 && esoph.b > body.b + 15.0 && esophSat in 0.10..0.34)
        assertTrue("Esophagus alpha must carry soft fleshy pleat height (${esoph.aMin}..${esoph.aMax})",
            esoph.aMax - esoph.aMin > 140)

        // 4. Pale silky rosy-blush Small Intestine / Duodenum (RGBA, HSV S <= 0.36, ZERO dark charred brown!)
        val duodPng = decodedMap.getValue(GastricTextureLoader.ASSET_DUODENUM_ALBEDO)
        assertEquals("duodenum_albedo.png must be RGBA (colorType=6)", 6, duodPng.colorType)
        val duod = sampleStats(GastricTextureLoader.ASSET_DUODENUM_ALBEDO)
        val duodSat = hsvSaturation(duod.r, duod.g, duod.b)
        assertTrue("Duodenal albedo must be pale silky rosy-blush, NOT dark brown/ochre (R=${duod.r}, G=${duod.g}, B=${duod.b}, S=$duodSat)",
            duod.r in 175.0..228.0 && duod.g in 135.0..185.0 && duod.b in 130.0..185.0 &&
                abs(duod.g - duod.b) < 18.0 && duodSat in 0.12..0.36)
        assertTrue("Duodenal alpha channel must carry soft crescentic cushion height (${duod.aMin}..${duod.aMax})",
            duod.aMax - duod.aMin > 140)

        // 5. Silky wet MUC5AC mucus roughness spanning [0.14..0.42]
        val rough = sampleStats(GastricTextureLoader.ASSET_ROUGHNESS)
        val roughMean = rough.r / 255.0
        assertTrue("Mucosa roughness mean ($roughMean) must lie in silky wet range [0.18..0.38]",
            roughMean in 0.18..0.38)

        // 6. Delicate translucent opalescent WHITE meniscus foam (ZERO murky yellow-green bile!)
        val foam = sampleStats(GastricTextureLoader.ASSET_FOAM, alphaThreshold = 90)
        assertTrue("Foam bubbles must be neutral opalescent white (R=${foam.r}, G=${foam.g}, B=${foam.b})",
            foam.r > 215.0 && foam.g > 215.0 && foam.b > 215.0 && abs(foam.r - foam.b) < 25.0)
        assertTrue("Foam texture must contain clear transparent openings (aMin=${foam.aMin}, aMax=${foam.aMax})",
            foam.aMin < 20 && foam.aMax > 180)
    }

    // =========================================================================
    // 7. GLSL ES 3.0 STATIC VALIDITY & SHADER CONTRACT VERIFICATION
    // =========================================================================

    @Test
    fun glslShaders_enforceVersion300EsContractsAndBalancedSyntax() {
        val allShaders = listOf(
            "MUCOSA_VERT" to GastricShaders.MUCOSA_VERT,
            "MUCOSA_FRAG" to GastricShaders.MUCOSA_FRAG,
            "BOLUS_VERT" to GastricShaders.BOLUS_VERT,
            "BOLUS_FRAG" to GastricShaders.BOLUS_FRAG,
            "FLUID_VERT" to GastricShaders.FLUID_VERT,
            "FLUID_FRAG" to GastricShaders.FLUID_FRAG,
            "POST_VERT" to GastricShaders.POST_VERT,
            "BLOOM_EXTRACT_FRAG" to GastricShaders.BLOOM_EXTRACT_FRAG,
            "BLOOM_BLUR_FRAG" to GastricShaders.BLOOM_BLUR_FRAG,
            "LENS_COMPOSITE_FRAG" to GastricShaders.LENS_COMPOSITE_FRAG,
        )
        for ((name, src) in allShaders) {
            assertTrue("$name must declare #version 300 es", src.startsWith("#version 300 es"))
            assertTrue("$name must declare precision highp float", src.contains("precision highp float;"))
            val codeOnly = src.lineSequence().joinToString("\n") { it.substringBefore("//") }
            assertEquals("$name brace balance", codeOnly.count { it == '{' }, codeOnly.count { it == '}' })
            assertEquals("$name paren balance", codeOnly.count { it == '(' }, codeOnly.count { it == ')' })
        }

        // Exact 6-attribute Mucosa & Instanced Bolus contracts + Phase 2 coupled uniforms
        for (loc in 0..5) {
            assertTrue("MUCOSA_VERT missing layout(location = $loc)", GastricShaders.MUCOSA_VERT.contains("layout(location = $loc)"))
            assertTrue("BOLUS_VERT missing layout(location = $loc)", GastricShaders.BOLUS_VERT.contains("layout(location = $loc)"))
        }
        assertTrue(GastricShaders.MUCOSA_VERT.contains("0.20 * localR"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("PYLORUS_SIGMA = 0.038"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("MIN_CLOSED_R = 0.008"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("uPeristalsis"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("uCardiaWave"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uFluidChem"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uFluidChem"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uFluidFlow"))

        // Multi-zone samplers & Z-line in MUCOSA_FRAG
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("sampleTriplanarNormal"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uAntrumAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uEsophagusAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uDuodenumAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uFoamTex"))

        // Strictly horizontal fluid contract & depth intersection
        assertTrue(GastricShaders.FLUID_VERT.contains("layout(location = 0) in vec4 aFluidPosUV"))
        assertTrue(GastricShaders.FLUID_VERT.contains("clamp(ripple, -0.014, 0.014)"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uSceneDepthTex"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uFoamTex"))

        // Square rounded-octagon clinical lens composite
        assertTrue(GastricShaders.LENS_COMPOSITE_FRAG.contains("octSdf"))
        assertTrue(GastricShaders.LENS_COMPOSITE_FRAG.contains("clinicalFilmic"))

        // Phase 3 strict non-peristaltic Fundus gate (s <= 0.26 strictly 0.0 for phasic rugae & peristalsis!)
        assertTrue("MUCOSA_VERT must strictly gate phasic peristalsis & rugae motion via corpusActive (s >= 0.26)",
            GastricShaders.MUCOSA_VERT.contains("float corpusActive = smoothstep(0.26, 0.34, axialS);"))
        assertTrue("MUCOSA_VERT must gate phasic rugae motion inside corpusActive",
            GastricShaders.MUCOSA_VERT.contains("if (corpusActive > 0.001)"))
        assertTrue("MUCOSA_VERT must gate peristaltic wave zone by corpusActive",
            GastricShaders.MUCOSA_VERT.contains("float periZoneGuard = corpusActive"))

        // Phase 3 irregular asymmetric narrowing + elastic rebound expansion in Body/Antrum
        assertTrue("MUCOSA_VERT must include oblique domain-warped wave front",
            GastricShaders.MUCOSA_VERT.contains("obliqueWarp"))
        assertTrue("MUCOSA_VERT must include asymmetric multi-lobe harmonic muscular pinching & wave train",
            GastricShaders.MUCOSA_VERT.contains("asymLobe") && GastricShaders.MUCOSA_VERT.contains("trainPhase"))
        assertTrue("MUCOSA_VERT must include outward elastic rebound expansion ahead/behind pinch",
            GastricShaders.MUCOSA_VERT.contains("expandEnv") && GastricShaders.MUCOSA_VERT.contains("-0.24 * localR, 0.40 * localR"))

        // Phase 3 ZERO theta=±PI UV seam (exact integer U_REP = 3.0 on antrumUV & duodUV)
        val mucosaFragCode = GastricShaders.MUCOSA_FRAG.lineSequence().joinToString("\n") { it.substringBefore("//") }
        assertFalse("MUCOSA_FRAG must NEVER scale anatUV.x by non-integer 1.05 or 0.95 (causes Lesser Curvature seam!)",
            mucosaFragCode.contains("anatUV * 1.05") || mucosaFragCode.contains("anatUV * 0.95"))
        assertTrue("MUCOSA_FRAG must preserve exact integer U repeat on antrumUV and duodUV",
            mucosaFragCode.contains("vec2(anatUV.x, anatUV.y * 1.05)") &&
                mucosaFragCode.contains("vec2(anatUV.x, anatUV.y * 0.95)"))

        // Phase 3 ZERO Voronoi/cobblestone scales, silky swell normals, near-lens bolus discard, hue-preserving filmic
        assertFalse("MUCOSA_FRAG code must NOT contain Voronoi cobblestone carving",
            mucosaFragCode.contains("voronoi", ignoreCase = true) ||
                mucosaFragCode.contains("areaeSlope"))
        assertTrue("MUCOSA_FRAG must use broad silky muscleSwellSlope & crescentRelief & liquidFilmSwell",
            GastricShaders.MUCOSA_FRAG.contains("muscleSwellSlope") &&
                GastricShaders.MUCOSA_FRAG.contains("crescentRelief") &&
                GastricShaders.MUCOSA_FRAG.contains("liquidFilmSwell"))
        assertTrue("BOLUS_FRAG must retain near-lens back-face/clipping discard",
            GastricShaders.BOLUS_FRAG.contains("if (!gl_FrontFacing || camDist < 0.24) discard;"))
        assertTrue("LENS_COMPOSITE_FRAG must keep hue-preserving desaturated curve dominant",
            GastricShaders.LENS_COMPOSITE_FRAG.contains("mix(huePreserved, perChan, 0.22)"))
    }
}
