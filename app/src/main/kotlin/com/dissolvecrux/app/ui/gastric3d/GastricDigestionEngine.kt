package com.dissolvecrux.app.ui.gastric3d

import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.audio.AudioSpectrumAnalyzer
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.ui.gastric3d.anatomy.AnatVec3
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interactive digestive actions supported by [GastricDigestionEngine].
 */
enum class GastricIngestAction {
    /** 喝水: +120 mL clear water via Cardia/Magenstrasse, buffers pH briefly, dilutes turbidity, rapid liquid emptying. */
    DRINK_WATER,

    /** 喝可乐: +150 mL dark amber carbonated cola, pH ~2.5, intense CO2 degassing & fundic gas distension. */
    DRINK_COLA,

    /** 吃米饭: cohesive white-cream starchy rice boluses -> acid/amylase softening -> retropulsion -> creamy chyme -> duodenum. */
    EAT_RICE,

    /** 吃食物: multi-piece savory protein/fat meal -> strong HCl/pepsin surge -> prolonged retropulsion -> CCK-paced emptying. */
    EAT_MEAL,

    /** 分泌胃液: stimulates maximal parietal/chief secretion surge + acid droplets -> drops pH -> accelerates breakdown (~1.8x). */
    SECRETE_ACID,

    /** 促进排空: triggers high-amplitude antral systole + synchronized wide pyloric opening squirt into Duodenum. */
    TRIGGER_EMPTYING,

    /** 恢复空腹: cleanly resets to healthy fasting baseline (~25 mL clear mucus, pH 1.8, 0 boluses). */
    RESET_FASTING,
}

/**
 * Six-stage clinical digestive motility phase displayed in the endoscopy & full-screen HUD.
 */
enum class GastricDigestionPhase {
    /** 空腹静息: ~25 mL clear mucus, basal 3.0 cpm slow wave. */
    FASTING_REST,

    /** 吞咽进入: esophageal peristalsis & swallow-induced Cardia (LES) relaxation. */
    SWALLOWING_ENTRY,

    /** 容受舒张: vagovagal receptive relaxation & fundic accommodation of ingested volume/gas. */
    RECEPTIVE_RELAXATION,

    /** 胃酸分泌: active parietal HCl & chief-cell pepsinogen secretion surge. */
    ACID_SECRETION,

    /** 胃窦研磨: vigorous antral systole & retropulsion triturating solids against closed pylorus. */
    ANTRAL_GRINDING,

    /** 幽门排空: phase-locked transpyloric squirts of liquefied chyme & fluid into Duodenum. */
    PYLORIC_EMPTYING,
}

/**
 * Visual and physical material class of a 3D luminal particle in [GastricDigestionEngine].
 */
enum class GastricBolusKind(val typeId: Float) {
    WATER_STREAM(0f),
    COLA_FIZZ(1f),
    RICE_BOLUS(2f),
    MEAL_BOLUS(3f),
    CHYME_GLOB(4f),
    ACID_DROPLET(5f),
    CO2_BUBBLE(6f),
}

/**
 * Immutable world-space snapshot of a single 3D swallowed bolus, chyme glob, liquid stream,
 * acid droplet, or effervescent CO2 bubble along the Esophagus -> Stomach -> Duodenum tract.
 */
data class GastricBolusParticle(
    val id: Int,
    val active: Boolean,
    val x: Float,
    val y: Float,
    val z: Float,
    val radius: Float,
    /** Normalized tract progress: Esophagus [-0.35..0], Cardia 0, Stomach [0..0.855], Pylorus 0.855, Duodenum [0.855..1.0]. */
    val s: Float,
    val kind: GastricBolusKind,
    /** Breakdown progress: 0.0 = intact freshly swallowed bolus .. 1.0 = fully liquefied chyme/fluid. */
    val dissolve: Float,
    /** Axial elongation & radial compression (0..1) while squeezing through Cardia (LES) or Pyloric Ring. */
    val squish: Float,
    /** Organic wobble phase in radians. */
    val phase: Float,
    /** Base sRGB albedo tint (0..1). */
    val colorR: Float,
    val colorG: Float,
    val colorB: Float,
    val colorA: Float,
    /** Unit flow travel tangent for directional elongation along Esophagus/Stomach/Pylorus/Duodenum. */
    val tangentX: Float,
    val tangentY: Float,
    val tangentZ: Float,
)

/**
 * Complete pure-JVM snapshot of coupled audio-reactive motility, dynamic fluid pool optics,
 * and clinical digestive / fullness telemetry emitted by [GastricDigestionEngine].
 */
data class GastricDigestionSnapshot(
    // 1. Coupled Audio-Reactive Motility & Sphincter Mechanics
    val rugaeUndulation: Float,
    val rugaeContraction: Float,
    val peristalsisPhase: Float,
    val peristalsisWaveS: Float,
    val peristalsisWaveStrength: Float,
    val cardiaAperture: Float,
    val esophagusWaveU: Float,
    val esophagusWaveStrength: Float,
    val pylorusAperture: Float,
    val cavityDistension: Float,
    val audioEnvelope: Float,
    val audioBeatPulse: Float,
    val audioSyncPercent: Int,
    val waveFreq: Float,
    // 2. Dynamic Fluid Pool Composition & Flow
    val fluidLevelNormalized: Float,
    val fluidLevelY: Float,
    val fluidColorTintR: Float,
    val fluidColorTintG: Float,
    val fluidColorTintB: Float,
    val fluidTurbidity: Float,
    val fluidCarbonation: Float,
    val fluidEmptyingFlow: Float,
    val fluidSloshTilt: Float,
    val bubbleActivity: Float,
    // 3. Digestive Physiology & Fullness Telemetry
    val phase: GastricDigestionPhase,
    val totalVolumeMl: Float,
    val fluidVolumeMl: Float,
    val solidVolumeMl: Float,
    val chymeMassGrams: Float,
    val emptiedVolumeMl: Float,
    val capacityPercent: Int,
    val digestionProgressPercent: Int,
    val acidSecretionMlPerMin: Float,
    val emptyingRateMlPerMin: Float,
    val intragastricGasMl: Float,
    val luminalPh: Float,
    val intraluminalPressureMmHg: Float,
    val slowWaveCpm: Float,
    val duodenalSegmentationPhase: Float = 0.0f,
    val duodenalSegmentationCpm: Float = 11.5f,
    val secondaryWaveS: Float = 0.18f,
    val breathPhaseWave: Float = 0.0f,
    val antralSystole: Float = 0.0f,
    val duodSurge: Float = 0.5f,
    val heartRateBpm: Int,
    val coreTempC: Float,
    val bolusCount: Int,
    val chymeCount: Int,
    val co2BubbleCount: Int,
    val activeParticleCount: Int,
    val colaFizzPercent: Int,
    val waterMl: Float,
    val colaMl: Float,
    val riceGrams: Float,
    val mealGrams: Float,
    val secretedAcidMl: Float,
    val activeContents: String,
    val lastAction: GastricIngestAction?,
    val lastActionElapsedSec: Float,
    val timeSec: Float,
)

/**
 * Pure-JVM Coupled Gastric Digestion, Audio-Reactive Motility & 3D Bolus-to-Chyme Physics Engine.
 *
 * Strictly zero Android / OpenGL ES / Filament imports so unit tests can execute the full digestive
 * pipeline deterministically on standard JVM. World-space 3D trajectories operate in glTF/Filament
 * Y-Up SI meters querying [GastricAnatomyContract]'s centerline, 4-quadrant radii, Cardia/Angle-of-His
 * junction, and distal Esophagus spline so every swallowed particle stays strictly inside the lumen.
 *
 * Physiological parameters are calibrated to clinical GI physiology (NCBI StatPearls, Chicago HRM,
 * 3.0 cpm ICC slow wave, <1-2 mm antral sieving & retropulsion, 2-5 mL transpyloric squirts,
 * and vagovagal receptive relaxation) with interactive real-time time-compression (~15-45 s full
 * observable digestion cycle).
 */
