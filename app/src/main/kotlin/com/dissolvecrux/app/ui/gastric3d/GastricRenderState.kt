package com.dissolvecrux.app.ui.gastric3d

import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure-JVM skeletal drive signals for all 36 `DEF_*` bones in `ARM_Stomach_Master` (Stage 4 v2).
 *
 * Hard physiological invariants:
 * - `DEF_Fundus_Base` and `DEF_Fundus_Dome` are driven EXCLUSIVELY by vagovagal receptive relaxation
 *   (`fundusRelaxScale`) and gentle respiratory sway (`fundusBreathPitchRad`) — NEVER by peristalsis.
 * - `DEF_Duod_*` are driven EXCLUSIVELY by independent `11.5 cpm` duodenal segmentation & tone —
 *   NEVER by the `3.0 cpm` gastric slow wave across the Pyloric quiescent barrier.
 */
data class GastricBoneDriveSignals(
    val esophSwallowPinch: Float,
    val esophHiatusPinch: Float = 0.0f,
    val esophThoracicPinch: Float = 0.0f,
    val cardiaCollarScale: Float,
    val fundusRelaxScale: Float,
    val fundusBreathPitchRad: Float,
    val fundusPeristalsisDrive: Float = 0.0f,
    val bodyGcConstrict: FloatArray,
    val bodyAntPostConstrict: Float,
    val angulusFlexRad: Float,
    val antrumRingGcConstrict: FloatArray,
    val antrumRingLcConstrict: FloatArray,
    val pylorusRingScale: Float,
    val pyloricCanalScale: Float = 1.0f,
    val duodenumTone: Float,
    val duodenumSegmentScales: FloatArray = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f, 1f),
    /** Compound whole-organ diaphragmatic breathing vertical heave in SI meters (strictly capped). */
    val organBreathHeaveY_m: Float = 0.0f,
    /** Authentic double-peak cardiac/aortic micro-pulse pitch in radians. */
    val hrPulsePitchRad: Float = 0.0f,
) {
    /** Returns the deterministic radial scale multiplier for any canonical `DEF_*` bone name (all 36 v2 bones). */
    fun radialScaleForBone(boneName: String): Float = when (boneName) {
        "DEF_Esoph_01" -> (1f - esophSwallowPinch * 0.28f).coerceIn(0.62f, 1.15f)
        "DEF_Esoph_Hiatus" -> (1f - esophHiatusPinch * 0.20f).coerceIn(0.74f, 1.12f)
        "DEF_Esoph_Thoracic" -> (1f - esophThoracicPinch * 0.24f).coerceIn(0.70f, 1.12f)
        "DEF_Cardia" -> cardiaCollarScale
        "DEF_Fundus_Base" -> fundusRelaxScale
        "DEF_Fundus_Dome" -> 1f + (fundusRelaxScale - 1f) * 1.14f
        // Coordinated visceral Body constrictions (Tier-1 bone 0.64..1.18 + v4 SK_Peristalsis 13-24 mm + shader -> 35-55% total squeeze, zero collapse!)
        "DEF_GC_Body_02" -> (1f - bodyGcConstrict[0] * 0.32f).coerceIn(0.64f, 1.18f)
        "DEF_GC_Body_03" -> (1f - bodyGcConstrict[1] * 0.32f).coerceIn(0.64f, 1.18f)
        "DEF_GC_Body_04" -> (1f - bodyGcConstrict[2] * 0.32f).coerceIn(0.64f, 1.18f)
        "DEF_AntWall_Body_03", "DEF_PostWall_Body_03" -> (1f - bodyAntPostConstrict * 0.28f).coerceIn(0.68f, 1.16f)
        // Dramatic living Antral constriction ring ("假前洞"): Tier-1 0.52..1.16 + v4 SK_PhaseC/D + shader -> 55-75% total squeeze without S5 inversion!
        "DEF_Ring_Antrum_01_GC" -> (1f - antrumRingGcConstrict[0] * 0.38f).coerceIn(0.54f, 1.16f)
        "DEF_Ring_Antrum_01_LC" -> (1f - antrumRingLcConstrict[0] * 0.30f).coerceIn(0.64f, 1.12f)
        "DEF_Ring_Antrum_02_GC" -> (1f - antrumRingGcConstrict[1] * 0.40f).coerceIn(0.54f, 1.16f)
        "DEF_Ring_Antrum_02_LC" -> (1f - antrumRingLcConstrict[1] * 0.30f).coerceIn(0.64f, 1.12f)
        "DEF_Ring_Antrum_03_GC" -> (1f - antrumRingGcConstrict[2] * 0.42f).coerceIn(0.52f, 1.16f)
        "DEF_Ring_Antrum_03_LC" -> (1f - antrumRingLcConstrict[2] * 0.32f).coerceIn(0.62f, 1.12f)
        "DEF_Pylorus_Ring" -> pylorusRingScale
        "DEF_Pyloric_Canal" -> pyloricCanalScale
        "DEF_Duod_Bulb" -> duodenumSegmentScales.getOrElse(0) { 1f }
        "DEF_Duod_SupFlex" -> duodenumSegmentScales.getOrElse(1) { 1f }
        "DEF_Duod_D2" -> duodenumSegmentScales.getOrElse(2) { 1f }
        "DEF_Duod_D2_Lower" -> duodenumSegmentScales.getOrElse(3) { 1f }
        "DEF_Duod_InfFlex" -> duodenumSegmentScales.getOrElse(4) { 1f }
        "DEF_Duod_D3" -> duodenumSegmentScales.getOrElse(5) { 1f }
        "DEF_Duod_D4" -> duodenumSegmentScales.getOrElse(6) { 1f }
        else -> 1.0f
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GastricBoneDriveSignals) return false
        return esophSwallowPinch == other.esophSwallowPinch &&
            esophHiatusPinch == other.esophHiatusPinch &&
            esophThoracicPinch == other.esophThoracicPinch &&
            cardiaCollarScale == other.cardiaCollarScale &&
            fundusRelaxScale == other.fundusRelaxScale &&
            fundusBreathPitchRad == other.fundusBreathPitchRad &&
            fundusPeristalsisDrive == other.fundusPeristalsisDrive &&
            bodyGcConstrict.contentEquals(other.bodyGcConstrict) &&
            bodyAntPostConstrict == other.bodyAntPostConstrict &&
            angulusFlexRad == other.angulusFlexRad &&
            antrumRingGcConstrict.contentEquals(other.antrumRingGcConstrict) &&
            antrumRingLcConstrict.contentEquals(other.antrumRingLcConstrict) &&
            pylorusRingScale == other.pylorusRingScale &&
            pyloricCanalScale == other.pyloricCanalScale &&
            duodenumTone == other.duodenumTone &&
            duodenumSegmentScales.contentEquals(other.duodenumSegmentScales) &&
            organBreathHeaveY_m == other.organBreathHeaveY_m &&
            hrPulsePitchRad == other.hrPulsePitchRad
    }

    override fun hashCode(): Int {
        var r = esophSwallowPinch.hashCode()
        r = 31 * r + esophHiatusPinch.hashCode()
        r = 31 * r + cardiaCollarScale.hashCode()
        r = 31 * r + fundusRelaxScale.hashCode()
        r = 31 * r + pylorusRingScale.hashCode()
        r = 31 * r + bodyGcConstrict.contentHashCode()
        r = 31 * r + antrumRingGcConstrict.contentHashCode()
        r = 31 * r + duodenumSegmentScales.contentHashCode()
        return r
    }
}

