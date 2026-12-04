package com.dissolvecrux.app

import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.ui.components.EndoscopyScopeMode
import com.dissolvecrux.app.ui.components.GastricClinicalPhysiology
import com.dissolvecrux.app.ui.components.GastricMotilityState
import com.dissolvecrux.app.ui.components.LivingGastricPhysicsEngine
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.dissolvecrux.app.ui.gastric3d.GastricMeshBuilder
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.dissolvecrux.app.ui.gastric3d.GastricShaders
import com.dissolvecrux.app.ui.gastric3d.GastricTextureLoader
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

        // Prominent rugae on Greater Curvature Body vs flat Magenstrasse on Lesser Curvature
        val greaterRugae = GastricMeshBuilder.evaluateRugae(0.36f, 0.0f)
        val lesserRugae = GastricMeshBuilder.evaluateRugae(0.36f, PI.toFloat())
        assertTrue("Greater Curvature Body must carry prominent rugae (${greaterRugae.weight})", greaterRugae.weight > 0.75f)
        assertTrue("Lesser Curvature Magenstrasse must be markedly flatter (${lesserRugae.weight})", lesserRugae.weight < 0.12f)

        // Rugae smoothly taper and vanish completely before Angular Incisura & Smooth Antrum
        for (s in listOf(0.645f, 0.70f, 0.76f, 0.82f, 0.855f, 0.92f)) {
            for (k in 0 until 8) {
                val theta = (2.0 * PI * k / 8.0).toFloat()
                val r = GastricMeshBuilder.evaluateRugae(s, theta)
                assertEquals("Smooth zone s=$s must have zero rugaeWeight", 0f, r.weight, 1e-5f)
                assertEquals("Smooth zone s=$s must have zero rugae radialDisp", 0f, r.radialDisp, 1e-5f)
            }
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

        // Gravity-locked world Y level pools in Fundus/Body floor while staying far below Cardia/Angle/Antrum/Pylorus
        val restingFluidY = GastricMeshBuilder.computeFluidLevelY(0.35f)
        assertEquals(GastricMeshBuilder.BASE_FLUID_LEVEL_Y, restingFluidY, 1e-5f)
        assertTrue(GastricMeshBuilder.computeFluidLevelY(0.0f) in -1.06f..-0.84f)
        assertTrue(GastricMeshBuilder.computeFluidLevelY(1.0f) in -1.06f..-0.84f)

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

        // Verify all 6 stations have orthonormal right-handed bases and match HUD scopeMode (Forward vs Retroflexion)
        for (st in 0..5) {
            val pose = GastricCameraRig.evaluateStationPose(st)
            assertEquals(1f, pose.forward.length(), 1e-3f)
            assertEquals(1f, pose.right.length(), 1e-3f)
            assertEquals(1f, pose.up.length(), 1e-3f)
            assertEquals(0f, pose.forward.dot(pose.right), 1e-3f)
            assertEquals(0f, pose.forward.dot(pose.up), 1e-3f)
            assertEquals(0f, pose.right.dot(pose.up), 1e-3f)

            val hudProfile = GastricClinicalPhysiology.profileForStation(st)
            val expectedRetro = hudProfile.scopeMode == EndoscopyScopeMode.RETROFLEXION
            assertEquals("Station $st retroflexion mismatch between camera & HUD", expectedRetro, pose.isRetroflexed)
            assertEquals("Scope shaft visible only in Fundus retroflexion", st == GastricCameraRig.STATION_FUNDUS, pose.scopeVisible)
        }

        // Verify off-center framing (camera eye offset from centerline AND not staring straight down radial tunnel axis)
        val cardiaPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_CARDIA)
        val cj = GastricMeshBuilder.cardiaJunctionInfo()
        assertTrue("Cardia view must be off-center oblique, not dead-centered down esophagus axis",
            abs(cardiaPose.forward.dot(-cj.esoAxis)) < 0.975f)

        val fundusPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_FUNDUS)
        assertTrue("Fundus camera must look cranially (-Z) into closed blind dome", fundusPose.forward.z < -0.7f)
        assertTrue("Fundus camera eye must sit safely above flat horizontal mucus lake",
            fundusPose.eye.y > GastricMeshBuilder.BASE_FLUID_LEVEL_Y + 0.55f)

        val bodyPanPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_PANORAMIC)
        val bodyMidFrame = GastricMeshBuilder.evaluateCenterline(0.3475f)
        assertTrue("Body Panoramic eye must be off-center from centerline", (bodyPanPose.eye - bodyMidFrame.pos).length() > 0.20f)
        assertTrue("Body Panoramic view must look obliquely across J-curve", abs(bodyPanPose.forward.dot(bodyMidFrame.tangent)) < 0.985f)

        // Verify Body Upper/Mid/Lower zones move caudally along the stomach and 4 walls aim distinctly
        val bodyUpper = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.14f, GastricCameraRig.WALL_PANORAMIC)
        val bodyLower = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.88f, GastricCameraRig.WALL_PANORAMIC)
        assertTrue("Lower Body camera must advance caudally (+Z) past Upper Body", bodyLower.eye.z > bodyUpper.eye.z + 1.2f)

        val wGreater = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_GREATER)
        val wLesser = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_LESSER)
        val wAnterior = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_ANTERIOR)
        val wPosterior = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, GastricCameraRig.WALL_POSTERIOR)
        assertTrue("Greater wall view must aim downward (-Y) toward greater curvature", wGreater.forward.y < -0.35f)
        assertTrue("Lesser wall view must aim upward (+Y) toward lesser curvature", wLesser.forward.y > 0.25f)
        assertTrue("Anterior wall view must aim toward +X", wAnterior.forward.x > 0.45f)
        assertTrue("Posterior wall view must aim toward -X", wPosterior.forward.x < -0.45f)

        // Antrum & Pylorus off-center framing
        val antrumPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_ANTRUM)
        val antrumFrame = GastricMeshBuilder.evaluateCenterline(0.705f)
        assertTrue("Antrum camera must be off-center", (antrumPose.eye - antrumFrame.pos).length() > 0.18f)

        val pylorusPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_PYLORUS)
        val pylFrame = GastricMeshBuilder.evaluateCenterline(0.795f)
        assertTrue("Pylorus camera must be off-center", (pylorusPose.eye - pylFrame.pos).length() > 0.10f)
        assertTrue("Pylorus camera must frame obliquely rather than dead-center tunnel",
            abs(pylorusPose.forward.dot(pylFrame.tangent)) < 0.99f)

        // Continuous Auto-Tour interpolation stays finite and orthonormal across [0..5]
        for (step in 0..20) {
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
        assertTrue("Fundus pH should be ~1.7 ($phFundus)", phFundus in 1.6f..1.85f)
        assertTrue("Body pH should be ~1.8 ($phBody)", phBody in 1.7f..1.95f)
        assertTrue("Angle pH should be ~2.0 ($phAngle)", phAngle in 1.9f..2.15f)
        assertTrue("Antrum pH should be ~2.4 ($phAntrum)", phAntrum in 2.25f..2.55f)
        assertTrue("Pylorus/Duodenal junction pH must reflect duodenal neutralization ($phPylorus)", phPylorus in 4.0f..4.5f)
        assertTrue("Luminal pH must rise monotonically from Fundus -> Antrum -> Pylorus", phFundus < phBody && phBody < phAngle && phAngle < phAntrum && phAntrum < phPylorus)

        // Context-aware mucus lake presence (ONLY Fundus & Body) + fasting volume ~25 mL
        assertFalse(GastricClinicalPhysiology.profileForStation(0).hasDependentMucusPool)
        assertTrue(GastricClinicalPhysiology.profileForStation(1).hasDependentMucusPool)
        assertTrue(GastricClinicalPhysiology.profileForStation(2).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(3).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(4).hasDependentMucusPool)
        assertFalse(GastricClinicalPhysiology.profileForStation(5).hasDependentMucusPool)
        val restingMl = GastricClinicalPhysiology.computeMucusLakeVolumeMl(0.35f)
        assertTrue("Resting fasting mucus lake volume should be ~25 mL ($restingMl)", restingMl in 23..27)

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
        assertTrue("Pylorus must contract nearly/fully closed during audio peaks (minAperture=$minAperture)", minAperture < 0.15f)
        assertTrue("Pylorus must relax wide open exposing duodenal bulb (maxAperture=$maxAperture)", maxAperture > 0.78f)
    }

    @Test
    fun clinicalTerminologyStrings_areBilingualConsistentAndFreeOfLegacyErrors() {
        val appDir = resolveAppDir()
        val zhXml = File(appDir, "src/main/res/values/strings.xml").readText()
        val enXml = File(appDir, "src/main/res/values-en/strings.xml").readText()

        // Zero legacy terminology errors
        assertFalse("Chinese strings.xml must NOT contain deprecated '幽门瓣口'", zhXml.contains("幽门瓣口"))
        assertFalse("English strings.xml must NOT contain deprecated 'Pyloric Valve'", enXml.contains("Pyloric Valve", ignoreCase = true))

        // Required clinical terminology present
        assertTrue("Chinese strings must use 幽门环/幽门口", zhXml.contains("幽门环") && zhXml.contains("幽门口"))
        assertTrue("English strings must use Pyloric Ring", enXml.contains("Pyloric Ring"))
        assertTrue("Chinese strings must include 左侧卧位, 倒镜反转, 慢波, mmHg, mL",
            zhXml.contains("左侧卧位") && zhXml.contains("倒镜反转") && zhXml.contains("慢波") && zhXml.contains("mmHg") && zhXml.contains("mL"))
        assertTrue("English strings must include Left Lateral, J-Turn, Slow Wave, mmHg, mL",
            enXml.contains("Left Lateral") && enXml.contains("J-Turn") && enXml.contains("Slow Wave") && enXml.contains("mmHg") && enXml.contains("mL"))

        // Every endo_* key matches 1:1 between Chinese and English resources
        val keyRegex = Regex("""name="(endo_[^"]+)"""")
        val zhKeys = keyRegex.findAll(zhXml).map { it.groupValues[1] }.toSet()
        val enKeys = keyRegex.findAll(enXml).map { it.groupValues[1] }.toSet()
        assertTrue("Expected >= 35 endo_* keys, found ${zhKeys.size}", zhKeys.size >= 35)
        assertEquals("Mismatch between Chinese and English endo_* string keys", zhKeys, enKeys)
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

        // 1. Healthy warm salmon-pink Body/Fundus mucosa (NOT dark scarlet raw meat!)
        val body = sampleStats(GastricTextureLoader.ASSET_ALBEDO)
        assertTrue("Body albedo must be healthy bright salmon-pink (R=${body.r}, G=${body.g}, B=${body.b})",
            body.r in 205.0..252.0 && body.g in 130.0..185.0 && body.b in 110.0..165.0)

        // 2. Ultra-smooth pale peach Antrum mucosa (paler than Body)
        val antrum = sampleStats(GastricTextureLoader.ASSET_ANTRUM_ALBEDO)
        assertTrue("Antrum albedo must be pale peach-pink (R=${antrum.r}, G=${antrum.g}, B=${antrum.b})",
            antrum.r in 215.0..254.0 && antrum.g > body.g + 10.0 && antrum.b > body.b + 8.0)

        // 3. Pale pearl-pink squamous Esophagus mucosa (distinctly paler than Body for crisp Z-line)
        val esoph = sampleStats(GastricTextureLoader.ASSET_ESOPHAGUS_ALBEDO)
        assertTrue("Esophagus squamous albedo must be distinctly paler pearl-pink (R=${esoph.r}, G=${esoph.g}, B=${esoph.b})",
            esoph.r > 220.0 && esoph.g > body.g + 35.0 && esoph.b > body.b + 45.0)

        // 4. Paler warm cream-pink velvety Duodenal Bulb + meaningful villi height in Alpha
        val duod = sampleStats(GastricTextureLoader.ASSET_DUODENUM_ALBEDO)
        assertTrue("Duodenal albedo must be paler warm cream-pink (R=${duod.r}, G=${duod.g}, B=${duod.b})",
            duod.r in 210.0..252.0 && duod.g > body.g + 25.0 && duod.b > body.b + 20.0)
        assertTrue("Duodenal alpha channel must carry villi height variation (${duod.aMin}..${duod.aMax})",
            duod.aMax - duod.aMin > 100)

        // 5. Moist biological roughness strictly in healthy wet mucosa range [0.20..0.48]
        val rough = sampleStats(GastricTextureLoader.ASSET_ROUGHNESS)
        val roughMean = rough.r / 255.0
        assertTrue("Mucosa roughness mean ($roughMean) must lie in moist biological range [0.22..0.46]",
            roughMean in 0.22..0.46)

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

        // Exact 6-attribute Mucosa contract + safety clamp + pylorus closure sigma alignment
        for (loc in 0..5) {
            assertTrue("MUCOSA_VERT missing layout(location = $loc)", GastricShaders.MUCOSA_VERT.contains("layout(location = $loc)"))
        }
        assertTrue(GastricShaders.MUCOSA_VERT.contains("0.20 * localR"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("PYLORUS_SIGMA = 0.038"))
        assertTrue(GastricShaders.MUCOSA_VERT.contains("MIN_CLOSED_R = 0.008"))

        // Multi-zone samplers & Z-line in MUCOSA_FRAG
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("sampleTriplanarNormal"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uAntrumAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uEsophagusAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uDuodenumAlbedoTex"))
        assertTrue(GastricShaders.MUCOSA_FRAG.contains("uFoamTex"))

        // Strictly horizontal fluid contract & depth intersection
        assertTrue(GastricShaders.FLUID_VERT.contains("layout(location = 0) in vec4 aFluidPosUV"))
        assertTrue(GastricShaders.FLUID_VERT.contains("clamp(ripple, -0.011, 0.011)"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uSceneDepthTex"))
        assertTrue(GastricShaders.FLUID_FRAG.contains("uFoamTex"))

        // Square rounded-octagon clinical lens composite
        assertTrue(GastricShaders.LENS_COMPOSITE_FRAG.contains("octSdf"))
        assertTrue(GastricShaders.LENS_COMPOSITE_FRAG.contains("clinicalFilmic"))
    }
}