class GastricDigestionEngine(
    initialTimeSec: Float = 0.6f,
    val contract: GastricAnatomyContract = GastricAnatomyContract.DEFAULT,
) {
    companion object {
        const val MAX_BOLUS_PARTICLES: Int = 64
        const val BOLUS_INSTANCE_FLOATS: Int = 16
        const val BOLUS_BUFFER_FLOATS: Int = MAX_BOLUS_PARTICLES * BOLUS_INSTANCE_FLOATS

        const val FASTING_FLUID_ML: Float = 85f
        const val MAX_CAPACITY_ML: Float = 1200f
        const val PYLORUS_AXIAL_S: Float = 0.5205f
        const val DUODENAL_SEGMENTATION_CPM: Float = 11.5f

        private const val FASTING_GAS_ML: Float = 28f
        private const val MAX_GAS_ML: Float = 380f
        private const val FASTING_PH: Float = 1.8f
        private const val BASAL_SECRETION_ML_PER_MIN: Float = 0.8f
        private const val BASAL_PRESSURE_MMHG: Float = 6.5f

        private const val CARDIA_EXIT_S: Float = 0.0f

        private const val DISSOLVE_SIEVING_THRESHOLD: Float = 0.72f
        private const val BOOSTED_DISSOLVE_THRESHOLD: Float = 0.50f
        private const val PYLORUS_PASS_APERTURE: Float = 0.45f

        // Real-time interactive compression for stimulated gastric secretion above basal equilibrium
        private const val SECRETION_TIME_SCALE: Float = 12.0f

        private const val TWO_PI: Float = (2.0 * PI).toFloat()
    }

    private class ViscoSpring(initial: Float = 0f) {
        var value: Float = initial
        var velocity: Float = 0f

        fun reset(v: Float) {
            value = v
            velocity = 0f
        }

        fun step(
            target: Float,
            dt: Float,
            stiffnessIn: Float,
            stiffnessOut: Float,
            dampingRatio: Float,
        ): Float {
            val k = if (target >= value) stiffnessIn else stiffnessOut
            val c = 2f * dampingRatio * sqrt(k)
            val accel = k * (target - value) - c * velocity
            velocity += accel * dt
            value += velocity * dt
            return value
        }
    }

    private class MutableParticle(val id: Int) {
        var active: Boolean = false
        var kind: GastricBolusKind = GastricBolusKind.WATER_STREAM
        var originKind: GastricBolusKind = GastricBolusKind.WATER_STREAM
        var s: Float = -0.30f
        var sVel: Float = 0f
        var radialG: Float = 0f
        var radialA: Float = 0f
        var orbitAngle: Float = 0f
        var orbitSpeed: Float = 0.6f
        var radius: Float = 0.0030f
        var baseRadius: Float = 0.0030f
        var dissolve: Float = 0f
        var squish: Float = 0f
        var phase: Float = 0f
        var ageSec: Float = 0f
        var delaySec: Float = 0f
        var targetLandingS: Float = 0.28f
        var magenstrasseShortcut: Boolean = false
        var retropulsionCount: Int = 0
        var volumeMl: Float = 6f
        var countedEmptied: Boolean = false
        var bubbleY: Float = -0.070f
        var acidStartY: Float = -0.025f
        var clingingWall: Boolean = false
        var wallTheta: Float = 0f
        var colorR: Float = 0.85f
        var colorG: Float = 0.90f
        var colorB: Float = 0.94f
        var colorA: Float = 0.72f
        var x: Float = 0f
        var y: Float = 0f
        var z: Float = 0f
        var tangentX: Float = 0f
        var tangentY: Float = -1f
        var tangentZ: Float = 0f
    }

    // Deterministic zero-alloc LCG for organic bolus spread & wobble reproducibility
    private var rngState: Int = 0x517CC1B7

    private fun nextRand01(): Float {
        rngState = rngState * 1664525 + 1013904223
        return ((rngState ushr 8) and 0xFFFFFF).toFloat() / 16777216f
    }

    private fun nextRandRange(lo: Float, hi: Float): Float = lo + (hi - lo) * nextRand01()

    // Reusable spectrum scratch buffer for zero-alloc AudioTelemetrySnapshot stepping
    private val spectrumScratch = FloatArray(AudioSpectrumAnalyzer.BAND_COUNT)

    // Fixed-capacity 3D particle pool (zero per-frame allocations)
    private val pool: Array<MutableParticle> = Array(MAX_BOLUS_PARTICLES) { MutableParticle(it) }

    // Cached Cardia, Pylorus & Duodenum geometry anchors from GastricAnatomyContract (pure-JVM SI meters)
    private val cardiaCenter: AnatVec3 = contract.cardiaJunction.collarCenterVec
    private val esoAxis: AnatVec3 = contract.cardiaJunction.esoAxisUnit
    private val esoUAxis: AnatVec3 = contract.cardiaJunction.esophagusBasis().first
    private val esoVAxis: AnatVec3 = contract.cardiaJunction.esophagusBasis().second
    private val poolEntryS: Float = if (contract.isV2) 0.125f else 0.22f
    private val peristalsisStartS: Float = contract.effectivePeristalsisStartS + if (contract.isV2) 0.022f else 0.030f
    private val bodyEndS: Float = if (contract.isV2) 0.355f else 0.60f
    private val angulusS: Float = contract.landmarks.angulusS
    private val antrumStartS: Float = if (contract.isV2) 0.405f else 0.64f
    private val pylorusEntryS: Float = contract.effectivePylorusEntryS
    private val pylorusS: Float = contract.landmarks.pylorusS
    private val pylorusExitS: Float = contract.effectivePylorusExitS
    private val superiorFlexureS: Float = contract.effectiveSuperiorFlexureS
    private val majorPapillaS: Float = contract.effectiveMajorPapillaS
    private val inferiorFlexureS: Float = contract.effectiveInferiorFlexureS
    private val duodenumExitS: Float = (contract.landmarks.duodenumEndS - 0.01f).coerceAtLeast(pylorusExitS + 0.05f)
    private val retropulsionZoneS: Float = if (contract.isV2) 0.478f else 0.795f
    private val prePylorusClampS: Float = if (contract.isV2) (pylorusEntryS - 0.008f) else 0.836f
    private val prePylorusLiquidGateS: Float = if (contract.isV2) (pylorusEntryS - 0.020f) else 0.815f

    // Simulation clock & dual-frequency GI pacemaker phases (3.0 cpm Gastric vs 11.5 cpm Duodenal)
    private var timeSec: Float = initialTimeSec
    private var peristalsisPhase: Float = 0.0f
    private var waveCycle: Float = 0.15f // 0..1 maps to peristalsisWaveS in [peristalsisStartS .. pylorusEntryS]
    private var pylorusCyclePhase: Float = 0.35f
    private var duodenalSegmentationPhase: Float = 0.0f
    private var duodenalSegmentationCpm: Float = DUODENAL_SEGMENTATION_CPM
    private var breathCycle01: Float = 0.12f // ~0.22 Hz (4.5 s) asymmetric diaphragmatic breathing phase

    // Smooth Fast-Attack / Slow-Release Audio EMA (low-frequency + RMS loudness, zero high-freq jitter!)
    private var prevLowBass: Float = 0f
    private var prevOverall: Float = 0f
    private var audioEma: Float = 0.08f
    private var audioBeatPulse: Float = 0f
    private var audioSyncSmoothed: Float = 0f
    private var hrPulsePhase: Float = 0f
    var hrPulseWave: Float = 0f
        private set
    var breathPhaseWave: Float = 0f
        private set
    var duodSurge: Float = 0.5f
        private set

    // Luminal chemical & volumetric compartments
    private var basalMucusMl: Float = FASTING_FLUID_ML
    private var waterMl: Float = 0f
    private var colaMl: Float = 0f
    private var secretedAcidMl: Float = 0f
    private var riceGrams: Float = 0f
    private var mealGrams: Float = 0f
    private var riceChymeFraction: Float = 0f // 0..1 bulk breakdown progress of rice mass
    private var mealChymeFraction: Float = 0f // 0..1 bulk breakdown progress of meal mass
    private var emptiedVolumeMl: Float = 0f
    private var intragastricGasMl: Float = FASTING_GAS_ML
    private var luminalPh: Float = FASTING_PH

    // Active physiological stimulus timers & counters
    private var swallowActiveSec: Float = 0f
    private var esophagusWaveU: Float = 1f
    private var esophagusWaveStrength: Float = 0f
    private var acidBoostSec: Float = 0f
    private var emptyingBoostSec: Float = 0f
    private var recentRetropulsionSec: Float = 0f
    private var co2SpawnAccumSec: Float = 0f
    private var acidDropSpawnAccumSec: Float = 0f
    private var emptyingJetAccumSec: Float = 0f
    private var baselineBubbleAccumSec: Float = 0f
    private var ingestedSinceResetMl: Float = 0f

    private var lastAction: GastricIngestAction? = null
    private var lastActionElapsedSec: Float = 99f

    // Smooth viscoelastic motility & optical springs
    private val audioEnvSpring = ViscoSpring(0.10f)
    private val rugaeUndulationSpring = ViscoSpring(0.22f)
    private val rugaeContractionSpring = ViscoSpring(0.18f)
    private val waveStrengthSpring = ViscoSpring(0.56f)
    private val antralSystoleSpring = ViscoSpring(0.0f)
    private val waveFreqSpring = ViscoSpring(0.92f)
    private val cardiaApertureSpring = ViscoSpring(0.16f)
    private val pylorusApertureSpring = ViscoSpring(0.76f)
    private val cavityDistensionSpring = ViscoSpring(0.0f)

    private val fluidLevelNormSpring = ViscoSpring(0.35f)
    private val fluidYMSpring = ViscoSpring(contract.landmarks.fastingFluidY)
    private val fluidTintRSpring = ViscoSpring(0.86f)
    private val fluidTintGSpring = ViscoSpring(0.90f)
    private val fluidTintBSpring = ViscoSpring(0.92f)
    private val fluidTurbiditySpring = ViscoSpring(0.07f)
    private val fluidCarbonationSpring = ViscoSpring(0.0f)
    private val fluidEmptyingFlowSpring = ViscoSpring(0.0f)
    private val fluidSloshSpring = ViscoSpring(0.0f)
    private val bubbleActivitySpring = ViscoSpring(0.18f)

    private val acidSecretionSpring = ViscoSpring(BASAL_SECRETION_ML_PER_MIN)
    private val emptyingRateSpring = ViscoSpring(0.0f)
    private val slowWaveCpmSpring = ViscoSpring(3.0f)
    private val heartRateSpring = ViscoSpring(66f)
    private val coreTempSpring = ViscoSpring(37.0f)
    private val igpSpring = ViscoSpring(BASAL_PRESSURE_MMHG)

    // Derived live motility wave coordinates (strictly downstream of non-peristaltic Fundus)
    private var peristalsisWaveS: Float = mapWaveCycleToS(0.15f)
    private var secondaryWaveS: Float = mapWaveCycleToS(0.67f)
    private var currentPhase: GastricDigestionPhase = GastricDigestionPhase.FASTING_REST

    init {
        breathPhaseWave = evaluateAsymmetricBreathWave(breathCycle01)
        hrPulseWave = evaluateCardiacDoublePeak(hrPulsePhase)
        seedLivingFastingMicroDetails(contract.landmarks.fastingFluidY)
    }

    private fun mapWaveCycleToS(cycle01: Float): Float {
        val c = ((cycle01 % 1f) + 1f) % 1f
        // Physiological distal acceleration as peristaltic ring enters Antrum (antral systole)
        val curved = 0.76f * c + 0.24f * c * c
        return (peristalsisStartS + curved * (pylorusEntryS - peristalsisStartS))
            .coerceIn(peristalsisStartS, pylorusEntryS)
    }

    /** Asymmetric diaphragmatic breathing curve (~0.22 Hz / 4.5 s): 1.8 s forceful inhale -> 2.16 s elastic exhale -> 0.54 s pause. */
    private fun evaluateAsymmetricBreathWave(phase01: Float): Float {
        val u = ((phase01 % 1f) + 1f) % 1f
        return when {
            u < 0.40f -> {
                val f = u / 0.40f
                val rise = sin(f * (PI * 0.5).toFloat()).pow(1.22f)
                -0.88f + 1.88f * rise
            }
            u < 0.88f -> {
                val f = (u - 0.40f) / 0.48f
                val decay = 0.5f * (1f + cos(f * PI.toFloat()))
                val elastic = decay.pow(1.30f)
                -0.88f + 1.88f * elastic
            }
            else -> {
                val f = (u - 0.88f) / 0.12f
                -0.88f - 0.06f * sin(f * PI.toFloat())
            }
        }.coerceIn(-1f, 1f)
    }

    /** Authentic cardiac/aortic double-peak pulse: sharp systolic peak + incisura notch + secondary dicrotic recoil. */
    private fun evaluateCardiacDoublePeak(phaseRad: Float): Float {
        val u = (((phaseRad / TWO_PI) % 1f) + 1f) % 1f
        val dSys = (u - 0.14f) / 0.052f
        val systolic = exp(-dSys * dSys)
        val dNotch = (u - 0.255f) / 0.032f
        val notch = -0.18f * exp(-dNotch * dNotch)
        val dDic = (u - 0.345f) / 0.072f
        val dicrotic = 0.42f * exp(-dDic * dDic)
        val baseline = -0.30f + 0.12f * cos((u - 0.22f) * TWO_PI)
        return (systolic * 1.22f + notch + dicrotic + baseline).coerceIn(-1f, 1f)
    }

    // =========================================================================
    // PUBLIC ACTIONS & SIMULATION STEP API
    // =========================================================================

    /** Resets the entire digestive system cleanly to healthy fasting baseline (~25 mL, pH 1.8). */
    fun resetFasting() {
        basalMucusMl = FASTING_FLUID_ML
        waterMl = 0f
        colaMl = 0f
        secretedAcidMl = 0f
        riceGrams = 0f
        mealGrams = 0f
        riceChymeFraction = 0f
        mealChymeFraction = 0f
        emptiedVolumeMl = 0f
        intragastricGasMl = FASTING_GAS_ML
        luminalPh = FASTING_PH
        ingestedSinceResetMl = 0f

        swallowActiveSec = 0f
        esophagusWaveU = 1f
        esophagusWaveStrength = 0f
        acidBoostSec = 0f
        emptyingBoostSec = 0f
        recentRetropulsionSec = 0f
        co2SpawnAccumSec = 0f
        acidDropSpawnAccumSec = 0f
        emptyingJetAccumSec = 0f
        baselineBubbleAccumSec = 0f

        for (p in pool) {
            p.active = false
            p.countedEmptied = false
            p.retropulsionCount = 0
            p.clingingWall = false
        }

        antralSystoleSpring.reset(0f)
        cardiaApertureSpring.reset(0.16f)
        pylorusApertureSpring.reset(0.76f)
        cavityDistensionSpring.reset(0f)
        fluidLevelNormSpring.reset(0.35f)
        fluidYMSpring.reset(contract.landmarks.fastingFluidY)
        fluidTintRSpring.reset(0.86f)
        fluidTintGSpring.reset(0.90f)
        fluidTintBSpring.reset(0.92f)
        fluidTurbiditySpring.reset(0.07f)
        fluidCarbonationSpring.reset(0f)
        fluidEmptyingFlowSpring.reset(0f)
        bubbleActivitySpring.reset(0.24f)
        acidSecretionSpring.reset(BASAL_SECRETION_ML_PER_MIN)
        emptyingRateSpring.reset(0f)
        igpSpring.reset(BASAL_PRESSURE_MMHG)

        // Maintain subtle living fasting saliva micro-bubbles & clinging mucus droplets (never sterile!)
        seedLivingFastingMicroDetails(contract.landmarks.fastingFluidY)

        currentPhase = GastricDigestionPhase.FASTING_REST
        lastAction = GastricIngestAction.RESET_FASTING
        lastActionElapsedSec = 0f
    }

    /** Triggers one of the 7 interactive ingestion / secretion / emptying / reset actions. */
    fun triggerAction(action: GastricIngestAction) {
        if (action == GastricIngestAction.RESET_FASTING) {
            resetFasting()
            return
        }

        lastAction = action
        lastActionElapsedSec = 0f

        when (action) {
            GastricIngestAction.DRINK_WATER -> handleDrinkWater()
            GastricIngestAction.DRINK_COLA -> handleDrinkCola()
            GastricIngestAction.EAT_RICE -> handleEatRice()
            GastricIngestAction.EAT_MEAL -> handleEatMeal()
            GastricIngestAction.SECRETE_ACID -> handleSecreteAcid()
            GastricIngestAction.TRIGGER_EMPTYING -> handleTriggerEmptying()
            GastricIngestAction.RESET_FASTING -> resetFasting()
        }
    }

    /** Advances coupled audio-reactive motility, fluid chemistry, and 3D bolus physics by [dtSec]. */
    fun step(
        dtSec: Float,
        telemetry: AudioTelemetrySnapshot,
        isAudioPlaying: Boolean,
        reverbWet: Float = 0.35f,
        stationIndex: Int = 2,
    ): GastricDigestionSnapshot {
        val hasSignal = isAudioPlaying || telemetry.peakL > 0.004f || telemetry.peakR > 0.004f
        val bands = if (hasSignal) {
            AudioSpectrumAnalyzer.computeBandEnergies(telemetry, spectrumScratch)
        } else {
            AudioBandEnergies.Silent
        }
        return step(
            dtSec = dtSec,
            bands = bands,
            isAudioPlaying = hasSignal,
            reverbWet = reverbWet,
            stationIndex = stationIndex,
        )
    }

    /** Advances coupled audio-reactive motility, fluid chemistry, and 3D bolus physics by [dtSec]. */
    fun step(
        dtSec: Float,
        bands: AudioBandEnergies = AudioBandEnergies.Silent,
        isAudioPlaying: Boolean = false,
        reverbWet: Float = 0.35f,
        stationIndex: Int = 2,
    ): GastricDigestionSnapshot {
        val dt = dtSec.coerceIn(0f, 0.10f)
        if (dt <= 1e-6f) {
            return snapshot(stationIndex)
        }

        val wet = reverbWet.coerceIn(0f, 1f)
        val bass = if (isAudioPlaying) bands.lowBass.coerceIn(0f, 1f) else 0f
        val mid = if (isAudioPlaying) bands.midPeristalsis.coerceIn(0f, 1f) else 0f
        val high = if (isAudioPlaying) bands.highBubble.coerceIn(0f, 1f) else 0f
        val overall = if (isAudioPlaying) bands.overallEnergy.coerceIn(0f, 1f) else 0f
        val tilt = if (isAudioPlaying) bands.stereoTilt.coerceIn(-1f, 1f) else 0f
        val centroid = if (isAudioPlaying) bands.spectralCentroid.coerceIn(0f, 1f) else 0.35f

        val speedMul = if (isAudioPlaying) (0.90f + overall * 0.45f) else 0.72f
        timeSec = (timeSec + dt * speedMul) % 100_000f
        lastActionElapsedSec = (lastActionElapsedSec + dt).coerceAtMost(999f)

        // Decay physiological boost timers
        swallowActiveSec = max(0f, swallowActiveSec - dt)
        acidBoostSec = max(0f, acidBoostSec - dt)
        emptyingBoostSec = max(0f, emptyingBoostSec - dt)
        recentRetropulsionSec = max(0f, recentRetropulsionSec - dt)

        // ---------------------------------------------------------------------
        // 1. FAST-ATTACK / SLOW-RELEASE AUDIO EMA (LOW-FREQ + RMS LOUDNESS) & HR PULSE
        //    Eliminates sharp spectral jitter/twitching while preserving lush organic audio-sync!
        // ---------------------------------------------------------------------
        val bassDelta = (bass - prevLowBass).coerceAtLeast(0f)
        prevLowBass += (bass - prevLowBass) * (1f - exp(-dt * 5.0f))
        val energyDelta = (overall - prevOverall).coerceAtLeast(0f)
        prevOverall += (overall - prevOverall) * (1f - exp(-dt * 4.5f))

        val beatInject = (bassDelta * 1.40f + energyDelta * 0.95f + max(0f, bass - 0.62f) * 0.40f).coerceIn(0f, 0.85f)
        audioBeatPulse = max(beatInject, audioBeatPulse * exp(-dt * 3.6f)).coerceIn(0f, 0.85f)

        // Asymmetric fast-attack (tau~0.14s) / slow-release (tau~0.62s) EMA fusing low-frequency + RMS energy
        val rawAudioTarget = if (isAudioPlaying) {
            (bass * 0.56f + overall * 0.34f + mid * 0.10f).coerceIn(0.06f, 1.0f)
        } else {
            0.05f + 0.03f * (0.5f + 0.5f * sin(peristalsisPhase))
        }
        val emaRate = if (rawAudioTarget > audioEma) 7.2f else 1.65f
        audioEma += (rawAudioTarget - audioEma) * (1f - exp(-dt * emaRate))

        audioEnvSpring.step(audioEma, dt, stiffnessIn = 12f, stiffnessOut = 4.2f, dampingRatio = 0.94f)
        val audioEnv = audioEnvSpring.value.coerceIn(0f, 1f)

        // Authentic cardiac/aortic double-peak impulse (~66-72 bpm: sharp systolic peak + dicrotic notch)
        val hrOmega = TWO_PI * (heartRateSpring.value.coerceIn(58f, 84f) / 60f)
        hrPulsePhase = (hrPulsePhase + dt * hrOmega) % (TWO_PI * 1000f)
        hrPulseWave = evaluateCardiacDoublePeak(hrPulsePhase)

        // Asymmetric diaphragmatic breathing heave (~0.22 Hz / 4.5 s cycle)
        val breathHz = (0.222f + audioEnv * 0.022f).coerceIn(0.20f, 0.25f)
        breathCycle01 = (breathCycle01 + dt * breathHz) % 1.0f
        breathPhaseWave = evaluateAsymmetricBreathWave(breathCycle01)

        val syncTarget = if (isAudioPlaying) {
            (28f + audioEnv * 60f + audioBeatPulse * 18f).coerceIn(15f, 100f)
        } else {
            0f
        }
        audioSyncSmoothed += (syncTarget - audioSyncSmoothed) * (dt * 4.5f).coerceAtMost(1f)

        // ---------------------------------------------------------------------
        // 2. CONTINUOUS MULTI-WAVE PERISTALSIS RELAY + TERMINAL ANTRAL SYSTOLE + 11.5 CPM DUODENUM
        // ---------------------------------------------------------------------
        val solidMass = riceGrams + mealGrams
        val fluidVol = currentFluidVolumeMl()
        val digestLoad = ((fluidVol - FASTING_FLUID_ML) / 400f + solidMass / 220f).coerceIn(0f, 1f)

        val slowWaveCpmTarget = (2.94f + rugaeUndulationSpring.value * 0.12f + digestLoad * 0.10f +
            0.03f * sin(timeSec * 0.19f)).coerceIn(2.8f, 3.2f)
        slowWaveCpmSpring.step(slowWaveCpmTarget, dt, stiffnessIn = 2.0f, stiffnessOut = 1.8f, dampingRatio = 1.0f)
        val slowWaveCpm = slowWaveCpmSpring.value.coerceIn(2.8f, 3.2f)

        // Advance continuous radians phase + sweeping axial wave ring [peristalsisStartS .. pylorusEntryS]
        val slowWaveOmega = TWO_PI * (slowWaveCpm / 60f) // ~0.314 rad/s
        val phaseRate = if (isAudioPlaying) {
            slowWaveOmega * 2.5f + audioEnv * 1.85f + digestLoad * 0.55f
        } else {
            slowWaveOmega * (1.95f + digestLoad * 0.85f)
        }
        peristalsisPhase = (peristalsisPhase + dt * phaseRate) % (TWO_PI * 1000f)

        // Independent 10-12 cpm Duodenal accordion segmentation pacemaker (strictly decoupled from gastric 3.0 cpm!)
        val duodCpmTarget = (DUODENAL_SEGMENTATION_CPM + fluidEmptyingFlowSpring.value * 0.55f +
            0.16f * sin(timeSec * 0.31f)).coerceIn(10.5f, 12.2f)
        duodenalSegmentationCpm += (duodCpmTarget - duodenalSegmentationCpm) * (dt * 2.5f).coerceAtMost(1f)
        val duodOmega = TWO_PI * (duodenalSegmentationCpm / 60f) // ~1.204 rad/s
        duodenalSegmentationPhase = (duodenalSegmentationPhase + dt * duodOmega) % (TWO_PI * 1000f)
        // Punchy unrestrained duodenal accordion surge envelope (0..1, never timid!)
        val rawDuodSin = 0.5f + 0.5f * sin(duodenalSegmentationPhase)
        val shapedDuodWave = (rawDuodSin.pow(0.78f) + 0.14f * sin(duodenalSegmentationPhase * 2f - 0.35f)).coerceIn(0f, 1f)
        duodSurge = (0.38f + shapedDuodWave * (0.44f + fluidEmptyingFlowSpring.value * 0.24f + audioEnv * 0.18f))
            .coerceIn(0.18f, 1.0f)

        // Continuous multi-wave relay: primary wave + secondary trailing wave (~0.52 cycle offset)
        // strictly downstream of non-peristaltic Fundus and upstream of Pyloric barrier!
        val baseCycleHz = when {
            emptyingBoostSec > 0f -> 0.36f
            isAudioPlaying -> 0.20f + audioEnv * 0.13f + digestLoad * 0.07f
            digestLoad > 0.10f -> 0.18f + digestLoad * 0.09f
            else -> 0.16f
        }
        waveCycle = (waveCycle + dt * baseCycleHz) % 1.0f
        peristalsisWaveS = mapWaveCycleToS(waveCycle)
        secondaryWaveS = mapWaveCycleToS((waveCycle + 0.52f) % 1.0f)

        val pacemakerWave = 0.5f + 0.5f * sin(peristalsisPhase)
        // Unrestrained visceral muscular wave strength: vivid living peristalsis even at rest, surging to 1.0 when fed/audio!
        val waveStrengthTarget = when {
            emptyingBoostSec > 0f -> (0.96f + 0.04f * audioBeatPulse).coerceIn(0.92f, 1.0f)
            isAudioPlaying -> (0.58f + mid * 0.30f + bass * 0.24f + audioBeatPulse * 0.24f + digestLoad * 0.22f)
                .coerceIn(0.52f, 1.0f)
            else -> (0.50f + pacemakerWave * 0.22f + digestLoad * 0.26f +
                if (recentRetropulsionSec > 0f) 0.14f else 0f).coerceIn(0.46f, 0.96f)
        }
        waveStrengthSpring.step(waveStrengthTarget, dt, stiffnessIn = 16f, stiffnessOut = 5.2f, dampingRatio = 0.86f)

        // Terminal Antral Systole surge (0..1): coordinated pre-pyloric squeeze as either wave hits distal Antrum
        val systoleCenterS = pylorusEntryS - 0.022f
        val dSys1 = (peristalsisWaveS - systoleCenterS) / 0.036f
        val dSys2 = (secondaryWaveS - systoleCenterS) / 0.038f
        val rawWaveSystole = max(exp(-dSys1 * dSys1), 0.84f * exp(-dSys2 * dSys2))
        val systoleTarget = (rawWaveSystole * (0.68f + 0.32f * waveStrengthSpring.value) +
            if (emptyingBoostSec > 0f) 0.35f * rawWaveSystole else 0f +
            if (recentRetropulsionSec > 0f) 0.15f else 0f).coerceIn(0f, 1f)
        antralSystoleSpring.step(systoleTarget, dt, stiffnessIn = 18f, stiffnessOut = 6.2f, dampingRatio = 0.86f)
        val antralSystole = antralSystoleSpring.value.coerceIn(0f, 1f)

        // ---------------------------------------------------------------------
        // 3. RUGAE UNDULATION, CONTRACTION & RECEPTIVE DISTENSION
        // ---------------------------------------------------------------------
        val rugaeUndulTarget = if (isAudioPlaying) {
            (0.24f + mid * 0.44f + overall * 0.34f + bass * 0.22f + audioBeatPulse * 0.26f +
                digestLoad * 0.12f + 0.06f * sin(peristalsisPhase)).coerceIn(0.18f, 1.0f)
        } else {
            (0.18f + pacemakerWave * 0.08f + digestLoad * 0.20f).coerceIn(0.14f, 0.62f)
        }
        rugaeUndulationSpring.step(rugaeUndulTarget, dt, stiffnessIn = 16f, stiffnessOut = 5.0f, dampingRatio = 0.86f)

        val rugaeContrTarget = if (isAudioPlaying) {
            (0.18f + bass * 0.50f + audioBeatPulse * 0.38f + mid * 0.20f + waveStrengthSpring.value * 0.20f)
                .coerceIn(0.14f, 1.0f)
        } else {
            (0.12f + pacemakerWave.pow(1.3f) * 0.10f + digestLoad * 0.24f +
                antralSystole * 0.08f +
                if (emptyingBoostSec > 0f) 0.28f else 0f).coerceIn(0.08f, 0.90f)
        }
        rugaeContractionSpring.step(rugaeContrTarget, dt, stiffnessIn = 18f, stiffnessOut = 5.5f, dampingRatio = 0.86f)

        val waveFreqTarget = if (isAudioPlaying) {
            (0.82f + centroid * 0.65f + high * 0.28f).coerceIn(0.72f, 1.85f)
        } else {
            (0.86f + digestLoad * 0.16f).coerceIn(0.72f, 1.35f)
        }
        waveFreqSpring.step(waveFreqTarget, dt, stiffnessIn = 8f, stiffnessOut = 4.5f, dampingRatio = 0.94f)

        // Vagovagal receptive relaxation & adaptive accommodation (fluid + solid + gas / 1450 mL -> 0..0.28)
        val totalDistendVol = (fluidVol + currentSolidVolumeMl() + (intragastricGasMl - FASTING_GAS_ML) * 1.25f - FASTING_FLUID_ML)
            .coerceAtLeast(0f)
        val distensionTarget = ((totalDistendVol / 1350f).pow(0.78f) * 0.28f).coerceIn(0f, 0.28f)
        cavityDistensionSpring.step(distensionTarget, dt, stiffnessIn = 4.2f, stiffnessOut = 2.4f, dampingRatio = 0.96f)

        // ---------------------------------------------------------------------
        // 4. ESOPHAGEAL PERISTALSIS & CARDIA (LES) SPHINCTER COUPLING
        // ---------------------------------------------------------------------
        var bolusInEsophagus = false
        var bolusAtCardia = false
        var minEsoU = 1f
        var solidPressingAntrum = false
        var readyChymeAtPylorus = false
        var activeSolidCount = 0

        for (p in pool) {
            if (!p.active) continue
            val isSwallowable = p.kind != GastricBolusKind.CO2_BUBBLE && p.kind != GastricBolusKind.ACID_DROPLET
            if (isSwallowable && p.s < 0.04f && p.delaySec <= 0.08f) {
                bolusInEsophagus = true
                val u = (-p.s / 0.35f).coerceIn(0f, 1f)
                if (u < minEsoU) minEsoU = u
            }
            if (isSwallowable && p.s in -0.13f..0.09f && p.delaySec <= 0.02f) {
                bolusAtCardia = true
            }
            val isSolidKind = p.kind == GastricBolusKind.RICE_BOLUS || p.kind == GastricBolusKind.MEAL_BOLUS
            if (isSolidKind) {
                activeSolidCount++
                if (p.s in antrumStartS..pylorusEntryS && p.dissolve < DISSOLVE_SIEVING_THRESHOLD) {
                    solidPressingAntrum = true
                }
            }
            val readyStartS = lerp(antrumStartS, pylorusEntryS, 0.25f)
            if (p.s in readyStartS..pylorusS && (p.kind == GastricBolusKind.CHYME_GLOB ||
                    p.kind == GastricBolusKind.WATER_STREAM || p.kind == GastricBolusKind.COLA_FIZZ)
            ) {
                readyChymeAtPylorus = true
            }
        }

        if (swallowActiveSec > 0f || bolusInEsophagus) {
            esophagusWaveU = if (bolusInEsophagus) {
                (minEsoU + 0.14f).coerceIn(0f, 1f)
            } else {
                (esophagusWaveU - dt * 0.58f).coerceIn(0f, 1f)
            }
            esophagusWaveStrength += (0.88f - esophagusWaveStrength) * (dt * 9f).coerceAtMost(1f)
        } else {
            esophagusWaveStrength *= exp(-dt * 4.2f)
            if (esophagusWaveStrength < 0.01f) esophagusWaveStrength = 0f
        }

        // Swallow-induced LES relaxation dilates Cardia wide open (0.85..1.0), returning to tonic closure (~0.14..0.24)
        val cardiaTarget = when {
            bolusAtCardia -> 0.94f
            swallowActiveSec > 0.15f -> 0.80f
            isAudioPlaying -> (0.14f + audioEnv * 0.16f + audioBeatPulse * 0.12f).coerceIn(0.08f, 0.48f)
            else -> (0.14f + 0.04f * pacemakerWave).coerceIn(0.08f, 0.26f)
        }
        cardiaApertureSpring.step(cardiaTarget, dt, stiffnessIn = 14f, stiffnessOut = 6.5f, dampingRatio = 0.88f)

        // ---------------------------------------------------------------------
        // 5. PHYSIOLOGICAL 4-STAGE ZIPPER PYLORIC SPHINCTER OPEN / CLOSE
        //    Stage 1 (Open) -> Stage 2 (Pre-closure torus thickening) ->
        //    Stage 3 (Eccentric contraction) -> Stage 4 (Deep stellate seal on terminal antral systole)
        // ---------------------------------------------------------------------
        val cycleOmega = if (isAudioPlaying) (0.58f + audioEnv * 0.44f) else (0.50f + digestLoad * 0.22f)
        pylorusCyclePhase = (pylorusCyclePhase + dt * cycleOmega) % (TWO_PI * 1000f)
        // Asymmetric physiological waveform (open plateau -> deliberate torus thickening -> full stellate zipper seal)
        val rawCycle = (0.5f - 0.5f * cos(pylorusCyclePhase) + 0.14f * sin(2f * pylorusCyclePhase)).coerceIn(0f, 1f)
        val smoothCycle = rawCycle * rawCycle * (3f - 2f * rawCycle)

        // Coupling to BOTH primary & secondary traveling antral waves + terminal antral systole
        val terminalSystoleStartS = lerp(antrumStartS, pylorusEntryS, 0.52f)
        val propWindowStartS = lerp(peristalsisStartS, antrumStartS, 0.65f)
        val propWindowEndS = lerp(antrumStartS, pylorusEntryS, 0.50f)
        val inTerminalSystole = (peristalsisWaveS in terminalSystoleStartS..pylorusEntryS) ||
            (secondaryWaveS in terminalSystoleStartS..pylorusEntryS)
        val inPropulsionWindow = (peristalsisWaveS in propWindowStartS..propWindowEndS) && !inTerminalSystole
        // Smooth wave arrival bell right at distal antrum (primary or secondary relay wave triggers 4-stage closure!)
        val distToPyl1 = (peristalsisWaveS - (pylorusEntryS - 0.012f)) / 0.026f
        val distToPyl2 = (secondaryWaveS - (pylorusEntryS - 0.012f)) / 0.028f
        val waveArrival = max(exp(-distToPyl1 * distToPyl1), 0.70f * exp(-distToPyl2 * distToPyl2)).coerceIn(0f, 1f)
        val antralTrigger = max(waveArrival, antralSystole * 0.85f).pow(1.30f)

        val pylorusApertureTarget = when {
            // Forced transpyloric emptying pulse opens sphincter cleanly wide!
            emptyingBoostSec > 0f -> (0.92f + 0.06f * sin(timeSec * 3.2f).coerceAtLeast(0f)).coerceIn(0.88f, 1.0f)

            // Active audio playback: crisp Stage-1 wide open (0.85..0.96) -> Stage-2 torus -> Stage-3 eccentric -> Stage-4 seal (0.02..0.10)
            isAudioPlaying -> {
                val audioDrive = ((audioEnv - 0.24f) / 0.76f).coerceIn(0f, 1f)
                val antralLinkClose = antralTrigger * 0.78f + audioDrive * 0.56f + smoothCycle * 0.14f
                var closure = antralLinkClose.coerceIn(0.02f, 0.98f)
                if (solidPressingAntrum && inTerminalSystole) {
                    closure = max(closure, 0.95f)
                }
                if (readyChymeAtPylorus && inPropulsionWindow && audioEnv < 0.42f && antralSystole < 0.45f) {
                    closure = min(closure, 0.08f)
                }
                (1f - closure).coerceIn(0.02f, 0.98f)
            }

            // Autonomous coupled digestive motility (no audio): traveling antral wave drives visceral open->stellate seal!
            else -> {
                val baseClosure = when {
                    solidPressingAntrum && inTerminalSystole -> 0.96f
                    solidPressingAntrum && smoothCycle > 0.45f -> 0.88f
                    readyChymeAtPylorus && inPropulsionWindow && antralSystole < 0.40f -> 0.05f
                    else -> (antralTrigger * 0.78f + smoothCycle * 0.20f).coerceIn(0.03f, 0.96f)
                }
                (1f - baseClosure).coerceIn(0.03f, 0.97f)
            }
        }
        // Organic asymmetric viscoelastic damping: deliberate muscular zipper closure (stiffnessOut=10.8),
        // silky elastic Stage-1 wide opening recovery (stiffnessIn=7.4, dampingRatio=0.94 -> zero rigid bounce!)
        pylorusApertureSpring.step(pylorusApertureTarget, dt, stiffnessIn = 7.4f, stiffnessOut = 10.8f, dampingRatio = 0.94f)
        val pylorusAperture = pylorusApertureSpring.value.coerceIn(0f, 1f)

        // ---------------------------------------------------------------------
        // 6. GASTRIC SECRETION, LUMINAL pH, CO2 DEGASSING & TRANSPYLORIC EMPTYING
        // ---------------------------------------------------------------------
        stepBiochemistryAndVolume(dt, pylorusAperture, isAudioPlaying, bass, high, wet)

        // ---------------------------------------------------------------------
        // 7. 3D PARTICLE POOL PHYSICS (ESOPHAGUS -> CARDIA -> POOL -> RETROPULSION -> PYLORUS -> DUODENUM)
        // ---------------------------------------------------------------------
        stepParticles(dt, pylorusAperture, audioEnv)

        // ---------------------------------------------------------------------
        // 8. FLUID OPTICAL COMPOSITION, SLOSH, BUBBLES & TELEMETRY SPRINGS
        // ---------------------------------------------------------------------
        stepFluidOpticsAndVitals(dt, isAudioPlaying, audioEnv, bass, mid, tilt, wet, pylorusAperture)

        // ---------------------------------------------------------------------
        // 9. RESOLVE CLINICAL DIGESTIVE PHASE
        // ---------------------------------------------------------------------
        currentPhase = resolveDigestionPhase(
            bolusInEsophagus = bolusInEsophagus || bolusAtCardia,
            activeSolidCount = activeSolidCount,
            pylorusAperture = pylorusAperture,
        )

        return snapshot(stationIndex)
    }

    /** Returns a pure-JVM immutable [GastricDigestionSnapshot] for the requested clinical station (`0..5`). */
    fun snapshot(stationIndex: Int = 2): GastricDigestionSnapshot {
        var bolusCnt = 0
        var chymeCnt = 0
        var co2Cnt = 0
        var activeCnt = 0
        for (p in pool) {
            if (!p.active) continue
            activeCnt++
            when (p.kind) {
                GastricBolusKind.CHYME_GLOB -> chymeCnt++
                GastricBolusKind.CO2_BUBBLE -> co2Cnt++
                GastricBolusKind.RICE_BOLUS,
                GastricBolusKind.MEAL_BOLUS,
                GastricBolusKind.WATER_STREAM,
                GastricBolusKind.COLA_FIZZ,
                -> bolusCnt++
                GastricBolusKind.ACID_DROPLET -> Unit
            }
        }

        val fluidVol = currentFluidVolumeMl()
        val solidVol = currentSolidVolumeMl()
        val chymeGrams = (riceGrams + mealGrams).coerceAtLeast(0f)
        val totalVol = (fluidVol + solidVol).coerceAtLeast(0f)
        val capPct = (((totalVol + (intragastricGasMl - FASTING_GAS_ML).coerceAtLeast(0f) * 0.55f) / MAX_CAPACITY_ML) * 100f)
            .roundToInt()
            .coerceIn(0, 100)

        val digestionPct = computeDigestionProgressPercent()
        val fluidNorm = fluidLevelNormSpring.value.coerceIn(0.12f, 0.95f)
        val fluidY = currentFluidLevelYM()

        return GastricDigestionSnapshot(
            rugaeUndulation = rugaeUndulationSpring.value.coerceIn(0.08f, 1f),
            rugaeContraction = rugaeContractionSpring.value.coerceIn(0f, 1f),
            peristalsisPhase = peristalsisPhase,
            peristalsisWaveS = peristalsisWaveS.coerceIn(peristalsisStartS, pylorusS),
            peristalsisWaveStrength = waveStrengthSpring.value.coerceIn(0.18f, 1f),
            cardiaAperture = cardiaApertureSpring.value.coerceIn(0.05f, 1f),
            esophagusWaveU = esophagusWaveU.coerceIn(0f, 1f),
            esophagusWaveStrength = esophagusWaveStrength.coerceIn(0f, 1f),
            pylorusAperture = pylorusApertureSpring.value.coerceIn(0f, 1f),
            cavityDistension = cavityDistensionSpring.value.coerceIn(0f, 0.28f),
            audioEnvelope = audioEnvSpring.value.coerceIn(0f, 1f),
            audioBeatPulse = audioBeatPulse.coerceIn(0f, 1f),
            audioSyncPercent = audioSyncSmoothed.roundToInt().coerceIn(0, 100),
            waveFreq = waveFreqSpring.value.coerceIn(0.65f, 1.85f),
            fluidLevelNormalized = fluidNorm,
            fluidLevelY = fluidY,
            fluidColorTintR = fluidTintRSpring.value.coerceIn(0f, 1f),
            fluidColorTintG = fluidTintGSpring.value.coerceIn(0f, 1f),
            fluidColorTintB = fluidTintBSpring.value.coerceIn(0f, 1f),
            fluidTurbidity = fluidTurbiditySpring.value.coerceIn(0.06f, 0.78f),
            fluidCarbonation = fluidCarbonationSpring.value.coerceIn(0f, 1f),
            fluidEmptyingFlow = fluidEmptyingFlowSpring.value.coerceIn(0f, 1f),
            fluidSloshTilt = fluidSloshSpring.value.coerceIn(
                -GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
                GastricAnatomyContract.MAX_SLOSH_TILT_RAD,
            ),
            bubbleActivity = bubbleActivitySpring.value.coerceIn(0f, 1f),
            phase = currentPhase,
            totalVolumeMl = totalVol,
            fluidVolumeMl = fluidVol,
            solidVolumeMl = solidVol,
            chymeMassGrams = chymeGrams,
            emptiedVolumeMl = emptiedVolumeMl,
            capacityPercent = capPct,
            digestionProgressPercent = digestionPct,
            acidSecretionMlPerMin = acidSecretionSpring.value.coerceIn(0.5f, 5.5f),
            emptyingRateMlPerMin = emptyingRateSpring.value.coerceIn(0f, 22f),
            intragastricGasMl = intragastricGasMl.coerceIn(0f, MAX_GAS_ML),
            luminalPh = luminalPh.coerceIn(1.35f, 5.5f),
            intraluminalPressureMmHg = computeStationPressureMmHg(stationIndex),
            slowWaveCpm = slowWaveCpmSpring.value.coerceIn(2.8f, 3.2f),
            duodenalSegmentationPhase = duodenalSegmentationPhase,
            duodenalSegmentationCpm = duodenalSegmentationCpm,
            secondaryWaveS = secondaryWaveS.coerceIn(peristalsisStartS, pylorusEntryS),
            breathPhaseWave = breathPhaseWave.coerceIn(-1f, 1f),
            antralSystole = antralSystoleSpring.value.coerceIn(0f, 1f),
            duodSurge = duodSurge.coerceIn(0f, 1f),
            heartRateBpm = heartRateSpring.value.roundToInt().coerceIn(60, 82),
            coreTempC = coreTempSpring.value.coerceIn(36.9f, 37.1f),
            bolusCount = bolusCnt,
            chymeCount = chymeCnt,
            co2BubbleCount = co2Cnt,
            activeParticleCount = activeCnt,
            colaFizzPercent = (fluidCarbonationSpring.value * 100f).roundToInt().coerceIn(0, 100),
            waterMl = waterMl,
            colaMl = colaMl,
            riceGrams = riceGrams,
            mealGrams = mealGrams,
            secretedAcidMl = secretedAcidMl,
            activeContents = buildActiveContentsSummary(),
            lastAction = lastAction,
            lastActionElapsedSec = lastActionElapsedSec,
            timeSec = timeSec,
        )
    }

    /** Returns an immutable list of all currently active 3D luminal particles (primarily for inspection & tests). */
    fun activeParticles(): List<GastricBolusParticle> {
        val result = ArrayList<GastricBolusParticle>(16)
        for (p in pool) {
            if (!p.active) continue
            result.add(
                GastricBolusParticle(
                    id = p.id,
                    active = true,
                    x = p.x,
                    y = p.y,
                    z = p.z,
                    radius = p.radius,
                    s = p.s,
                    kind = p.kind,
                    dissolve = p.dissolve,
                    squish = p.squish,
                    phase = p.phase,
                    colorR = p.colorR,
                    colorG = p.colorG,
                    colorB = p.colorB,
                    colorA = p.colorA,
                    tangentX = p.tangentX,
                    tangentY = p.tangentY,
                    tangentZ = p.tangentZ,
                ),
            )
        }
        return result
    }

    /**
     * Packs all active 3D bolus/chyme/liquid/bubble instances contiguously into [outFloatArray]
     * with ZERO heap allocations and stride [BOLUS_INSTANCE_FLOATS] (`16` floats = `4 x vec4`):
     * - `[base + 0..3]`  (`vec4 aInstPosRad`): `x, y, z, radius`
     * - `[base + 4..7]`  (`vec4 aInstColor`) : `colorR, colorG, colorB, colorA` (sRGB `0..1`)
     * - `[base + 8..11]` (`vec4 aInstParams`): `kind.typeId (0..6), dissolve (0..1), squish (0..1), phase`
     * - `[base + 12..15]`(`vec4 aInstAxisS`) : `tangentX, tangentY, tangentZ, axialS`
     *
     * @return Number of packed active particles (`0..MAX_BOLUS_PARTICLES`).
     */
    fun packBolusRenderData(outFloatArray: FloatArray): Int {
        val maxSlots = min(MAX_BOLUS_PARTICLES, outFloatArray.size / BOLUS_INSTANCE_FLOATS)
        if (maxSlots <= 0) return 0

        var written = 0
        for (i in 0 until MAX_BOLUS_PARTICLES) {
            if (written >= maxSlots) break
            val p = pool[i]
            if (!p.active || p.radius <= 1e-4f) continue
            val base = written * BOLUS_INSTANCE_FLOATS
            outFloatArray[base + 0] = p.x
            outFloatArray[base + 1] = p.y
            outFloatArray[base + 2] = p.z
            outFloatArray[base + 3] = p.radius

            outFloatArray[base + 4] = p.colorR.coerceIn(0f, 1f)
            outFloatArray[base + 5] = p.colorG.coerceIn(0f, 1f)
            outFloatArray[base + 6] = p.colorB.coerceIn(0f, 1f)
            outFloatArray[base + 7] = p.colorA.coerceIn(0f, 1f)

            outFloatArray[base + 8] = p.kind.typeId
            outFloatArray[base + 9] = p.dissolve.coerceIn(0f, 1f)
            outFloatArray[base + 10] = p.squish.coerceIn(0f, 1f)
            outFloatArray[base + 11] = p.phase

            outFloatArray[base + 12] = p.tangentX
            outFloatArray[base + 13] = p.tangentY
            outFloatArray[base + 14] = p.tangentZ
            outFloatArray[base + 15] = p.s
            written++
        }
        return written
    }

    /**
     * Computes clinically calibrated zone-specific luminal pH reflecting BOTH anatomical pH gradient
     * (Cardia Z-line, acidic Fundus/Body, Antrum, duodenal-neutralized Pylorus) AND live digestion.
     */
    fun computeStationLuminalPh(stationIndex: Int): Float {
        val st = stationIndex.coerceIn(0, 6)
        val basePh = luminalPh.coerceIn(1.35f, 5.5f)
        val microDrift = 0.03f * sin(timeSec * 0.22f)
        val pylAp = pylorusApertureSpring.value.coerceIn(0f, 1f)
        return when (st) {
            0 -> (basePh + 0.4f + microDrift).coerceIn(1.9f, 5.2f)
            1 -> (basePh - 0.1f + microDrift).coerceIn(1.35f, 5.0f)
            2 -> (basePh + microDrift).coerceIn(1.40f, 5.2f)
            3 -> (basePh + 0.2f + microDrift).coerceIn(1.55f, 5.3f)
            4 -> (basePh + 0.6f + microDrift).coerceIn(1.85f, 5.5f)
            5 -> {
                // Pyloric transition: duodenal bicarbonate neutralization lifts interfacial pH (~4.2 fasting)
                val acidPush = ((basePh - FASTING_PH) * 0.20f).coerceIn(-0.35f, 0.55f)
                val openBonus = (pylAp - 0.5f) * 0.36f
                (4.2f + openBonus + acidPush + microDrift).coerceIn(3.6f, 4.8f)
            }
            else -> {
                // Duodenum (D1-D3): alkaline Brunner's gland & pancreatic bicarbonate neutralization (~6.0..6.8)
                val acidSquirtDip = fluidEmptyingFlowSpring.value.coerceIn(0f, 1f) * 0.55f
                (6.45f - acidSquirtDip + microDrift).coerceIn(5.6f, 6.85f)
            }
        }
    }

    /**
     * Computes clinically calibrated zone-specific intraluminal pressure (mmHg):
     * - Cardia (0): LES tonic closure 14..34 mmHg, dipping <12 mmHg (Chicago HRM IRP) on swallow relaxation.
     * - Fundus/Body (1..2): basal IGP 5..10 mmHg, rising to 12..25 mmHg with full accommodation / CO2 gas.
     * - Angle/Antrum (3..4): 7..15 mmHg basal, surging 38..95 mmHg during active antral peristaltic systole.
     * - Pylorus (5): ~8..14 mmHg open -> surging 120..178 mmHg on tight stellate rosette closure.
     * - Duodenum (6): ~8..28 mmHg driven by independent 11.5 cpm intestinal segmentation waves.
     */
    fun computeStationPressureMmHg(stationIndex: Int): Float {
        val st = stationIndex.coerceIn(0, 6)
        val igp = igpSpring.value.coerceIn(4.5f, 25f)
        val contr = rugaeContractionSpring.value.coerceIn(0f, 1f)
        val waveStr = waveStrengthSpring.value.coerceIn(0.18f, 1f)
        val pylAp = pylorusApertureSpring.value.coerceIn(0f, 1f)
        val cardAp = cardiaApertureSpring.value.coerceIn(0.05f, 1f)

        return when (st) {
            0 -> {
                // LES manometry: tonic 15..32 mmHg at rest, relaxing smoothly <12 mmHg during swallows
                val relaxFrac = smoothstep(0.20f, 0.85f, cardAp)
                val tonic = 16f + contr * 12f + (igp - BASAL_PRESSURE_MMHG).coerceAtLeast(0f) * 0.4f
                val relaxed = 7.5f + (igp - BASAL_PRESSURE_MMHG).coerceAtLeast(0f) * 0.25f
                lerp(tonic, relaxed, relaxFrac).coerceIn(5f, 42f)
            }
            1 -> (igp + contr * 4.5f).coerceIn(4.5f, 26f)
            2 -> (igp + contr * 8.5f + waveStr * 3.5f).coerceIn(5f, 34f)
            3 -> (igp + 1.2f + contr * 14f + waveStr * 8f).coerceIn(5f, 42f)
            4 -> {
                // Antral peristalsis wave pressure: peaks strongly when traveling ring enters antrum
                val antrumMidS = 0.5f * (antrumStartS + pylorusEntryS)
                val antrumWidth = (pylorusEntryS - antrumStartS).coerceAtLeast(0.06f)
                val antralWaveProximity = exp(-((peristalsisWaveS - antrumMidS) / antrumWidth).let { it * it })
                val systoleBoost = if (emptyingBoostSec > 0f) 24f else 0f
                val drive = (contr * 0.55f + waveStr * 0.45f * (0.45f + 0.55f * antralWaveProximity)).coerceIn(0f, 1f)
                (igp + 0.8f + drive * 46f + systoleBoost * antralWaveProximity).coerceIn(6f, 98f)
            }
            5 -> {
                // Pyloric sphincter: ~8..12 mmHg open, 120..178 mmHg tightly closed
                val closure = 1f - pylAp
                val sphincterCurve = closure.pow(1.55f)
                val openBase = 7.5f + (igp - BASAL_PRESSURE_MMHG).coerceAtLeast(0f) * 0.35f
                (openBase + sphincterCurve * (174f - openBase)).coerceIn(6f, 180f)
            }
            else -> {
                // Duodenum (D1-D3): rhythmic 11.5 cpm segmentation contractions decoupled from gastric pressure
                val segPulse = 0.5f + 0.5f * sin(duodenalSegmentationPhase)
                val flowLoad = fluidEmptyingFlowSpring.value.coerceIn(0f, 1f)
                (8.5f + segPulse * (8.0f + flowLoad * 10.5f)).coerceIn(7f, 30f)
            }
        }
    }

    // =========================================================================
    // INTERACTIVE INGESTION & STIMULATION HANDLERS
    // =========================================================================

    private fun handleDrinkWater() {
        val addMl = clampIngestVolume(120f)
        waterMl += addMl
        ingestedSinceResetMl += addMl
        // Neutral water briefly buffers acid (+0.8..1.2 pH units toward ~3.4)
        luminalPh = (luminalPh + 0.95f * (addMl / 120f)).coerceIn(1.5f, 4.6f)
        swallowActiveSec = max(swallowActiveSec, 1.85f)
        esophagusWaveU = 0.96f

        // Spawn clear glistening water stream droplets descending Esophagus -> Cardia -> Pool/Magenstrasse
        val count = 8
        for (i in 0 until count) {
            val slot = allocateSlot(priority = 1) ?: break
            slot.active = true
            slot.kind = GastricBolusKind.WATER_STREAM
            slot.originKind = GastricBolusKind.WATER_STREAM
            slot.s = -0.17f - i * 0.024f
            slot.sVel = nextRandRange(0.32f, 0.42f)
            slot.delaySec = if (i < 2) 0f else (i - 1) * 0.11f
            slot.radialG = nextRandRange(-0.0022f, 0.0022f)
            slot.radialA = nextRandRange(-0.0022f, 0.0022f)
            slot.orbitAngle = nextRandRange(0f, TWO_PI)
            slot.orbitSpeed = nextRandRange(0.5f, 1.1f)
            slot.baseRadius = nextRandRange(0.0020f, 0.0032f)
            slot.radius = slot.baseRadius
            slot.dissolve = 1.0f
            slot.squish = 0.25f
            slot.phase = nextRandRange(0f, TWO_PI)
            slot.ageSec = 0f
            slot.targetLandingS = nextRandRange(poolEntryS, lerp(poolEntryS, bodyEndS, 0.45f))
            slot.magenstrasseShortcut = (i % 3 == 0)
            slot.retropulsionCount = 0
            slot.volumeMl = (addMl / count.toFloat()).coerceAtLeast(4f)
            slot.countedEmptied = false
            slot.colorR = 0.80f
            slot.colorG = 0.92f
            slot.colorB = 0.98f
            slot.colorA = 0.62f
            evaluateParticleWorldTransform(slot, currentFluidLevelYM())
        }
    }

    private fun handleDrinkCola() {
        val addMl = clampIngestVolume(150f)
        colaMl += addMl
        ingestedSinceResetMl += addMl
        // Cola (phosphoric/carbonic pH ~2.5) pulls luminal pH cleanly toward 2.3..2.5
        luminalPh = lerp(luminalPh, 2.45f, 0.55f).coerceIn(1.5f, 4.5f)
        // Intense CO2 degassing -> immediate fundic gas distension (+85..110 mL) & fizz
        intragastricGasMl = (intragastricGasMl + 98f * (addMl / 150f).coerceAtLeast(0.45f)).coerceAtMost(MAX_GAS_ML)
        fluidCarbonationSpring.value = max(fluidCarbonationSpring.value, 0.88f).coerceAtMost(1.0f)
        swallowActiveSec = max(swallowActiveSec, 2.0f)
        esophagusWaveU = 0.96f

        // 1. Dark amber fizzy cola stream entering via Esophagus -> Cardia
        val streamCount = 6
        for (i in 0 until streamCount) {
            val slot = allocateSlot(priority = 1) ?: break
            slot.active = true
            slot.kind = GastricBolusKind.COLA_FIZZ
            slot.originKind = GastricBolusKind.COLA_FIZZ
            slot.s = -0.18f - i * 0.026f
            slot.sVel = nextRandRange(0.30f, 0.39f)
            slot.delaySec = if (i < 2) 0f else (i - 1) * 0.12f
            slot.radialG = nextRandRange(-0.0022f, 0.0022f)
            slot.radialA = nextRandRange(-0.0022f, 0.0022f)
            slot.orbitAngle = nextRandRange(0f, TWO_PI)
            slot.orbitSpeed = nextRandRange(0.7f, 1.3f)
            slot.baseRadius = nextRandRange(0.0022f, 0.0034f)
            slot.radius = slot.baseRadius
            slot.dissolve = 1.0f
            slot.squish = 0.25f
            slot.phase = nextRandRange(0f, TWO_PI)
            slot.ageSec = 0f
            slot.targetLandingS = nextRandRange(poolEntryS * 0.90f, lerp(poolEntryS, bodyEndS, 0.42f))
            slot.magenstrasseShortcut = (i % 3 == 0)
            slot.retropulsionCount = 0
            slot.volumeMl = (addMl / streamCount.toFloat()).coerceAtLeast(6f)
            slot.countedEmptied = false
            slot.colorR = 0.48f
            slot.colorG = 0.22f
            slot.colorB = 0.08f
            slot.colorA = 0.80f
            evaluateParticleWorldTransform(slot, currentFluidLevelYM())
        }

        // 2. Immediate effervescent CO2 bubbles rising through the Fundus/Body pool
        val fluidY = currentFluidLevelYM()
        for (i in 0 until 8) {
            spawnCo2Bubble(fluidY)
        }
    }

    private fun handleEatRice() {
        val addGrams = clampIngestSolidGrams(95f)
        val newTotalRice = riceGrams + addGrams
        if (newTotalRice > 0.1f) {
            // Fresh intact rice lowers average bulk chyme fraction proportionally
            riceChymeFraction = (riceChymeFraction * (riceGrams / newTotalRice)).coerceIn(0f, 1f)
        }
        riceGrams = newTotalRice
        // Swallowed saliva accompanying rice bolus (~20 mL)
        val salivaMl = clampIngestVolume(20f)
        waterMl += salivaMl
        ingestedSinceResetMl += addGrams * 0.90f + salivaMl

        // Starch + saliva buffers luminal pH to ~3.2..3.8 (salivary alpha-amylase window)
        luminalPh = lerp(luminalPh, 3.55f, 0.62f).coerceIn(1.8f, 4.6f)
        swallowActiveSec = max(swallowActiveSec, 2.2f)
        esophagusWaveU = 0.98f

        val count = 6
        for (i in 0 until count) {
            val slot = allocateSlot(priority = 3) ?: break
            slot.active = true
            slot.kind = GastricBolusKind.RICE_BOLUS
            slot.originKind = GastricBolusKind.RICE_BOLUS
            slot.s = -0.18f - i * 0.028f
            slot.sVel = nextRandRange(0.21f, 0.27f)
            slot.delaySec = if (i < 2) 0f else (i - 1) * 0.18f
            slot.radialG = nextRandRange(-0.0018f, 0.0018f)
            slot.radialA = nextRandRange(-0.0018f, 0.0018f)
            slot.orbitAngle = nextRandRange(0f, TWO_PI)
            slot.orbitSpeed = nextRandRange(0.35f, 0.75f)
            slot.baseRadius = nextRandRange(0.0038f, 0.0054f)
            slot.radius = slot.baseRadius
            slot.dissolve = 0.0f
            slot.squish = 0.18f
            slot.phase = nextRandRange(0f, TWO_PI)
            slot.ageSec = 0f
            slot.targetLandingS = nextRandRange(poolEntryS * 0.85f, lerp(poolEntryS, bodyEndS, 0.45f))
            slot.magenstrasseShortcut = false
            slot.retropulsionCount = 0
            slot.volumeMl = (addGrams * 0.90f / count.toFloat()).coerceAtLeast(6f)
            slot.countedEmptied = false
            slot.colorR = 0.98f
            slot.colorG = 0.93f
            slot.colorB = 0.87f
            slot.colorA = 0.96f
            evaluateParticleWorldTransform(slot, currentFluidLevelYM())
        }
    }

    private fun handleEatMeal() {
        val addGrams = clampIngestSolidGrams(140f)
        val newTotalMeal = mealGrams + addGrams
        if (newTotalMeal > 0.1f) {
            mealChymeFraction = (mealChymeFraction * (mealGrams / newTotalMeal)).coerceIn(0f, 1f)
        }
        mealGrams = newTotalMeal
        val brothMl = clampIngestVolume(25f)
        waterMl += brothMl
        ingestedSinceResetMl += addGrams * 0.92f + brothMl

        // Protein/fat meal strongly buffers gastric pH to ~3.8..4.5, triggering gastrin HCl/pepsin surge
        luminalPh = lerp(luminalPh, 4.25f, 0.68f).coerceIn(2.0f, 5.1f)
        acidBoostSec = max(acidBoostSec, 10.0f)
        swallowActiveSec = max(swallowActiveSec, 2.4f)
        esophagusWaveU = 0.98f

        val count = 7
        for (i in 0 until count) {
            val slot = allocateSlot(priority = 3) ?: break
            slot.active = true
            slot.kind = GastricBolusKind.MEAL_BOLUS
            slot.originKind = GastricBolusKind.MEAL_BOLUS
            slot.s = -0.18f - i * 0.026f
            slot.sVel = nextRandRange(0.19f, 0.25f)
            slot.delaySec = if (i < 2) 0f else (i - 1) * 0.20f
            slot.radialG = nextRandRange(-0.0018f, 0.0018f)
            slot.radialA = nextRandRange(-0.0018f, 0.0018f)
            slot.orbitAngle = nextRandRange(0f, TWO_PI)
            slot.orbitSpeed = nextRandRange(0.30f, 0.65f)
            slot.baseRadius = nextRandRange(0.0045f, 0.0064f)
            slot.radius = slot.baseRadius
            slot.dissolve = 0.0f
            slot.squish = 0.22f
            slot.phase = nextRandRange(0f, TWO_PI)
            slot.ageSec = 0f
            slot.targetLandingS = nextRandRange(poolEntryS * 0.88f, lerp(poolEntryS, bodyEndS, 0.48f))
            slot.magenstrasseShortcut = false
            slot.retropulsionCount = 0
            slot.volumeMl = (addGrams * 0.92f / count.toFloat()).coerceAtLeast(8f)
            slot.countedEmptied = false
            // Varied rich savory roasted/amber-ochre food bolus tones
            when (i % 3) {
                0 -> { slot.colorR = 0.72f; slot.colorG = 0.44f; slot.colorB = 0.24f }
                1 -> { slot.colorR = 0.80f; slot.colorG = 0.58f; slot.colorB = 0.30f }
                else -> { slot.colorR = 0.64f; slot.colorG = 0.36f; slot.colorB = 0.21f }
            }
            slot.colorA = 0.98f
            evaluateParticleWorldTransform(slot, currentFluidLevelYM())
        }

        // Immediate reflex parietal acid droplets accompanying gastrin phase
        val fluidY = currentFluidLevelYM()
        for (i in 0 until 3) {
            spawnAcidDroplet(fluidY)
        }
    }

    private fun handleSecreteAcid() {
        val addAcid = clampIngestVolume(22f)
        secretedAcidMl += addAcid
        ingestedSinceResetMl += addAcid
        acidBoostSec = max(acidBoostSec, 14.0f)
        // Sharp parietal HCl drop toward peak pepsin activation pH (1.4..1.65)
        luminalPh = lerp(luminalPh, 1.48f, 0.58f).coerceIn(1.38f, 5.2f)

        val fluidY = currentFluidLevelYM()
        for (i in 0 until 6) {
            spawnAcidDroplet(fluidY)
        }
    }

    private fun handleTriggerEmptying() {
        emptyingBoostSec = max(emptyingBoostSec, 3.8f)
        // Jump wave ring into propulsive antral systole if it is far back in upper corpus
        if (waveCycle < 0.55f || waveCycle > 0.92f) {
            waveCycle = 0.64f
            peristalsisWaveS = mapWaveCycleToS(waveCycle)
            secondaryWaveS = mapWaveCycleToS((waveCycle + 0.52f) % 1.0f)
        }
        // Immediately spawn visible transpyloric squirt globs entering the open Pyloric Ring if contents exist
        val fluidVol = currentFluidVolumeMl()
        val solidMass = riceGrams + mealGrams
        if (fluidVol > 12f || solidMass > 1f) {
            val fluidY = currentFluidLevelYM()
            for (i in 0 until 3) {
                spawnTranspyloricJetParticle(i, fluidY)
            }
        }
    }

    // =========================================================================
    // BIOCHEMISTRY, SECRETION, CO2 DEGASSING & TRANSPYLORIC EMPTYING KINETICS
    // =========================================================================

    private fun stepBiochemistryAndVolume(
        dt: Float,
        pylorusAperture: Float,
        isAudioPlaying: Boolean,
        bass: Float,
        high: Float,
        wet: Float,
    ) {
        val solidMass = riceGrams + mealGrams
        val fluidVol = currentFluidVolumeMl()

        // 1. Gastric HCl / Pepsin Secretion Rate (clinical 0.5..5.5 mL/min)
        val mealStim = (mealGrams / 120f).coerceIn(0f, 1.2f) * 3.0f
        val riceStim = (riceGrams / 100f).coerceIn(0f, 1.0f) * 1.7f
        val liquidDistendStim = ((waterMl + colaMl) / 250f).coerceIn(0f, 1f) * 0.55f
        val surgeStim = if (acidBoostSec > 0f) (3.6f * (acidBoostSec / 14f).coerceIn(0.45f, 1f)) else 0f
        val targetSecretion = (BASAL_SECRETION_ML_PER_MIN + mealStim + riceStim + liquidDistendStim + surgeStim)
            .coerceIn(0.5f, 5.5f)
        acidSecretionSpring.step(targetSecretion, dt, stiffnessIn = 4.5f, stiffnessOut = 2.0f, dampingRatio = 0.95f)
        val secRate = acidSecretionSpring.value.coerceIn(0.5f, 5.5f)

        // Stimulated secretion above basal equilibrium visibly adds real fluid volume!
        val excessSec = (secRate - BASAL_SECRETION_ML_PER_MIN - 0.1f).coerceAtLeast(0f)
        if (excessSec > 0f && currentTotalContentsMl() < MAX_CAPACITY_ML * 1.18f) {
            val addedAcid = (excessSec / 60f) * SECRETION_TIME_SCALE * dt
            secretedAcidMl += addedAcid
            // Periodic spontaneous acid droplets during active secretion surge
            acidDropSpawnAccumSec += dt * (0.4f + excessSec * 0.42f)
            if (acidDropSpawnAccumSec >= 1.0f) {
                acidDropSpawnAccumSec = 0f
                spawnAcidDroplet(currentFluidLevelYM())
            }
        }

        // 2. Luminal pH Evolution (re-acidifies toward 1.45..1.80 as HCl mixes in; cola pulls to ~2.4)
        val targetPh = when {
            acidBoostSec > 0f -> 1.48f
            colaMl > 30f && solidMass < 15f -> lerp(FASTING_PH, 2.40f, (colaMl / 160f).coerceIn(0f, 1f))
            solidMass > 5f -> {
                // Buffering fades as chyme softens and acid saturates bolus
                val avgUndigested = 1f - ((riceChymeFraction * riceGrams + mealChymeFraction * mealGrams) / max(solidMass, 1f))
                (FASTING_PH + avgUndigested * 1.85f).coerceIn(1.6f, 4.4f)
            }
            else -> FASTING_PH
        }
        val phRate = (0.045f + (secRate / 5.5f) * 0.14f + if (acidBoostSec > 0f) 0.18f else 0f)
        luminalPh += (targetPh - luminalPh) * (dt * phRate).coerceAtMost(1f)
        luminalPh = luminalPh.coerceIn(1.38f, 5.5f)

        // 3. Bulk Solid -> Chyme Breakdown Progress (acid + mechanical grinding + audio)
        val acidityMult = ((4.6f - luminalPh) / 2.7f).coerceIn(0.40f, 1.85f)
        val acidBoostMult = if (acidBoostSec > 0f) 1.75f else 1.0f
        val mechMult = 0.72f + rugaeContractionSpring.value * 0.55f + waveStrengthSpring.value * 0.35f +
            (if (isAudioPlaying) bass * 0.25f else 0f)
        if (riceGrams > 0.1f) {
            riceChymeFraction = (riceChymeFraction + dt * 0.048f * acidityMult * acidBoostMult * mechMult).coerceIn(0f, 1f)
        }
        if (mealGrams > 0.1f) {
            mealChymeFraction = (mealChymeFraction + dt * 0.030f * acidityMult * acidBoostMult * mechMult).coerceIn(0f, 1f)
        }

        // 4. Carbonation & Intragastric CO2 Gas Degassing (Cola effervescence over ~25-35 s)
        val carbTarget = (colaMl / 140f).coerceIn(0f, 1f) * 0.30f
        val currentCarb = fluidCarbonationSpring.value.coerceIn(0f, 1f)
        val nextCarb = if (currentCarb > carbTarget) {
            (currentCarb * exp(-dt * 0.055f)).coerceAtLeast(carbTarget)
        } else {
            currentCarb + (carbTarget - currentCarb) * (dt * 2.5f).coerceAtMost(1f)
        }
        fluidCarbonationSpring.reset(nextCarb.coerceIn(0f, 1f))

        // Spawn rising CO2 bubbles continuously while carbonated
        if (nextCarb > 0.08f) {
            val bubbleRate = 1.6f + nextCarb * 5.2f + high * 1.8f
            co2SpawnAccumSec += dt * bubbleRate
            if (co2SpawnAccumSec >= 1.0f) {
                co2SpawnAccumSec -= 1.0f
                spawnCo2Bubble(currentFluidLevelYM())
            }
        }
        // Subtle living baseline saliva bubbles & clinging mucus droplets even in fasting rest!
        baselineBubbleAccumSec += dt * (0.55f + antralSystoleSpring.value * 0.45f)
        if (baselineBubbleAccumSec >= 1.0f) {
            baselineBubbleAccumSec = 0f
            maintainLivingBaselineMicroDetails(currentFluidLevelYM())
        }
        // Gas vents gradually back to fasting Magenblase (~28 mL)
        val gasVentRate = if (intragastricGasMl > FASTING_GAS_ML) 0.038f else 0.08f
        intragastricGasMl += (FASTING_GAS_ML - intragastricGasMl) * (dt * gasVentRate).coerceAtMost(1f)
        intragastricGasMl = intragastricGasMl.coerceIn(0f, MAX_GAS_ML)

        // 5. Phase-Locked Transpyloric Emptying (strictly gated by open Pylorus!)
        val hasExcessFluid = fluidVol > FASTING_FLUID_ML + 0.8f || (emptyingBoostSec > 0f && fluidVol > 10f)
        val hasReadySolid = (riceGrams * riceChymeFraction + mealGrams * mealChymeFraction) > 0.5f ||
            (emptyingBoostSec > 0f && solidMass > 0.5f)
        val pylorusGate = ((pylorusAperture - 0.40f) / 0.60f).coerceIn(0f, 1f).pow(1.15f)
        val wavePropulsion = (0.45f + 0.55f * waveStrengthSpring.value + if (emptyingBoostSec > 0f) 0.75f else 0f)

        var instantEmptyRateMlPerSec = 0f
        if (pylorusGate > 0.01f && (hasExcessFluid || hasReadySolid)) {
            val boostMul = if (emptyingBoostSec > 0f) 2.65f else 1.0f
            // Lipid/CCK + duodenal acid/secretin enterogastric brake slows emptying during meal/acid surge
            val secretinBrake = if (acidBoostSec > 0f && emptyingBoostSec <= 0f) 0.35f else 1.0f
            val cckBrake = (1f - (mealGrams / 260f).coerceIn(0f, 0.52f)) * secretinBrake *
                (if (emptyingBoostSec > 0f) 1.35f else 1f)

            // 1st-order rapid water emptying (~18-22 s half-life compressed)
            if (waterMl > 0.05f) {
                val drain = min(waterMl, (1.4f + waterMl * 0.036f) * pylorusGate * wavePropulsion * boostMul * cckBrake * dt)
                waterMl = (waterMl - drain).coerceAtLeast(0f)
                emptiedVolumeMl += drain
                instantEmptyRateMlPerSec += drain / dt
            }
            // Fast-moderate cola emptying (~24-28 s half-life)
            if (colaMl > 0.05f) {
                val drain = min(colaMl, (1.2f + colaMl * 0.028f) * pylorusGate * wavePropulsion * boostMul * cckBrake * dt)
                colaMl = (colaMl - drain).coerceAtLeast(0f)
                emptiedVolumeMl += drain
                instantEmptyRateMlPerSec += drain / dt
            }
            // Excess secreted acid empties alongside chyme/liquid (braked during active secretin/acid surge)
            if (secretedAcidMl > 0.05f && (fluidVol > FASTING_FLUID_ML + 1f || emptyingBoostSec > 0f)) {
                val drain = min(secretedAcidMl, (0.65f + secretedAcidMl * 0.030f) * pylorusGate * wavePropulsion * boostMul * secretinBrake * dt)
                secretedAcidMl = (secretedAcidMl - drain).coerceAtLeast(0f)
                emptiedVolumeMl += drain
                instantEmptyRateMlPerSec += drain / dt
            }
            // During forced emptying on near-fasting stomach, allow modest mucus lake drawdown down to 10 mL
            if (emptyingBoostSec > 0f && waterMl < 1f && colaMl < 1f && secretedAcidMl < 1f && basalMucusMl > 10f) {
                val drain = min(basalMucusMl - 10f, 3.2f * pylorusGate * dt)
                basalMucusMl -= drain
                emptiedVolumeMl += drain
                instantEmptyRateMlPerSec += drain / dt
            }
            // Dissolved starchy rice chyme empties steadily once emulsified (>0.35 or boosted)
            if (riceGrams > 0.05f && (riceChymeFraction > 0.30f || emptyingBoostSec > 0f)) {
                val readyFactor = if (emptyingBoostSec > 0f) max(riceChymeFraction, 0.55f) else riceChymeFraction
                val drainG = min(riceGrams, (0.9f + riceGrams * 0.022f) * readyFactor * pylorusGate * wavePropulsion * boostMul * dt)
                riceGrams = (riceGrams - drainG).coerceAtLeast(0f)
                val volEq = drainG * 0.90f
                emptiedVolumeMl += volEq
                instantEmptyRateMlPerSec += volEq / dt
            }
            // Lipid/protein meal chyme empties slower under CCK brake once well emulsified (>0.42 or boosted)
            if (mealGrams > 0.05f && (mealChymeFraction > 0.40f || emptyingBoostSec > 0f)) {
                val readyFactor = if (emptyingBoostSec > 0f) max(mealChymeFraction, 0.45f) else mealChymeFraction
                val drainG = min(mealGrams, (0.7f + mealGrams * 0.015f) * readyFactor * pylorusGate * wavePropulsion * boostMul * cckBrake * dt)
                mealGrams = (mealGrams - drainG).coerceAtLeast(0f)
                val volEq = drainG * 0.92f
                emptiedVolumeMl += volEq
                instantEmptyRateMlPerSec += volEq / dt
            }

            // Spawn occasional visible transpyloric squirt droplets while liquid actively empties
            if (instantEmptyRateMlPerSec > 1.8f) {
                emptyingJetAccumSec += dt * (0.45f + pylorusGate * 0.85f)
                if (emptyingJetAccumSec >= 1.0f) {
                    emptyingJetAccumSec = 0f
                    spawnTranspyloricJetParticle(0, currentFluidLevelYM())
                }
            }
        } else if (basalMucusMl < FASTING_FLUID_ML && emptyingBoostSec <= 0f) {
            // Slowly replenish basal fasting mucus film back toward 25 mL when idle
            basalMucusMl = min(FASTING_FLUID_ML, basalMucusMl + dt * 0.45f)
        }

        // Convert instantaneous mL/s into clinically scaled emptying readout (0..22 mL/min app compressed)
        val displayEmptyingMlPerMin = (instantEmptyRateMlPerSec * 2.2f).coerceIn(0f, 22f)
        emptyingRateSpring.step(displayEmptyingMlPerMin, dt, stiffnessIn = 8f, stiffnessOut = 4.5f, dampingRatio = 0.92f)

        val flowTarget = ((pylorusGate * (0.35f + (instantEmptyRateMlPerSec / 6.0f).coerceIn(0f, 0.75f))) +
            if (emptyingBoostSec > 0f) 0.35f else 0f).coerceIn(0f, 1f)
        fluidEmptyingFlowSpring.step(flowTarget, dt, stiffnessIn = 9f, stiffnessOut = 4.0f, dampingRatio = 0.90f)

        // Subtle audio-enhanced wet foam/bubble activity + living baseline churn
        val bubTarget = (0.22f + fluidCarbonationSpring.value * 0.62f +
            (if (isAudioPlaying) high * 0.42f + wet * 0.14f else 0.06f) +
            antralSystoleSpring.value * 0.12f +
            fluidEmptyingFlowSpring.value * 0.18f).coerceIn(0.18f, 1.0f)
        bubbleActivitySpring.step(bubTarget, dt, stiffnessIn = 11f, stiffnessOut = 4.2f, dampingRatio = 0.90f)
    }

    // =========================================================================
    // 3D PARTICLE POOL PHYSICS & ANATOMICAL PATH EVALUATION
    // =========================================================================

    private fun stepParticles(dt: Float, pylorusAperture: Float, audioEnv: Float) {
        val fluidY = currentFluidLevelYM()
        val acidityMult = ((4.6f - luminalPh) / 2.7f).coerceIn(0.40f, 1.85f)
        val acidBoostMult = if (acidBoostSec > 0f) 1.85f else 1.0f
        val mechGrind = 0.65f + rugaeContractionSpring.value * 0.55f + audioEnv * 0.35f
        val waveS = peristalsisWaveS
        val waveStr = waveStrengthSpring.value

        for (p in pool) {
            if (!p.active) continue
            p.phase = (p.phase + dt * (1.8f + audioEnv * 2.4f)) % TWO_PI

            if (p.delaySec > 0f) {
                p.delaySec = max(0f, p.delaySec - dt)
                evaluateParticleWorldTransform(p, fluidY)
                continue
            }

            p.ageSec += dt

            when (p.kind) {
                GastricBolusKind.CO2_BUBBLE -> stepCo2Bubble(p, dt, fluidY, audioEnv)
                GastricBolusKind.ACID_DROPLET -> stepAcidDroplet(p, dt, fluidY)
                GastricBolusKind.WATER_STREAM,
                GastricBolusKind.COLA_FIZZ,
                -> stepLiquidParticle(p, dt, fluidY, pylorusAperture, waveS, waveStr, audioEnv)
                GastricBolusKind.RICE_BOLUS,
                GastricBolusKind.MEAL_BOLUS,
                GastricBolusKind.CHYME_GLOB,
                -> stepSolidAndChymeParticle(
                    p = p,
                    dt = dt,
                    fluidY = fluidY,
                    pylorusAperture = pylorusAperture,
                    waveS = waveS,
                    waveStr = waveStr,
                    audioEnv = audioEnv,
                    acidityMult = acidityMult,
                    acidBoostMult = acidBoostMult,
                    mechGrind = mechGrind,
                )
            }
        }
    }

    private fun stepCo2Bubble(p: MutableParticle, dt: Float, fluidY: Float, audioEnv: Float) {
        p.bubbleY += dt * (0.010f + fluidCarbonationSpring.value * 0.009f + audioEnv * 0.005f)
        p.orbitAngle += dt * p.orbitSpeed
        p.radialA += sin(p.orbitAngle * 2.3f) * dt * 0.0045f
        p.squish = (0.08f + 0.10f * sin(p.phase * 1.5f)).coerceIn(0f, 0.3f)

        val minBubbleS = (contract.effectiveFundusDomeClosureS + 0.015f).coerceAtMost(bodyEndS * 0.5f)
        val frame = contract.sampleCenterline(p.s.coerceIn(minBubbleS, bodyEndS))
        val rAntPost = 0.5f * (frame.rAnt + frame.rPost)
        val maxA = (rAntPost * 0.65f - p.radius).coerceAtLeast(0.0015f)
        val clampedA = p.radialA.coerceIn(-maxA, maxA)
        val worldX = frame.pos.x + frame.anteriorDir.x * clampedA
        val worldZ = frame.pos.z + frame.anteriorDir.z * clampedA
        p.x = worldX
        p.y = p.bubbleY
        p.z = worldZ
        p.tangentX = 0f
        p.tangentY = 1f
        p.tangentZ = 0f

        // Pop cleanly shortly after breaching the horizontal fluid surface
        if (p.bubbleY > fluidY + 0.003f || p.ageSec > 3.2f) {
            p.active = false
        }
    }

    private fun stepAcidDroplet(p: MutableParticle, dt: Float, fluidY: Float) {
        if (p.clingingWall) {
            // Subtle glistening mucus micro-droplet clinging & slowly gliding down wet mucosal fold walls
            p.orbitAngle += dt * 0.35f
            p.wallTheta += dt * (0.04f * sin(p.orbitAngle))
            p.s = (p.s + dt * (0.008f + antralSystoleSpring.value * 0.012f)).coerceIn(peristalsisStartS, pylorusEntryS - 0.015f)
            val frame = contract.sampleCenterline(p.s)
            val wallR = contract.evaluateRadius(p.s, p.wallTheta)
            val clingR = (wallR - p.radius * 1.4f).coerceAtLeast(0.003f)
            val pos = frame.pos + frame.greaterDir * (clingR * cos(p.wallTheta)) + frame.anteriorDir * (clingR * sin(p.wallTheta))
            p.x = pos.x; p.y = pos.y; p.z = pos.z
            p.squish = 0.32f + 0.14f * sin(p.phase)
            p.tangentX = frame.tangent.x; p.tangentY = frame.tangent.y; p.tangentZ = frame.tangent.z
            if (p.ageSec > 7.5f || p.y <= fluidY - 0.002f) {
                p.active = false
                p.clingingWall = false
            }
            return
        }

        p.sVel += dt * 0.030f // SI gravity acceleration
        p.acidStartY -= dt * (0.015f + p.sVel * 0.55f)
        p.squish = 0.45f // teardrop elongation falling vertically

        val frame = contract.sampleCenterline(p.s.coerceIn(peristalsisStartS, bodyEndS * 0.92f))
        p.x = frame.pos.x + frame.anteriorDir.x * p.radialA
        p.y = p.acidStartY
        p.z = frame.pos.z + frame.anteriorDir.z * p.radialA
        p.tangentX = 0f
        p.tangentY = -1f
        p.tangentZ = 0f

        if (p.acidStartY <= fluidY - 0.0015f || p.ageSec > 2.6f) {
            p.active = false
        }
    }

    private fun stepLiquidParticle(
        p: MutableParticle,
        dt: Float,
        fluidY: Float,
        pylorusAperture: Float,
        waveS: Float,
        waveStr: Float,
        audioEnv: Float,
    ) {
        when {
            // Stage 1: Esophagus -> Cardia
            p.s < CARDIA_EXIT_S -> {
                p.sVel = lerp(p.sVel, 0.38f, (dt * 4f).coerceAtMost(1f))
                p.s += p.sVel * dt
                val lesProx = exp(-((p.s + 0.045f) / 0.055f).let { it * it })
                p.squish = (0.28f + 0.48f * lesProx).coerceIn(0f, 0.85f)
            }
            // Stage 2: Cardia splash cascade into pool / Magenstrasse
            p.s < poolEntryS -> {
                p.sVel = lerp(p.sVel, 0.42f, (dt * 5f).coerceAtMost(1f))
                p.s += p.sVel * dt
                p.squish = lerp(p.squish, 0.35f, (dt * 4f).coerceAtMost(1f))
            }
            // Stage 3: Gastric pool -> Antrum -> Open Pylorus -> Duodenum
            p.s < pylorusS -> {
                val waveDist = p.s - waveS
                val wavePush = if (waveDist in -0.06f..0.16f) waveStr * 0.22f else 0.05f
                val targetVel = when {
                    emptyingBoostSec > 0f -> 0.36f
                    p.magenstrasseShortcut -> 0.22f + wavePush
                    else -> 0.11f + wavePush + fluidEmptyingFlowSpring.value * 0.14f
                }
                p.sVel = lerp(p.sVel, targetVel, (dt * 4.5f).coerceAtMost(1f))
                p.s += p.sVel * dt
                p.orbitAngle += dt * (p.orbitSpeed + audioEnv * 0.8f)

                // If Pylorus is closed, liquid smoothly swirls back at pre-pyloric funnel instead of clipping through!
                if (p.s >= prePylorusLiquidGateS && pylorusAperture <= PYLORUS_PASS_APERTURE) {
                    p.s = min(p.s, prePylorusClampS)
                    if (p.sVel >= -0.02f) {
                        p.sVel = -0.16f
                    }
                    p.squish = 0.35f
                } else {
                    val pylProx = exp(-((p.s - pylorusS) / 0.032f).let { it * it })
                    p.squish = (0.16f + 0.68f * pylProx).coerceIn(0f, 0.92f)
                }

                // Non-shortcut pool droplets gradually merge into the rising horizontal fluid lake
                if (!p.magenstrasseShortcut && p.s in peristalsisStartS..bodyEndS && p.ageSec > 4.2f && emptyingBoostSec <= 0f) {
                    p.radius = max(0f, p.radius - dt * 0.0028f)
                    p.colorA = max(0f, p.colorA - dt * 0.45f)
                    if (p.radius <= 0.0003f || p.colorA <= 0.04f) {
                        p.active = false
                        return
                    }
                }
            }
            // Stage 4: Pyloric Canal -> D1 Bulb (brief alkaline pause) -> D2 (papilla mix) -> D3/D4 (11.5 cpm transit)
            else -> {
                val duodPulse = 0.5f + 0.5f * sin(duodenalSegmentationPhase - p.s * 14f)
                val stageVel = when {
                    p.s < pylorusExitS -> 0.32f
                    p.s < superiorFlexureS -> 0.18f + duodPulse * 0.08f
                    p.s < inferiorFlexureS -> 0.24f + duodPulse * 0.12f
                    else -> 0.32f + duodPulse * 0.14f
                }
                p.sVel = lerp(p.sVel, stageVel, (dt * 5f).coerceAtMost(1f))
                p.s += p.sVel * dt
                val pylProx = exp(-((p.s - pylorusS) / 0.028f).let { it * it })
                p.squish = (0.24f + 0.70f * pylProx + 0.14f * duodPulse).coerceIn(0f, 0.96f)
                p.radialG *= exp(-dt * 8f)
                p.radialA *= exp(-dt * 8f)

                if (!p.countedEmptied && p.s >= pylorusExitS) {
                    p.countedEmptied = true
                    recordParticleEmptied(p)
                }
                if (p.s >= duodenumExitS || p.ageSec > 18f) {
                    p.active = false
                    return
                }
            }
        }

        evaluateParticleWorldTransform(p, fluidY)
    }

    private fun stepSolidAndChymeParticle(
        p: MutableParticle,
        dt: Float,
        fluidY: Float,
        pylorusAperture: Float,
        waveS: Float,
        waveStr: Float,
        audioEnv: Float,
        acidityMult: Float,
        acidBoostMult: Float,
        mechGrind: Float,
    ) {
        val isMeal = p.originKind == GastricBolusKind.MEAL_BOLUS

        when {
            // Stage 1: Esophageal Peristalsis -> Cardia (LES) Squeeze
            p.s < CARDIA_EXIT_S -> {
                val targetVel = if (isMeal) 0.22f else 0.25f
                p.sVel = lerp(p.sVel, targetVel, (dt * 4f).coerceAtMost(1f))
                p.s += p.sVel * dt
                val lesProx = exp(-((p.s + 0.045f) / 0.050f).let { it * it })
                p.squish = (0.16f + 0.66f * lesProx).coerceIn(0f, 0.88f)
            }

            // Stage 2: Cardia Drop Arc into Gastric Pool
            p.s < poolEntryS -> {
                p.sVel = lerp(p.sVel, 0.32f, (dt * 4.5f).coerceAtMost(1f))
                p.s += p.sVel * dt
                p.squish = lerp(p.squish, 0.14f, (dt * 4.5f).coerceAtMost(1f))
            }

            // Stage 3: Gastric Pool Churning & Antral Grinding / Retropulsion
            p.s < pylorusS -> {
                // Enzymatic + acid + mechanical breakdown into chyme
                val baseDissolveRate = if (isMeal) 0.032f else 0.048f
                val antralBonus = if (p.s > antrumStartS) 1.55f else 1.0f
                p.dissolve = (p.dissolve + dt * baseDissolveRate * acidityMult * acidBoostMult * mechGrind * antralBonus)
                    .coerceIn(0f, 1f)

                // Promote dissolved solid bolus smoothly into emulsified CHYME_GLOB
                if (p.kind != GastricBolusKind.CHYME_GLOB && p.dissolve >= 0.58f) {
                    p.kind = GastricBolusKind.CHYME_GLOB
                }

                // Update particle color & softening radius as dissolve progresses 0 -> 1
                updateDissolvingAppearance(p, isMeal)

                // Traveling multi-wave peristalsis (primary + secondary relay) pushes bolus caudally toward Antrum & Pylorus
                val waveDist1 = p.s - waveS
                val waveDist2 = p.s - secondaryWaveS
                val caughtByWave = (waveDist1 in -0.05f..0.15f) || (waveDist2 in -0.05f..0.14f)
                val antralSys = antralSystoleSpring.value.coerceIn(0f, 1f)
                val propulsionVel = when {
                    emptyingBoostSec > 0f -> 0.28f
                    caughtByWave -> 0.16f + waveStr * 0.24f + audioEnv * 0.07f
                    p.s < bodyEndS -> 0.052f + waveStr * 0.052f
                    else -> 0.065f + waveStr * 0.075f
                }

                // Coordinated Terminal Antral Systole retropulsion churn: forceful backward jet & swirling vortex!
                if (p.s in antrumStartS..pylorusEntryS && antralSys > 0.58f && pylorusAperture <= PYLORUS_PASS_APERTURE + 0.10f && p.sVel > -0.05f) {
                    p.sVel -= dt * (0.95f * antralSys)
                    p.orbitAngle += dt * (4.8f * antralSys)
                    p.dissolve = (p.dissolve + dt * 0.065f * antralSys).coerceIn(0f, 1f)
                    recentRetropulsionSec = max(recentRetropulsionSec, 2.2f)
                }

                if (p.sVel < 0f) {
                    // Recover smoothly from retropulsion backward jet before next wave sweeps forward
                    p.sVel += dt * 0.42f
                } else {
                    p.sVel = lerp(p.sVel, propulsionVel, (dt * 3.8f).coerceAtMost(1f))
                }
                p.s = (p.s + p.sVel * dt).coerceAtLeast(poolEntryS)
                p.orbitAngle += dt * (p.orbitSpeed + audioEnv * 0.9f + antralSys * 1.6f + if (p.sVel < 0f) 2.8f else 0f)

                // ANTRAL SIEVING & RETROPULSION (<1-2 mm rule):
                // Solids above sieving threshold OR arriving while Pylorus is closed bounce backward vigorously!
                if (p.s >= retropulsionZoneS) {
                    val dissolveGate = if (emptyingBoostSec > 0f) BOOSTED_DISSOLVE_THRESHOLD else DISSOLVE_SIEVING_THRESHOLD
                    val canPassPylorus = (p.dissolve >= dissolveGate) && (pylorusAperture > PYLORUS_PASS_APERTURE)
                    if (!canPassPylorus) {
                        p.s = min(p.s, prePylorusClampS)
                        if (p.sVel >= -0.02f) {
                            // Vigorous mechanical trituration retropulsion jet backward into proximal antrum!
                            p.sVel = -nextRandRange(0.24f, 0.36f) * (0.85f + 0.45f * antralSys)
                            p.retropulsionCount++
                            p.dissolve = (p.dissolve + if (isMeal) 0.14f else 0.18f).coerceIn(0f, 1f)
                            if (p.dissolve >= 0.58f) p.kind = GastricBolusKind.CHYME_GLOB
                            p.squish = 0.74f
                            recentRetropulsionSec = max(recentRetropulsionSec, 3.4f)
                            updateDissolvingAppearance(p, isMeal)
                        }
                    } else {
                        // Accelerate cleanly into the open Pyloric Canal!
                        p.sVel = max(p.sVel, 0.26f)
                        val pylProx = exp(-((p.s - pylorusS) / 0.028f).let { it * it })
                        p.squish = (0.25f + 0.72f * pylProx).coerceIn(0f, 0.96f)
                    }
                } else {
                    val ringSqueeze = if (caughtByWave) waveStr * 0.42f else 0f
                    p.squish = lerp(p.squish, (0.08f + ringSqueeze).coerceIn(0f, 0.72f), (dt * 4.5f).coerceAtMost(1f))
                }
            }

            // Stage 4: Pyloric Canal -> D1 Bulb (alkaline pause) -> D2 (papilla bile mix) -> D3/D4 (11.5 cpm transit)
            else -> {
                val duodPulse = 0.5f + 0.5f * sin(duodenalSegmentationPhase - p.s * 14f)
                val targetVel = when {
                    p.s < pylorusExitS -> 0.26f
                    p.s < superiorFlexureS -> 0.14f + duodPulse * 0.06f // Brunner buffering pause in D1 bulb
                    p.s < inferiorFlexureS -> 0.20f + duodPulse * 0.10f // Biliary/pancreatic mixing past Major Papilla
                    else -> 0.28f + duodPulse * 0.12f                   // Accelerated D3/D4 intestinal propulsion
                }
                p.sVel = lerp(p.sVel, targetVel, (dt * 4.5f).coerceAtMost(1f))
                p.s += p.sVel * dt
                val pylProx = exp(-((p.s - pylorusS) / 0.028f).let { it * it })
                p.squish = (0.24f + 0.72f * pylProx + 0.16f * duodPulse).coerceIn(0f, 0.98f)
                p.radialG *= exp(-dt * 9f)
                p.radialA *= exp(-dt * 9f)

                // Subtle golden-tan biliary emulsification past Major Papilla of Vater in D2
                if (p.s >= majorPapillaS) {
                    p.colorR = lerp(p.colorR, 0.78f, (dt * 0.9f).coerceAtMost(1f))
                    p.colorG = lerp(p.colorG, 0.62f, (dt * 0.9f).coerceAtMost(1f))
                    p.colorB = lerp(p.colorB, 0.36f, (dt * 0.9f).coerceAtMost(1f))
                }

                if (!p.countedEmptied && p.s >= pylorusExitS) {
                    p.countedEmptied = true
                    recordParticleEmptied(p)
                }
                if (p.s >= duodenumExitS || p.ageSec > 90f) {
                    p.active = false
                    return
                }
            }
        }

        evaluateParticleWorldTransform(p, fluidY)
    }

    private fun updateDissolvingAppearance(p: MutableParticle, isMeal: Boolean) {
        val d = p.dissolve.coerceIn(0f, 1f)
        // Particles shrink gradually as solid chunks triturate into fine emulsified chyme
        p.radius = p.baseRadius * lerp(1.0f, 0.68f, d)
        if (isMeal) {
            // Savory roasted bolus -> rich warm golden-ochre emulsified chyme
            p.colorR = lerp(0.72f, 0.80f, d)
            p.colorG = lerp(0.45f, 0.60f, d)
            p.colorB = lerp(0.24f, 0.34f, d)
            p.colorA = lerp(0.98f, 0.86f, d)
        } else {
            // White-cream starchy rice bolus (HDR clinical ref 252/237/226) -> smooth creamy ivory chyme
            p.colorR = lerp(0.98f, 0.94f, d)
            p.colorG = lerp(0.93f, 0.89f, d)
            p.colorB = lerp(0.87f, 0.80f, d)
            p.colorA = lerp(0.96f, 0.85f, d)
        }
    }

    /**
     * Evaluates a strictly wall-safe SI-meter 3D world-space position `(x, y, z)` and unit flow
     * tangent `(tangentX, tangentY, tangentZ)` along [contract]'s Esophagus -> Cardia -> J-Stomach -> Duodenum.
     */
    private fun evaluateParticleWorldTransform(p: MutableParticle, fluidY: Float) {
        if (p.s < CARDIA_EXIT_S) {
            // Inside Esophagus: u = 1.0 (thoracic cap) .. 0.0 (Cardia collar) along curved 7-knot spline
            val u = (-p.s / 0.35f).coerceIn(0f, 1f)
            val c = contract.evaluateEsophagusCenter(u)
            val cNext = contract.evaluateEsophagusCenter((u - 0.03f).coerceAtLeast(0f))
            val flowTan = (cNext - c).normalized()

            val hiatusU = contract.cardiaJunction.hiatusU
            val pinch = exp(-((u - hiatusU) / 0.085f).let { it * it })
            val collarOpenR = contract.cardiaJunction.collarRestRadiusM + cardiaApertureSpring.value.coerceIn(0f, 1f) * 0.0083f
            val baseWallR = contract.evaluateEsophagusRadius(u)
            val esoWallR = lerp(collarOpenR, baseWallR, smoothstep(0f, 0.14f, u))
            val esoSafeR = max(0.0008f, (esoWallR - 0.0012f * pinch) - p.radius * 0.75f)
            val offU = p.radialG.coerceIn(-esoSafeR, esoSafeR)
            val offV = p.radialA.coerceIn(-esoSafeR, esoSafeR)
            val pos = c + esoUAxis * offU + esoVAxis * offV

            p.x = pos.x; p.y = pos.y; p.z = pos.z
            p.tangentX = flowTan.x; p.tangentY = flowTan.y; p.tangentZ = flowTan.z
            return
        }

        if (p.s < poolEntryS) {
            // Smooth gravity-curved quadratic Bezier drop from Cardia collar directly into Upper Body/Fundus pool
            val t = (p.s / poolEntryS).coerceIn(0f, 1f)
            val omt = 1f - t
            val p0 = cardiaCenter + esoAxis * 0.0015f
            val p1 = cardiaCenter - esoAxis * 0.014f + AnatVec3(0f, -0.012f, 0.003f)

            val landFrame = contract.sampleCenterline(p.targetLandingS)
            val landRAntPost = 0.5f * (landFrame.rAnt + landFrame.rPost)
            val gLanding = if (p.magenstrasseShortcut) {
                -landFrame.rL * 0.35f
            } else {
                val dyPool = (landFrame.pos.y - fluidY).coerceIn(-0.005f, landFrame.rG * 0.68f)
                dyPool
            }
            val aLanding = p.radialA.coerceIn(-landRAntPost * 0.45f, landRAntPost * 0.45f)
            val p2 = landFrame.pos + landFrame.greaterDir * gLanding + landFrame.anteriorDir * aLanding

            val pos = p0 * (omt * omt) + p1 * (2f * omt * t) + p2 * (t * t)
            val tanRaw = (p1 - p0) * (2f * omt) + (p2 - p1) * (2f * t)
            val tan = tanRaw.normalized()

            p.x = pos.x; p.y = pos.y; p.z = pos.z
            p.tangentX = tan.x; p.tangentY = tan.y; p.tangentZ = tan.z
            return
        }

        // Main J-Stomach Body -> Angularis -> Antrum -> Pyloric Canal -> Complete C-Loop Duodenum (D1-D4)
        val blendEndS = lerp(poolEntryS, bodyEndS, 0.38f)
        val minStomachS = (contract.effectiveFundusDomeClosureS + 0.01f).coerceAtMost(poolEntryS)
        val stomachS = if (p.s < blendEndS) {
            val blend = smoothstep(poolEntryS, blendEndS, p.s)
            lerp(p.targetLandingS, p.s, blend).coerceIn(minStomachS, 0.985f)
        } else {
            p.s.coerceIn(minStomachS, 0.985f)
        }

        val frame = contract.sampleCenterline(stomachS)
        val rAntPost = 0.5f * (frame.rAnt + frame.rPost)
        val pylorusMask = exp(-((stomachS - pylorusS) / 0.025f).let { it * it })

        // Dynamic safe cross-section respecting non-peristaltic Fundus & Pyloric quiescent barrier
        val pylCloseScale = 1f - (1f - pylorusApertureSpring.value.coerceIn(0f, 1f)) * pylorusMask * 0.85f
        val waveProx = exp(-((stomachS - peristalsisWaveS) / 0.045f).let { it * it })
        val waveMobility = contract.gastricPeristalsisMobilityForS(stomachS)
        val waveScale = 1f - waveStrengthSpring.value * 0.16f * waveProx * waveMobility
        val distendScale = 1f + cavityDistensionSpring.value * smoothstep(angulusS, peristalsisStartS, stomachS) * 0.45f
        val effScale = (pylCloseScale * waveScale * distendScale).coerceIn(0.12f, 1.15f)

        val gHalf = max(0.0010f, 0.5f * (frame.rG + frame.rL) * 0.72f * effScale - p.radius * 0.85f)
        val aHalf = max(0.0010f, rAntPost * 0.72f * effScale - p.radius * 0.85f)
        val gCenter = 0.5f * (frame.rG - frame.rL) * 0.55f * effScale

        // Center tightly through Pyloric Canal, ride dependent fluid lake in Body
        val pylPinIn = lerp(antrumStartS, pylorusEntryS, 0.45f)
        val pylPinOut = lerp(pylorusExitS, superiorFlexureS, 0.35f)
        val pylCenterPin = 1f - smoothstep(pylPinIn, pylorusS, stomachS) * (1f - smoothstep(pylorusS, pylPinOut, stomachS)) * 0.92f
        val tumbleG = sin(p.orbitAngle) * 0.16f * gHalf * pylCenterPin
        val tumbleA = cos(p.orbitAngle * 1.17f) * 0.38f * aHalf * pylCenterPin

        val gDesired = when {
            stomachS < bodyEndS && !p.magenstrasseShortcut -> {
                val targetY = fluidY + if (p.kind == GastricBolusKind.CHYME_GLOB) 0.0008f else -0.0015f
                val desiredDy = (frame.pos.y - targetY)
                (desiredDy + tumbleG).coerceIn(gCenter - gHalf, gCenter + gHalf)
            }
            p.magenstrasseShortcut && stomachS < angulusS -> {
                (-frame.rL * 0.34f + tumbleG * 0.4f).coerceIn(gCenter - gHalf, gCenter + gHalf)
            }
            else -> {
                (gCenter * 0.35f + tumbleG).coerceIn(gCenter - gHalf, gCenter + gHalf)
            }
        }
        val aDesired = (p.radialA * pylCenterPin + tumbleA).coerceIn(-aHalf, aHalf)

        val pos = frame.pos + frame.greaterDir * gDesired + frame.anteriorDir * aDesired
        val dirSign = if (p.sVel < -0.02f) -1f else 1f
        val tan = (frame.tangent * dirSign).normalized()

        p.x = pos.x; p.y = pos.y; p.z = pos.z
        p.tangentX = tan.x; p.tangentY = tan.y; p.tangentZ = tan.z
    }

    private fun recordParticleEmptied(p: MutableParticle) {
        val pulseVol = (p.volumeMl * 0.28f).coerceIn(1.5f, 6.0f) // matches clinical 2-5 mL transpyloric squirt!
        when (p.originKind) {
            GastricBolusKind.WATER_STREAM -> {
                val d = min(waterMl, pulseVol)
                waterMl = (waterMl - d).coerceAtLeast(0f)
                emptiedVolumeMl += max(d, 1.5f)
            }
            GastricBolusKind.COLA_FIZZ -> {
                val d = min(colaMl, pulseVol)
                colaMl = (colaMl - d).coerceAtLeast(0f)
                emptiedVolumeMl += max(d, 1.5f)
            }
            GastricBolusKind.RICE_BOLUS -> {
                val d = min(riceGrams, pulseVol)
                riceGrams = (riceGrams - d).coerceAtLeast(0f)
                emptiedVolumeMl += max(d * 0.90f, 1.8f)
            }
            GastricBolusKind.MEAL_BOLUS -> {
                val d = min(mealGrams, pulseVol)
                mealGrams = (mealGrams - d).coerceAtLeast(0f)
                emptiedVolumeMl += max(d * 0.92f, 2.0f)
            }
            else -> {
                emptiedVolumeMl += 2.0f
            }
        }
    }

    // =========================================================================
    // FLUID OPTICAL COMPOSITION, HORIZONTAL LEVEL & VITALS
    // =========================================================================

    private fun stepFluidOpticsAndVitals(
        dt: Float,
        isAudioPlaying: Boolean,
        audioEnv: Float,
        bass: Float,
        mid: Float,
        tilt: Float,
        wet: Float,
        pylorusAperture: Float,
    ) {
        // 1. Dynamic Fluid Level Normalized [0.12..0.95] & Exact SI-meter Horizontal World Y via Contract LUT
        val fluidVol = currentFluidVolumeMl()
        val effectivePoolVol = fluidVol + currentSolidVolumeMl() * 0.45f
        val baseFluidNorm = mapVolumeMlToFluidLevelNormalized(effectivePoolVol)
        val audioFluidRipple = if (isAudioPlaying) (audioEnv * 0.025f + wet * 0.015f) else (0.008f * sin(timeSec * 0.45f))
        val targetFluidNorm = (baseFluidNorm + audioFluidRipple).coerceIn(0.12f, 0.95f)
        fluidLevelNormSpring.step(targetFluidNorm, dt, stiffnessIn = 4.8f, stiffnessOut = 3.2f, dampingRatio = 0.94f)

        val targetFluidYM = contract.fluidYForVolumeMl(effectivePoolVol)
        fluidYMSpring.step(targetFluidYM, dt, stiffnessIn = 5.0f, stiffnessOut = 3.5f, dampingRatio = 0.95f)

        // 2. Fluid Color Tint & Turbidity Blending Across Contents
        // Fasting/Clear mucus & water: pale opalescent (0.86, 0.90, 0.92), turbidity ~0.07
        // Cola: rich dark amber-caramel (0.42, 0.19, 0.08), turbidity ~0.46
        // Rice chyme: warm creamy starchy ivory (0.88, 0.83, 0.72), turbidity ~0.58
        // Meal chyme: rich golden-ochre savory chyme (0.76, 0.56, 0.34), turbidity ~0.74
        val clearW = basalMucusMl + waterMl + secretedAcidMl * 1.1f
        val colaW = colaMl * 1.65f
        val riceW = riceGrams * (0.35f + 1.15f * riceChymeFraction)
        val mealW = mealGrams * (0.40f + 1.35f * mealChymeFraction)
        val totalW = max(clearW + colaW + riceW + mealW, 1f)

        val targetR = ((clearW * 0.86f + colaW * 0.42f + riceW * 0.89f + mealW * 0.76f) / totalW).coerceIn(0.25f, 0.95f)
        val targetG = ((clearW * 0.90f + colaW * 0.19f + riceW * 0.83f + mealW * 0.55f) / totalW).coerceIn(0.14f, 0.95f)
        val targetB = ((clearW * 0.92f + colaW * 0.08f + riceW * 0.71f + mealW * 0.33f) / totalW).coerceIn(0.06f, 0.96f)

        val targetTurb = ((clearW * 0.07f + colaW * 0.48f + riceW * 0.60f + mealW * 0.76f) / totalW)
            .coerceIn(0.06f, 0.78f)

        fluidTintRSpring.step(targetR, dt, stiffnessIn = 3.2f, stiffnessOut = 3.2f, dampingRatio = 0.96f)
        fluidTintGSpring.step(targetG, dt, stiffnessIn = 3.2f, stiffnessOut = 3.2f, dampingRatio = 0.96f)
        fluidTintBSpring.step(targetB, dt, stiffnessIn = 3.2f, stiffnessOut = 3.2f, dampingRatio = 0.96f)
        fluidTurbiditySpring.step(targetTurb, dt, stiffnessIn = 3.2f, stiffnessOut = 2.6f, dampingRatio = 0.96f)

        // 3. Slosh Tilt coupled to diaphragmatic breathing, terminal antral systole, stereo audio & peristalsis, capped at ±2.5°
        val maxSlosh = GastricAnatomyContract.MAX_SLOSH_TILT_RAD
        val breathSlosh = breathPhaseWave * 0.014f
        val systoleSlosh = antralSystoleSpring.value * sin(timeSec * 2.4f) * 0.012f
        val sloshTarget = if (isAudioPlaying) {
            (tilt * 0.028f + breathSlosh + systoleSlosh +
                sin(timeSec * 0.85f) * (0.010f + bass * 0.016f + mid * 0.010f))
                .coerceIn(-maxSlosh, maxSlosh)
        } else {
            (breathSlosh + systoleSlosh + sin(timeSec * 0.58f) * (0.008f + fluidEmptyingFlowSpring.value * 0.012f))
                .coerceIn(-maxSlosh, maxSlosh)
        }
        fluidSloshSpring.step(sloshTarget, dt, stiffnessIn = 10f, stiffnessOut = 10f, dampingRatio = 0.90f)

        // 4. Intragastric Resting Pressure (IGP: 5-8 mmHg fasting, +4-9 mmHg on CO2 gas / fullness)
        val volPressure = ((currentTotalContentsMl() - FASTING_FLUID_ML).coerceAtLeast(0f) / 1000f) * 6.5f
        val gasPressure = ((intragastricGasMl - FASTING_GAS_ML).coerceAtLeast(0f) / 140f) * 5.8f
        val igpTarget = (BASAL_PRESSURE_MMHG + volPressure + gasPressure +
            rugaeContractionSpring.value * 2.2f).coerceIn(5.0f, 23.0f)
        igpSpring.step(igpTarget, dt, stiffnessIn = 6.5f, stiffnessOut = 4.2f, dampingRatio = 0.94f)

        // 5. Normothermic Core Temp (36.9..37.1°C) & Labeled Heart Rate (60..82 bpm)
        val digestActivity = ((riceGrams + mealGrams) / 250f + fluidCarbonationSpring.value * 0.25f).coerceIn(0f, 1f)
        val tempTarget = (36.98f + rugaeUndulationSpring.value * 0.04f + digestActivity * 0.05f +
            0.018f * sin(timeSec * 0.22f)).coerceIn(36.9f, 37.1f)
        coreTempSpring.step(tempTarget, dt, stiffnessIn = 1.6f, stiffnessOut = 1.4f, dampingRatio = 1.0f)

        val hrTarget = (65.5f + audioEnv * 9.5f + bass * 3.5f + digestActivity * 4.5f +
            (1f - pylorusAperture) * 1.2f + 1.1f * sin(timeSec * 0.28f)).coerceIn(60f, 82f)
        heartRateSpring.step(hrTarget, dt, stiffnessIn = 2.4f, stiffnessOut = 1.8f, dampingRatio = 1.0f)
    }

    // =========================================================================
    // PARTICLE POOL SPAWNERS & HELPERS
    // =========================================================================

    private fun seedLivingFastingMicroDetails(fluidY: Float) {
        // Seed 4 glistening saliva micro-bubbles near the mucus meniscus + 2 wall-clinging mucus droplets
        for (i in 0 until 4) {
            spawnSalivaBubble(fluidY)
        }
        for (i in 0 until 2) {
            spawnClingingMucusDroplet()
        }
    }

    private fun maintainLivingBaselineMicroDetails(fluidY: Float) {
        var bubbleCnt = 0
        var clingCnt = 0
        for (p in pool) {
            if (!p.active) continue
            if (p.kind == GastricBolusKind.CO2_BUBBLE) bubbleCnt++
            if (p.kind == GastricBolusKind.ACID_DROPLET && p.clingingWall) clingCnt++
        }
        if (bubbleCnt < 4) {
            spawnSalivaBubble(fluidY)
        }
        if (clingCnt < 2) {
            spawnClingingMucusDroplet()
        }
    }

    private fun spawnSalivaBubble(fluidY: Float) {
        var co2Count = 0
        for (p in pool) {
            if (p.active && p.kind == GastricBolusKind.CO2_BUBBLE) co2Count++
        }
        if (co2Count >= 18) return

        val slot = allocateSlot(priority = 0) ?: return
        slot.active = true
        slot.clingingWall = false
        slot.kind = GastricBolusKind.CO2_BUBBLE
        slot.originKind = GastricBolusKind.CO2_BUBBLE
        slot.s = nextRandRange(contract.effectiveFundusDomeClosureS + 0.02f, bodyEndS * 0.88f)
        slot.sVel = 0f
        slot.delaySec = 0f
        slot.radialG = 0f
        slot.radialA = nextRandRange(-0.018f, 0.018f)
        slot.orbitAngle = nextRandRange(0f, TWO_PI)
        slot.orbitSpeed = nextRandRange(0.9f, 1.8f)
        slot.baseRadius = nextRandRange(0.0008f, 0.0017f)
        slot.radius = slot.baseRadius
        slot.dissolve = 1.0f
        slot.squish = 0.12f
        slot.phase = nextRandRange(0f, TWO_PI)
        slot.ageSec = 0f
        slot.bubbleY = fluidY - nextRandRange(0.002f, 0.008f)
        slot.volumeMl = 0f
        slot.countedEmptied = true
        // Pale opalescent white saliva micro-bubble
        slot.colorR = 0.94f
        slot.colorG = 0.96f
        slot.colorB = 0.97f
        slot.colorA = 0.56f

        val frame = contract.sampleCenterline(slot.s)
        slot.x = frame.pos.x + frame.anteriorDir.x * slot.radialA
        slot.y = slot.bubbleY
        slot.z = frame.pos.z + frame.anteriorDir.z * slot.radialA
        slot.tangentX = 0f; slot.tangentY = 1f; slot.tangentZ = 0f
    }

    private fun spawnClingingMucusDroplet() {
        var acidCount = 0
        for (p in pool) {
            if (p.active && p.kind == GastricBolusKind.ACID_DROPLET) acidCount++
        }
        if (acidCount >= 10) return

        val slot = allocateSlot(priority = 0) ?: return
        slot.active = true
        slot.clingingWall = true
        slot.kind = GastricBolusKind.ACID_DROPLET
        slot.originKind = GastricBolusKind.ACID_DROPLET
        slot.s = nextRandRange(peristalsisStartS + 0.03f, pylorusEntryS - 0.04f)
        slot.wallTheta = nextRandRange(-2.4f, 2.4f)
        slot.sVel = 0f
        slot.delaySec = 0f
        slot.radialG = 0f
        slot.radialA = 0f
        slot.orbitAngle = nextRandRange(0f, TWO_PI)
        slot.orbitSpeed = 0.4f
        slot.baseRadius = nextRandRange(0.0009f, 0.0016f)
        slot.radius = slot.baseRadius
        slot.dissolve = 1.0f
        slot.squish = 0.34f
        slot.phase = nextRandRange(0f, TWO_PI)
        slot.ageSec = 0f
        slot.volumeMl = 0f
        slot.countedEmptied = true
        slot.colorR = 0.91f
        slot.colorG = 0.94f
        slot.colorB = 0.95f
        slot.colorA = 0.52f

        val frame = contract.sampleCenterline(slot.s)
        val wallR = contract.evaluateRadius(slot.s, slot.wallTheta)
        val clingR = (wallR - slot.radius * 1.4f).coerceAtLeast(0.003f)
        val pos = frame.pos + frame.greaterDir * (clingR * cos(slot.wallTheta)) + frame.anteriorDir * (clingR * sin(slot.wallTheta))
        slot.x = pos.x; slot.y = pos.y; slot.z = pos.z
        slot.tangentX = frame.tangent.x; slot.tangentY = frame.tangent.y; slot.tangentZ = frame.tangent.z
    }

    private fun spawnCo2Bubble(fluidY: Float) {
        // Cap simultaneous CO2 bubbles so solid/liquid boluses always keep plenty of slots
        var co2Count = 0
        for (p in pool) {
            if (p.active && p.kind == GastricBolusKind.CO2_BUBBLE) co2Count++
        }
        if (co2Count >= 18) return

        val slot = allocateSlot(priority = 0) ?: return
        slot.active = true
        slot.clingingWall = false
        slot.kind = GastricBolusKind.CO2_BUBBLE
        slot.originKind = GastricBolusKind.CO2_BUBBLE
        slot.s = nextRandRange(contract.effectiveFundusDomeClosureS + 0.015f, bodyEndS * 0.85f)
        slot.sVel = 0f
        slot.delaySec = 0f
        slot.radialG = 0f
        slot.radialA = nextRandRange(-0.016f, 0.016f)
        slot.orbitAngle = nextRandRange(0f, TWO_PI)
        slot.orbitSpeed = nextRandRange(1.4f, 2.8f)
        slot.baseRadius = nextRandRange(0.0009f, 0.0020f)
        slot.radius = slot.baseRadius
        slot.dissolve = 1.0f
        slot.squish = 0.08f
        slot.phase = nextRandRange(0f, TWO_PI)
        slot.ageSec = 0f
        slot.bubbleY = fluidY - nextRandRange(0.003f, 0.012f)
        slot.volumeMl = 0f
        slot.countedEmptied = true
        slot.colorR = 0.96f
        slot.colorG = 0.91f
        slot.colorB = 0.83f
        slot.colorA = 0.64f

        val frame = contract.sampleCenterline(slot.s)
        slot.x = frame.pos.x + frame.anteriorDir.x * slot.radialA
        slot.y = slot.bubbleY
        slot.z = frame.pos.z + frame.anteriorDir.z * slot.radialA
        slot.tangentX = 0f; slot.tangentY = 1f; slot.tangentZ = 0f
    }

    private fun spawnAcidDroplet(fluidY: Float) {
        var acidCount = 0
        for (p in pool) {
            if (p.active && p.kind == GastricBolusKind.ACID_DROPLET) acidCount++
        }
        if (acidCount >= 10) return

        val slot = allocateSlot(priority = 0) ?: return
        slot.active = true
        slot.clingingWall = false
        slot.kind = GastricBolusKind.ACID_DROPLET
        slot.originKind = GastricBolusKind.ACID_DROPLET
        slot.s = nextRandRange(peristalsisStartS, bodyEndS * 0.85f)
        slot.sVel = 0f
        slot.delaySec = nextRandRange(0f, 0.25f)
        slot.radialG = 0f
        slot.radialA = nextRandRange(-0.018f, 0.018f)
        slot.baseRadius = nextRandRange(0.0010f, 0.0017f)
        slot.radius = slot.baseRadius
        slot.dissolve = 1.0f
        slot.squish = 0.45f
        slot.phase = nextRandRange(0f, TWO_PI)
        slot.ageSec = 0f
        slot.acidStartY = (fluidY + nextRandRange(0.018f, 0.034f)).coerceAtMost(0.008f)
        slot.volumeMl = 0f
        slot.countedEmptied = true
        slot.colorR = 0.84f
        slot.colorG = 0.95f
        slot.colorB = 0.97f
        slot.colorA = 0.72f

        val frame = contract.sampleCenterline(slot.s)
        slot.x = frame.pos.x + frame.anteriorDir.x * slot.radialA
        slot.y = slot.acidStartY
        slot.z = frame.pos.z + frame.anteriorDir.z * slot.radialA
        slot.tangentX = 0f; slot.tangentY = -1f; slot.tangentZ = 0f
    }

    private fun spawnTranspyloricJetParticle(index: Int, fluidY: Float) {
        val slot = allocateSlot(priority = 2) ?: return
        val useChyme = (riceGrams + mealGrams) > 5f
        val useCola = !useChyme && colaMl > 12f

        slot.active = true
        slot.kind = when {
            useChyme -> GastricBolusKind.CHYME_GLOB
            useCola -> GastricBolusKind.COLA_FIZZ
            else -> GastricBolusKind.WATER_STREAM
        }
        slot.originKind = when {
            mealGrams > riceGrams && useChyme -> GastricBolusKind.MEAL_BOLUS
            useChyme -> GastricBolusKind.RICE_BOLUS
            useCola -> GastricBolusKind.COLA_FIZZ
            else -> GastricBolusKind.WATER_STREAM
        }
        val jetStartS = lerp(antrumStartS, pylorusEntryS, 0.55f)
        slot.s = jetStartS + index * ((pylorusEntryS - antrumStartS) * 0.16f)
        slot.sVel = 0.28f
        slot.delaySec = index * 0.14f
        slot.radialG = 0f
        slot.radialA = nextRandRange(-0.0015f, 0.0015f)
        slot.orbitAngle = nextRandRange(0f, TWO_PI)
        slot.orbitSpeed = 1.0f
        slot.baseRadius = nextRandRange(0.0024f, 0.0038f)
        slot.radius = slot.baseRadius
        slot.dissolve = 0.90f
        slot.squish = 0.55f
        slot.phase = nextRandRange(0f, TWO_PI)
        slot.ageSec = 0f
        slot.targetLandingS = jetStartS
        slot.magenstrasseShortcut = true
        slot.retropulsionCount = 0
        slot.volumeMl = 5.0f
        slot.countedEmptied = false
        slot.colorR = fluidTintRSpring.value.coerceIn(0.25f, 0.95f)
        slot.colorG = fluidTintGSpring.value.coerceIn(0.18f, 0.95f)
        slot.colorB = fluidTintBSpring.value.coerceIn(0.08f, 0.96f)
        slot.colorA = if (useChyme) 0.88f else 0.74f
        evaluateParticleWorldTransform(slot, fluidY)
    }

    /**
     * Priority-aware zero-alloc pool slot allocator:
     * 1) Returns first inactive slot.
     * 2) Recycles oldest lower-priority decorative particle (CO2_BUBBLE / ACID_DROPLET / liquid).
     * 3) Falls back to oldest particle if pool is completely full of equal/higher priority items.
     */
    private fun allocateSlot(priority: Int): MutableParticle? {
        for (p in pool) {
            if (!p.active) {
                p.clingingWall = false
                return p
            }
        }
        var victim: MutableParticle? = null
        var victimScore = Float.NEGATIVE_INFINITY
        for (p in pool) {
            val pPrio = when (p.kind) {
                GastricBolusKind.CO2_BUBBLE, GastricBolusKind.ACID_DROPLET -> 0
                GastricBolusKind.WATER_STREAM, GastricBolusKind.COLA_FIZZ -> 1
                GastricBolusKind.CHYME_GLOB -> 2
                GastricBolusKind.RICE_BOLUS, GastricBolusKind.MEAL_BOLUS -> 3
            }
            if (pPrio > priority) continue
            val score = (3 - pPrio) * 100f + p.ageSec + p.dissolve * 10f
            if (score > victimScore) {
                victimScore = score
                victim = p
            }
        }
        victim?.clingingWall = false
        return victim
    }

    // =========================================================================
    // VOLUME, PHASE & SUMMARY UTILITIES
    // =========================================================================

    private fun currentFluidVolumeMl(): Float =
        (basalMucusMl + waterMl + colaMl + secretedAcidMl).coerceAtLeast(0f)

    private fun currentSolidVolumeMl(): Float =
        (riceGrams * 0.90f + mealGrams * 0.92f).coerceAtLeast(0f)

    private fun currentTotalContentsMl(): Float =
        currentFluidVolumeMl() + currentSolidVolumeMl()

    private fun clampIngestVolume(requestedMl: Float): Float {
        val headroom = (MAX_CAPACITY_ML * 1.20f - currentTotalContentsMl()).coerceAtLeast(0f)
        return min(requestedMl, headroom)
    }

    private fun clampIngestSolidGrams(requestedGrams: Float): Float {
        val headroom = (MAX_CAPACITY_ML * 1.20f - currentTotalContentsMl()).coerceAtLeast(0f)
        return min(requestedGrams, headroom / 0.92f)
    }

    private fun mapVolumeMlToFluidLevelNormalized(volumeMl: Float): Float {
        if (volumeMl <= FASTING_FLUID_ML) {
            val t = ((volumeMl - 8f) / (FASTING_FLUID_ML - 8f)).coerceIn(0f, 1f)
            return lerp(0.14f, 0.35f, t)
        }
        val excess = ((volumeMl - FASTING_FLUID_ML) / 860f).coerceIn(0f, 1f)
        return (0.35f + excess.pow(0.62f) * 0.60f).coerceIn(0.35f, 0.95f)
    }

    private fun currentFluidLevelYM(): Float =
        fluidYMSpring.value.coerceIn(contract.landmarks.fundusFloorY, -0.0110f)

    private fun computeDigestionProgressPercent(): Int {
        val remainingActive = waterMl + colaMl + currentSolidVolumeMl()
        val solidMass = riceGrams + mealGrams
        if (ingestedSinceResetMl < 1f && remainingActive < 1f) {
            return 0
        }
        val emptiedShare = if (ingestedSinceResetMl > 1f) {
            (emptiedVolumeMl / (ingestedSinceResetMl + 1f)).coerceIn(0f, 1f)
        } else {
            0f
        }
        val breakdownShare = if (solidMass > 0.5f) {
            ((riceGrams * riceChymeFraction + mealGrams * mealChymeFraction) / solidMass).coerceIn(0f, 1f)
        } else if (remainingActive > 1f) {
            0.78f // Liquids are already fluid/ready for emptying
        } else {
            1.0f
        }
        val combined = (breakdownShare * 0.55f + emptiedShare * 0.45f).coerceIn(0f, 1f)
        return (combined * 100f).roundToInt().coerceIn(0, 100)
    }

    private fun resolveDigestionPhase(
        bolusInEsophagus: Boolean,
        activeSolidCount: Int,
        pylorusAperture: Float,
    ): GastricDigestionPhase {
        val fluidVol = currentFluidVolumeMl()
        val solidMass = riceGrams + mealGrams
        return when {
            bolusInEsophagus || swallowActiveSec > 0.12f -> GastricDigestionPhase.SWALLOWING_ENTRY
            emptyingBoostSec > 0f || (fluidEmptyingFlowSpring.value > 0.40f && pylorusAperture > 0.48f &&
                emptyingRateSpring.value > 2.2f) -> GastricDigestionPhase.PYLORIC_EMPTYING
            acidBoostSec > 0f && (lastAction == GastricIngestAction.SECRETE_ACID || lastActionElapsedSec < 5.0f) ->
                GastricDigestionPhase.ACID_SECRETION
            recentRetropulsionSec > 0f || (activeSolidCount > 0 && solidMass > 5f && lastActionElapsedSec > 3.2f) ->
                GastricDigestionPhase.ANTRAL_GRINDING
            acidSecretionSpring.value >= 2.8f && solidMass > 10f ->
                GastricDigestionPhase.ACID_SECRETION
            fluidVol + currentSolidVolumeMl() > FASTING_FLUID_ML + 32f || intragastricGasMl > 62f ||
                cavityDistensionSpring.value > 0.045f -> GastricDigestionPhase.RECEPTIVE_RELAXATION
            else -> GastricDigestionPhase.FASTING_REST
        }
    }

    private fun buildActiveContentsSummary(): String {
        val parts = ArrayList<String>(5)
        if (waterMl >= 5f) parts.add("Water ${waterMl.roundToInt()}mL")
        if (colaMl >= 5f) parts.add("Cola ${colaMl.roundToInt()}mL")
        if (riceGrams >= 3f) parts.add("Rice ${riceGrams.roundToInt()}g")
        if (mealGrams >= 3f) parts.add("Meal ${mealGrams.roundToInt()}g")
        if (secretedAcidMl >= 5f) parts.add("HCl ${secretedAcidMl.roundToInt()}mL")
        if (parts.isEmpty()) {
            return "Fasting Mucus ${basalMucusMl.roundToInt()}mL"
        }
        return parts.joinToString(" · ")
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = edge1 - edge0
        if (abs(denom) < 1e-6f) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / denom).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