/**
 * Packed `FLOAT4` uniform arrays aligned 1:1 with Filament `stomach_mucosa` & `gastric_fluid`.
 */
data class GastricShaderUniformPacks(
    /** `[timeSec, audioEnvelope, rugaeAmplitude, audioBeatPulse]` */
    val timeAudio: FloatArray,
    /** `[peristalsisWaveS, peristalsisWaveStrength, peristalsisPhase, rugaeContraction]` */
    val peristalsisParams: FloatArray,
    /** `[pylorusAperture, cardiaAperture, esophagusWaveU, esophagusWaveStrength]` */
    val sphincterParams: FloatArray,
    /** `[fluidColorTintR, fluidColorTintG, fluidColorTintB, fluidTurbidity]` */
    val fluidChem: FloatArray,
    /** `[fluidY_m, sloshTiltRad, fluidCarbonation, fluidEmptyingFlow]` */
    val fluidDynamics: FloatArray,
    /** `[ledOffsetX_m, ledOffsetY_m, ledOffsetZ_m, cavityDistension]` */
    val scopeLight0: FloatArray,
    /** `[peristalsisStartS, pylorusQuiescentStartS, duodStartS, duodenalSegmentationPhase]` */
    val anatGates: FloatArray = floatArrayOf(0.1088f, 0.5140f, 0.5400f, 0.0f),
    /** `[breathPhaseWave (-1..+1), secondaryWaveS, antralSystole (0..1), duodSurge (0..1)]` */
    val livingMotion: FloatArray = floatArrayOf(0f, 0.18f, 0f, 0.5f),
)

/**
 * Pure-JVM frame deformation snapshot consumed by Wave 2 Filament 1.75.1 renderer.
 *
 * Encodes all 11 `SK_*` Shape Key weights (capped at `<= 6` active morphs per frame per §4.4),
 * 28-bone `DEF_*` drive signals, 5+1 `FLOAT4` shader uniform packs, exact SI-meter `fluidY_m`,
 * `±2.5°` capped slosh tilt, and retroflexed J-turn shaft visibility blend.
 */
data class GastricDeformationFrame(
    /** 11 weights ordered 1:1 with [GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES], `<= 6` non-zero. */
    val shapeKeyWeights: FloatArray,
    val activeMorphCount: Int,
    val boneDrives: GastricBoneDriveSignals,
    val uniforms: GastricShaderUniformPacks,
    /** Horizontal gravity-locked mucus lake Y plane in SI meters (`-0.0779 .. -0.0120 m`). */
    val fluidY_m: Float,
    /** Strictly capped slosh tilt in radians (`[-0.043633, +0.043633]` == `±2.5°`). */
    val sloshTiltRad: Float,
    /** Strictly capped vertical slosh perturbation in SI meters (`[-0.002, +0.002] m`). */
    val sloshVerticalPerturbM: Float,
    /** Retroflexed J-turn endoscope shaft blend (`0f` outside `|stationPos - 1.0| >= 0.55`, `1f` at `S1`). */
    val jTurnShaftVisibility: Float,
) {
    /** Look up a Shape Key target weight by its exact canonical `SK_*` name. */
    fun shapeKeyWeight(name: String): Float {
        val idx = GastricAnatomyContract.DEFAULT_SHAPE_KEY_NAMES.indexOf(name)
        return if (idx in shapeKeyWeights.indices) shapeKeyWeights[idx] else 0f
    }

    companion object {
        const val MAX_ACTIVE_MORPHS: Int = 6
        const val MORPH_EPSILON: Float = 0.002f
    }
}

