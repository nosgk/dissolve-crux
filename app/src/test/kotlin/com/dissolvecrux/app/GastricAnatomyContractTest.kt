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
    fun defaultContract_matchesV2CompleteUpperGiSplineFluidOpticsRigAndJsonRoundTrip() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(2, c.schemaVersion)
        assertTrue(c.isV2)
        assertEquals("meters", c.units)
        assertEquals("gltf_yup_right_handed_left_lateral_decubitus", c.coordinateSystem)
        assertEquals(listOf(0.0f, -1.0f, 0.0f), c.gravityVector)

        // Exact Stage 4 v2: 26 main spine knots, 7 curved esophagus knots, 192 sampled nodes
        assertEquals(26, c.spineKnots.size)
        assertEquals(7, c.cardiaJunction.esoKnots.size)
        assertEquals(192, c.sampledNodes.size)
        assertEquals(0.5205f, c.landmarks.pylorusS, 1e-5f)
        assertEquals(0.5280f, c.effectiveGdBorderS, 1e-5f)
        assertEquals(0.5442f, c.effectiveFornixS, 1e-5f)
        assertEquals(0.3787f, c.landmarks.angulusS, 1e-5f)
        assertEquals(0.1088f, c.landmarks.cardiaS, 1e-5f)
        assertEquals(0.7067f, c.effectiveMajorPapillaS, 1e-5f)

        // Verified arc length: ~58.64 cm main spine (30.5 cm stomach + 1.7 cm canal + 27.3 cm C-loop) + ~15.18 cm curved esophagus
        var totalArc = 0f
        var pylorusArc = 0f
        var prev = c.sampleCenterline(0f).pos
        val steps = 240
        for (i in 1..steps) {
            val s = i.toFloat() / steps
            val cur = c.sampleCenterline(s).pos
            val seg = (cur - prev).length()
            totalArc += seg
            if (s <= c.landmarks.pylorusS + 1e-4f) pylorusArc += seg
            prev = cur
        }
        assertTrue("Expected total main arc length ~0.586 m (actual=$totalArc)", totalArc in 0.54f..0.63f)
        assertTrue("Expected Fundus->Pylorus arc ~0.305 m (actual=$pylorusArc)", pylorusArc in 0.28f..0.34f)

        var esoArc = 0f
        var prevEso = c.evaluateEsophagusCenter(0f)
        for (i in 1..60) {
            val curEso = c.evaluateEsophagusCenter(i / 60f)
            esoArc += (curEso - prevEso).length()
            prevEso = curEso
        }
        assertTrue("Expected curved Esophagus arc length ~0.152 m (actual=$esoArc)", esoArc in 0.140f..0.165f)

        // Exact Stage 4 29-point horizontal fluid LUT (25 mL ~ -0.0659 m, max 623 mL = -0.0110 m, D1-D4 strictly dry!)
        assertEquals(29, c.fluidVolumeLut.size)
        val y25 = c.fluidYForVolumeMl(25.0f)
        assertTrue("25 mL fasting Y expected ~ -0.0659 m (actual=$y25)", y25 in -0.0665f..-0.0650f)
        assertEquals(-0.0810f, c.fluidYForVolumeMl(0.0f), 1e-5f)
        assertEquals(-0.0110f, c.fluidYForVolumeMl(623.05f), 1e-5f)
        assertTrue("Duodenum lowest wall (${c.effectiveDuodenumMinWallY}) must remain strictly dry above 623 mL fluid (-0.011 m)",
            c.effectiveDuodenumMinWallY > 0.0f)

        // Monotonicity across [0..650 mL]
        var prevY = Float.NEGATIVE_INFINITY
        for (vol in 0..650 step 25) {
            val y = c.fluidYForVolumeMl(vol.toFloat())
            assertTrue("Fluid Y must rise monotonically at $vol mL ($y >= $prevY)", y >= prevY - 1e-6f)
            prevY = y
        }

        // Exact optics & 8-point curved-esophagus J-turn shaft
        assertEquals(104.0f, c.optics.fovDeg, 1e-4f)
        assertEquals(0.002f, c.optics.nearM, 1e-5f)
        assertEquals(0.80f, c.optics.farM, 1e-4f)
        assertEquals(0.0032f, c.optics.ledOffsetM[0], 1e-5f)
        assertEquals(0.0094f, c.optics.scopeOuterDiameterM, 1e-5f)
        assertEquals(8, c.jTurnShaftControlPoints.size)

        // Exact Stage 4 36 DEF_* bones & 13 SK_* shape keys
        assertEquals(36, c.boneNames.size)
        assertEquals(36, c.boneNames.distinct().size)
        assertTrue(c.boneNames.all { it.startsWith("DEF_") })
        assertTrue("DEF_Esoph_Hiatus" in c.boneNames && "DEF_Esoph_Thoracic" in c.boneNames)
        assertTrue("DEF_Pyloric_Canal" in c.boneNames && "DEF_Duod_SupFlex" in c.boneNames && "DEF_Duod_D3" in c.boneNames && "DEF_Duod_D4" in c.boneNames)

        assertEquals(13, c.shapeKeyNames.size)
        assertEquals(13, c.shapeKeyNames.distinct().size)
        assertTrue(c.shapeKeyNames.all { it.startsWith("SK_") })
        assertEquals("SK_Fundus_ReceptiveRelax", c.shapeKeyNames.first())
        assertTrue("SK_Pylorus_Closed_Stellate" in c.shapeKeyNames)
        assertTrue("SK_Duodenum_Segmentation" in c.shapeKeyNames)
        assertEquals("SK_Esophagus_Hiatus_Swallow", c.shapeKeyNames.last())

        // JSON round-trip & unknown field tolerance + v1 backward compatibility
        val encoded = GastricAnatomyContract.toJson(c)
        val decoded = GastricAnatomyContract.parseJson(encoded)
        assertEquals(2, decoded.schemaVersion)
        assertEquals(c.spineKnots.size, decoded.spineKnots.size)
        assertEquals(c.cardiaJunction.esoKnots.size, decoded.cardiaJunction.esoKnots.size)
        assertEquals(c.boneNames, decoded.boneNames)
        assertEquals(c.shapeKeyNames, decoded.shapeKeyNames)
        assertEquals(c.fluidYForVolumeMl(25f), decoded.fluidYForVolumeMl(25f), 1e-6f)

        val withExtraField = encoded.replace("\"schemaVersion\":2", "\"schemaVersion\":2,\"blenderVersion\":\"5.2.5\"")
        assertEquals(2, GastricAnatomyContract.parseJson(withExtraField).schemaVersion)

        // Backward-compatibility check with minimal v1 JSON (no esoKnots, v1 landmarks)
        val v1Minimal = """{"schemaVersion":1,"landmarks":{"cardiaS":0.215,"angulusS":0.645,"pylorusS":0.855,"fundusFloorY":-0.0779,"fastingFluidY":-0.064},"cardiaJunction":{"sCardia":0.215,"esoLengthM":0.095}}"""
        val v1Parsed = GastricAnatomyContract.parseJson(v1Minimal)
        assertFalse(v1Parsed.isV2)
        assertEquals(0.21f, v1Parsed.effectivePeristalsisStartS, 1e-5f)
        assertEquals(0.855f, v1Parsed.landmarks.pylorusS, 1e-5f)
        assertTrue(v1Parsed.evaluateEsophagusCenter(0.5f).z < v1Parsed.cardiaJunction.collarCenterVec.z)
    }

    @Test
    fun all16ClinicalStationsDuodenumPresetsAndBodySubZones_maintainWallClearanceAndStayDry() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(16, c.cameraStations.size)
        val fluid500M = c.fluidYForVolumeMl(500.0f)
        assertTrue("500 mL fluid level expected ~ -0.021 m (actual=$fluid500M)", fluid500M in -0.023f..-0.017f)

        // Every DataStore EndoscopyVisualizerMode (0=Cardia .. 6=Duodenum) + sub-presets maps cleanly
        for (mode in EndoscopyVisualizerMode.entries) {
            val presets = when (mode) {
                EndoscopyVisualizerMode.BODY -> (0..4).toList()
                EndoscopyVisualizerMode.DUODENUM -> (0..2).toList()
                else -> listOf(-1)
            }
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
                    "Station ${spec.id} eye Y (${pose.eye.y} m) must stay dry above 500 mL ($fluid500M m)",
                    pose.eye.y > -0.0180f,
                )

                val clearance = c.wallClearanceM(pose.eye, isEsophagus = (mode == EndoscopyVisualizerMode.CARDIA))
                assertTrue(
                    "Station ${spec.id} wall clearance ($clearance m) must be >= 0.008 m",
                    clearance >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 1e-4f,
                )
            }
        }

        // Verify S0_HIATUS & Duodenum D1/D2/D3 specifically for >= 8 mm clearance & strictly dry (+Y)
        val hiatus = c.cameraStation("cardia", 1)
        assertEquals("S0_HIATUS", hiatus.id)
        assertTrue("S0_HIATUS clearance >= 8 mm", c.wallClearanceM(hiatus.eyeVec, isEsophagus = true) >= 0.008f)
        for (duodId in listOf("S6a", "S6b", "S6c")) {
            val st = requireNotNull(c.cameraStationById(duodId))
            assertTrue("Duodenum $duodId eye Y (${st.eyeVec.y}) must be strictly dry > +0.08 m", st.eyeVec.y > 0.08f)
            assertTrue("Duodenum $duodId clearance >= 8 mm", c.wallClearanceM(st.eyeVec, isEsophagus = false) >= 0.008f)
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
    fun deformationFrame_enforcesFundusAndPyloricBarrierInvariantsDualRhythmsAndMorphCap() {
        val c = GastricAnatomyContract.DEFAULT

        // 1. Hard physiological invariant: 0.0 mobility on Esophagus, Fundus (s <= 0.108), AND Pyloric quiescent barrier (0.514..0.528)
        for (s in listOf(-0.5f, -0.21f, -0.081f, 0.0f, 0.05f, 0.108f, 0.514f, 0.5205f, 0.528f)) {
            assertEquals("Esophagus/Fundus/Pyloric-barrier s=$s MUST have zero mobility", 0.0f, c.peristalsisMobilityForS(s), 1e-6f)
        }
        assertTrue("Antrum s=0.46 must have peak gastric mobility", c.gastricPeristalsisMobilityForS(0.46f) >= 0.99f)
        assertEquals("Duodenum s=0.70 must have ZERO gastric 3 cpm mobility", 0.0f, c.gastricPeristalsisMobilityForS(0.70f), 1e-6f)
        assertEquals("Antrum s=0.46 must have ZERO duodenal 11.5 cpm mobility", 0.0f, c.duodenalMotilityMobilityForS(0.46f), 1e-6f)
        assertTrue("D2 s=0.70 must have peak duodenal mobility", c.duodenalMotilityMobilityForS(0.70f) >= 0.84f)

        // 2. Sweeping gastric wave causes ZERO change on Fundus AND ZERO change on Duodenum when duodenal phase is fixed
        val stateLowWave = GastricRenderState().apply {
            cavityDistension = 0.14f
            peristalsisWaveS = 0.18f
            peristalsisWaveStrength = 0.0f
            duodenalSegmentationPhase = 1.1f
            pylorusAperture = 0.20f
            cardiaAperture = 0.80f
            esophagusWaveStrength = 0.75f
            rugaeContraction = 0.70f
            rugaeAmplitude = 0.85f
            sloshTilt = 0.90f // Deliberately extreme input to verify ±2.5 deg clamp!
            fluidVolumeMl = 25.0f
            fluidLevelY = Float.NaN
            stationPos = 1.0f // S1 Fundus retroflexion
        }
        val stateMaxWave = GastricRenderState().apply {
            cavityDistension = 0.14f
            peristalsisWaveS = 0.44f
            peristalsisWaveStrength = 1.0f
            duodenalSegmentationPhase = 1.1f
            pylorusAperture = 0.20f
            cardiaAperture = 0.80f
            esophagusWaveStrength = 0.75f
            rugaeContraction = 0.70f
            rugaeAmplitude = 0.85f
            sloshTilt = -0.90f
            fluidVolumeMl = 530.95f
            fluidLevelY = Float.NaN
            stationPos = 6.0f // S6 Duodenum
        }
        val stateDuodPhaseShift = GastricRenderState().apply {
            cavityDistension = 0.14f
            peristalsisWaveS = 0.44f
            peristalsisWaveStrength = 1.0f
            duodenalSegmentationPhase = 4.2f // Independent 11.5 cpm phase shift!
            pylorusAperture = 0.85f
            cardiaAperture = 0.18f
            rugaeContraction = 0.10f
            rugaeAmplitude = 0.10f
            fluidEmptyingFlow = 0.85f
            stationPos = 6.0f
        }

        val frameA = stateLowWave.buildDeformationFrame(c)
        val frameB = stateMaxWave.buildDeformationFrame(c)
        val frameDuod = stateDuodPhaseShift.buildDeformationFrame(c)

        assertEquals(13, frameA.shapeKeyWeights.size)
        assertEquals(13, frameB.shapeKeyWeights.size)
        assertTrue("Active morph count must stay <= 6 (A=${frameA.activeMorphCount})", frameA.activeMorphCount <= GastricDeformationFrame.MAX_ACTIVE_MORPHS)
        assertTrue("Active morph count must stay <= 6 (B=${frameB.activeMorphCount})", frameB.activeMorphCount <= GastricDeformationFrame.MAX_ACTIVE_MORPHS)
        assertEquals(frameA.activeMorphCount, frameA.shapeKeyWeights.count { it > 0f })
        assertEquals(frameB.activeMorphCount, frameB.shapeKeyWeights.count { it > 0f })
        assertTrue("SK_Esophagus_Hiatus_Swallow must respond during bolus ingress", frameA.shapeKeyWeight("SK_Esophagus_Hiatus_Swallow") > 0.5f)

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
        // Independent duodenal segmentation invariant: gastric wave change does NOT alter DEF_Duod_D2; duodenal phase shift DOES!
        assertEquals(
            "DEF_Duod_D2 must be decoupled from gastric 3.0 cpm wave strength",
            frameA.boneDrives.radialScaleForBone("DEF_Duod_D2"),
            frameB.boneDrives.radialScaleForBone("DEF_Duod_D2"),
            1e-6f,
        )
        assertTrue(
            "DEF_Duod_D2 must respond to independent 11.5 cpm duodenal phase",
            abs(frameDuod.boneDrives.radialScaleForBone("DEF_Duod_D2") - frameB.boneDrives.radialScaleForBone("DEF_Duod_D2")) > 0.01f,
        )

        // All 36 bones produce finite positive radial scales
        for (bone in c.boneNames) {
            val scale = frameB.boneDrives.radialScaleForBone(bone)
            assertTrue("Bone $bone radial scale must be finite positive (actual=$scale)", scale.isFinite() && scale > 0.1f)
        }

        // Exact SI fluid level & ±2.5 deg slosh cap
        assertTrue("25 mL fluidY expected ~ -0.0659 m (${frameA.fluidY_m})", frameA.fluidY_m in -0.0665f..-0.0650f)
        assertEquals(-0.0185f, frameB.fluidY_m, 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (A=${frameA.sloshTiltRad})", abs(frameA.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (B=${frameB.sloshTiltRad})", abs(frameB.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Vertical slosh perturb must be <= 2 mm", abs(frameA.sloshVerticalPerturbM) <= GastricAnatomyContract.MAX_SLOSH_VERTICAL_M + 1e-5f)

        // J-turn shaft visibility rule (|stationPos - 1.0| < 0.55)
        assertEquals(1.0f, frameA.jTurnShaftVisibility, 1e-5f)
        assertEquals(0.0f, frameB.jTurnShaftVisibility, 1e-5f)
        assertFalse(GastricCameraRig.evaluateLivePose(stationPos = 6.0f).scopeVisible)
        assertTrue(GastricCameraRig.evaluateLivePose(stationPos = 1.0f).scopeVisible)
    }

    @Test
    fun digestionEngine_runsInV2SiMetersEnforcesNonPeristalticFundusAndIndependentDuodenum() {
        val engine = GastricDigestionEngine()
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        val fasting = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false)
        assertEquals(-0.06589f, fasting.fluidLevelY, 0.0015f)
        assertTrue("Peristaltic wave must never enter Fundus (s=${fasting.peristalsisWaveS})", fasting.peristalsisWaveS >= 0.130f)
        assertTrue("Peristaltic wave must never cross Pyloric barrier (s=${fasting.peristalsisWaveS})", fasting.peristalsisWaveS <= 0.514f)
        assertTrue("Duodenal segmentation must run independently at ~11.5 cpm (${fasting.duodenalSegmentationCpm})",
            fasting.duodenalSegmentationCpm in 10.5f..12.2f)
        val duodPh = engine.computeStationLuminalPh(GastricCameraRig.STATION_DUODENUM)
        assertTrue("Duodenum alkaline luminal pH expected 5.6..6.85 (actual=$duodPh)", duodPh in 5.6f..6.85f)

        engine.triggerAction(GastricIngestAction.EAT_MEAL)
        engine.triggerAction(GastricIngestAction.DRINK_COLA)
        val loud = AudioBandEnergies(0.85f, 0.70f, 0.60f, 0.80f, 0.50f, 0.90f)
        var maxFluidY = fasting.fluidLevelY
        for (i in 0 until 80) {
            val snap = engine.step(0.08f, loud, isAudioPlaying = true, stationIndex = 2)
            maxFluidY = maxOf(maxFluidY, snap.fluidLevelY)
            assertTrue("Wave S must remain strictly >= 0.130 (${snap.peristalsisWaveS})", snap.peristalsisWaveS >= 0.130f)
            assertTrue("Wave S must stay strictly <= 0.514 (${snap.peristalsisWaveS})", snap.peristalsisWaveS <= 0.514f)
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

        // 1. Parse the REAL Blender-exported Stage 4 v2 SM_Stomach_Centerline_Spline.json from disk
        val splineFile = File(assetsRoot, "anatomy/SM_Stomach_Centerline_Spline.json")
        assertTrue("Missing bundled spline JSON: ${splineFile.absolutePath}", splineFile.isFile && splineFile.length() > 1024L)
        val parsed = GastricAnatomyContract.parseJson(splineFile.readText(Charsets.UTF_8))

        assertEquals(2, parsed.schemaVersion)
        assertEquals("meters", parsed.units)
        assertEquals("gltf_yup_right_handed_left_lateral_decubitus", parsed.coordinateSystem)
        assertEquals(26, parsed.spineKnots.size)
        assertEquals(7, parsed.cardiaJunction.esoKnots.size)
        assertEquals(192, parsed.sampledNodes.size)
        assertEquals(0.5205f, parsed.landmarks.pylorusS, 1e-5f)
        assertEquals(0.5280f, parsed.effectiveGdBorderS, 1e-5f)
        assertEquals(0.5442f, parsed.effectiveFornixS, 1e-5f)
        assertEquals(36, parsed.boneNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_BONE_NAMES, parsed.boneNames)
        assertEquals(13, parsed.shapeKeyNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES, parsed.shapeKeyNames)
        assertEquals(16, parsed.cameraStations.size)
        assertEquals(29, parsed.fluidVolumeLut.size)
        assertTrue("Duodenum min wall Y must stay strictly dry (> 0)", parsed.effectiveDuodenumMinWallY > 0.0f)

        // Verify fluidVolumeLut monotonicity and calibrated fasting 25 mL level
        for (i in 1 until parsed.fluidVolumeLut.size) {
            val prev = parsed.fluidVolumeLut[i - 1]
            val cur = parsed.fluidVolumeLut[i]
            assertTrue("fluidVolumeLut volumeMl must increase at $i", cur.volumeMl > prev.volumeMl)
            assertTrue("fluidVolumeLut yFluidM must increase at $i", cur.yFluidM >= prev.yFluidM)
        }
        val fastingY = parsed.fluidYForVolumeMl(25.0f)
        assertTrue("Bundled fasting 25 mL Y ($fastingY m) out of expected range", fastingY in -0.072f..-0.060f)

        // Verify every UI mode + Body & Duodenum sub-presets resolve cleanly on the bundled v2 contract
        for (mode in EndoscopyVisualizerMode.entries) {
            val presets = when (mode) {
                EndoscopyVisualizerMode.BODY -> (0..4).toList()
                EndoscopyVisualizerMode.DUODENUM -> (0..2).toList()
                else -> listOf(-1)
            }
            for (preset in presets) {
                val pose = GastricCameraRig.evaluateStationPose(mode.stationIndex, 0.50f, if (preset >= 0) preset else 0, parsed)
                assertTrue("Bundled station ${mode.code}/$preset must stay dry (Y=${pose.eye.y})", pose.eye.y > -0.0180f)
                val clr = parsed.wallClearanceM(pose.eye, isEsophagus = (mode == EndoscopyVisualizerMode.CARDIA))
                assertTrue("Bundled station ${mode.code}/$preset clearance ($clr m) >= 8 mm", clr >= 0.0079f)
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
