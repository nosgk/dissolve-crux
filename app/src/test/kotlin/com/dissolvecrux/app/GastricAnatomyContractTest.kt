package com.dissolvecrux.app

import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.dissolvecrux.app.ui.gastric3d.GastricDeformationFrame
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionEngine
import com.dissolvecrux.app.ui.gastric3d.GastricIngestAction
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.dissolvecrux.app.ui.gastric3d.anatomy.AnatVec3
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs

class GastricAnatomyContractTest {

    @Test
    fun defaultContract_matchesBlueprintSplineFluidOpticsRigAndJsonRoundTrip() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(1, c.schemaVersion)
        assertEquals("meters", c.units)
        assertEquals("gltf_yup_right_handed_left_lateral_decubitus", c.coordinateSystem)
        assertEquals(listOf(0.0f, -1.0f, 0.0f), c.gravityVector)

        // Exact §3.2 14 spine knots & 128 sampled nodes
        assertEquals(14, c.spineKnots.size)
        assertEquals(128, c.sampledNodes.size)
        assertEquals(0.855f, c.landmarks.pylorusS, 1e-5f)
        assertEquals(0.645f, c.landmarks.angulusS, 1e-5f)
        assertEquals(0.215f, c.landmarks.cardiaS, 1e-5f)

        // Verified arc length (~0.3065 m to pylorus, ~0.4025 m total)
        var totalArc = 0f
        var pylorusArc = 0f
        var prev = c.sampleCenterline(0f).pos
        val steps = 200
        for (i in 1..steps) {
            val s = i.toFloat() / steps
            val cur = c.sampleCenterline(s).pos
            val seg = (cur - prev).length()
            totalArc += seg
            if (s <= 0.855f + 1e-4f) pylorusArc += seg
            prev = cur
        }
        assertTrue("Expected total arc length ~0.40 m (actual=$totalArc)", totalArc in 0.37f..0.44f)
        assertTrue("Expected Fundus->Pylorus arc ~0.31 m (actual=$pylorusArc)", pylorusArc in 0.28f..0.34f)

        // Exact §3.3 horizontal fluid LUT
        assertEquals(-0.0700f, c.fluidYForVolumeMl(10.0f), 1e-5f)
        assertEquals(-0.0640f, c.fluidYForVolumeMl(25.0f), 1e-5f)
        assertEquals(-0.0560f, c.fluidYForVolumeMl(76.0f), 1e-5f)
        assertEquals(-0.0460f, c.fluidYForVolumeMl(158.0f), 1e-5f)
        assertEquals(-0.0320f, c.fluidYForVolumeMl(302.0f), 1e-5f)
        assertEquals(-0.0180f, c.fluidYForVolumeMl(494.0f), 1e-5f)
        assertEquals(-0.0120f, c.fluidYForVolumeMl(600.0f), 1e-5f)

        // Monotonicity across [0..650 mL]
        var prevY = Float.NEGATIVE_INFINITY
        for (vol in 0..650 step 25) {
            val y = c.fluidYForVolumeMl(vol.toFloat())
            assertTrue("Fluid Y must rise monotonically at $vol mL ($y >= $prevY)", y >= prevY - 1e-6f)
            prevY = y
        }

        // Exact §3.4 optics & 6-point J-turn shaft
        assertEquals(104.0f, c.optics.fovDeg, 1e-4f)
        assertEquals(0.002f, c.optics.nearM, 1e-5f)
        assertEquals(0.80f, c.optics.farM, 1e-4f)
        assertEquals(0.0032f, c.optics.ledOffsetM[0], 1e-5f)
        assertEquals(0.0094f, c.optics.scopeOuterDiameterM, 1e-5f)
        assertEquals(6, c.jTurnShaftControlPoints.size)

        // Exact §4.3 28 DEF_* bones & §4.4 11 SK_* shape keys
        assertEquals(28, c.boneNames.size)
        assertEquals(28, c.boneNames.distinct().size)
        assertTrue(c.boneNames.all { it.startsWith("DEF_") })
        assertTrue("DEF_Fundus_Base" in c.boneNames && "DEF_Fundus_Dome" in c.boneNames && "DEF_Pylorus_Ring" in c.boneNames)