/**
 * Lock-free live physics & audio-reactive motility state bridged from `LivingGastricPhysicsEngine`
 * into the 3D render thread with zero per-frame heap allocations.
 *
 * Strictly pure-JVM: zero `android.*` and zero `com.google.android.filament.*` imports.
 */
class GastricRenderState {
    // Core motility & camera parameters
    @Volatile var timeSec: Float = 0.6f
    @Volatile var clench: Float = 0.18f
    @Volatile var waveAmp: Float = 0.16f
    @Volatile var waveFreq: Float = 0.88f
    @Volatile var fluidLevel: Float = 0.35f
    @Volatile var sloshTilt: Float = 0.0f
    @Volatile var stationPos: Float = 2.0f       // 0=Cardia, 1=Fundus, 2=Body, 3=Angle, 4=Antrum, 5=Pylorus, 6=Duodenum
    @Volatile var bodyZone: Float = 0.50f        // 0=Upper, 0.5=Mid, 1=Lower Gastric Body
    @Volatile var duodenumPreset: Int = 1        // 0=D1 Bulb/Fornix, 1=D2 Papilla/Kerckring, 2=D3 Horizontal
    @Volatile var lookYaw: Float = 0.0f          // Additive touch-drag / D-pad yaw offset (radians)
    @Volatile var lookPitch: Float = 0.0f        // Additive touch-drag / D-pad pitch offset (radians)
    @Volatile var freeCamForwardM: Float = 0.0f  // Additive free-camera forward/backward offset (SI meters)
    @Volatile var smoothDuodenumPreset: Float = 1.0f // Continuous 0..2 spline glide across D1 -> D2 -> D3
    @Volatile var bodyWallTransitionT: Float = 1.0f  // Smooth transition progress between Body wall presets
    @Volatile var prevBodyWallPreset: Int = 0
    @Volatile var transitionVignetteBoost: Float = 0.0f
    @Volatile var transitionFovBoostDeg: Float = 0.0f
    @Volatile var camShakeX: Float = 0.0f
    @Volatile var camShakeY: Float = 0.0f
    @Volatile var camRollRad: Float = 0.0f
    @Volatile var reverbWet: Float = 0.35f
    @Volatile var bubbleActivity: Float = 0.25f
    @Volatile var reducedMotion: Boolean = false

    // Audio-reactive dynamics & user-adjustable motion intensity (Fullscreen slider 0.0..2.5, default 1.40)
    @Volatile var audioEnvelope: Float = 0.18f
    @Volatile var motionIntensity: Float = 1.40f
    @Volatile var hrPulseWave: Float = 0.0f
    @Volatile var rugaeAmplitude: Float = 0.24f
    @Volatile var peristalsisPhase: Float = 0.0f
    @Volatile var pylorusAperture: Float = 0.65f
    @Volatile var bodyWallPreset: Int = 0        // 0=Panoramic, 1=Greater, 2=Lesser, 3=Anterior, 4=Posterior

    // Coupled Organ Motility (Esophagus/Cardia LES <-> Fundus Accommodation <-> Multi-Wave Peristalsis <-> Pylorus <-> 11.5 cpm Duodenum)
    @Volatile var rugaeContraction: Float = 0.20f
    @Volatile var peristalsisWaveS: Float = 0.25f
    @Volatile var secondaryWaveS: Float = 0.40f
    @Volatile var peristalsisWaveStrength: Float = 0.56f
    @Volatile var breathPhaseWave: Float = 0.0f
    @Volatile var antralSystole: Float = 0.0f
    @Volatile var duodSurge: Float = 0.52f
    @Volatile var cardiaAperture: Float = 0.22f
    @Volatile var esophagusWaveU: Float = 0.85f
    @Volatile var esophagusWaveStrength: Float = 0.0f
    @Volatile var cavityDistension: Float = 0.0f
    @Volatile var audioBeatPulse: Float = 0.0f
    @Volatile var duodenalSegmentationPhase: Float = 0.0f

    // Organ-carried camera intimacy offsets (coupled to breathing heave, passing waves & cardiac impulse)
    @Volatile var camBreathHeaveM: Float = 0.0f
    @Volatile var camOrganPitchRad: Float = 0.0f
    @Volatile var camOrganYawRad: Float = 0.0f
    @Volatile var camOrganFovDeltaDeg: Float = 0.0f

    // Dynamic Digestive Fluid Chemistry & Emptying Flow (SI meters)
    @Volatile var fluidVolumeMl: Float = GastricDigestionEngine.FASTING_FLUID_ML
    @Volatile var fluidLevelY: Float = Float.NaN        // Finite SI-meter Y (-0.0779..-0.0120), or NaN to derive from fluidVolumeMl
    @Volatile var fluidColorTintR: Float = 0.88f
    @Volatile var fluidColorTintG: Float = 0.90f
    @Volatile var fluidColorTintB: Float = 0.92f
    @Volatile var fluidTurbidity: Float = 0.08f
    @Volatile var fluidCarbonation: Float = 0.0f
    @Volatile var fluidEmptyingFlow: Float = 0.0f

