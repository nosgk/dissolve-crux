package com.dissolvecrux.app.ui.gastric3d

import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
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
) {
    /** Returns the deterministic radial scale multiplier for any canonical `DEF_*` bone name (all 36 v2 bones). */
    fun radialScaleForBone(boneName: String): Float = when (boneName) {
        "DEF_Esoph_01" -> (1f - esophSwallowPinch * 0.24f).coerceIn(0.66f, 1.15f)
        "DEF_Esoph_Hiatus" -> (1f - esophHiatusPinch * 0.16f).coerceIn(0.78f, 1.10f)
        "DEF_Esoph_Thoracic" -> (1f - esophThoracicPinch * 0.20f).coerceIn(0.74f, 1.10f)
        "DEF_Cardia" -> cardiaCollarScale
        "DEF_Fundus_Base" -> fundusRelaxScale
        "DEF_Fundus_Dome" -> 1f + (fundusRelaxScale - 1f) * 1.12f
        "DEF_GC_Body_02" -> (1f - bodyGcConstrict[0] * 0.35f).coerceIn(0.60f, 1.20f)
        "DEF_GC_Body_03" -> (1f - bodyGcConstrict[1] * 0.35f).coerceIn(0.60f, 1.20f)
        "DEF_GC_Body_04" -> (1f - bodyGcConstrict[2] * 0.35f).coerceIn(0.60f, 1.20f)
        "DEF_AntWall_Body_03", "DEF_PostWall_Body_03" -> (1f - bodyAntPostConstrict * 0.22f).coerceIn(0.72f, 1.16f)
        "DEF_Ring_Antrum_01_GC" -> (1f - antrumRingGcConstrict[0] * 0.45f).coerceIn(0.50f, 1.15f)
        "DEF_Ring_Antrum_01_LC" -> (1f - antrumRingLcConstrict[0] * 0.25f).coerceIn(0.70f, 1.12f)
        "DEF_Ring_Antrum_02_GC" -> (1f - antrumRingGcConstrict[1] * 0.45f).coerceIn(0.50f, 1.15f)
        "DEF_Ring_Antrum_02_LC" -> (1f - antrumRingLcConstrict[1] * 0.25f).coerceIn(0.70f, 1.12f)
        "DEF_Ring_Antrum_03_GC" -> (1f - antrumRingGcConstrict[2] * 0.45f).coerceIn(0.50f, 1.15f)
        "DEF_Ring_Antrum_03_LC" -> (1f - antrumRingLcConstrict[2] * 0.25f).coerceIn(0.70f, 1.12f)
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
            duodenumSegmentScales.contentEquals(other.duodenumSegmentScales)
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

    // Audio-reactive dynamics & user-adjustable motion intensity (Fullscreen slider 0.0..2.0)
    @Volatile var audioEnvelope: Float = 0.18f
    @Volatile var motionIntensity: Float = 1.0f
    @Volatile var hrPulseWave: Float = 0.0f
    @Volatile var rugaeAmplitude: Float = 0.22f
    @Volatile var peristalsisPhase: Float = 0.0f
    @Volatile var pylorusAperture: Float = 0.65f
    @Volatile var bodyWallPreset: Int = 0        // 0=Panoramic, 1=Greater, 2=Lesser, 3=Anterior, 4=Posterior

    // Coupled Organ Motility (Esophagus/Cardia LES <-> Fundus Accommodation <-> Peristaltic Ring <-> Pylorus <-> 11.5 cpm Duodenum)
    @Volatile var rugaeContraction: Float = 0.16f
    @Volatile var peristalsisWaveS: Float = 0.25f
    @Volatile var peristalsisWaveStrength: Float = 0.24f
    @Volatile var cardiaAperture: Float = 0.22f
    @Volatile var esophagusWaveU: Float = 0.85f
    @Volatile var esophagusWaveStrength: Float = 0.0f
    @Volatile var cavityDistension: Float = 0.0f
    @Volatile var audioBeatPulse: Float = 0.0f
    @Volatile var duodenalSegmentationPhase: Float = 0.0f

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
    private val scratchUniforms = GastricShaderUniformPacks(
        timeAudio = scratchTimeAudio,
        peristalsisParams = scratchPeristalsisParams,
        sphincterParams = scratchSphincterParams,
        fluidChem = scratchFluidChem,
        fluidDynamics = scratchFluidDynamics,
        scopeLight0 = scratchScopeLight0,
        anatGates = scratchAnatGates,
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
        val intensity = motionIntensity.coerceIn(0f, 2.0f)
        val motionScale = (if (reducedMotion) 0.35f else 1.0f) * intensity.coerceAtMost(1.8f)
        val distension = cavityDistension.coerceIn(0f, 0.28f)
        val distensionNorm = (distension / 0.28f).coerceIn(0f, 1f)
        val pylOpen = pylorusAperture.coerceIn(0f, 1f)
        val cardiaOpen = cardiaAperture.coerceIn(0f, 1f)
        val esoStrength = esophagusWaveStrength.coerceIn(0f, 1f)
        val waveMinS = contract.effectivePeristalsisStartS + if (isV2) 0.022f else 0.030f
        val waveMaxS = contract.effectivePylorusEntryS
        val waveS = peristalsisWaveS.coerceIn(waveMinS, waveMaxS)
        val waveStrength = (peristalsisWaveStrength.coerceIn(0f, 1f) * motionScale).coerceIn(0f, 1.35f)
        val rugaePinchDrive = ((rugaeContraction.coerceIn(0f, 1f) * 0.65f +
            audioBeatPulse.coerceIn(0f, 1f) * 0.25f +
            clench.coerceIn(0f, 1f) * 0.15f) * motionScale).coerceIn(0f, 1.2f)
        val emptyingFlow = fluidEmptyingFlow.coerceIn(0f, 1f)
        val duodPhase = if (duodenalSegmentationPhase != 0f) duodenalSegmentationPhase else (t * 1.204277f)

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
        val cappedSloshRad = (sloshTilt * motionScale.coerceIn(0.25f, 1.35f)).coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
            GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
        )
        val sloshVertM = (sin(cappedSloshRad) * 0.045f).coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
            GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
        )

        fun peristalticBell(centerS: Float, sigma: Float): Float {
            val mobility = contract.gastricPeristalsisMobilityForS(centerS)
            if (mobility <= 0f) return 0f
            val d = (waveS - centerS) / sigma
            return (waveStrength * mobility * exp(-d * d)).coerceIn(0f, 1f)
        }

        val rawWeights = if (reuseBuffers) scratchShapeKeyWeights else FloatArray(GastricAnatomyContract.SHAPE_KEY_COUNT)
        rawWeights[0] = distensionNorm
        rawWeights[1] = (((cardiaOpen - 0.18f) / 0.82f).coerceIn(0f, 1f) * 0.85f + esoStrength * 0.15f).coerceIn(0f, 1f)
        if (isV2) {
            rawWeights[2] = peristalticBell(0.200f, 0.048f)
            rawWeights[3] = peristalticBell(0.305f, 0.052f)
            rawWeights[4] = peristalticBell(0.425f, 0.042f)
            rawWeights[5] = peristalticBell(0.482f, 0.030f)
        } else {
            rawWeights[2] = peristalticBell(0.34f, 0.085f)
            rawWeights[3] = peristalticBell(0.52f, 0.095f)
            rawWeights[4] = peristalticBell(0.72f, 0.075f)
            rawWeights[5] = peristalticBell(0.81f, 0.055f)
        }
        rawWeights[6] = (rugaePinchDrive * (1f - distensionNorm * 0.55f)).coerceIn(0f, 1f)
        rawWeights[7] = (distensionNorm * (1f - rugaePinchDrive * 0.35f)).coerceIn(0f, 1f)
        val microDrive = (0.14f + rugaeAmplitude.coerceIn(0f, 1f) * 0.42f) * motionScale.coerceIn(0f, 1.5f)
        rawWeights[8] = (0.5f * (1f + sin(t * 1.15f)) * microDrive).coerceIn(0f, 0.72f)
        rawWeights[9] = (0.5f * (1f + cos(t * 1.15f)) * microDrive).coerceIn(0f, 0.72f)
        // [10] SK_Pylorus_Closed_Stellate: single clean organic cushion closure (NO double bone collapse!)
        // Tension-flattening nonlinear curve: folds flatten swiftly when opening, plump softly when closing
        val pylClosure = (1f - pylOpen).coerceIn(0f, 1f)
        rawWeights[10] = (pylClosure * pylClosure * (1.35f - 0.35f * pylClosure)).coerceIn(0f, 1f)
        // [11] SK_Duodenum_Segmentation: independent 11.5 cpm intestinal segmentation
        val duodSegWave = 0.5f + 0.5f * sin(duodPhase)
        rawWeights[11] = (duodSegWave * (0.28f + emptyingFlow * 0.52f) * motionScale.coerceIn(0.2f, 1.3f)).coerceIn(0f, 0.90f)
        // [12] SK_Esophagus_Hiatus_Swallow
        val hiatusSwallow = (esoStrength * 0.85f + ((cardiaOpen - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.20f) * motionScale.coerceIn(0.3f, 1.3f)
        rawWeights[12] = hiatusSwallow.coerceIn(0f, 1f)

        val activeMorphCount = enforceActiveMorphBudget(rawWeights, GastricDeformationFrame.MAX_ACTIVE_MORPHS)

        // Cardia collar stays gently cushioned (0.82 rest instead of tight 0.65 -> eliminates center black pinch ring!)
        val swallowCardiaScale = 0.82f + ((cardiaOpen - 0.16f) / 0.84f).coerceIn(0f, 1f) * 0.58f
        val cardiaCollarScale = swallowCardiaScale.coerceIn(0.80f, 1.42f)

        val breathCycle = sin(t * (2.0 * PI / 4.2).toFloat()) * motionScale.coerceIn(0.2f, 1.4f)
        val fundusRelaxScale = (1.0f + distensionNorm * 0.24f).coerceIn(1.0f, 1.25f)
        val fundusBreathPitchRad = breathCycle * 0.022f

        val esoU = esophagusWaveU.coerceIn(0f, 1f)
        val hiatusSwallowBell = exp(-((esoU - contract.cardiaJunction.hiatusU) / 0.14f).let { it * it })
        val thoracicSwallowBell = exp(-((esoU - 0.58f) / 0.24f).let { it * it })
        val esophHiatusPinch = (esoStrength * hiatusSwallowBell * 0.70f + (0.5f + 0.5f * breathCycle) * 0.12f).coerceIn(0f, 1f)
        val esophThoracicPinch = (esoStrength * thoracicSwallowBell * 0.80f).coerceIn(0f, 1f)

        val bodyGc = if (reuseBuffers) scratchBodyGc else FloatArray(3)
        if (isV2) {
            bodyGc[0] = peristalticBell(0.180f, 0.048f)
            bodyGc[1] = peristalticBell(0.245f, 0.050f)
            bodyGc[2] = peristalticBell(0.315f, 0.050f)
        } else {
            bodyGc[0] = peristalticBell(0.30f, 0.08f)
            bodyGc[1] = peristalticBell(0.42f, 0.085f)
            bodyGc[2] = peristalticBell(0.54f, 0.085f)
        }
        val antrumGc = if (reuseBuffers) scratchAntrumGc else FloatArray(3)
        if (isV2) {
            antrumGc[0] = peristalticBell(0.415f, 0.036f)
            antrumGc[1] = peristalticBell(0.455f, 0.034f)
            antrumGc[2] = peristalticBell(0.490f, 0.028f)
        } else {
            antrumGc[0] = peristalticBell(0.68f, 0.065f)
            antrumGc[1] = peristalticBell(0.74f, 0.065f)
            antrumGc[2] = peristalticBell(0.80f, 0.055f)
        }
        val antrumLc = if (reuseBuffers) scratchAntrumLc else FloatArray(3)
        antrumLc[0] = antrumGc[0] * 0.55f
        antrumLc[1] = antrumGc[1] * 0.55f
        antrumLc[2] = antrumGc[2] * 0.60f

        // FIX Pylorus double-collapse: SK_Pylorus_Closed_Stellate handles full smooth 6-cushion closure;
        // DEF_Pylorus_Ring adds ONLY subtle muscular torus thickening when antral wave arrives (0.86..1.10, NEVER 0.22!)
        val antralPush = antrumGc[2]
        val pylRingScale = (0.90f + pylOpen * 0.16f - antralPush * 0.08f).coerceIn(0.84f, 1.12f)
        val pyloricCanalScale = (0.94f + pylOpen * 0.08f).coerceIn(0.92f, 1.04f)
        val duodTone = (0.25f + emptyingFlow * 0.45f)

        val segAmp = (0.040f + emptyingFlow * 0.035f) * motionScale.coerceIn(0.2f, 1.3f)
        val duodenumSegmentScales = if (reuseBuffers) scratchDuodScales else FloatArray(7)
        for (idx in 0 until 7) {
            val spatialPhase = idx * 1.65f
            val bulbDamp = if (idx == 0) 0.45f else 1.0f
            duodenumSegmentScales[idx] = (1.0f - sin(duodPhase - spatialPhase) * segAmp * bulbDamp).coerceIn(0.91f, 1.07f)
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
            angulusFlexRad = (peristalticBell(contract.landmarks.angulusS, if (isV2) 0.042f else 0.07f) * 0.09f),
            antrumRingGcConstrict = antrumGc,
            antrumRingLcConstrict = antrumLc,
            pylorusRingScale = pylRingScale,
            pyloricCanalScale = pyloricCanalScale,
            duodenumTone = duodTone,
            duodenumSegmentScales = duodenumSegmentScales,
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
}