        assertEquals(11, c.shapeKeyNames.size)
        assertEquals(11, c.shapeKeyNames.distinct().size)
        assertTrue(c.shapeKeyNames.all { it.startsWith("SK_") })
        assertEquals("SK_Fundus_ReceptiveRelax", c.shapeKeyNames.first())
        assertEquals("SK_Pylorus_Closed_Stellate", c.shapeKeyNames.last())

        // JSON round-trip & unknown field tolerance
        val encoded = GastricAnatomyContract.toJson(c)
        val decoded = GastricAnatomyContract.parseJson(encoded)
        assertEquals(c.spineKnots.size, decoded.spineKnots.size)
        assertEquals(c.boneNames, decoded.boneNames)
        assertEquals(c.shapeKeyNames, decoded.shapeKeyNames)
        assertEquals(c.fluidYForVolumeMl(25f), decoded.fluidYForVolumeMl(25f), 1e-6f)

        val withExtraField = encoded.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"blenderVersion\":\"5.2.5\"")
        assertEquals(1, GastricAnatomyContract.parseJson(withExtraField).schemaVersion)
    }

    @Test
    fun all10ClinicalStationsAndBodySubZones_maintainWallClearanceAndStayDryAbove500Ml() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(10, c.cameraStations.size)
        val fluid500M = c.fluidYForVolumeMl(500.0f)
        assertTrue("500 mL fluid level expected ~ -0.0177 m (actual=$fluid500M)", fluid500M in -0.0185f..-0.0165f)

        // Every DataStore EndoscopyVisualizerMode maps cleanly 1:1
        for (mode in EndoscopyVisualizerMode.entries) {
            val presets = if (mode == EndoscopyVisualizerMode.BODY) (0..4).toList() else listOf(-1)
            for (preset in presets) {
                val spec = c.cameraStation(mode.code, preset)
                assertEquals(mode.code, spec.modeCode)
                assertNotNull(c.cameraStationById(spec.id))

                val pose = GastricCameraRig.evaluateStationPose(mode.stationIndex, 0.50f, if (preset >= 0) preset else 0, c)
                assertEquals(1.0f, pose.forward.length(), 1e-3f)
                assertEquals(1.0f, pose.right.length(), 1e-3f)
                assertEquals(1.0f, pose.up.length(), 1e-3f)
                assertEquals(0.0f, pose.forward.dot(pose.right), 1e-3f)
                assertEquals(0.0f, pose.forward.dot(pose.up), 1e-3f)

                assertTrue(
                    "Station ${spec.id} eye Y (${pose.eye.y} m) must stay dry above 494 mL (-0.0180 m)",
                    pose.eye.y > -0.0180f,
                )

                val clearance = c.wallClearanceM(pose.eye, isEsophagus = (mode == EndoscopyVisualizerMode.CARDIA))
                assertTrue(
                    "Station ${spec.id} wall clearance ($clearance m) must be >= 0.008 m",
                    clearance >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 1e-4f,
                )
            }
        }

        // Upper/Mid/Lower Body sub-zones remain dry and wall-safe across all 5 wall presets
        for (zone in listOf(0.14f, 0.50f, 0.88f)) {
            for (preset in 0..4) {
                val pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, zone, preset, c)
                assertTrue("Body zone=$zone preset=$preset eye Y=${pose.eye.y} must be >= -0.0176 m", pose.eye.y >= -0.0176f)
                val clearance = c.wallClearanceM(pose.eye, isEsophagus = false)
                assertTrue("Body zone=$zone preset=$preset clearance=$clearance must be >= 0.008 m",
                    clearance >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 5e-4f)
            }
        }
    }

    @Test
    fun deformationFrame_enforcesFundusZeroPeristalsisMorphCapSloshCapAndJTurnVisibility() {
        val c = GastricAnatomyContract.DEFAULT

        // 1. Hard physiological invariant: peristalsisMobilityForS == 0 for Esophagus & entire Fundus (s <= 0.21)
        for (s in listOf(-0.5f, -0.15f, 0.0f, 0.08f, 0.15f, 0.21f)) {
            assertEquals("Fundus/Esophagus s=$s MUST have zero peristalsis mobility", 0.0f, c.peristalsisMobilityForS(s), 1e-6f)
        }
        assertTrue("Antrum s=0.75 must have peak peristalsis mobility", c.peristalsisMobilityForS(0.75f) >= 0.99f)

        // 2. Sweeping peristalsis wave at maximum strength causes ZERO change on Fundus shape key & Fundus bones
        val stateLowWave = GastricRenderState().apply {
            cavityDistension = 0.14f
            peristalsisWaveS = 0.28f
            peristalsisWaveStrength = 0.0f
            pylorusAperture = 0.20f
            cardiaAperture = 0.80f
            rugaeContraction = 0.70f
            rugaeAmplitude = 0.85f
            sloshTilt = 0.90f // Deliberately extreme input to verify ±2.5 deg clamp!
            fluidVolumeMl = 25.0f
            fluidLevelY = Float.NaN
            stationPos = 1.0f // S1 Fundus retroflexion
        }
        val stateMaxWave = GastricRenderState().apply {
            cavityDistension = 0.14f
            peristalsisWaveS = 0.72f
            peristalsisWaveStrength = 1.0f
            pylorusAperture = 0.20f
            cardiaAperture = 0.80f
            rugaeContraction = 0.70f
            rugaeAmplitude = 0.85f
            sloshTilt = -0.90f
            fluidVolumeMl = 494.0f
            fluidLevelY = Float.NaN
            stationPos = 2.0f // S2 Body forward
        }

        val frameA = stateLowWave.buildDeformationFrame(c)
        val frameB = stateMaxWave.buildDeformationFrame(c)

        assertEquals(11, frameA.shapeKeyWeights.size)
        assertEquals(11, frameB.shapeKeyWeights.size)
        assertTrue("Active morph count must stay <= 6 (A=${frameA.activeMorphCount})", frameA.activeMorphCount <= GastricDeformationFrame.MAX_ACTIVE_MORPHS)
        assertTrue("Active morph count must stay <= 6 (B=${frameB.activeMorphCount})", frameB.activeMorphCount <= GastricDeformationFrame.MAX_ACTIVE_MORPHS)
        assertEquals(frameA.activeMorphCount, frameA.shapeKeyWeights.count { it > 0f })
        assertEquals(frameB.activeMorphCount, frameB.shapeKeyWeights.count { it > 0f })

        // Fundus zero-peristalsis invariant
        assertEquals(0.0f, frameA.boneDrives.fundusPeristalsisDrive, 1e-6f)
        assertEquals(0.0f, frameB.boneDrives.fundusPeristalsisDrive, 1e-6f)
        assertEquals(
            "DEF_Fundus_Base scale must depend ONLY on receptive relaxation, never peristalsis",
            frameA.boneDrives.radialScaleForBone("DEF_Fundus_Base"),
            frameB.boneDrives.radialScaleForBone("DEF_Fundus_Base"),
            1e-6f,
        )
        assertEquals(
            "DEF_Fundus_Dome scale must depend ONLY on receptive relaxation, never peristalsis",
            frameA.boneDrives.radialScaleForBone("DEF_Fundus_Dome"),
            frameB.boneDrives.radialScaleForBone("DEF_Fundus_Dome"),
            1e-6f,
        )
        assertEquals(
            "SK_Fundus_ReceptiveRelax must depend ONLY on receptive relaxation, never peristalsis",
            frameA.shapeKeyWeight("SK_Fundus_ReceptiveRelax"),
            frameB.shapeKeyWeight("SK_Fundus_ReceptiveRelax"),
            1e-6f,
        )

        // All 28 bones produce finite positive radial scales
        for (bone in c.boneNames) {
            val scale = frameB.boneDrives.radialScaleForBone(bone)
            assertTrue("Bone $bone radial scale must be finite positive (actual=$scale)", scale.isFinite() && scale > 0.1f)
        }

        // Exact SI fluid level & ±2.5 deg slosh cap
        assertEquals(-0.0640f, frameA.fluidY_m, 1e-5f)
        assertEquals(-0.0180f, frameB.fluidY_m, 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (A=${frameA.sloshTiltRad})", abs(frameA.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (B=${frameB.sloshTiltRad})", abs(frameB.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Vertical slosh perturb must be <= 2 mm", abs(frameA.sloshVerticalPerturbM) <= GastricAnatomyContract.MAX_SLOSH_VERTICAL_M + 1e-5f)

        // J-turn shaft visibility rule (|stationPos - 1.0| < 0.55)
        assertEquals(1.0f, frameA.jTurnShaftVisibility, 1e-5f)
        assertEquals(0.0f, frameB.jTurnShaftVisibility, 1e-5f)
        assertFalse(GastricCameraRig.evaluateLivePose(stationPos = 2.0f).scopeVisible)
        assertTrue(GastricCameraRig.evaluateLivePose(stationPos = 1.0f).scopeVisible)
    }

    @Test
    fun digestionEngine_runsInSiMetersAndEnforcesNonPeristalticFundus() {
        val engine = GastricDigestionEngine()
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        val fasting = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false)
        assertEquals(-0.0640f, fasting.fluidLevelY, 0.0015f)
        assertTrue("Peristaltic wave must never enter Fundus (s=${fasting.peristalsisWaveS})", fasting.peristalsisWaveS >= 0.24f)

        engine.triggerAction(GastricIngestAction.EAT_MEAL)
        engine.triggerAction(GastricIngestAction.DRINK_COLA)
        val loud = AudioBandEnergies(0.85f, 0.70f, 0.60f, 0.80f, 0.50f, 0.90f)
        var maxFluidY = fasting.fluidLevelY
        for (i in 0 until 80) {
            val snap = engine.step(0.08f, loud, isAudioPlaying = true, stationIndex = 2)
            maxFluidY = maxOf(maxFluidY, snap.fluidLevelY)
            assertTrue("Wave S must remain strictly >= 0.24 (${snap.peristalsisWaveS})", snap.peristalsisWaveS >= 0.24f)
            assertTrue("Slosh tilt must stay within ±2.5 deg (${snap.fluidSloshTilt})", abs(snap.fluidSloshTilt) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
            for (p in engine.activeParticles()) {
                assertTrue("Particle radius must be SI meters < 12 mm (actual=${p.radius})", p.radius in 0.0002f..0.012f)
                assertTrue("Particle world position must be SI meters (|pos| < 0.25 m)", AnatVec3(p.x, p.y, p.z).length() < 0.25f)
            }
        }
        assertTrue("Ingesting meal+cola must raise SI fluidLevelY ($maxFluidY > ${fasting.fluidLevelY})", maxFluidY > fasting.fluidLevelY + 0.008f)

        // Wall-point and dome closure sanity
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(0.0f, c.evaluateRadius(0.0f, 0.0f), 1e-5f)
        val pylWall = c.wallPoint(c.landmarks.pylorusS, (PI * 0.5).toFloat())
        assertTrue(pylWall.y > 0.07f)
    }

    @Test
    fun bundledRuntimeAssetsAndSplineJson_parseAndValidateEndToEnd() {
        val assetsRoot = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
            ?: error("Unable to locate app/src/main/assets from cwd=${File(".").absolutePath}")

        // 1. Parse the REAL Blender-exported SM_Stomach_Centerline_Spline.json from disk
        val splineFile = File(assetsRoot, "anatomy/SM_Stomach_Centerline_Spline.json")
        assertTrue("Missing bundled spline JSON: ${splineFile.absolutePath}", splineFile.isFile && splineFile.length() > 1024L)
        val parsed = GastricAnatomyContract.parseJson(splineFile.readText(Charsets.UTF_8))

        assertEquals(1, parsed.schemaVersion)
        assertEquals("meters", parsed.units)
        assertEquals("gltf_yup_right_handed_left_lateral_decubitus", parsed.coordinateSystem)
        assertEquals(14, parsed.spineKnots.size)
        assertEquals(128, parsed.sampledNodes.size)
        assertEquals(28, parsed.boneNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_BONE_NAMES, parsed.boneNames)
        assertEquals(11, parsed.shapeKeyNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES, parsed.shapeKeyNames)
        assertTrue("Expected >= 10 camera stations (actual=${parsed.cameraStations.size})", parsed.cameraStations.size >= 10)
        assertTrue("Expected >= 7 fluidVolumeLut entries (actual=${parsed.fluidVolumeLut.size})", parsed.fluidVolumeLut.size >= 7)

        // Verify fluidVolumeLut monotonicity and calibrated fasting 25 mL level
        for (i in 1 until parsed.fluidVolumeLut.size) {
            val prev = parsed.fluidVolumeLut[i - 1]
            val cur = parsed.fluidVolumeLut[i]
            assertTrue("fluidVolumeLut volumeMl must increase at $i", cur.volumeMl > prev.volumeMl)
            assertTrue("fluidVolumeLut yFluidM must increase at $i", cur.yFluidM >= prev.yFluidM)
        }
        val fastingY = parsed.fluidYForVolumeMl(25.0f)
        assertTrue("Bundled fasting 25 mL Y ($fastingY m) out of expected range", fastingY in -0.072f..-0.060f)

        // Verify every UI mode + Body wall preset resolves cleanly on the bundled contract
        for (mode in EndoscopyVisualizerMode.entries) {
            val presets = if (mode == EndoscopyVisualizerMode.BODY) (0..4).toList() else listOf(-1)
            for (preset in presets) {
                val pose = GastricCameraRig.evaluateStationPose(mode.stationIndex, 0.50f, if (preset >= 0) preset else 0, parsed)
                assertTrue("Bundled station ${mode.code}/$preset must stay dry (Y=${pose.eye.y})", pose.eye.y > -0.0180f)
            }
        }

        // 2. Verify all 6 canonical runtime .glb models exist, are non-empty, and carry valid glTF binary magic
        val expectedModels = listOf(
            "SM_Stomach_Lumen_Runtime.glb",
            "SM_Endoscope_Shaft_JTurn.glb",
            "SM_Gastric_FluidLake_Dynamic.glb",
            "SM_Bolus_SolidFood_Set.glb",
            "SM_Chyme_Cluster_Set.glb",
            "SM_Fluid_DropletBubble.glb",
        )
        for (modelName in expectedModels) {
            val f = File(assetsRoot, "models/$modelName")
            assertTrue("Missing or empty GLB: ${f.absolutePath}", f.isFile && f.length() > 512L)
            val header = f.inputStream().use { s -> ByteArray(4).also { s.read(it) } }
            assertEquals("Invalid glTF magic in $modelName", "glTF", String(header, Charsets.US_ASCII))
        }

        // 3. Verify all 16 Tier-1 runtime textures exist and are non-empty
        val expectedTextures = listOf(
            "T_Stomach_Master_BaseColor.webp",
            "T_Stomach_Master_Normal.png",
            "T_Stomach_Master_ORM.png",
            "T_Stomach_Master_ThicknessCoat.png",
            "T_Stomach_Detail_Mucosa_Normal.png",
            "T_Stomach_Detail_Villi_Normal.png",
            "T_Stomach_Detail_Capillary_Mask.png",
            "T_Stomach_Chyme_BaseColor.png",
            "T_Stomach_Chyme_Normal.png",
            "T_Stomach_Chyme_ORM.png",
            "T_Stomach_GastricFluid_FoamBaseColor.png",
            "T_Stomach_GastricFluid_Normal.png",
            "T_Stomach_GastricFluid_ORM.png",
            "T_Endoscope_Shaft_BaseColor.png",
            "T_Endoscope_Shaft_Normal.png",
            "T_Endoscope_Shaft_ORM.png",
        )
        assertEquals(16, expectedTextures.size)
        for (texName in expectedTextures) {
            val f = File(assetsRoot, "textures/$texName")
            assertTrue("Missing or empty runtime texture: ${f.absolutePath}", f.isFile && f.length() > 1024L)
        }
    }
}