    // Zero-Alloc Thread-Safe Instanced 3D Bolus / Chyme / Stream / CO2 Bubble Buffer (max 64 * 16 = 1024 floats)
    val bolusLock: Any = Any()
    val bolusRenderData: FloatArray = FloatArray(GastricDigestionEngine.BOLUS_BUFFER_FLOATS)
    @Volatile var activeBolusCount: Int = 0

    /** Thread-safely packs live 3D bolus instances into [bolusRenderData] with zero heap allocations. */
    fun updateBolusInstances(packer: (FloatArray) -> Int) {
        synchronized(bolusLock) {
            activeBolusCount = packer(bolusRenderData).coerceIn(0, GastricDigestionEngine.MAX_BOLUS_PARTICLES)
        }
    }

    // Reusable zero-alloc scratch frame for 90 Hz render thread (eliminates per-frame GC stalls!)
    private val scratchShapeKeyWeights = FloatArray(GastricAnatomyContract.SHAPE_KEY_COUNT)
    private val scratchBodyGc = FloatArray(3)
    private val scratchAntrumGc = FloatArray(3)
    private val scratchAntrumLc = FloatArray(3)
    private val scratchDuodScales = FloatArray(7) { 1f }
    private val scratchTimeAudio = FloatArray(4)
    private val scratchPeristalsisParams = FloatArray(4)
    private val scratchSphincterParams = FloatArray(4)
    private val scratchFluidChem = FloatArray(4)
    private val scratchFluidDynamics = FloatArray(4)
    private val scratchScopeLight0 = FloatArray(4)
    private val scratchAnatGates = FloatArray(4)
    private val scratchLivingMotion = FloatArray(4)
    private val scratchUniforms = GastricShaderUniformPacks(
        timeAudio = scratchTimeAudio,
        peristalsisParams = scratchPeristalsisParams,
        sphincterParams = scratchSphincterParams,
        fluidChem = scratchFluidChem,
        fluidDynamics = scratchFluidDynamics,
        scopeLight0 = scratchScopeLight0,
        anatGates = scratchAnatGates,
        livingMotion = scratchLivingMotion,
    )

