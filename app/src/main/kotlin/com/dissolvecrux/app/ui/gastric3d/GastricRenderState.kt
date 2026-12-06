package com.dissolvecrux.app.ui.gastric3d

import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-JVM skeletal drive signals for all 28 `DEF_*` bones in `ARM_Stomach_Master` (§4.3).
 *
 * Hard physiological invariant: `DEF_Fundus_Base` and `DEF_Fundus_Dome` are driven EXCLUSIVELY
 * by vagovagal receptive relaxation (`fundusRelaxScale`) and gentle respiratory sway
 * (`fundusBreathPitchRad`) — NEVER by peristalsis (`fundusPeristalsisDrive == 0f`).
 */
data class GastricBoneDriveSignals(
    val esophSwallowPinch: Float,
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
    val duodenumTone: Float,
) {
    /** Returns the deterministic radial scale multiplier for any canonical `DEF_*` bone name. */
    fun radialScaleForBone(boneName: String): Float = when (boneName) {
        "DEF_Esoph_01" -> (1f - esophSwallowPinch * 0.28f).coerceIn(0.60f, 1.15f)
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
        "DEF_Duod_Bulb", "DEF_Duod_D2" -> (1f - duodenumTone * 0.12f).coerceIn(0.85f, 1.10f)
        else -> 1.0f
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GastricBoneDriveSignals) return false
        return esophSwallowPinch == other.esophSwallowPinch &&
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
            duodenumTone == other.duodenumTone
    }

    override fun hashCode(): Int {
        var r = esophSwallowPinch.hashCode()
        r = 31 * r + cardiaCollarScale.hashCode()
        r = 31 * r + fundusRelaxScale.hashCode()
        r = 31 * r + pylorusRingScale.hashCode()
        r = 31 * r + bodyGcConstrict.contentHashCode()
        r = 31 * r + antrumRingGcConstrict.contentHashCode()
        return r
    }
}

