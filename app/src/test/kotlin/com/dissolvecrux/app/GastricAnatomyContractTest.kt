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
    fun defaultContract_matchesV4EnlargedUpperGiSplinePyloricCanalFluidAngulusOpticsRigAndJsonRoundTrip() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(2, c.schemaVersion)
        assertTrue(c.isV2)
        assertEquals("meters", c.units)
        assertEquals("gltf_yup_right_handed_left_lateral_decubitus", c.coordinateSystem)
        assertEquals(listOf(0.0f, -1.0f, 0.0f), c.gravityVector)

        // Exact v4 complete Upper GI: 26 main spine knots, 7 curved esophagus knots, 192 sampled nodes
        assertEquals(26, c.spineKnots.size)
        assertEquals(7, c.cardiaJunction.esoKnots.size)
        assertEquals(192, c.sampledNodes.size)
        assertEquals(0.5205f, c.landmarks.pylorusS, 1e-5f)
        assertEquals(0.5280f, c.effectiveGdBorderS, 1e-5f)
        assertEquals(0.5442f, c.effectiveFornixS, 1e-5f)
        assertEquals(0.3787f, c.landmarks.angulusS, 1e-5f)
        assertEquals(0.1088f, c.landmarks.cardiaS, 1e-5f)
        assertEquals(0.7067f, c.effectiveMajorPapillaS, 1e-5f)
        assertEquals(-0.10278f, c.landmarks.fundusFloorY, 1e-5f)
        assertEquals(-0.07488f, c.landmarks.fastingFluidY, 1e-5f)
        assertEquals(85.0f, c.landmarks.fastingVolumeMl, 1e-4f)
        assertEquals(0.00260f, c.effectiveDuodenumMinWallY, 1e-5f)
        assertEquals(listOf(0.01872f, 0.02036f, 0.08452f), c.landmarks.angulusCrestPos)
        assertEquals(listOf(-0.0004f, 0.0842f, 0.0405f), c.landmarks.pylorusCenterPos)
        assertEquals(listOf(-0.0190f, -0.0069f, -0.0651f), c.cardiaJunction.collarCenter)
        assertEquals(0.0120f, c.cardiaJunction.esoRadiusM, 1e-5f)
        assertEquals(0.0068f, c.cardiaJunction.collarRestRadiusM, 1e-5f)

        // Verified enlarged-cavity arc lengths: ~61.5 cm main spine (~33.1 cm stomach + ~28.4 cm duodenum) + ~15.18 cm esophagus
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
        assertTrue("Expected total main arc length ~0.615 m (actual=$totalArc)", totalArc in 0.58f..0.66f)
        assertTrue("Expected Fundus->Pylorus arc ~0.331 m (actual=$pylorusArc)", pylorusArc in 0.30f..0.36f)

        var esoArc = 0f
        var prevEso = c.evaluateEsophagusCenter(0f)
        for (i in 1..60) {
            val curEso = c.evaluateEsophagusCenter(i / 60f)
            esoArc += (curEso - prevEso).length()
            prevEso = curEso
        }
        assertTrue("Expected curved Esophagus arc length ~0.152 m (actual=$esoArc)", esoArc in 0.140f..0.165f)

        // Prominent smooth 11.5 mm arched Angulus horseshoe ridge on Lesser Curvature (rL=18.5 mm - 11.5 mm = 7.0 mm)
        val rAngulusLesser = c.evaluateRadius(c.landmarks.angulusS, PI.toFloat())
        val rAngulusGreater = c.evaluateRadius(c.landmarks.angulusS, 0.0f)
        assertEquals(0.0070f, rAngulusLesser, 2e-4f)
        assertEquals(0.0405f, rAngulusGreater, 2e-4f)

        // True 4-segment Pyloric Canal geometry (v4): abrupt Antrum shoulder -> muscular Ring torus -> uniform canal -> sudden D1 Bulb
        val rAntrumShoulder = c.evaluateRadius(0.4790f, 0.0f)
        val rPylorusTorusLip = c.evaluateRadius(0.5085f, 0.0f)
        val rPyloricCanalMid = c.evaluateRadius(0.5205f, 0.0f)
        val rPyloricExitLip = c.evaluateRadius(0.5345f, 0.0f)
        val rD1Bulb = c.evaluateRadius(0.5542f, 0.0f)
        assertTrue("Antrum shoulder at s=0.4790 must stay wide > 22 mm (actual=$rAntrumShoulder)", rAntrumShoulder > 0.022f)
        assertTrue(
            "Pyloric Ring torus lip (s=0.5085, r=$rPylorusTorusLip) must narrow cleanly below canal core ($rPyloricCanalMid)",
            rPylorusTorusLip in 0.0062f..0.0085f && rPylorusTorusLip < rPyloricCanalMid - 0.0010f,
        )
        assertTrue("Pyloric Canal mid (s=0.5205) radius expected ~9.0 mm (actual=$rPyloricCanalMid)", rPyloricCanalMid in 0.0082f..0.0096f)
        assertTrue("Pyloric distal exit lip (s=0.5345) must narrow slightly below canal core (actual=$rPyloricExitLip)", rPyloricExitLip in 0.0072f..0.0088f)
        assertTrue(
            "D1 Bulb (s=0.5542, r=$rD1Bulb) must expand abruptly >= 1.95x Pyloric Canal ($rPyloricCanalMid)",
            rD1Bulb >= rPyloricCanalMid * 1.95f && rD1Bulb > 0.0185f,
        )

        // Exact v4 29-point horizontal fluid LUT (85 mL fasting ~ -0.07488 m, max 940.50 mL = -0.01100 m, D1-D4 strictly dry!)
        assertEquals(29, c.fluidVolumeLut.size)
        val y85 = c.fluidYForVolumeMl(85.0f)
        assertEquals(-0.07488f, y85, 1.5e-4f)
        val y500 = c.fluidYForVolumeMl(500.0f)
        assertTrue("500 mL fluid Y expected ~ -0.0408 m in v4 cavity (actual=$y500)", y500 in -0.0425f..-0.0390f)
        assertEquals(-0.10278f, c.fluidYForVolumeMl(0.0f), 1e-5f)
        assertEquals(-0.01100f, c.fluidYForVolumeMl(940.50f), 1e-5f)
        assertTrue(
            "Duodenum lowest wall (${c.effectiveDuodenumMinWallY}) must remain strictly dry above 940.5 mL fluid (-0.011 m)",
            c.effectiveDuodenumMinWallY > 0.0f,
        )

        // Monotonicity across [0..1100 mL]
        var prevY = Float.NEGATIVE_INFINITY
        for (vol in 0..1100 step 25) {
            val y = c.fluidYForVolumeMl(vol.toFloat())
            assertTrue("Fluid Y must rise monotonically at $vol mL ($y >= $prevY)", y >= prevY - 1e-6f)
            prevY = y
        }

        // Exact optics & 8-point J-turn shaft control anchors
        assertEquals(104.0f, c.optics.fovDeg, 1e-4f)
        assertEquals(0.002f, c.optics.nearM, 1e-5f)
        assertEquals(0.80f, c.optics.farM, 1e-4f)
        assertEquals(0.0032f, c.optics.ledOffsetM[0], 1e-5f)
        assertEquals(0.0094f, c.optics.scopeOuterDiameterM, 1e-5f)
        assertEquals(8, c.jTurnShaftControlPoints.size)

        // Exact 36 DEF_* bones & 13 SK_* shape keys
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
        assertEquals(c.fluidYForVolumeMl(85f), decoded.fluidYForVolumeMl(85f), 1e-6f)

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
    fun all16ClinicalStationsDuodenumPresetsBodySubZonesAndTransitions_maintainZeroWallClippingAndStayDry() {
        val c = GastricAnatomyContract.DEFAULT
        assertEquals(16, c.cameraStations.size)
        val fluid85M = c.fluidYForVolumeMl(85.0f)
        val fluid500M = c.fluidYForVolumeMl(500.0f)
        assertTrue("85 mL fasting lake expected ~ -0.0749 m (actual=$fluid85M)", fluid85M in -0.0760f..-0.0738f)
        assertTrue("500 mL postprandial level expected ~ -0.0408 m (actual=$fluid500M)", fluid500M in -0.0425f..-0.0390f)

        // 1. Every DataStore EndoscopyVisualizerMode (0=Cardia .. 6=Duodenum) + Body 5 walls + D1/D2/D3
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
                assertOrthonormalPose(pose, "Station ${spec.id}")
                assertFalse("Black endoscope shaft must remain hidden at ${spec.id}", pose.scopeVisible)

                assertTrue(
                    "Station ${spec.id} eye Y (${pose.eye.y} m) must stay dry > 20 mm above 500 mL ($fluid500M m)",
                    pose.eye.y > fluid500M + 0.020f,
                )

                val clearance = c.wallClearanceM(pose.eye, isEsophagus = (mode == EndoscopyVisualizerMode.CARDIA))
                assertTrue(
                    "Station ${spec.id} wall clearance ($clearance m) must be >= ${GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M} m",
                    clearance >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 1e-4f,
                )
            }
        }

        // 2. Verify S0_HIATUS, unobstructed Fundus S1/S1_FLUID, Duodenum D1/D2/D3, and QA_FORNIX
        val hiatus = c.cameraStation("cardia", 1)
        assertEquals("S0_HIATUS", hiatus.id)
        assertTrue("S0_HIATUS clearance >= 8 mm", c.wallClearanceM(hiatus.eyeVec, isEsophagus = true) >= 0.008f)

        val fundus = requireNotNull(c.cameraStationById("S1"))
        val fundusFluid = requireNotNull(c.cameraStationById("S1_FLUID"))
        assertFalse("S1 Fundus uses pure unobstructed dome view (retroflex=false)", fundus.retroflex)
        assertFalse("S1_FLUID uses pure unobstructed dome view (retroflex=false)", fundusFluid.retroflex)
        assertTrue("S1 clearance >= 8 mm", c.wallClearanceM(fundus.eyeVec, isEsophagus = false) >= 0.008f)
        assertTrue("S1_FLUID clearance >= 8 mm", c.wallClearanceM(fundusFluid.eyeVec, isEsophagus = false) >= 0.008f)

        for (duodId in listOf("S6a", "S6b", "S6c")) {
            val st = requireNotNull(c.cameraStationById(duodId))
            assertTrue("Duodenum $duodId eye Y (${st.eyeVec.y}) must be strictly dry > +0.08 m", st.eyeVec.y > 0.08f)
            assertTrue("Duodenum $duodId clearance >= 8 mm", c.wallClearanceM(st.eyeVec, isEsophagus = false) >= 0.008f)
        }
        val qaFornix = requireNotNull(c.cameraStationById("QA_FORNIX"))
        assertTrue("QA_FORNIX clearance >= 8 mm", c.wallClearanceM(qaFornix.eyeVec, isEsophagus = false) >= 0.008f)

        // 3. Upper/Mid/Lower Body sub-zones remain dry and wall-safe across all 5 wall presets
        for (zone in listOf(0.14f, 0.50f, 0.88f)) {
            for (preset in 0..4) {
                val pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, zone, preset, c)
                assertTrue(
                    "Body zone=$zone preset=$preset eye Y=${pose.eye.y} must stay dry above 500 mL ($fluid500M)",
                    pose.eye.y > fluid500M + 0.020f,
                )
                val clearance = c.wallClearanceM(pose.eye, isEsophagus = false)
                assertTrue(
                    "Body zone=$zone preset=$preset clearance=$clearance must be >= ${GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M} m",
                    clearance >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 5e-4f,
                )
            }
        }

        // 4. Intermediate inter-station transition poses across S1 -> S2 -> S3 -> S4 -> S5 -> S6 never clip wall
        for (i0 in 1..5) {
            for (step in 1..19) {
                val frac = step / 20.0f
                val pose = GastricCameraRig.evaluateLivePose(stationPos = i0 + frac, contract = c)
                assertOrthonormalPose(pose, "Transition S$i0->S${i0 + 1} f=$frac")
                assertFalse(pose.scopeVisible)
                val clr = c.wallClearanceM(pose.eye, isEsophagus = false)
                assertTrue(
                    "Inter-station S$i0->S${i0 + 1} f=$frac clipped wall (clearance=$clr m, nearM=${c.optics.nearM} m)",
                    clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 2e-4f && clr > c.optics.nearM * 2f,
                )
            }
        }

        // 5. Cardia (S0) -> Fundus (S1) quadratic Bezier threads cleanly through Cardia portal without snapping
        val collar = c.cardiaJunction.collarCenterVec
        var prevEye = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, contract = c).eye
        for (step in 1..20) {
            val frac = step / 20.0f
            val pose = GastricCameraRig.evaluateLivePose(stationPos = frac, contract = c)
            assertOrthonormalPose(pose, "Transition S0->S1 f=$frac")
            assertFalse(pose.scopeVisible)
            val stepDist = (pose.eye - prevEye).length()
            assertTrue("S0->S1 f=$frac step displacement too large ($stepDist m)", stepDist < 0.015f)
            val clrEso = c.wallClearanceM(pose.eye, isEsophagus = true)
            val clrMain = c.wallClearanceM(pose.eye, isEsophagus = false)
            val distCollar = (pose.eye - collar).length()
            assertTrue(
                "S0->S1 f=$frac must lie inside Esophagus, Stomach, or Cardia portal fillet " +
                    "(clrEso=$clrEso, clrMain=$clrMain, distCollar=$distCollar)",
                clrEso > 0.001f || clrMain > 0.001f || distCollar < 0.024f,
            )
            prevEye = pose.eye
        }
    }

    @Test
    fun smoothDuodenumAndBodyWallTransitions_glideContinuouslyWithoutWallClipping() {
        val c = GastricAnatomyContract.DEFAULT
        val fluid500M = c.fluidYForVolumeMl(500.0f)

        // 1. Continuous D1 (0.0) -> D2 (1.0) -> D3 (2.0) spline glide via buildSmoothDuodenumPose
        val d1Pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_DUODENUM, duodenumPreset = 0, contract = c)
        val d2Pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_DUODENUM, duodenumPreset = 1, contract = c)
        val d3Pose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_DUODENUM, duodenumPreset = 2, contract = c)

        var prevDuodEye: AnatVec3? = null
        var prevDuodFwd: AnatVec3? = null
        val duodSteps = 40
        for (k in 0..duodSteps) {
            val smoothPreset = 2.0f * (k.toFloat() / duodSteps.toFloat())
            val pose = GastricCameraRig.evaluateLivePose(
                stationPos = GastricCameraRig.STATION_DUODENUM.toFloat(),
                smoothDuodenumPreset = smoothPreset,
                contract = c,
            )
            assertOrthonormalPose(pose, "Duodenum smoothPreset=$smoothPreset")
            assertFalse(pose.scopeVisible)
            assertTrue("Duodenum smoothPreset=$smoothPreset eye Y (${pose.eye.y}) must stay dry > 0.08 m", pose.eye.y > 0.08f)
            val clr = c.wallClearanceM(pose.eye, isEsophagus = false)
            assertTrue(
                "Duodenum smoothPreset=$smoothPreset wall clearance ($clr m) >= intimate safe floor",
                clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 2e-4f,
            )

            if (prevDuodEye != null && prevDuodFwd != null) {
                val eyeStep = (pose.eye - prevDuodEye).length()
                val fwdDot = pose.forward.dot(prevDuodFwd)
                assertTrue("Duodenum step $k eye jump too large ($eyeStep m)", eyeStep < 0.015f)
                assertTrue("Duodenum step $k forward angle jump too sharp (dot=$fwdDot)", fwdDot > 0.96f)
            }
            prevDuodEye = pose.eye
            prevDuodFwd = pose.forward
        }

        // Exact endpoint alignment at D1=0.0, D2=1.0, D3=2.0
        val liveD1 = GastricCameraRig.evaluateLivePose(stationPos = 6.0f, smoothDuodenumPreset = 0.0f, contract = c)
        val liveD2 = GastricCameraRig.evaluateLivePose(stationPos = 6.0f, smoothDuodenumPreset = 1.0f, contract = c)
        val liveD3 = GastricCameraRig.evaluateLivePose(stationPos = 6.0f, smoothDuodenumPreset = 2.0f, contract = c)
        assertTrue((liveD1.eye - d1Pose.eye).length() < 1e-4f)
        assertTrue((liveD2.eye - d2Pose.eye).length() < 1e-4f)
        assertTrue((liveD3.eye - d3Pose.eye).length() < 1e-4f)

        // 2. Smooth Body 5-wall crossfade via buildSmoothBodyWallPose for ALL ordered (prev, curr) pairs
        for (prevWall in 0..4) {
            val startPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, prevWall, c)
            for (currWall in 0..4) {
                if (prevWall == currWall) continue
                val endPose = GastricCameraRig.evaluateStationPose(GastricCameraRig.STATION_BODY, 0.50f, currWall, c)

                val pAt0 = GastricCameraRig.evaluateLivePose(
                    stationPos = 2.0f,
                    bodyZone = 0.50f,
                    bodyWallPreset = currWall,
                    prevBodyWallPreset = prevWall,
                    bodyWallTransitionT = 0.0f,
                    contract = c,
                )
                val pAt1 = GastricCameraRig.evaluateLivePose(
                    stationPos = 2.0f,
                    bodyZone = 0.50f,
                    bodyWallPreset = currWall,
                    prevBodyWallPreset = prevWall,
                    bodyWallTransitionT = 1.0f,
                    contract = c,
                )
                assertTrue("Body $prevWall->$currWall t=0 must match start pose", (pAt0.eye - startPose.eye).length() < 1e-4f)
                assertTrue("Body $prevWall->$currWall t=1 must match end pose", (pAt1.eye - endPose.eye).length() < 1e-4f)

                var lastEye = pAt0.eye
                for (step in 1..10) {
                    val t = step / 10.0f
                    val mid = GastricCameraRig.evaluateLivePose(
                        stationPos = 2.0f,
                        bodyZone = 0.50f,
                        bodyWallPreset = currWall,
                        prevBodyWallPreset = prevWall,
                        bodyWallTransitionT = t,
                        contract = c,
                    )
                    assertOrthonormalPose(mid, "Body $prevWall->$currWall t=$t")
                    assertFalse(mid.scopeVisible)
                    assertTrue("Body $prevWall->$currWall t=$t must stay dry above 500 mL", mid.eye.y > fluid500M + 0.020f)
                    val clr = c.wallClearanceM(mid.eye, isEsophagus = false)
                    assertTrue(
                        "Body $prevWall->$currWall t=$t wall clearance ($clr m) >= intimate safe floor",
                        clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 2e-4f,
                    )
                    val delta = (mid.eye - lastEye).length()
                    assertTrue("Body $prevWall->$currWall t=$t eye step too large ($delta m)", delta < 0.012f)
                    lastEye = mid.eye
                }
            }
        }

        // 3. GastricRenderState overload forwards smooth transition & FOV breath parameters cleanly
        val state = GastricRenderState().apply {
            stationPos = 6.0f
            duodenumPreset = 2
            smoothDuodenumPreset = 1.35f
            transitionFovBoostDeg = 4.5f
        }
        val statePose = GastricCameraRig.evaluateLivePose(state, c)
        assertEquals(c.optics.fovDeg + 4.5f, statePose.fovYDeg, 1e-4f)
        val clampedFovState = GastricRenderState().apply {
            stationPos = 2.0f
            transitionFovBoostDeg = 25.0f // must clamp at +7.0 deg max
        }
        assertEquals(c.optics.fovDeg + 7.0f, GastricCameraRig.evaluateLivePose(clampedFovState, c).fovYDeg, 1e-4f)
    }

    @Test
    fun freeCameraForwardBackwardTravel_clampsRangeAndStaysWallSafe() {
        val c = GastricAnatomyContract.DEFAULT
        val offsets = listOf(-0.15f, -0.065f, -0.032f, 0.0f, 0.032f, 0.065f, 0.15f)

        // 1. Stomach & Duodenum stations (1..6) + look offsets stay strictly wall-safe across [-0.065, +0.065] m
        for (station in 1..6) {
            val presets = when (station) {
                GastricCameraRig.STATION_BODY -> listOf(0, 1, 2, 3, 4)
                GastricCameraRig.STATION_DUODENUM -> listOf(0, 1, 2)
                else -> listOf(0)
            }
            for (preset in presets) {
                val poseNegOver = GastricCameraRig.evaluateLivePose(
                    stationPos = station.toFloat(),
                    bodyWallPreset = preset,
                    duodenumPreset = preset.coerceIn(0, 2),
                    smoothDuodenumPreset = preset.coerceIn(0, 2).toFloat(),
                    freeCamForwardM = -0.15f,
                    contract = c,
                )
                val poseNegEdge = GastricCameraRig.evaluateLivePose(
                    stationPos = station.toFloat(),
                    bodyWallPreset = preset,
                    duodenumPreset = preset.coerceIn(0, 2),
                    smoothDuodenumPreset = preset.coerceIn(0, 2).toFloat(),
                    freeCamForwardM = -0.065f,
                    contract = c,
                )
                val posePosEdge = GastricCameraRig.evaluateLivePose(
                    stationPos = station.toFloat(),
                    bodyWallPreset = preset,
                    duodenumPreset = preset.coerceIn(0, 2),
                    smoothDuodenumPreset = preset.coerceIn(0, 2).toFloat(),
                    freeCamForwardM = 0.065f,
                    contract = c,
                )
                val posePosOver = GastricCameraRig.evaluateLivePose(
                    stationPos = station.toFloat(),
                    bodyWallPreset = preset,
                    duodenumPreset = preset.coerceIn(0, 2),
                    smoothDuodenumPreset = preset.coerceIn(0, 2).toFloat(),
                    freeCamForwardM = 0.15f,
                    contract = c,
                )
                assertTrue(
                    "Station $station/$preset must clamp freeCamForwardM <= -0.065 m identically",
                    (poseNegOver.eye - poseNegEdge.eye).length() < 1e-6f,
                )
                assertTrue(
                    "Station $station/$preset must clamp freeCamForwardM >= +0.065 m identically",
                    (posePosOver.eye - posePosEdge.eye).length() < 1e-6f,
                )

                for (stepM in offsets) {
                    for ((yaw, pitch) in listOf(0f to 0f, 0.35f to -0.25f, -0.35f to 0.25f)) {
                        val pose = GastricCameraRig.evaluateLivePose(
                            stationPos = station.toFloat(),
                            bodyWallPreset = preset,
                            duodenumPreset = preset.coerceIn(0, 2),
                            smoothDuodenumPreset = preset.coerceIn(0, 2).toFloat(),
                            lookYaw = yaw,
                            lookPitch = pitch,
                            freeCamForwardM = stepM,
                            contract = c,
                        )
                        assertOrthonormalPose(pose, "FreeCam st=$station/$preset fwd=$stepM yaw=$yaw pitch=$pitch")
                        assertFalse(pose.scopeVisible)
                        val clr = c.wallClearanceM(pose.eye, isEsophagus = false)
                        assertTrue(
                            "FreeCam st=$station/$preset fwd=$stepM yaw=$yaw pitch=$pitch clipped wall (clr=$clr m)",
                            clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 2e-4f && clr > c.optics.nearM * 2f,
                        )
                    }
                }
            }
        }

        // Verify actual travel inside spacious Fundus & Body cavities
        val bodyZero = GastricCameraRig.evaluateLivePose(stationPos = 2.0f, freeCamForwardM = 0.0f, contract = c)
        val bodyFwd = GastricCameraRig.evaluateLivePose(stationPos = 2.0f, freeCamForwardM = 0.040f, contract = c)
        val bodyBack = GastricCameraRig.evaluateLivePose(stationPos = 2.0f, freeCamForwardM = -0.040f, contract = c)
        assertTrue("Forward travel in Body must move camera >= 15 mm", (bodyFwd.eye - bodyZero.eye).length() >= 0.015f)
        assertTrue("Backward travel in Body must move camera >= 15 mm", (bodyBack.eye - bodyZero.eye).length() >= 0.015f)
        assertTrue("Forward and backward travel must move in opposite directions",
            (bodyFwd.eye - bodyZero.eye).dot(bodyBack.eye - bodyZero.eye) < 0f)

        // 2. Cardia / Esophagus free-camera travel strictly clamps [-0.065, +0.065] & radial/axial bounds
        val esoCenter = c.evaluateEsophagusCenter(0.16f)
        val esoAxis = c.cardiaJunction.esoAxisUnit
        val cardNegOver = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, freeCamForwardM = -0.15f, contract = c)
        val cardNegEdge = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, freeCamForwardM = -0.065f, contract = c)
        val cardPosEdge = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, freeCamForwardM = 0.065f, contract = c)
        val cardPosOver = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, freeCamForwardM = 0.15f, contract = c)
        assertTrue((cardNegOver.eye - cardNegEdge.eye).length() < 1e-6f)
        assertTrue((cardPosOver.eye - cardPosEdge.eye).length() < 1e-6f)
        for (stepM in offsets) {
            val pose = GastricCameraRig.evaluateLivePose(stationPos = 0.0f, freeCamForwardM = stepM, contract = c)
            val rel = pose.eye - esoCenter
            val axial = abs(rel.dot(esoAxis))
            val radial = (rel - esoAxis * rel.dot(esoAxis)).length()
            assertTrue("Cardia freeCam axial bound <= 45 mm (actual=$axial)", axial <= 0.0452f)
            assertTrue("Cardia freeCam radial bound <= 4.5 mm (actual=$radial)", radial <= 0.0046f)
            if (stepM >= 0.0f) {
                val bestClr = maxOf(c.wallClearanceM(pose.eye, isEsophagus = true), c.wallClearanceM(pose.eye, isEsophagus = false))
                assertTrue("Cardia forward step=$stepM must stay inside lumen (bestClr=$bestClr)", bestClr >= 0.0070f)
            }
        }
    }

    @Test
    fun deformationFrame_enforcesFundusAndPyloricBarrierInvariantsDualRhythmsMotionIntensityAndNoPylorusCollapse() {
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
            fluidVolumeMl = 85.0f
            fluidLevelY = Float.NaN
            stationPos = 1.0f // S1 Fundus Dome View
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
            fluidVolumeMl = 505.17f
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
        // Independent duodenal segmentation invariant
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

        // Exact v4 SI fluid level & ±2.5 deg slosh cap
        assertEquals(-0.07488f, frameA.fluidY_m, 1.5e-4f)
        assertEquals(-0.04050f, frameB.fluidY_m, 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (A=${frameA.sloshTiltRad})", abs(frameA.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Slosh tilt must be capped at ±2.5 deg (B=${frameB.sloshTiltRad})", abs(frameB.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f)
        assertTrue("Vertical slosh perturb must be <= 2 mm", abs(frameA.sloshVerticalPerturbM) <= GastricAnatomyContract.MAX_SLOSH_VERTICAL_M + 1e-5f)

        // Black J-turn endoscope shaft permanently disabled across all stations (including S1 Fundus!)
        assertEquals(0.0f, frameA.jTurnShaftVisibility, 1e-6f)
        assertEquals(0.0f, frameB.jTurnShaftVisibility, 1e-6f)
        assertFalse(GastricCameraRig.evaluateLivePose(stationPos = 6.0f).scopeVisible)
        assertFalse(GastricCameraRig.evaluateLivePose(stationPos = 1.0f).scopeVisible)

        // 3. motionIntensity scaling (0.0 .. 2.5) smoothly scales motility & preserves slosh clamp
        fun makeMotionState(intensity: Float) = GastricRenderState().apply {
            peristalsisWaveS = 0.425f
            peristalsisWaveStrength = 0.60f
            rugaeContraction = 0.55f
            rugaeAmplitude = 0.60f
            sloshTilt = 0.030f
            motionIntensity = intensity
        }
        val frameZero = makeMotionState(0.0f).buildDeformationFrame(c)
        val frameNorm = makeMotionState(1.0f).buildDeformationFrame(c)
        val frameHigh = makeMotionState(1.8f).buildDeformationFrame(c)
        val frameMax = makeMotionState(3.2f).buildDeformationFrame(c) // clamps to 2.5f

        assertEquals(0.0f, frameZero.uniforms.peristalsisParams[1], 1e-6f)
        assertEquals(0.0f, frameZero.uniforms.peristalsisParams[3], 1e-6f)
        assertEquals(0.0f, frameZero.shapeKeyWeight("SK_Peristalsis_PhaseC_MidAntrum"), 1e-6f)
        assertEquals(0.0f, frameZero.shapeKeyWeight("SK_Rugae_Compress_Pinch"), 1e-6f)

        assertEquals(1.0f, frameNorm.uniforms.peristalsisParams[3], 1e-5f)
        assertEquals(1.8f, frameHigh.uniforms.peristalsisParams[3], 1e-5f)
        assertEquals(2.5f, frameMax.uniforms.peristalsisParams[3], 1e-5f)
        assertTrue(
            "Higher motionIntensity must amplify peristaltic wave drive (${frameHigh.uniforms.peristalsisParams[1]} > ${frameNorm.uniforms.peristalsisParams[1]})",
            frameHigh.uniforms.peristalsisParams[1] > frameNorm.uniforms.peristalsisParams[1] + 0.30f,
        )
        assertTrue(
            "Higher motionIntensity must amplify SK_Peristalsis_PhaseC_MidAntrum",
            frameHigh.shapeKeyWeight("SK_Peristalsis_PhaseC_MidAntrum") > frameNorm.shapeKeyWeight("SK_Peristalsis_PhaseC_MidAntrum") + 0.20f,
        )
        assertTrue(
            "Slosh tilt remains capped at ±2.5 deg even at max motionIntensity",
            abs(frameMax.sloshTiltRad) <= GastricAnatomyContract.MAX_SLOSH_TILT_RAD + 1e-5f,
        )

        // 4. Zero Pylorus double bone+SK collapse: DEF_Pylorus_Ring >= 0.80f across full closure & peak distal wave
        var prevSkPyl = Float.POSITIVE_INFINITY
        var closedSkPyl = 0f
        var openSkPyl = 1f
        for (ap in listOf(0.0f, 0.25f, 0.50f, 0.75f, 1.0f)) {
            val pylState = GastricRenderState().apply {
                peristalsisWaveS = 0.490f
                peristalsisWaveStrength = 1.0f
                pylorusAperture = ap
                motionIntensity = 1.5f
            }
            val f = pylState.buildDeformationFrame(c)
            val ringScale = f.boneDrives.radialScaleForBone("DEF_Pylorus_Ring")
            val canalScale = f.boneDrives.radialScaleForBone("DEF_Pyloric_Canal")
            assertTrue("DEF_Pylorus_Ring must stay >= 0.80f at aperture=$ap (actual=$ringScale)", ringScale >= 0.80f)
            assertTrue("DEF_Pyloric_Canal must stay >= 0.90f at aperture=$ap (actual=$canalScale)", canalScale >= 0.90f)
            val skPyl = f.shapeKeyWeight("SK_Pylorus_Closed_Stellate")
            if (ap == 0.0f) closedSkPyl = skPyl
            if (ap == 1.0f) openSkPyl = skPyl
            assertTrue("SK_Pylorus_Closed_Stellate must decrease monotonically as aperture opens ($skPyl <= $prevSkPyl)", skPyl <= prevSkPyl + 1e-5f)
            prevSkPyl = skPyl
        }
        assertTrue("Closed pylorus SK weight expected > 0.95 (actual=$closedSkPyl)", closedSkPyl > 0.95f)
        assertEquals(0.0f, openSkPyl, 1e-6f)
    }

    @Test
    fun digestionEngine_runsInV4SiMetersEnforcesNonPeristalticFundusAndIndependentDuodenum() {
        val engine = GastricDigestionEngine()
        assertEquals(85.0f, GastricDigestionEngine.FASTING_FLUID_ML, 1e-4f)
        engine.triggerAction(GastricIngestAction.RESET_FASTING)
        val fasting = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false)
        assertEquals(85.0f, fasting.fluidVolumeMl, 1.5f)
        assertEquals(-0.07488f, fasting.fluidLevelY, 0.0015f)
        assertTrue("Peristaltic wave must never enter Fundus (s=${fasting.peristalsisWaveS})", fasting.peristalsisWaveS >= 0.130f)
        assertTrue("Peristaltic wave must never cross Pyloric barrier (s=${fasting.peristalsisWaveS})", fasting.peristalsisWaveS <= 0.514f)
        assertTrue(
            "Duodenal segmentation must run independently at ~11.5 cpm (${fasting.duodenalSegmentationCpm})",
            fasting.duodenalSegmentationCpm in 10.5f..12.2f,
        )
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
    fun digestionEngine_audioEmaFastAttackSlowReleaseSilentBaselineAndOrganicAntralLinkedPylorus() {
        val c = GastricAnatomyContract.DEFAULT
        val engine = GastricDigestionEngine(contract = c)
        engine.triggerAction(GastricIngestAction.RESET_FASTING)

        // 1. Gentle silent baseline (40 steps = 2.0 s of silence)
        var silentSnap = engine.snapshot()
        for (i in 0 until 40) {
            silentSnap = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false, stationIndex = 2)
        }
        val silentEnv = silentSnap.audioEnvelope
        assertTrue("Silent audioEnvelope must remain gentle in 0.02..0.14 (actual=$silentEnv)", silentEnv in 0.02f..0.14f)
        assertEquals(0, silentSnap.audioSyncPercent)
        assertTrue("Silent audioBeatPulse must be near zero (${silentSnap.audioBeatPulse})", silentSnap.audioBeatPulse < 0.05f)
        assertTrue("Silent rugaeUndulation must remain gentle (${silentSnap.rugaeUndulation})", silentSnap.rugaeUndulation < 0.30f)
        assertTrue("Silent rugaeContraction must remain gentle (${silentSnap.rugaeContraction})", silentSnap.rugaeContraction < 0.25f)

        // 2. Audio EMA fast-attack / slow-release asymmetry over equal 0.40 s windows
        val loudStep = AudioBandEnergies(
            lowBass = 0.92f,
            midPeristalsis = 0.65f,
            highBubble = 0.40f,
            overallEnergy = 0.88f,
            stereoTilt = 0.10f,
            spectralCentroid = 0.45f,
        )
        var attackSnap = silentSnap
        for (i in 0 until 8) { // 0.40 s attack window
            attackSnap = engine.step(0.05f, loudStep, isAudioPlaying = true, stationIndex = 2)
        }
        val envAfterAttack04 = attackSnap.audioEnvelope
        var peakSnap = attackSnap
        for (i in 0 until 30) { // settle near loud steady-state peak
            peakSnap = engine.step(0.05f, loudStep, isAudioPlaying = true, stationIndex = 2)
        }
        val peakEnv = peakSnap.audioEnvelope
        assertTrue("Loud steady audioEnvelope should rise > 0.75 (actual=$peakEnv)", peakEnv > 0.75f)
        assertTrue("Audio sync percent should engage strongly (${peakSnap.audioSyncPercent})", peakSnap.audioSyncPercent >= 60)

        var release04Snap = peakSnap
        for (i in 0 until 8) { // identical 0.40 s release window
            release04Snap = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false, stationIndex = 2)
        }
        val envAfterRelease04 = release04Snap.audioEnvelope
        val riseFrac = (envAfterAttack04 - silentEnv) / (peakEnv - silentEnv).coerceAtLeast(1e-4f)
        val decayFrac = (peakEnv - envAfterRelease04) / (peakEnv - silentEnv).coerceAtLeast(1e-4f)
        assertTrue(
            "Fast-attack EMA must rise noticeably faster than slow-release decays (riseFrac=$riseFrac, decayFrac=$decayFrac)",
            riseFrac > decayFrac * 2.5f && riseFrac > 0.25f,
        )
        assertTrue(
            "Slow-release EMA must hold smoothly above 0.65 after 0.40 s without abrupt drop (actual=$envAfterRelease04)",
            envAfterRelease04 > 0.65f,
        )

        var settledReleaseSnap = release04Snap
        for (i in 0 until 55) { // 2.75 s total tail decay
            settledReleaseSnap = engine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false, stationIndex = 2)
        }
        assertTrue(
            "Slow-release EMA must eventually settle gently back toward baseline (< 0.22, actual=${settledReleaseSnap.audioEnvelope})",
            settledReleaseSnap.audioEnvelope < 0.22f,
        )

        // 3. High-frequency spectral flicker rejection (no twitching from highBubble spikes alone)
        val jitterEngine = GastricDigestionEngine(contract = c)
        var prevJitEnv = jitterEngine.step(0.05f, AudioBandEnergies(0.45f, 0.35f, 0.0f, 0.40f, 0f, 0.5f), true).audioEnvelope
        for (i in 0 until 15) {
            prevJitEnv = jitterEngine.step(0.05f, AudioBandEnergies(0.45f, 0.35f, 0.5f, 0.40f, 0f, 0.5f), true).audioEnvelope
        }
        var maxEnvJitter = 0f
        for (i in 0 until 20) {
            val highSpike = if (i % 2 == 0) 1.0f else 0.0f
            val env = jitterEngine.step(0.05f, AudioBandEnergies(0.45f, 0.35f, highSpike, 0.40f, 0f, 0.5f), true).audioEnvelope
            maxEnvJitter = maxOf(maxEnvJitter, abs(env - prevJitEnv))
            prevJitEnv = env
        }
        assertTrue("High-frequency spikes must not cause audioEnvelope jitter (maxDelta=$maxEnvJitter)", maxEnvJitter < 0.04f)

        // 4. Organic antral-wave-linked pylorus rhythm & zero double bone+SK collapse across full 11 s cycle
        val pylEngine = GastricDigestionEngine(contract = c)
        pylEngine.triggerAction(GastricIngestAction.RESET_FASTING)
        val renderState = GastricRenderState()
        var minAp = 1.0f
        var maxAp = 0.0f
        var minNearPylorus = 1.0f
        var maxApStep = 0.0f
        var prevAp = pylEngine.snapshot(5).pylorusAperture

        for (i in 0 until 220) {
            val snap = pylEngine.step(0.05f, AudioBandEnergies.Silent, isAudioPlaying = false, stationIndex = 5)
            val ap = snap.pylorusAperture
            minAp = minOf(minAp, ap)
            maxAp = maxOf(maxAp, ap)
            maxApStep = maxOf(maxApStep, abs(ap - prevAp))
            if (snap.peristalsisWaveS >= c.effectivePylorusEntryS - 0.04f) {
                minNearPylorus = minOf(minNearPylorus, ap)
            }
            prevAp = ap

            renderState.timeSec = snap.timeSec
            renderState.peristalsisWaveS = snap.peristalsisWaveS
            renderState.peristalsisWaveStrength = snap.peristalsisWaveStrength
            renderState.pylorusAperture = ap
            renderState.rugaeContraction = snap.rugaeContraction
            renderState.fluidVolumeMl = snap.fluidVolumeMl
            val defFrame = renderState.buildDeformationFrame(c, reuseBuffers = true)
            val pylRingScale = defFrame.boneDrives.radialScaleForBone("DEF_Pylorus_Ring")
            assertTrue(
                "Step $i DEF_Pylorus_Ring must remain >= 0.80f to avoid double bone+SK collapse (actual=$pylRingScale)",
                pylRingScale >= 0.80f,
            )
            assertEquals("J-turn shaft visibility must remain 0f", 0.0f, defFrame.jTurnShaftVisibility, 1e-6f)
        }

        assertTrue("Pylorus must oscillate organically across cycle (span=${maxAp - minAp})", (maxAp - minAp) >= 0.25f)
        assertTrue("Pylorus motion must be smoothly damped (maxStep=$maxApStep)", maxApStep < 0.12f)
        assertTrue(
            "Pylorus must contract deeper when distal antral wave arrives (minNear=$minNearPylorus vs max=$maxAp)",
            minNearPylorus < maxAp - 0.20f,
        )
    }

    @Test
    fun bundledRuntimeAssetsAndSplineJson_parseAndMatchDefaultContractOneToOne() {
        val assetsRoot = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
            ?: error("Unable to locate app/src/main/assets from cwd=${File(".").absolutePath}")

        // 1. Parse the REAL Blender SM_Stomach_Centerline_Spline.json from disk and verify structural integrity;
        //    when the v4 asset JSON is present (post-merge), enforce strict 1:1 field-by-field parity with DEFAULT!
        val splineFile = File(assetsRoot, "anatomy/SM_Stomach_Centerline_Spline.json")
        assertTrue("Missing bundled spline JSON: ${splineFile.absolutePath}", splineFile.isFile && splineFile.length() > 1024L)
        val parsed = GastricAnatomyContract.parseJson(splineFile.readText(Charsets.UTF_8))
        val def = GastricAnatomyContract.DEFAULT
        val diskIsV4 = abs(parsed.landmarks.fastingFluidY - def.landmarks.fastingFluidY) < 5e-4f

        assertEquals(def.schemaVersion, parsed.schemaVersion)
        assertEquals(def.units, parsed.units)
        assertEquals(def.coordinateSystem, parsed.coordinateSystem)
        assertEquals(def.gravityVector, parsed.gravityVector)
        assertEquals(def.optics, parsed.optics)

        // Structural counts & metadata always hold across v3/v4
        assertEquals(26, parsed.spineKnots.size)
        assertEquals(7, parsed.cardiaJunction.esoKnots.size)
        assertEquals(192, parsed.sampledNodes.size)
        assertEquals(29, parsed.fluidVolumeLut.size)
        assertEquals(16, parsed.cameraStations.size)
        assertEquals(def.jTurnShaftControlPoints.size, parsed.jTurnShaftControlPoints.size)
        assertEquals(36, parsed.boneNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_BONE_NAMES, parsed.boneNames)
        assertEquals(13, parsed.shapeKeyNames.size)
        assertEquals(GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES, parsed.shapeKeyNames)
        assertEquals(85.0f, parsed.landmarks.fastingVolumeMl, 1e-4f)
        assertTrue("Duodenum min wall Y must stay strictly dry (> 0)", parsed.effectiveDuodenumMinWallY > 0.0f)
        for (i in 1 until parsed.fluidVolumeLut.size) {
            assertTrue("fluidVolumeLut volumeMl must increase at $i", parsed.fluidVolumeLut[i].volumeMl > parsed.fluidVolumeLut[i - 1].volumeMl)
            assertTrue("fluidVolumeLut yFluidM must increase at $i", parsed.fluidVolumeLut[i].yFluidM >= parsed.fluidVolumeLut[i - 1].yFluidM)
        }

        if (diskIsV4) {
            // 26 spineKnots 1:1
            for (i in def.spineKnots.indices) {
                val a = def.spineKnots[i]
                val b = parsed.spineKnots[i]
                assertEquals("spineKnots[$i].s", a.s, b.s, 1e-5f)
                assertFloatListEquals("spineKnots[$i].pos", a.pos, b.pos, 1e-5f)
                assertEquals("spineKnots[$i].rG", a.rG, b.rG, 1e-5f)
                assertEquals("spineKnots[$i].rL", a.rL, b.rL, 1e-5f)
                assertEquals("spineKnots[$i].rAnt", a.rAnt, b.rAnt, 1e-5f)
                assertEquals("spineKnots[$i].rPost", a.rPost, b.rPost, 1e-5f)
            }

            // cardiaJunction + 7 esoKnots 1:1
            assertEquals(def.cardiaJunction.sCardia, parsed.cardiaJunction.sCardia, 1e-5f)
            assertEquals(def.cardiaJunction.thetaRad, parsed.cardiaJunction.thetaRad, 1e-5f)
            assertFloatListEquals("cardiaJunction.collarCenter", def.cardiaJunction.collarCenter, parsed.cardiaJunction.collarCenter, 1e-5f)
            assertFloatListEquals("cardiaJunction.esoAxis", def.cardiaJunction.esoAxis, parsed.cardiaJunction.esoAxis, 1e-4f)
            assertEquals(def.cardiaJunction.esoLengthM, parsed.cardiaJunction.esoLengthM, 1e-5f)
            assertEquals(def.cardiaJunction.esoRadiusM, parsed.cardiaJunction.esoRadiusM, 1e-5f)
            assertEquals(def.cardiaJunction.collarRestRadiusM, parsed.cardiaJunction.collarRestRadiusM, 1e-5f)
            assertEquals(def.cardiaJunction.zLineU, parsed.cardiaJunction.zLineU, 1e-5f)
            assertEquals(def.cardiaJunction.hiatusU, parsed.cardiaJunction.hiatusU, 1e-5f)
            assertEquals(def.cardiaJunction.angleOfHisDeg, parsed.cardiaJunction.angleOfHisDeg, 1e-3f)
            for (i in def.cardiaJunction.esoKnots.indices) {
                val a = def.cardiaJunction.esoKnots[i]
                val b = parsed.cardiaJunction.esoKnots[i]
                assertEquals("esoKnots[$i].u", a.u, b.u, 1e-5f)
                assertFloatListEquals("esoKnots[$i].pos", a.pos, b.pos, 1e-5f)
                assertEquals("esoKnots[$i].radiusM", a.radiusM, b.radiusM, 1e-5f)
            }

            // All 192 sampledNodes 1:1 (non-uniform Hermite + PCHIP + zoneId)
            for (i in def.sampledNodes.indices) {
                val a = def.sampledNodes[i]
                val b = parsed.sampledNodes[i]
                assertEquals("sampledNodes[$i].s", a.s, b.s, 1e-5f)
                assertFloatListEquals("sampledNodes[$i].pos", a.pos, b.pos, 5e-5f)
                assertFloatListEquals("sampledNodes[$i].tangent", a.tangent, b.tangent, 1e-4f)
                assertFloatListEquals("sampledNodes[$i].greaterDir", a.greaterDir, b.greaterDir, 1e-4f)
                assertFloatListEquals("sampledNodes[$i].anteriorDir", a.anteriorDir, b.anteriorDir, 1e-4f)
                assertEquals("sampledNodes[$i].rG", a.rG, b.rG, 5e-5f)
                assertEquals("sampledNodes[$i].rL", a.rL, b.rL, 5e-5f)
                assertEquals("sampledNodes[$i].rAnt", a.rAnt, b.rAnt, 5e-5f)
                assertEquals("sampledNodes[$i].rPost", a.rPost, b.rPost, 5e-5f)
                assertEquals("sampledNodes[$i].zoneId", a.zoneId, b.zoneId)
            }

            // Landmarks 1:1
            assertEquals(def.landmarks.fundusPoleS, parsed.landmarks.fundusPoleS, 1e-5f)
            assertEquals(def.effectiveFundusDomeClosureS, parsed.effectiveFundusDomeClosureS, 1e-5f)
            assertEquals(def.effectivePeristalsisStartS, parsed.effectivePeristalsisStartS, 1e-5f)
            assertEquals(def.landmarks.cardiaS, parsed.landmarks.cardiaS, 1e-5f)
            assertEquals(def.landmarks.angulusS, parsed.landmarks.angulusS, 1e-5f)
            assertEquals(def.effectivePylorusEntryS, parsed.effectivePylorusEntryS, 1e-5f)
            assertEquals(def.effectivePylorusQuiescentStartS, parsed.effectivePylorusQuiescentStartS, 1e-5f)
            assertEquals(def.landmarks.pylorusS, parsed.landmarks.pylorusS, 1e-5f)
            assertEquals(def.effectiveGdBorderS, parsed.effectiveGdBorderS, 1e-5f)
            assertEquals(def.effectivePylorusExitS, parsed.effectivePylorusExitS, 1e-5f)
            assertEquals(def.effectiveFornixS, parsed.effectiveFornixS, 1e-5f)
            assertEquals(def.effectiveSuperiorFlexureS, parsed.effectiveSuperiorFlexureS, 1e-5f)
            assertEquals(def.effectiveMinorPapillaS, parsed.effectiveMinorPapillaS, 1e-5f)
            assertEquals(def.effectiveMajorPapillaS, parsed.effectiveMajorPapillaS, 1e-5f)
            assertEquals(def.effectiveInferiorFlexureS, parsed.effectiveInferiorFlexureS, 1e-5f)
            assertEquals(def.effectiveD3MidS, parsed.effectiveD3MidS, 1e-5f)
            assertEquals(def.landmarks.duodenumEndS, parsed.landmarks.duodenumEndS, 1e-5f)
            assertEquals(def.landmarks.fundusFloorY, parsed.landmarks.fundusFloorY, 1e-5f)
            assertEquals(def.landmarks.fastingFluidY, parsed.landmarks.fastingFluidY, 1e-5f)
            assertEquals(def.effectiveDuodenumMinWallY, parsed.effectiveDuodenumMinWallY, 1e-5f)
            assertFloatListEquals("landmarks.angulusCrestPos", def.landmarks.angulusCrestPos, parsed.landmarks.angulusCrestPos, 1e-5f)
            assertFloatListEquals("landmarks.pylorusCenterPos", def.landmarks.pylorusCenterPos, parsed.landmarks.pylorusCenterPos, 1e-5f)
            assertFloatListEquals(
                "landmarks.majorPapillaPos",
                requireNotNull(def.landmarks.majorPapillaPos),
                requireNotNull(parsed.landmarks.majorPapillaPos),
                1e-5f,
            )
            assertFloatListEquals(
                "landmarks.minorPapillaPos",
                requireNotNull(def.landmarks.minorPapillaPos),
                requireNotNull(parsed.landmarks.minorPapillaPos),
                1e-5f,
            )

            // 29-point fluidVolumeLut 1:1 + calibrated v4 85 mL fasting level
            for (i in def.fluidVolumeLut.indices) {
                assertEquals("fluidLut[$i].volumeMl", def.fluidVolumeLut[i].volumeMl, parsed.fluidVolumeLut[i].volumeMl, 1e-3f)
                assertEquals("fluidLut[$i].yFluidM", def.fluidVolumeLut[i].yFluidM, parsed.fluidVolumeLut[i].yFluidM, 1e-5f)
            }
            assertEquals(-0.07488f, parsed.fluidYForVolumeMl(85.0f), 1.5e-4f)

            // 16 cameraStations 1:1
            for (i in def.cameraStations.indices) {
                val a = def.cameraStations[i]
                val b = parsed.cameraStations[i]
                assertEquals("cameraStations[$i].id", a.id, b.id)
                assertEquals("cameraStations[$i].modeCode", a.modeCode, b.modeCode)
                assertEquals("cameraStations[$i].bodyWallPreset", a.bodyWallPreset, b.bodyWallPreset)
                assertEquals("cameraStations[$i].retroflex", a.retroflex, b.retroflex)
                assertFloatListEquals("cameraStations[${a.id}].eye", a.eye, b.eye, 1e-5f)
                assertFloatListEquals("cameraStations[${a.id}].target", a.target, b.target, 1e-5f)
                assertFloatListEquals("cameraStations[${a.id}].up", a.up, b.up, 1e-4f)
            }

            // J-turn anchors 1:1
            for (i in def.jTurnShaftControlPoints.indices) {
                assertFloatListEquals("jTurnShaft[$i]", def.jTurnShaftControlPoints[i], parsed.jTurnShaftControlPoints[i], 1e-5f)
            }
        }

        // Verify every UI mode + Body & Duodenum sub-presets resolve cleanly on the bundled JSON contract
        val bundledFluid500M = parsed.fluidYForVolumeMl(500.0f)
        for (mode in EndoscopyVisualizerMode.entries) {
            val presets = when (mode) {
                EndoscopyVisualizerMode.BODY -> (0..4).toList()
                EndoscopyVisualizerMode.DUODENUM -> (0..2).toList()
                else -> listOf(-1)
            }
            for (preset in presets) {
                val pose = GastricCameraRig.evaluateStationPose(mode.stationIndex, 0.50f, if (preset >= 0) preset else 0, parsed)
                assertTrue("Bundled station ${mode.code}/$preset must stay dry (Y=${pose.eye.y})", pose.eye.y > bundledFluid500M + 0.020f)
                val clr = parsed.wallClearanceM(pose.eye, isEsophagus = (mode == EndoscopyVisualizerMode.CARDIA))
                assertTrue(
                    "Bundled station ${mode.code}/$preset clearance ($clr m) >= intimate floor (${GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M} m)",
                    clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 2e-4f && clr > parsed.optics.nearM * 2f,
                )
                assertFalse(pose.scopeVisible)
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
        if (diskIsV4) {
            val mucusStrandsFile = File(assetsRoot, "models/SM_Mucus_Strands.glb")
            assertTrue("Missing or empty v4 GLB: ${mucusStrandsFile.absolutePath}", mucusStrandsFile.isFile && mucusStrandsFile.length() > 512L)
            val header = mucusStrandsFile.inputStream().use { s -> ByteArray(4).also { s.read(it) } }
            assertEquals("Invalid glTF magic in SM_Mucus_Strands.glb", "glTF", String(header, Charsets.US_ASCII))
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

    @Test
    fun v4UnrestrainedMotility_multiWaveRelayDramaticSqueezeAccordionDuodenumLivingMotionAndIntimateCamera() {
        val c = GastricAnatomyContract.DEFAULT

        // 1. Multi-wave peristalsis relay, asymmetric breathing, double-peak HR, and terminal antral systole in engine
        val engine = GastricDigestionEngine(contract = c)
        engine.triggerAction(GastricIngestAction.EAT_MEAL)
        var minBreath = 1f
        var maxBreath = -1f
        var minHr = 1f
        var maxHr = -1f
        var peakSystole = 0f
        var sawMultiWaveSeparation = false
        var minBodyScale = 1f
        var minAntrumScale = 1f
        var minDuodScale = 1f
        var maxDuodScale = 1f
        var maxSkDuod = 0f
        var maxCombinedBodySqueeze = 0f
        var maxCombinedAntrumSqueeze = 0f
        var maxCombinedDuodSqueeze = 0f
        var minDuodEffRadiusMm = Float.POSITIVE_INFINITY
        val rs = GastricRenderState().apply { motionIntensity = 1.40f }

        for (step in 0 until 200) {
            val snap = engine.step(0.05f, AudioBandEnergies(0.55f, 0.60f, 0.35f, 0.52f, 0.45f, 0.1f), isAudioPlaying = true, stationIndex = 4)
            minBreath = minOf(minBreath, snap.breathPhaseWave)
            maxBreath = maxOf(maxBreath, snap.breathPhaseWave)
            minHr = minOf(minHr, engine.hrPulseWave)
            maxHr = maxOf(maxHr, engine.hrPulseWave)
            peakSystole = maxOf(peakSystole, snap.antralSystole)

            assertTrue("secondaryWaveS must stay downstream of Fundus (${snap.secondaryWaveS})", snap.secondaryWaveS >= 0.130f)
            assertTrue("secondaryWaveS must stay upstream of Pyloric barrier (${snap.secondaryWaveS})", snap.secondaryWaveS <= c.effectivePylorusEntryS + 1e-4f)
            if (abs(snap.peristalsisWaveS - snap.secondaryWaveS) > 0.12f) {
                sawMultiWaveSeparation = true
            }

            rs.timeSec = snap.timeSec
            rs.peristalsisWaveS = snap.peristalsisWaveS
            rs.secondaryWaveS = snap.secondaryWaveS
            rs.peristalsisWaveStrength = snap.peristalsisWaveStrength
            rs.breathPhaseWave = snap.breathPhaseWave
            rs.antralSystole = snap.antralSystole
            rs.duodSurge = snap.duodSurge
            rs.duodenalSegmentationPhase = snap.duodenalSegmentationPhase
            rs.pylorusAperture = snap.pylorusAperture
            rs.hrPulseWave = engine.hrPulseWave
            rs.fluidEmptyingFlow = snap.fluidEmptyingFlow

            val frame = rs.buildDeformationFrame(c, reuseBuffers = true)
            assertEquals(4, frame.uniforms.livingMotion.size)
            assertTrue("livingMotion[0] breath in [-1,1]", frame.uniforms.livingMotion[0] in -1f..1f)
            assertTrue("livingMotion[1] secondaryWaveS in Body..Antrum", frame.uniforms.livingMotion[1] in 0.12f..c.effectivePylorusEntryS + 1e-4f)
            assertTrue("livingMotion[2] antralSystole in [0,1]", frame.uniforms.livingMotion[2] in 0f..1f)
            assertTrue("livingMotion[3] duodSurge in [0,1]", frame.uniforms.livingMotion[3] in 0f..1f)

            val bodyBone = minOf(
                frame.boneDrives.radialScaleForBone("DEF_GC_Body_02"),
                frame.boneDrives.radialScaleForBone("DEF_GC_Body_03"),
                frame.boneDrives.radialScaleForBone("DEF_GC_Body_04"),
            )
            val antrumBone = minOf(
                frame.boneDrives.radialScaleForBone("DEF_Ring_Antrum_01_GC"),
                frame.boneDrives.radialScaleForBone("DEF_Ring_Antrum_02_GC"),
                frame.boneDrives.radialScaleForBone("DEF_Ring_Antrum_03_GC"),
            )
            val duodSupBone = frame.boneDrives.radialScaleForBone("DEF_Duod_SupFlex")
            val duodD2Bone = frame.boneDrives.radialScaleForBone("DEF_Duod_D2")
            val duodD3Bone = frame.boneDrives.radialScaleForBone("DEF_Duod_D3")
            val skDuod = frame.shapeKeyWeight("SK_Duodenum_Segmentation")
            val skBody = maxOf(
                frame.shapeKeyWeight("SK_Peristalsis_PhaseA_UpperBody"),
                frame.shapeKeyWeight("SK_Peristalsis_PhaseB_LowerBody"),
            )
            val skAntC = frame.shapeKeyWeight("SK_Peristalsis_PhaseC_MidAntrum")
            val skAntD = frame.shapeKeyWeight("SK_Peristalsis_PhaseD_PrePyloric")

            // Coordinated non-collapse Tier-1 bone & Tier-2 morph floors (prevents Tier-1+2+3 double-collapse!)
            assertTrue("DEF_GC_Body_* must stay >= 0.64f (actual=$bodyBone)", bodyBone >= 0.64f - 1e-5f)
            assertTrue("DEF_Ring_Antrum_*_GC must stay >= 0.52f (actual=$antrumBone)", antrumBone >= 0.52f - 1e-5f)
            assertTrue("DEF_Duod_* must stay in 0.76..1.24 (D2=$duodD2Bone, D3=$duodD3Bone)", duodD2Bone in 0.76f..1.24f && duodD3Bone in 0.76f..1.24f)
            assertTrue("SK_Duodenum_Segmentation must stay <= 0.50f (actual=$skDuod)", skDuod <= 0.50f + 1e-5f)
            if (skAntC > 0.05f && skAntD > 0.05f) {
                assertTrue("Distal Antrum PhaseC+PhaseD anti-overlap sum <= 0.48f (${skAntC + skAntD})", skAntC + skAntD <= 0.48f + 1e-4f)
            }

            minBodyScale = minOf(minBodyScale, bodyBone)
            minAntrumScale = minOf(minAntrumScale, antrumBone)
            minDuodScale = minOf(minDuodScale, duodD2Bone, duodD3Bone)
            maxDuodScale = maxOf(maxDuodScale, duodD2Bone, duodD3Bone)
            maxSkDuod = maxOf(maxSkDuod, skDuod)

            // Combined 3-tier effective radial squeeze vs v4 SM_Stomach_Lumen_Runtime.glb morph amplitudes
            val effBodyR = (50.0f - skBody * 18.1f) * bodyBone - 4.5f
            val effAntrumR = (35.6f - maxOf(skAntC * 18.4f, skAntD * 14.6f)) * antrumBone - 5.5f
            val effDuodR = (14.8f - skDuod * 9.8f) * duodSupBone - 2.6f
            maxCombinedBodySqueeze = maxOf(maxCombinedBodySqueeze, 1f - effBodyR / 50.0f)
            maxCombinedAntrumSqueeze = maxOf(maxCombinedAntrumSqueeze, 1f - effAntrumR / 35.6f)
            maxCombinedDuodSqueeze = maxOf(maxCombinedDuodSqueeze, 1f - effDuodR / 14.8f)
            minDuodEffRadiusMm = minOf(minDuodEffRadiusMm, effDuodR)
        }

        assertTrue("Multi-wave relay must keep primary & secondary waves visibly separated", sawMultiWaveSeparation)
        assertTrue("Asymmetric breathing must span full heave range ($minBreath..$maxBreath)", minBreath < -0.75f && maxBreath > 0.85f)
        assertTrue("Cardiac double-peak impulse must span systolic peak & diastole ($minHr..$maxHr)", minHr < -0.25f && maxHr > 0.80f)
        assertTrue("Terminal antral systole must surge strongly ($peakSystole)", peakSystole > 0.70f)
        assertTrue("Combined 3-tier Body peristalsis must squeeze >= 35% (actual=${maxCombinedBodySqueeze * 100}%)", maxCombinedBodySqueeze >= 0.35f)
        assertTrue("Combined 3-tier Antral constriction ring must squeeze >= 55% (actual=${maxCombinedAntrumSqueeze * 100}%)", maxCombinedAntrumSqueeze >= 0.55f)
        assertTrue(
            "Combined 3-tier Duodenal accordion must squeeze >= 45% & expand pouch >= +18% (sq=${maxCombinedDuodSqueeze * 100}%, bone=$minDuodScale..$maxDuodScale, sk=$maxSkDuod)",
            maxCombinedDuodSqueeze >= 0.45f && minDuodScale <= 0.84f && maxDuodScale >= 1.18f && maxSkDuod >= 0.30f,
        )
        assertTrue(
            "Duodenum S6b effective lumen radius must stay strictly > r_off(1.25mm)+carry(2mm)+nearM(2mm) = 5.25mm (actual=${minDuodEffRadiusMm}mm)",
            minDuodEffRadiusMm >= 5.25f,
        )

        // Extreme 250% slider must also stay strictly inside non-collapse Tier-1/Tier-2 bounds!
        val extremeState = GastricRenderState().apply {
            motionIntensity = 2.5f
            peristalsisWaveS = 0.455f
            peristalsisWaveStrength = 1.0f
            antralSystole = 1.0f
            duodSurge = 1.0f
            fluidEmptyingFlow = 1.0f
            duodenalSegmentationPhase = 1.57f
        }
        val extFrame = extremeState.buildDeformationFrame(c)
        assertTrue("250% DEF_Duod_D2 >= 0.76f", extFrame.boneDrives.radialScaleForBone("DEF_Duod_D2") >= 0.76f - 1e-5f)
        assertTrue("250% SK_Duodenum_Segmentation <= 0.50f", extFrame.shapeKeyWeight("SK_Duodenum_Segmentation") <= 0.50f + 1e-5f)
        assertTrue("250% DEF_Ring_Antrum_02_GC >= 0.52f", extFrame.boneDrives.radialScaleForBone("DEF_Ring_Antrum_02_GC") >= 0.52f - 1e-5f)

        // 2. Organ-carried camera intimacy stays strictly wall-safe (> 2x nearM) even at 250% extreme carry & max free travel!
        //    And in narrow Duodenum (st=6), lateral organ-carry is strictly capped <= 2.2 mm!
        val duodBaseEye = GastricCameraRig.evaluateLivePose(stationPos = 6.0f, contract = c).eye
        val duodCarryEye = GastricCameraRig.evaluateLivePose(
            stationPos = 6.0f,
            shakeX = 0.095f,
            shakeY = -0.095f,
            breathHeaveM = 0.0035f,
            contract = c,
        ).eye
        val duodCarryDispM = (duodCarryEye - duodBaseEye).length()
        assertTrue(
            "Narrow Duodenum organ-carry must stay compact (<= 3.2 mm 3D, lateral <= 2.0 mm; actual=$duodCarryDispM m)",
            duodCarryDispM <= 0.0032f,
        )

        for (st in 1..6) {
            for (fwd in listOf(-0.065f, 0f, 0.065f)) {
                val pose = GastricCameraRig.evaluateLivePose(
                    stationPos = st.toFloat(),
                    shakeX = 0.095f,
                    shakeY = -0.095f,
                    rollRad = 0.085f,
                    breathHeaveM = 0.0035f,
                    organPitchRad = 0.08f,
                    organYawRad = -0.07f,
                    organFovDeltaDeg = -4.5f,
                    freeCamForwardM = fwd,
                    contract = c,
                )
                assertOrthonormalPose(pose, "IntimateCarry st=$st fwd=$fwd")
                assertTrue("Dynamic FOV squeeze must tighten below nominal (${pose.fovYDeg})", pose.fovYDeg < c.optics.fovDeg)
                val clr = c.wallClearanceM(pose.eye, isEsophagus = false)
                assertTrue(
                    "Extreme organ-carried camera at st=$st fwd=$fwd must NEVER clip near plane (clr=$clr m, nearM=${c.optics.nearM} m)",
                    clr >= GastricAnatomyContract.MIN_CAMERA_WALL_CLEARANCE_M - 3e-4f && clr > c.optics.nearM * 2f,
                )
            }
        }
    }

    private fun assertOrthonormalPose(pose: GastricCameraRig.CameraPose, label: String) {
        assertEquals("$label forward unit", 1.0f, pose.forward.length(), 1e-3f)
        assertEquals("$label right unit", 1.0f, pose.right.length(), 1e-3f)
        assertEquals("$label up unit", 1.0f, pose.up.length(), 1e-3f)
        assertEquals("$label fwd⊥right", 0.0f, pose.forward.dot(pose.right), 1e-3f)
        assertEquals("$label fwd⊥up", 0.0f, pose.forward.dot(pose.up), 1e-3f)
    }

    private fun assertFloatListEquals(label: String, expected: List<Float>, actual: List<Float>, delta: Float) {
        assertEquals("$label size", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("$label[$i]", expected[i], actual[i], delta)
        }
    }
}