    /**
     * Synthesizes a pure-JVM [GastricDeformationFrame] snapshot.
     * Pass `reuseBuffers = true` on the 90 Hz render thread to avoid per-frame FloatArray allocations.
     */
    fun buildDeformationFrame(
        contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
        reuseBuffers: Boolean = false,
    ): GastricDeformationFrame {
        val t = timeSec
        val isV2 = contract.isV2
        val intensity = motionIntensity.coerceIn(0f, 2.5f)
        val motionScale = (if (reducedMotion) 0.35f else 1.0f) * intensity.coerceAtMost(2.25f)
        val distension = cavityDistension.coerceIn(0f, 0.28f)
        val distensionNorm = (distension / 0.28f).coerceIn(0f, 1f)
        val pylOpen = pylorusAperture.coerceIn(0f, 1f)
        val cardiaOpen = cardiaAperture.coerceIn(0f, 1f)
        val esoStrength = esophagusWaveStrength.coerceIn(0f, 1f)
        val waveMinS = contract.effectivePeristalsisStartS + if (isV2) 0.022f else 0.030f
        val waveMaxS = contract.effectivePylorusEntryS
        val waveSpan = (waveMaxS - waveMinS).coerceAtLeast(0.05f)
        val waveS = peristalsisWaveS.coerceIn(waveMinS, waveMaxS)
        // Secondary trailing relay wave (~0.52 cycle offset) so a new wave is always rising behind the primary wave
        val secWaveS = if (secondaryWaveS in waveMinS..waveMaxS && abs(secondaryWaveS - waveS) > 0.03f) {
            secondaryWaveS
        } else {
            val primaryFrac = ((waveS - waveMinS) / waveSpan).coerceIn(0f, 1f)
            waveMinS + ((primaryFrac + 0.52f) % 1.0f) * waveSpan
        }.coerceIn(waveMinS, waveMaxS)

        val waveStrength = (peristalsisWaveStrength.coerceIn(0f, 1f) * motionScale).coerceIn(0f, 1.55f)
        val rugaePinchDrive = ((rugaeContraction.coerceIn(0f, 1f) * 0.72f +
            audioBeatPulse.coerceIn(0f, 1f) * 0.28f +
            clench.coerceIn(0f, 1f) * 0.20f) * motionScale).coerceIn(0f, 1.25f)
        val emptyingFlow = fluidEmptyingFlow.coerceIn(0f, 1f)
        val duodPhase = if (duodenalSegmentationPhase != 0f) duodenalSegmentationPhase else (t * 1.204277f)

        // Asymmetric diaphragmatic breathing wave (-1..+1, ~0.22 Hz / 4.5 s cycle)
        val rawBreath = if (breathPhaseWave != 0f) {
            breathPhaseWave.coerceIn(-1f, 1f)
        } else {
            evaluateFallbackAsymmetricBreath(t)
        }
        val scaledBreath = (rawBreath * motionScale.coerceIn(0f, 1.45f)).coerceIn(-1f, 1f)

        // Terminal Antral Systole surge (0..1) from live engine or wave proximity (gentler scale to avoid MUCOSA_VERT double-multiplication)
        val dSys1 = (waveS - (waveMaxS - 0.022f)) / 0.036f
        val dSys2 = (secWaveS - (waveMaxS - 0.022f)) / 0.038f
        val derivedSystole = (max(exp(-dSys1 * dSys1), 0.80f * exp(-dSys2 * dSys2)) * waveStrength.coerceIn(0f, 1f))
            .coerceIn(0f, 1f)
        val effAntralSystole = (max(antralSystole.coerceIn(0f, 1f), derivedSystole * 0.85f) *
            if (intensity <= 1e-4f) 0f else motionScale.coerceIn(0.35f, 1.10f)).coerceIn(0f, 0.90f)

        // Unrestrained 10-12 cpm duodenal accordion surge envelope (strictly decoupled from gastric 3.0 cpm!)
        val duodSin01 = 0.5f + 0.5f * sin(duodPhase)
        val derivedDuodSurge = (0.32f + duodSin01.pow(0.80f) * (0.42f + emptyingFlow * 0.20f)).coerceIn(0.15f, 0.95f)
        val effDuodSurge = (max(duodSurge.coerceIn(0f, 1f), derivedDuodSurge * 0.90f) *
            if (intensity <= 1e-4f) 0f else motionScale.coerceIn(0.35f, 1.12f)).coerceIn(0f, 0.92f)

        // Black J-turn endoscope shaft permanently disabled in Fundus (pure unobstructed dome view!)
        val jTurnVis = 0f

        // Exact SI-meter horizontal gravity-locked fluid surface Y (expanded range for deepened Fundus lake!)
        val rawFluidY = fluidLevelY
        val fluidYM = if (rawFluidY.isFinite() && rawFluidY in -0.115f..0.010f) {
            rawFluidY.coerceIn(contract.landmarks.fundusFloorY, -0.0110f)
        } else {
            contract.fluidYForVolumeMl(fluidVolumeMl)
        }

        // Slosh tilt strictly capped at ±2.5° (±0.043633 rad) and ±0.002 m vertical perturbation
        val breathTiltCoupling = scaledBreath * 0.007f
        val cappedSloshRad = ((sloshTilt + breathTiltCoupling) * motionScale.coerceIn(0.25f, 1.45f)).coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
            GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
        )
        val sloshVertM = (sin(cappedSloshRad) * 0.045f + scaledBreath * 0.0006f).coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
            GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
        )

        // Multi-wave peristaltic bell (primary + secondary trailing relay wave) strictly gated to Body..Antrum
        fun peristalticBell(centerS: Float, sigma: Float, allowElasticRebound: Boolean = false): Float {
            val mobility = contract.gastricPeristalsisMobilityForS(centerS)
            if (mobility <= 0f || waveStrength <= 1e-5f) return 0f
            val d1 = (waveS - centerS) / sigma
            val p1 = exp(-d1 * d1)
            val d2 = (secWaveS - centerS) / (sigma * 1.06f)
            val p2 = 0.80f * exp(-d2 * d2)
            val pinch = max(p1, p2) + 0.16f * min(p1, p2)
            val rebound = if (allowElasticRebound) {
                val rAhead = exp(-((d1 - 1.60f) * (d1 - 1.60f) * 0.65f)) * 0.24f
                val rBehind = exp(-((d1 + 1.60f) * (d1 + 1.60f) * 0.65f)) * 0.18f
                (rAhead + rBehind) * (1f - pinch).coerceIn(0f, 1f)
            } else {
                0f
            }
            val raw = waveStrength * mobility * (pinch - rebound)
            return if (allowElasticRebound) raw.coerceIn(-0.36f, 1.25f) else raw.coerceIn(0f, 1.0f)
        }

        val rawWeights = if (reuseBuffers) scratchShapeKeyWeights else FloatArray(GastricAnatomyContract.SHAPE_KEY_COUNT)
        rawWeights[0] = distensionNorm
        rawWeights[1] = (((cardiaOpen - 0.18f) / 0.82f).coerceIn(0f, 1f) * 0.85f + esoStrength * 0.15f).coerceIn(0f, 1f)
        if (isV2) {
            // Coordinated with v4 SK_Peristalsis_* (14.5-24.5 mm) + Tier-1 bones + MUCOSA_VERT -> dramatic squeeze, zero inversion!
            rawWeights[2] = (peristalticBell(0.200f, 0.050f) * 0.62f).coerceIn(0f, 0.60f)
            rawWeights[3] = (peristalticBell(0.305f, 0.052f) * 0.62f).coerceIn(0f, 0.60f)
            rawWeights[4] = (peristalticBell(0.422f, 0.034f) * 0.52f).coerceIn(0f, 0.52f)
            rawWeights[5] = (peristalticBell(0.486f, 0.026f) * 0.46f + effAntralSystole * 0.12f).coerceIn(0f, 0.48f)
            // Partition-of-unity anti-overlap guard at S5 (s=0.455) so PhaseC + PhaseD never stack past lumen radius
            if (rawWeights[4] > 0.05f && rawWeights[5] > 0.05f && rawWeights[4] + rawWeights[5] > 0.48f) {
                val scaleAnt = 0.48f / (rawWeights[4] + rawWeights[5])
                rawWeights[4] *= scaleAnt
                rawWeights[5] *= scaleAnt
            }
        } else {
            rawWeights[2] = (peristalticBell(0.34f, 0.090f) * 0.62f).coerceIn(0f, 0.60f)
            rawWeights[3] = (peristalticBell(0.52f, 0.100f) * 0.62f).coerceIn(0f, 0.60f)
            rawWeights[4] = (peristalticBell(0.72f, 0.080f) * 0.52f).coerceIn(0f, 0.52f)
            rawWeights[5] = (peristalticBell(0.81f, 0.060f) * 0.46f + effAntralSystole * 0.12f).coerceIn(0f, 0.48f)
        }
        rawWeights[6] = (rugaePinchDrive * 0.58f * (1f - distensionNorm * 0.45f)).coerceIn(0f, 0.62f)
        rawWeights[7] = (distensionNorm * (1f - rugaePinchDrive * 0.35f)).coerceIn(0f, 1f)
        // Keep micro-stagger subordinate so active macro peristalsis / pylorus / duodenum keys win the 6-morph budget
        val microDrive = (0.10f + rugaeAmplitude.coerceIn(0f, 1f) * 0.26f) * motionScale.coerceIn(0f, 1.4f)
        rawWeights[8] = (0.5f * (1f + sin(t * 1.15f)) * microDrive).coerceIn(0f, 0.42f)
        rawWeights[9] = (0.5f * (1f + cos(t * 1.15f)) * microDrive).coerceIn(0f, 0.42f)
        // [10] SK_Pylorus_Closed_Stellate: crisp 4-stage monotonic zipper closure (open -> torus prep -> eccentric -> deep seal)
        val pylClosure = (1f - pylOpen).coerceIn(0f, 1f)
        val zipperCurve = pylClosure * pylClosure * (3f - 2f * pylClosure)
        rawWeights[10] = (0.18f * pylClosure + 0.82f * zipperCurve).coerceIn(0f, 1f)
        // [11] SK_Duodenum_Segmentation: coordinated with v4 9.92 mm morph + Tier-1 0.76..1.24 bones + Tier-3 shader
        //      Delivers dramatic 45-64% accordion squeeze & +35% pouch expansion WITHOUT clipping S6b nearM = 2 mm!
        val duodSegWave = 0.5f + 0.5f * sin(duodPhase)
        rawWeights[11] = ((0.12f + duodSegWave * 0.88f) * (0.26f + emptyingFlow * 0.14f + effDuodSurge * 0.14f) *
            motionScale.coerceIn(0f, 1.35f)).coerceIn(0f, 0.50f)
        // [12] SK_Esophagus_Hiatus_Swallow
        val hiatusSwallow = (esoStrength * 0.88f + ((cardiaOpen - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.22f) *
            motionScale.coerceIn(0.3f, 1.4f)
        rawWeights[12] = hiatusSwallow.coerceIn(0f, 1f)

        val activeMorphCount = enforceActiveMorphBudget(rawWeights, GastricDeformationFrame.MAX_ACTIVE_MORPHS)

        // Cardia collar stays cushioned & alive
        val swallowCardiaScale = 0.82f + ((cardiaOpen - 0.16f) / 0.84f).coerceIn(0f, 1f) * 0.60f
        val cardiaCollarScale = swallowCardiaScale.coerceIn(0.80f, 1.44f)

        // Fundus: strictly vagovagal receptive relaxation + compound asymmetric diaphragmatic breathing + cardiac impulse (0 peristalsis!)
        val fundusRelaxScale = (1.0f + distensionNorm * 0.26f).coerceIn(1.0f, 1.28f)
        val fundusBreathPitchRad = scaledBreath * 0.064f
        val organBreathHeaveYM = (scaledBreath * 0.0028f).coerceIn(-0.0032f, 0.0032f)
        val hrPulsePitchRad = (hrPulseWave.coerceIn(-1f, 1f) * 0.011f * motionScale.coerceIn(0f, 1.5f))

        val esoU = esophagusWaveU.coerceIn(0f, 1f)
        val hiatusSwallowBell = exp(-((esoU - contract.cardiaJunction.hiatusU) / 0.14f).let { it * it })
        val thoracicSwallowBell = exp(-((esoU - 0.58f) / 0.24f).let { it * it })
        val esophHiatusPinch = (esoStrength * hiatusSwallowBell * 0.78f + (0.5f + 0.5f * scaledBreath) * 0.16f).coerceIn(0f, 1f)
        val esophThoracicPinch = (esoStrength * thoracicSwallowBell * 0.86f).coerceIn(0f, 1f)

        val bodyGc = if (reuseBuffers) scratchBodyGc else FloatArray(3)
        if (isV2) {
            bodyGc[0] = peristalticBell(0.180f, 0.056f, allowElasticRebound = true)
            bodyGc[1] = peristalticBell(0.245f, 0.058f, allowElasticRebound = true)
            bodyGc[2] = peristalticBell(0.315f, 0.058f, allowElasticRebound = true)
        } else {
            bodyGc[0] = peristalticBell(0.30f, 0.090f, allowElasticRebound = true)
            bodyGc[1] = peristalticBell(0.42f, 0.095f, allowElasticRebound = true)
            bodyGc[2] = peristalticBell(0.54f, 0.095f, allowElasticRebound = true)
        }
        val antrumGc = if (reuseBuffers) scratchAntrumGc else FloatArray(3)
        if (isV2) {
            antrumGc[0] = (peristalticBell(0.415f, 0.040f, allowElasticRebound = true) + effAntralSystole * 0.14f).coerceIn(-0.28f, 1.05f)
            antrumGc[1] = (peristalticBell(0.455f, 0.038f, allowElasticRebound = true) + effAntralSystole * 0.20f).coerceIn(-0.28f, 1.05f)
            antrumGc[2] = (peristalticBell(0.490f, 0.034f, allowElasticRebound = true) + effAntralSystole * 0.32f).coerceIn(-0.24f, 1.10f)
        } else {
            antrumGc[0] = (peristalticBell(0.68f, 0.072f, allowElasticRebound = true) + effAntralSystole * 0.14f).coerceIn(-0.28f, 1.05f)
            antrumGc[1] = (peristalticBell(0.74f, 0.072f, allowElasticRebound = true) + effAntralSystole * 0.20f).coerceIn(-0.28f, 1.05f)
            antrumGc[2] = (peristalticBell(0.80f, 0.062f, allowElasticRebound = true) + effAntralSystole * 0.32f).coerceIn(-0.24f, 1.10f)
        }
        val antrumLc = if (reuseBuffers) scratchAntrumLc else FloatArray(3)
        antrumLc[0] = antrumGc[0] * 0.72f
        antrumLc[1] = antrumGc[1] * 0.76f
        antrumLc[2] = antrumGc[2] * 0.82f

        // 4-Stage Pylorus Zipper Closure (NEVER double-collapses downstream duodenal chain!):
        // Stage 1 (Open) -> Stage 2 (Pre-closure torus thickening bulge) -> Stage 3 (Eccentric squeeze) -> Stage 4 (Deep stellate seal)
        val antralPush = antrumGc[2].coerceAtLeast(0f)
        val stage2TorusBulge = exp(-((pylOpen - 0.62f) / 0.16f).let { it * it }) * 0.055f
        val pylRingScale = (0.84f + pylOpen * 0.24f + stage2TorusBulge - antralPush * 0.04f).coerceIn(0.81f, 1.14f)
        val pyloricCanalScale = (0.91f + pylOpen * 0.12f - effAntralSystole * 0.02f).coerceIn(0.90f, 1.05f)
        val duodTone = (0.35f + emptyingFlow * 0.45f + effDuodSurge * 0.20f).coerceIn(0f, 1f)

        // Coordinated 10-12 cpm Duodenal Accordion Segmentation (Tier-1 0.76..1.24 + v4 SK_Duodenum + shader -> 45-64% squeeze & +35% pouch expansion!)
        // Strictly decoupled from gastric 3.0 cpm slow wave across Pyloric quiescent barrier & NEVER collapses through S6b camera near-plane!
        val baseSegSqueeze = (0.135f + emptyingFlow * 0.055f) * motionScale.coerceIn(0f, 1.50f)
        val duodenumSegmentScales = if (reuseBuffers) scratchDuodScales else FloatArray(7)
        for (idx in 0 until 7) {
            val spatialPhase = idx * 1.92f
            val bulbDamp = if (idx == 0) 0.56f else 1.0f
            val rawWave = sin(duodPhase - spatialPhase) + 0.24f * sin(2f * duodPhase - spatialPhase * 1.6f)
            val normWave = (rawWave / 1.24f).coerceIn(-1f, 1f)
            // Generous plump pouch expansion (up to +24%) alternating with safe coordinated squeeze (down to 0.76)
            val delta = if (normWave >= 0f) {
                -normWave * baseSegSqueeze * 1.06f * bulbDamp
            } else {
                -normWave * baseSegSqueeze * 1.20f * bulbDamp
            }
            duodenumSegmentScales[idx] = (1.0f + delta).coerceIn(0.76f, 1.24f)
        }

        val boneDrives = GastricBoneDriveSignals(
            esophSwallowPinch = esoStrength,
            esophHiatusPinch = esophHiatusPinch,
            esophThoracicPinch = esophThoracicPinch,
            cardiaCollarScale = cardiaCollarScale,
            fundusRelaxScale = fundusRelaxScale,
            fundusBreathPitchRad = fundusBreathPitchRad,
            fundusPeristalsisDrive = 0.0f,
            bodyGcConstrict = bodyGc,
            bodyAntPostConstrict = bodyGc[1],
            angulusFlexRad = (peristalticBell(contract.landmarks.angulusS, if (isV2) 0.048f else 0.075f) * 0.15f +
                scaledBreath * 0.020f),
            antrumRingGcConstrict = antrumGc,
            antrumRingLcConstrict = antrumLc,
            pylorusRingScale = pylRingScale,
            pyloricCanalScale = pyloricCanalScale,
            duodenumTone = duodTone,
            duodenumSegmentScales = duodenumSegmentScales,
            organBreathHeaveY_m = organBreathHeaveYM,
            hrPulsePitchRad = hrPulsePitchRad,
        )

        val led = contract.optics.ledOffsetVec
        val duodGateStart = if (isV2) 0.5400f else (contract.landmarks.pylorusS + 0.020f)
        val uniforms = if (reuseBuffers) {
            scratchTimeAudio[0] = t; scratchTimeAudio[1] = audioEnvelope.coerceIn(0f, 1.4f)
            scratchTimeAudio[2] = rugaeAmplitude.coerceIn(0f, 1.4f); scratchTimeAudio[3] = hrPulseWave.coerceIn(-1f, 1f)
            scratchPeristalsisParams[0] = waveS; scratchPeristalsisParams[1] = waveStrength
            scratchPeristalsisParams[2] = peristalsisPhase; scratchPeristalsisParams[3] = intensity
            scratchSphincterParams[0] = pylOpen; scratchSphincterParams[1] = cardiaOpen
            scratchSphincterParams[2] = esoU; scratchSphincterParams[3] = esoStrength
            scratchFluidChem[0] = fluidColorTintR.coerceIn(0f, 1f); scratchFluidChem[1] = fluidColorTintG.coerceIn(0f, 1f)
            scratchFluidChem[2] = fluidColorTintB.coerceIn(0f, 1f); scratchFluidChem[3] = fluidTurbidity.coerceIn(0f, 1f)
            scratchFluidDynamics[0] = fluidYM; scratchFluidDynamics[1] = cappedSloshRad
            scratchFluidDynamics[2] = fluidCarbonation.coerceIn(0f, 1f); scratchFluidDynamics[3] = emptyingFlow
            scratchScopeLight0[0] = led.x; scratchScopeLight0[1] = led.y
            scratchScopeLight0[2] = led.z; scratchScopeLight0[3] = distension
            scratchAnatGates[0] = contract.effectivePeristalsisStartS; scratchAnatGates[1] = contract.effectivePylorusQuiescentStartS
            scratchAnatGates[2] = duodGateStart; scratchAnatGates[3] = duodPhase
            scratchLivingMotion[0] = scaledBreath; scratchLivingMotion[1] = secWaveS
            scratchLivingMotion[2] = effAntralSystole; scratchLivingMotion[3] = effDuodSurge
            scratchUniforms
        } else {
            GastricShaderUniformPacks(
                timeAudio = floatArrayOf(t, audioEnvelope.coerceIn(0f, 1.4f), rugaeAmplitude.coerceIn(0f, 1.4f), hrPulseWave.coerceIn(-1f, 1f)),
                peristalsisParams = floatArrayOf(waveS, waveStrength, peristalsisPhase, intensity),
                sphincterParams = floatArrayOf(pylOpen, cardiaOpen, esoU, esoStrength),
                fluidChem = floatArrayOf(
                    fluidColorTintR.coerceIn(0f, 1f),
                    fluidColorTintG.coerceIn(0f, 1f),
                    fluidColorTintB.coerceIn(0f, 1f),
                    fluidTurbidity.coerceIn(0f, 1f),
                ),
                fluidDynamics = floatArrayOf(fluidYM, cappedSloshRad, fluidCarbonation.coerceIn(0f, 1f), emptyingFlow),
                scopeLight0 = floatArrayOf(led.x, led.y, led.z, distension),
                anatGates = floatArrayOf(
                    contract.effectivePeristalsisStartS,
                    contract.effectivePylorusQuiescentStartS,
                    duodGateStart,
                    duodPhase,
                ),
                livingMotion = floatArrayOf(scaledBreath, secWaveS, effAntralSystole, effDuodSurge),
            )
        }

        return GastricDeformationFrame(
            shapeKeyWeights = rawWeights,
            activeMorphCount = activeMorphCount,
            boneDrives = boneDrives,
            uniforms = uniforms,
            fluidY_m = fluidYM,
            sloshTiltRad = cappedSloshRad,
            sloshVerticalPerturbM = sloshVertM,
            jTurnShaftVisibility = jTurnVis,
        )
    }

    private fun enforceActiveMorphBudget(weights: FloatArray, maxActive: Int): Int {
        for (i in weights.indices) {
            if (weights[i] < GastricDeformationFrame.MORPH_EPSILON) weights[i] = 0f
        }
        var activeCount = 0
        for (w in weights) if (w > 0f) activeCount++
        while (activeCount > maxActive) {
            var minIdx = -1
            var minVal = Float.POSITIVE_INFINITY
            for (i in weights.indices) {
                val w = weights[i]
                if (w > 0f && w < minVal) {
                    minVal = w
                    minIdx = i
                }
            }
            if (minIdx < 0) break
            weights[minIdx] = 0f
            activeCount--
        }
        return activeCount
    }

    private fun evaluateFallbackAsymmetricBreath(tSec: Float): Float {
        val u = (((tSec * 0.222f) % 1f) + 1f) % 1f
        return when {
            u < 0.40f -> -0.88f + 1.88f * sin((u / 0.40f) * (PI * 0.5).toFloat()).pow(1.22f)
            u < 0.88f -> -0.88f + 1.88f * (0.5f * (1f + cos(((u - 0.40f) / 0.48f) * PI.toFloat()))).pow(1.30f)
            else -> -0.88f - 0.06f * sin(((u - 0.88f) / 0.12f) * PI.toFloat())
        }.coerceIn(-1f, 1f)
    }
}