/**
 * Packed `FLOAT4` uniform arrays aligned 1:1 with Filament `stomach_mucosa` & `gastric_fluid` (§5.2).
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
    @Volatile var stationPos: Float = 2.0f       // 0=Cardia, 1=Fundus, 2=Body, 3=Angle, 4=Antrum, 5=Pylorus
    @Volatile var bodyZone: Float = 0.50f        // 0=Upper, 0.5=Mid, 1=Lower Gastric Body
    @Volatile var lookYaw: Float = 0.0f          // Additive touch-drag yaw offset (radians)
    @Volatile var lookPitch: Float = 0.0f        // Additive touch-drag pitch offset (radians)
    @Volatile var camShakeX: Float = 0.0f
    @Volatile var camShakeY: Float = 0.0f
    @Volatile var camRollRad: Float = 0.0f
    @Volatile var reverbWet: Float = 0.35f
    @Volatile var bubbleActivity: Float = 0.25f
    @Volatile var reducedMotion: Boolean = false

    // Audio-reactive dynamics & 4-wall preset parameters
    @Volatile var audioEnvelope: Float = 0.18f
    @Volatile var rugaeAmplitude: Float = 0.22f
    @Volatile var peristalsisPhase: Float = 0.0f
    @Volatile var pylorusAperture: Float = 0.65f
    @Volatile var bodyWallPreset: Int = 0        // 0=Panoramic, 1=Greater, 2=Lesser, 3=Anterior, 4=Posterior

    // Coupled Organ Motility (Esophagus/Cardia LES <-> Fundus Accommodation <-> Peristaltic Ring <-> Pylorus)
    @Volatile var rugaeContraction: Float = 0.16f
    @Volatile var peristalsisWaveS: Float = 0.45f
    @Volatile var peristalsisWaveStrength: Float = 0.24f
    @Volatile var cardiaAperture: Float = 0.22f
    @Volatile var esophagusWaveU: Float = 0.85f
    @Volatile var esophagusWaveStrength: Float = 0.0f
    @Volatile var cavityDistension: Float = 0.0f
    @Volatile var audioBeatPulse: Float = 0.0f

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

    /**
     * Synthesizes a pure-JVM [GastricDeformationFrame] snapshot aligned with `00_master_blueprint.md`
     * §4.3–4.4 & §5.2. Strictly enforces:
     * 1. Fundus zero-peristalsis invariant (`DEF_Fundus_*` and `SK_Fundus_ReceptiveRelax` receive 0 wave drive).
     * 2. Active Shape Key cap (`<= 6` non-zero weights per frame).
     * 3. Slosh tilt cap (`±2.5°` / `±0.002 m`) and J-turn shaft visibility rule (`|stationPos - 1.0| < 0.55`).
     */
    fun buildDeformationFrame(
        contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
    ): GastricDeformationFrame {
        val t = timeSec
        val motionScale = if (reducedMotion) 0.35f else 1.0f
        val distension = cavityDistension.coerceIn(0f, 0.28f)
        val distensionNorm = (distension / 0.28f).coerceIn(0f, 1f)
        val pylOpen = pylorusAperture.coerceIn(0f, 1f)
        val cardiaOpen = cardiaAperture.coerceIn(0f, 1f)
        val esoStrength = esophagusWaveStrength.coerceIn(0f, 1f)
        val waveS = peristalsisWaveS.coerceIn(0.24f, contract.landmarks.pylorusS)
        val waveStrength = peristalsisWaveStrength.coerceIn(0f, 1f) * motionScale
        val rugaePinchDrive = (rugaeContraction.coerceIn(0f, 1f) * 0.65f +
            audioBeatPulse.coerceIn(0f, 1f) * 0.25f +
            clench.coerceIn(0f, 1f) * 0.15f) * motionScale

        // J-turn retroflexed shaft visibility strictly inside |stationPos - 1.0| < 0.55 (§3.4)
        val distFromFundus = abs(stationPos.coerceIn(0f, 5f) - 1.0f)
        val jTurnVis = if (distFromFundus < GastricAnatomyContract.JTURN_VISIBILITY_RADIUS) {
            val u = (1f - distFromFundus / GastricAnatomyContract.JTURN_VISIBILITY_RADIUS).coerceIn(0f, 1f)
            u * u * (3f - 2f * u)
        } else {
            0f
        }

        // Exact SI-meter horizontal gravity-locked fluid surface Y
        val rawFluidY = fluidLevelY
        val fluidYM = if (rawFluidY.isFinite() && rawFluidY in -0.090f..0.010f) {
            rawFluidY.coerceIn(contract.landmarks.fundusFloorY, -0.0120f)
        } else {
            contract.fluidYForVolumeMl(fluidVolumeMl)
        }

        // Slosh tilt strictly capped at ±2.5° (±0.043633 rad) and ±0.002 m vertical perturbation (§3.3)
        val cappedSloshRad = sloshTilt.coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
            GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
        ) * motionScale
        val sloshVertM = (sin(cappedSloshRad) * 0.045f).coerceIn(
            -GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
            GastricAnatomyContract.MAX_SLOSH_VERTICAL_M,
        )

        // Traveling peristaltic Gaussian bells strictly gated by contract.peristalsisMobilityForS(s)
        // (strictly 0.0 in Fundus s <= 0.21!)
        fun peristalticBell(centerS: Float, sigma: Float): Float {
            val mobility = contract.peristalsisMobilityForS(centerS)
            if (mobility <= 0f) return 0f
            val d = (waveS - centerS) / sigma
            return (waveStrength * mobility * exp(-d * d)).coerceIn(0f, 1f)
        }

        val rawWeights = FloatArray(GastricAnatomyContract.SHAPE_KEY_COUNT)
        // [0] SK_Fundus_ReceptiveRelax: ONLY vagovagal receptive relaxation (ZERO wave drive!)
        rawWeights[0] = distensionNorm
        // [1] SK_Cardia_BolusExpand: LES dilation during swallow
        rawWeights[1] = (((cardiaOpen - 0.18f) / 0.82f).coerceIn(0f, 1f) * 0.85f + esoStrength * 0.15f).coerceIn(0f, 1f)
        // [2..5] 4 quadrature traveling peristalsis phases (Upper Body -> Lower Body -> Mid Antrum -> Pre-Pyloric)
        rawWeights[2] = peristalticBell(0.34f, 0.085f)
        rawWeights[3] = peristalticBell(0.52f, 0.095f)
        rawWeights[4] = peristalticBell(0.72f, 0.075f)
        rawWeights[5] = peristalticBell(0.81f, 0.055f)
        // [6] SK_Rugae_Compress_Pinch & [7] SK_Rugae_Dilate_Stretch
        rawWeights[6] = (rugaePinchDrive * (1f - distensionNorm * 0.55f)).coerceIn(0f, 1f)
        rawWeights[7] = (distensionNorm * (1f - rugaePinchDrive * 0.35f)).coerceIn(0f, 1f)
        // [8..9] Autonomous quadrature micro-stagger living fold ripple
        val microDrive = (0.12f + rugaeAmplitude.coerceIn(0f, 1f) * 0.38f) * motionScale
        rawWeights[8] = (0.5f * (1f + sin(t * 1.15f)) * microDrive).coerceIn(0f, 0.65f)
        rawWeights[9] = (0.5f * (1f + cos(t * 1.15f)) * microDrive).coerceIn(0f, 0.65f)
        // [10] SK_Pylorus_Closed_Stellate: smooth open oval -> tight 9-pleat stellate rosette
        rawWeights[10] = (1f - pylOpen).coerceIn(0f, 1f)

        // Enforce <= 6 simultaneous active morphs per frame (§4.4)
        val activeMorphCount = enforceActiveMorphBudget(rawWeights, GastricDeformationFrame.MAX_ACTIVE_MORPHS)

        // Compute 28-bone drive signals (Fundus strictly decoupled from peristalsis!)
        val restCardiaScale = 0.65f + jTurnVis * (0.94f - 0.65f)
        val swallowCardiaScale = 0.65f + ((cardiaOpen - 0.16f) / 0.84f).coerceIn(0f, 1f) * 0.80f
        val cardiaCollarScale = maxOf(restCardiaScale, swallowCardiaScale).coerceIn(0.65f, 1.45f)

        val fundusRelaxScale = (1.0f + distensionNorm * 0.24f).coerceIn(1.0f, 1.25f)
        val fundusBreathPitchRad = (sin(t * (2.0 * PI / 4.2).toFloat()) * 0.022f * motionScale)

        val bodyGc = floatArrayOf(
            peristalticBell(0.30f, 0.08f),
            peristalticBell(0.42f, 0.085f),
            peristalticBell(0.54f, 0.085f),
        )
        val antrumGc = floatArrayOf(
            peristalticBell(0.68f, 0.065f),
            peristalticBell(0.74f, 0.065f),
            peristalticBell(0.80f, 0.055f),
        )
        val antrumLc = floatArrayOf(
            antrumGc[0] * 0.55f,
            antrumGc[1] * 0.55f,
            antrumGc[2] * 0.60f,
        )
        val pylRingScale = (0.22f + pylOpen * 0.98f).coerceIn(0.22f, 1.22f)

        val boneDrives = GastricBoneDriveSignals(
            esophSwallowPinch = esoStrength,
            cardiaCollarScale = cardiaCollarScale,
            fundusRelaxScale = fundusRelaxScale,
            fundusBreathPitchRad = fundusBreathPitchRad,
            fundusPeristalsisDrive = 0.0f,
            bodyGcConstrict = bodyGc,
            bodyAntPostConstrict = bodyGc[1],
            angulusFlexRad = (peristalticBell(contract.landmarks.angulusS, 0.07f) * 0.09f),
            antrumRingGcConstrict = antrumGc,
            antrumRingLcConstrict = antrumLc,
            pylorusRingScale = pylRingScale,
            duodenumTone = (0.25f + fluidEmptyingFlow.coerceIn(0f, 1f) * 0.45f),
        )

        val led = contract.optics.ledOffsetVec
        val uniforms = GastricShaderUniformPacks(
            timeAudio = floatArrayOf(t, audioEnvelope.coerceIn(0f, 1f), rugaeAmplitude.coerceIn(0f, 1f), audioBeatPulse.coerceIn(0f, 1f)),
            peristalsisParams = floatArrayOf(waveS, waveStrength, peristalsisPhase, rugaeContraction.coerceIn(0f, 1f)),
            sphincterParams = floatArrayOf(pylOpen, cardiaOpen, esophagusWaveU.coerceIn(0f, 1f), esoStrength),
            fluidChem = floatArrayOf(
                fluidColorTintR.coerceIn(0f, 1f),
                fluidColorTintG.coerceIn(0f, 1f),
                fluidColorTintB.coerceIn(0f, 1f),
                fluidTurbidity.coerceIn(0f, 1f),
            ),
            fluidDynamics = floatArrayOf(fluidYM, cappedSloshRad, fluidCarbonation.coerceIn(0f, 1f), fluidEmptyingFlow.coerceIn(0f, 1f)),
            scopeLight0 = floatArrayOf(led.x, led.y, led.z, distension),
        )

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
