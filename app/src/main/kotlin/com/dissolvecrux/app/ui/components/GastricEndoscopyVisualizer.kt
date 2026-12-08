package com.dissolvecrux.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.audio.AudioSpectrumAnalyzer
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.DissolveTheme
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionEngine
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionPhase
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionSnapshot
import com.dissolvecrux.app.ui.gastric3d.GastricEndoscopyTextureView
import com.dissolvecrux.app.ui.gastric3d.GastricIngestAction
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.dissolvecrux.app.ui.gastric3d.filament.GastricFilamentRuntime
import com.dissolvecrux.app.ui.gastric3d.filament.GastricFilamentViewportHost
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Clinical white-light gastroscopy bezel, HUD & digestive palette tokens
internal val ScopeBezelVoid = Color(0xFF070506)
internal val ScopeBezelHeader = Color(0xFF140E10)
internal val ScopeBezelSurface = Color(0xFF1A1114)
internal val ScopeBezelHairline = Color(0xFF35242A)
internal val MucosaSalmonAccent = Color(0xFFE6978B)
internal val MucosaSalmonSoft = Color(0xFF5A2A2B)
internal val MucusClearCyan = Color(0xFF8CD3DE)
internal val MucusClearSoft = Color(0xFF16353D)
internal val RetroflexPearlAccent = Color(0xFFD6B5E8)
internal val RetroflexPearlSoft = Color(0xFF342240)
internal val ColaAmberAccent = Color(0xFFE5A96A)
internal val ColaAmberSoft = Color(0xFF472C16)
internal val RiceCreamAccent = Color(0xFFF2E6D0)
internal val RiceCreamSoft = Color(0xFF3E352A)
internal val OsdClinicalPearl = Color(0xFFF4ECE8)
internal val OsdClinicalMuted = Color(0xFFCBBDB7)
internal val OsdClinicalCyan = Color(0xFFA6E3EC)

/**
 * Scope observation orientation matched to `@geometry-camera` canonical station poses.
 */
internal enum class EndoscopyScopeMode {
    FORWARD,
    RETROFLEXION,
}

/**
 * Zone-accurate gastric motility states (e.g. `RUGAE_MOTION` is strictly restricted to Fundus/Body;
 * Antrum/Angle use `ANTRAL_CONTRACTION`/`BASAL_SLOW_WAVE`, Cardia uses `CARDIA_TONE`/`BASAL_SLOW_WAVE`,
 * and Pylorus uses `PYLORUS_CLOSED`/`PYLORUS_OPEN`/`ANTRAL_CONTRACTION`).
 */
internal enum class GastricMotilityState(val index: Int) {
    BASAL_SLOW_WAVE(0),
    MUCUS_RIPPLE(1),
    RUGAE_MOTION(2),
    ANTRAL_CONTRACTION(3),
    PYLORUS_CLOSED(4),
    PYLORUS_OPEN(5),
    CARDIA_TONE(6),
    DUODENAL_SEGMENTATION(7);

    companion object {
        fun fromIndex(index: Int): GastricMotilityState =
            entries.firstOrNull { it.index == index } ?: BASAL_SLOW_WAVE
    }
}

/**
 * Sub-zone along the Gastric Body (胃体上/中/下部).
 */
internal enum class GastricBodyZone(val zoneValue: Float) {
    UPPER(0.14f),
    MID(0.50f),
    LOWER(0.88f),
}

/**
 * Five anatomical wall observation presets inside the Gastric Body (胃体全景 + 四壁).
 * Preset indices map 1:1 to `GastricRenderState.bodyWallPreset` (`0..4`).
 */
internal enum class GastricBodyWall(val presetIndex: Int) {
    PANORAMIC(0),
    GREATER(1),
    LESSER(2),
    ANTERIOR(3),
    POSTERIOR(4),
}

/**
 * Three anatomical Duodenum observation presets (D1 球部/穹窿, D2 大乳头/环皱, D3 水平部).
 * Preset indices map 1:1 to `GastricRenderState.duodenumPreset` (`0..2`).
 */
internal enum class GastricDuodenumView(val presetIndex: Int) {
    D1_BULB(0),
    D2_PAPILLA(1),
    D3_HORIZ(2),
}

/**
 * Per-station clinical reference profile for physiological HUD calibration.
 * Station indices match `EndoscopyVisualizerMode.stationIndex` (`0=Cardia .. 5=Pylorus`).
 */
internal data class GastricStationClinicalProfile(
    val stationIndex: Int,
    val scopeMode: EndoscopyScopeMode,
    val baselineLuminalPh: Float,
    val isPhTransitionZone: Boolean,
    val proximalTransitionPh: Float,
    val distalTransitionPh: Float,
    val hasDependentMucusPool: Boolean,
    val basalPressureMmHg: Float,
    val peakPressureMmHg: Float,
)

/**
 * Calibrated clinical physiology constants & pure calculation helpers (JVM unit-testable).
 */
internal object GastricClinicalPhysiology {
    const val VIEWPORT_ASPECT_RATIO: Float = 1.0f
    const val MAX_VIEWPORT_WIDTH_PORTRAIT_DP: Float = 304f
    const val MAX_VIEWPORT_WIDTH_LANDSCAPE_DP: Float = 260f

    // Healthy resting core gastric temperature (normothermic, never febrile 37.8-38.0°C)
    const val CORE_TEMP_MIN_C: Float = 36.9f
    const val CORE_TEMP_NOMINAL_C: Float = 37.0f
    const val CORE_TEMP_MAX_C: Float = 37.1f

    // Normal gastric electrical slow wave pacemaker (ICC normogastria ~3 cpm, 20 s period)
    const val SLOW_WAVE_MIN_CPM: Float = 2.8f
    const val SLOW_WAVE_NOMINAL_CPM: Float = 3.0f
    const val SLOW_WAVE_MAX_CPM: Float = 3.2f

    // Healthy adult resting heart rate (kept explicitly labeled HR & distinct from gastric slow wave)
    const val HEART_RATE_MIN_BPM: Int = 60
    const val HEART_RATE_NOMINAL_BPM: Int = 66
    const val HEART_RATE_MAX_BPM: Int = 82

    // Fasting clear gastric fluid lake volume in left lateral decubitus (~85 mL deepened Fundus pocket)
    const val FASTING_MUCUS_LAKE_MIN_ML: Int = 68
    const val FASTING_MUCUS_LAKE_NOMINAL_ML: Int = 85
    const val FASTING_MUCUS_LAKE_MAX_ML: Int = 109

    // Mucus-bicarbonate barrier surface pH protecting gastric epithelium
    const val MUCOSAL_BARRIER_SURFACE_PH: Float = 6.8f

    // Peak pyloric sphincter closure pressure (mmHg)
    const val PYLORUS_CLOSURE_PEAK_MMHG: Float = 172f

    val stationProfiles: List<GastricStationClinicalProfile> = listOf(
        // 0: CARDIA (Forward) — Distal esophagus -> gastric Z-line transition, LES basal tone, no pool
        GastricStationClinicalProfile(
            stationIndex = 0,
            scopeMode = EndoscopyScopeMode.FORWARD,
            baselineLuminalPh = 2.2f,
            isPhTransitionZone = true,
            proximalTransitionPh = 4.8f,
            distalTransitionPh = 2.2f,
            hasDependentMucusPool = false,
            basalPressureMmHg = 12f,
            peakPressureMmHg = 24f,
        ),
        // 1: FUNDUS (Dome View) — Unobstructed blind dome + deepened clear fluid lake (~85 mL)
        GastricStationClinicalProfile(
            stationIndex = 1,
            scopeMode = EndoscopyScopeMode.RETROFLEXION,
            baselineLuminalPh = 1.7f,
            isPhTransitionZone = false,
            proximalTransitionPh = 1.7f,
            distalTransitionPh = 1.7f,
            hasDependentMucusPool = true,
            basalPressureMmHg = 5f,
            peakPressureMmHg = 10f,
        ),
        // 2: BODY (Forward) — Oxyntic corpus with dependent greater-curvature mucus pool
        GastricStationClinicalProfile(
            stationIndex = 2,
            scopeMode = EndoscopyScopeMode.FORWARD,
            baselineLuminalPh = 1.8f,
            isPhTransitionZone = false,
            proximalTransitionPh = 1.8f,
            distalTransitionPh = 1.8f,
            hasDependentMucusPool = true,
            basalPressureMmHg = 6f,
            peakPressureMmHg = 18f,
        ),
        // 3: ANGLE (J-Turn Retroflexion) — Smooth crescent Angular Incisura arch, above dependent pool
        GastricStationClinicalProfile(
            stationIndex = 3,
            scopeMode = EndoscopyScopeMode.RETROFLEXION,
            baselineLuminalPh = 2.0f,
            isPhTransitionZone = false,
            proximalTransitionPh = 2.0f,
            distalTransitionPh = 2.0f,
            hasDependentMucusPool = false,
            basalPressureMmHg = 7f,
            peakPressureMmHg = 28f,
        ),
        // 4: ANTRUM (Forward) — Smooth flat pyloric antrum, active peristaltic wave 35..50 mmHg
        GastricStationClinicalProfile(
            stationIndex = 4,
            scopeMode = EndoscopyScopeMode.FORWARD,
            baselineLuminalPh = 2.4f,
            isPhTransitionZone = false,
            proximalTransitionPh = 2.4f,
            distalTransitionPh = 2.4f,
            hasDependentMucusPool = false,
            basalPressureMmHg = 7f,
            peakPressureMmHg = 48f,
        ),
        // 5: PYLORUS (Forward) — Pyloric Canal & Sphincter Torus (~4.2), closure peak 120..180 mmHg
        GastricStationClinicalProfile(
            stationIndex = 5,
            scopeMode = EndoscopyScopeMode.FORWARD,
            baselineLuminalPh = 4.2f,
            isPhTransitionZone = false,
            proximalTransitionPh = 4.2f,
            distalTransitionPh = 4.2f,
            hasDependentMucusPool = false,
            basalPressureMmHg = 8f,
            peakPressureMmHg = PYLORUS_CLOSURE_PEAK_MMHG,
        ),
        // 6: DUODENUM (Forward) — Alkaline D1 Bulb / D2 Major Papilla & Kerckring / D3 Horizontal (11.5 cpm)
        GastricStationClinicalProfile(
            stationIndex = 6,
            scopeMode = EndoscopyScopeMode.FORWARD,
            baselineLuminalPh = 6.45f,
            isPhTransitionZone = false,
            proximalTransitionPh = 6.45f,
            distalTransitionPh = 6.45f,
            hasDependentMucusPool = false,
            basalPressureMmHg = 8f,
            peakPressureMmHg = 28f,
        ),
    )

    fun profileForStation(stationIndex: Int): GastricStationClinicalProfile =
        stationProfiles[stationIndex.coerceIn(0, stationProfiles.lastIndex)]

    fun formatLuminalPh(stationIndex: Int, dynamicPh: Float): String {
        val profile = profileForStation(stationIndex)
        return if (profile.isPhTransitionZone) {
            String.format(
                Locale.US,
                "pH %.1f→%.1f",
                profile.proximalTransitionPh,
                dynamicPh.coerceIn(1.9f, 5.2f),
            )
        } else {
            String.format(Locale.US, "pH %.1f", dynamicPh)
        }
    }

    fun computeZoneLuminalPh(
        stationIndex: Int,
        pylorusAperture: Float,
        timeSec: Float,
    ): Float {
        val profile = profileForStation(stationIndex)
        val microDrift = 0.04f * sin(timeSec * 0.22f)
        return when (profile.stationIndex) {
            0 -> (profile.distalTransitionPh + microDrift).coerceIn(2.1f, 2.3f)
            5 -> {
                // Open pyloric ring reveals duodenal bicarbonate neutralization slightly lifting interfacial pH
                val openBonus = (pylorusAperture.coerceIn(0f, 1f) - 0.5f) * 0.36f
                (profile.baselineLuminalPh + openBonus + microDrift).coerceIn(3.9f, 4.5f)
            }
            6 -> (profile.baselineLuminalPh + microDrift).coerceIn(5.6f, 6.85f)
            else -> (profile.baselineLuminalPh + microDrift).coerceIn(1.5f, 2.7f)
        }
    }

    fun computeIntraluminalPressureMmHg(
        stationIndex: Int,
        clench: Float,
        rugaeAmplitude: Float,
        pylorusAperture: Float,
    ): Float {
        val profile = profileForStation(stationIndex)
        val c = clench.coerceIn(0f, 1f)
        val r = rugaeAmplitude.coerceIn(0f, 1f)
        return when (profile.stationIndex) {
            5 -> {
                // Pyloric ring: ~8 mmHg when open, surging smoothly up to 120..180 mmHg on full stellate closure
                val closure = 1f - pylorusAperture.coerceIn(0f, 1f)
                val sphincterCurve = closure.pow(1.55f)
                (profile.basalPressureMmHg + sphincterCurve * (profile.peakPressureMmHg - profile.basalPressureMmHg))
                    .coerceIn(5f, 180f)
            }
            4 -> {
                // Antral peristaltic wave: ~7 mmHg basal rising to ~35..50 mmHg during contraction peak
                val drive = (c * 0.72f + r * 0.28f).coerceIn(0f, 1f)
                (profile.basalPressureMmHg + drive * (profile.peakPressureMmHg - profile.basalPressureMmHg))
                    .coerceIn(5f, 52f)
            }
            else -> {
                val drive = (c * 0.55f + r * 0.45f).coerceIn(0f, 1f)
                (profile.basalPressureMmHg + drive * (profile.peakPressureMmHg - profile.basalPressureMmHg))
                    .coerceIn(4f, 35f)
            }
        }
    }

    fun computeMucusLakeVolumeMl(fluidLevel: Float): Int {
        // Maps resting fluidLevel (~0.35) to exact ~85 mL within enlarged Fundus fasting 68..109 mL range
        val normalized = ((fluidLevel - 0.16f) / 0.46f).coerceIn(0f, 1f)
        return (FASTING_MUCUS_LAKE_MIN_ML + normalized * (FASTING_MUCUS_LAKE_MAX_ML - FASTING_MUCUS_LAKE_MIN_ML))
            .roundToInt()
            .coerceIn(FASTING_MUCUS_LAKE_MIN_ML, FASTING_MUCUS_LAKE_MAX_ML)
    }

    /**
     * Resolves a medically accurate, zone-aware motility status for the given station:
     * - Cardia (0): `CARDIA_TONE` / `BASAL_SLOW_WAVE` (never rugae)
     * - Fundus (1) & Body (2): `RUGAE_MOTION` / `MUCUS_RIPPLE` / `BASAL_SLOW_WAVE`
     * - Angle (3) & Antrum (4): `ANTRAL_CONTRACTION` / `BASAL_SLOW_WAVE` (smooth mucosa, zero rugae)
     * - Pylorus (5): `PYLORUS_CLOSED` / `PYLORUS_OPEN` / `ANTRAL_CONTRACTION`
     */
    fun resolveMotilityState(
        stationIndex: Int,
        clench: Float,
        rugaeAmplitude: Float,
        bubbleActivity: Float,
        pylorusAperture: Float,
    ): GastricMotilityState {
        val st = stationIndex.coerceIn(0, stationProfiles.lastIndex)
        val c = clench.coerceIn(0f, 1f)
        val r = rugaeAmplitude.coerceIn(0f, 1f)
        val b = bubbleActivity.coerceIn(0f, 1f)
        val ap = pylorusAperture.coerceIn(0f, 1f)
        return when (st) {
            0 -> {
                if (c >= 0.34f || r >= 0.34f) GastricMotilityState.CARDIA_TONE
                else GastricMotilityState.BASAL_SLOW_WAVE
            }
            1, 2 -> {
                when {
                    b >= 0.52f && r < 0.40f && c < 0.55f -> GastricMotilityState.MUCUS_RIPPLE
                    r >= 0.30f || c >= 0.45f -> GastricMotilityState.RUGAE_MOTION
                    else -> GastricMotilityState.BASAL_SLOW_WAVE
                }
            }
            3, 4 -> {
                if (c >= 0.32f || r >= 0.34f) GastricMotilityState.ANTRAL_CONTRACTION
                else GastricMotilityState.BASAL_SLOW_WAVE
            }
            5 -> {
                when {
                    ap <= 0.28f -> GastricMotilityState.PYLORUS_CLOSED
                    ap >= 0.66f -> GastricMotilityState.PYLORUS_OPEN
                    else -> GastricMotilityState.ANTRAL_CONTRACTION
                }
            }
            6 -> GastricMotilityState.DUODENAL_SEGMENTATION
            else -> GastricMotilityState.BASAL_SLOW_WAVE
        }
    }
}

@Immutable
internal data class ClinicalHudBarSnapshot(
    val stationIndex: Int = 2,
    val tempTenths: Int = 370,
    val heartRateBpm: Int = GastricClinicalPhysiology.HEART_RATE_NOMINAL_BPM,
    val pressureMmHg: Int = 8,
    val mucusLakeMl: Int = GastricClinicalPhysiology.FASTING_MUCUS_LAKE_NOMINAL_ML,
    val pressureNormalized: Float = 0.15f,
    val phase: GastricDigestionPhase = GastricDigestionPhase.FASTING_REST,
    val capacityPercent: Int = 7,
    val isActiveDigestion: Boolean = false,
)

/**
 * Clinical 3D Living Gastric Endoscopy Monitor ("活体胃内窥实景").
 *
 * Renders a centered 1:1 square endoscopic viewport (`aspectRatio(1f)`) powered by OpenGL ES 3.0
 * (`GastricEndoscopyTextureView`) coupled with [GastricDigestionEngine] for live audio-reactive
 * organ motility, 3D bolus-to-chyme digestion physics, responsive tactile controls, and seamless
 * inline <-> full-screen modal transition (`GastricFullscreenDialog`).
 */
@Composable
fun GastricEndoscopyVisualizer(
    telemetry: AudioTelemetrySnapshot,
    reverbWet: Float,
    reverbTimeSec: Float,
    stereoWidth: Float,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    viewMode: EndoscopyVisualizerMode,
    onSelectViewMode: (EndoscopyVisualizerMode) -> Unit,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val isPreview = LocalInspectionMode.current
    val haptics = LocalHapticFeedback.current
    val appContext = LocalContext.current

    // Retain single persistent Filament 1.81.1 Engine + loaded assets across Inline <-> Fullscreen toggles
    DisposableEffect(isPreview) {
        val heldRuntime = if (!isPreview) {
            runCatching { GastricFilamentRuntime.acquire(appContext) }
                .onFailure { err -> android.util.Log.e("GastricEndoscopyVis", "Failed to acquire Filament runtime", err) }
                .getOrNull()
        } else {
            null
        }
        onDispose {
            heldRuntime?.release()
        }
    }

    // Optimistic local station mirror synced with upstream viewMode so taps respond on frame 0
    var localViewMode by remember(viewMode) { mutableStateOf(viewMode) }
    var bodyZone by remember { mutableStateOf(GastricBodyZone.MID) }
    var bodyWall by remember { mutableStateOf(GastricBodyWall.PANORAMIC) }
    var duodenumView by remember { mutableStateOf(GastricDuodenumView.D2_PAPILLA) }
    var autoTour by remember { mutableStateOf(false) }
    var autoTourStationIdx by remember { mutableIntStateOf(viewMode.stationIndex) }
    var dragYawOffset by remember { mutableFloatStateOf(0f) }
    var dragPitchOffset by remember { mutableFloatStateOf(0f) }
    var freeCamForwardOffsetM by remember { mutableFloatStateOf(0f) }
    var motionIntensity by remember { mutableFloatStateOf(LivingGastricPhysicsEngine.DEFAULT_MOTION_INTENSITY) }
    var isFullscreen by remember { mutableStateOf(false) }

    // Pre-allocated 18-band spectrum scratch, coupled digestion + camera physics & lock-free GPU state
    val scratchBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    val physics = remember {
        LivingGastricPhysicsEngine(
            initialStation = viewMode.stationIndex.toFloat(),
            isPreview = isPreview,
        )
    }
    val renderState = remember { GastricRenderState() }

    val isLiveSignal = isPlaying || telemetry.peakL > 0.004f || telemetry.peakR > 0.004f
    val bandEnergies = remember(telemetry, isLiveSignal) {
        if (isLiveSignal) {
            AudioSpectrumAnalyzer.computeBandEnergies(telemetry, scratchBands)
        } else {
            AudioBandEnergies.Silent
        }
    }

    // Feed live targets into physics engine cleanly (canonical wall framing is handled by camera rig;
    // lookYaw/lookPitch/freeCamForwardTarget are strictly additive offsets starting at 0f)
    physics.latestTelemetry = telemetry
    physics.latestBands = bandEnergies
    physics.latestReverbWet = reverbWet.coerceIn(0f, 1f)
    physics.latestReverbTime = reverbTimeSec.coerceIn(0.1f, 5f)
    physics.latestStereoWidth = stereoWidth.coerceIn(0f, 1f)
    physics.latestIsPlaying = isLiveSignal
    physics.reducedMotion = reducedMotion
    physics.autoTourEnabled = autoTour
    physics.targetStationIndex = localViewMode.stationIndex.toFloat()
    physics.targetBodyZone = bodyZone.zoneValue
    physics.targetBodyWallPreset = if (autoTour) GastricBodyWall.PANORAMIC.presetIndex else bodyWall.presetIndex
    physics.targetDuodenumPreset = if (autoTour) GastricDuodenumView.D2_PAPILLA.presetIndex else duodenumView.presetIndex
    physics.targetLookYaw = dragYawOffset
    physics.targetLookPitch = dragPitchOffset
    physics.freeCamForwardTarget = freeCamForwardOffsetM
    physics.motionIntensity = motionIntensity
    physics.publishTo(renderState)

    // Throttled header/footer & fullscreen telemetry snapshots (~6 Hz, zero 90 FPS Compose layout churn)
    var hudBarSnapshot by remember {
        mutableStateOf(physics.toHudBarSnapshot(localViewMode.stationIndex))
    }
    var digestionSnapshot by remember {
        mutableStateOf(physics.digestionEngine.snapshot(localViewMode.stationIndex))
    }

    // Draw-phase-only ~10 Hz OSD redraw state: NEVER read in composable body (0 Hz parent recomposition!)
    val osdTickState = remember { mutableLongStateOf(0L) }

    // 90/120 Hz lock-free physics bridge (runs completely decoupled from Compose recomposition)
    LaunchedEffect(reducedMotion, isPreview) {
        if (isPreview) return@LaunchedEffect
        var hudSyncAccumSec = 0f
        var osdSyncAccumSec = 0f
        if (reducedMotion) {
            while (true) {
                delay(120L)
                physics.step(0.05f)
                physics.publishTo(renderState)
                val currentIdx = physics.stationPos.roundToInt().coerceIn(0, 6)
                if (physics.autoTourEnabled && currentIdx != autoTourStationIdx) {
                    autoTourStationIdx = currentIdx
                }
                hudSyncAccumSec += 0.12f
                if (hudSyncAccumSec >= 0.165f) {
                    hudSyncAccumSec = 0f
                    val nextSnap = physics.toHudBarSnapshot(currentIdx)
                    if (nextSnap != hudBarSnapshot) hudBarSnapshot = nextSnap
                    digestionSnapshot = physics.latestDigestionSnapshot
                }
                osdTickState.longValue += 1L
            }
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    physics.step(dt)
                    physics.publishTo(renderState)
                    val currentIdx = physics.stationPos.roundToInt().coerceIn(0, 6)
                    if (physics.autoTourEnabled && currentIdx != autoTourStationIdx) {
                        autoTourStationIdx = currentIdx
                    }
                    osdSyncAccumSec += dt
                    if (osdSyncAccumSec >= 0.10f) {
                        osdSyncAccumSec = 0f
                        osdTickState.longValue = nowNs
                    }
                    hudSyncAccumSec += dt
                    if (hudSyncAccumSec >= 0.165f) {
                        hudSyncAccumSec = 0f
                        val nextSnap = physics.toHudBarSnapshot(currentIdx)
                        if (nextSnap != hudBarSnapshot) hudBarSnapshot = nextSnap
                        digestionSnapshot = physics.latestDigestionSnapshot
                    }
                }
                lastNs = nowNs
            }
        }
    }

    val activeStationIdx = if (autoTour) autoTourStationIdx else localViewMode.stationIndex
    val activeProfile = GastricClinicalPhysiology.profileForStation(activeStationIdx)

    // Unified interactive callbacks shared by Inline and Fullscreen views (immediate frame-0 sync)
    val handleSelectStation: (EndoscopyVisualizerMode) -> Unit = { station ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        autoTour = false
        dragYawOffset = 0f
        dragPitchOffset = 0f
        freeCamForwardOffsetM = 0f
        localViewMode = station
        physics.autoTourEnabled = false
        physics.resetFreeCamera()
        physics.targetStationIndex = station.stationIndex.toFloat()
        physics.publishTo(renderState)
        hudBarSnapshot = physics.toHudBarSnapshot(station.stationIndex)
        osdTickState.longValue += 1L
        onSelectViewMode(station)
    }
    val handleToggleAutoTour: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        autoTour = !autoTour
        if (autoTour) {
            dragYawOffset = 0f
            dragPitchOffset = 0f
            freeCamForwardOffsetM = 0f
            physics.resetFreeCamera()
        }
        physics.autoTourEnabled = autoTour
        physics.publishTo(renderState)
        osdTickState.longValue += 1L
    }
    val handleSelectBodyZone: (GastricBodyZone) -> Unit = { zone ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        bodyZone = zone
        dragYawOffset = 0f
        dragPitchOffset = 0f
        freeCamForwardOffsetM = 0f
        physics.resetFreeCamera()
        physics.targetBodyZone = zone.zoneValue
        physics.publishTo(renderState)
        osdTickState.longValue += 1L
    }
    val handleSelectBodyWall: (GastricBodyWall) -> Unit = { wall ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        bodyWall = wall
        dragYawOffset = 0f
        dragPitchOffset = 0f
        freeCamForwardOffsetM = 0f
        physics.resetFreeCamera()
        physics.targetBodyWallPreset = wall.presetIndex
        physics.publishTo(renderState)
        osdTickState.longValue += 1L
    }
    val handleSelectDuodenumView: (GastricDuodenumView) -> Unit = { duod ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        duodenumView = duod
        dragYawOffset = 0f
        dragPitchOffset = 0f
        freeCamForwardOffsetM = 0f
        physics.resetFreeCamera()
        physics.targetDuodenumPreset = duod.presetIndex
        physics.publishTo(renderState)
        osdTickState.longValue += 1L
    }
    val handleUpdateDragOffset: (Float, Float) -> Unit = { nextYaw, nextPitch ->
        val clampedYaw = nextYaw.coerceIn(
            -LivingGastricPhysicsEngine.MAX_LOOK_YAW_RAD,
            LivingGastricPhysicsEngine.MAX_LOOK_YAW_RAD,
        )
        val clampedPitch = nextPitch.coerceIn(
            -LivingGastricPhysicsEngine.MAX_LOOK_PITCH_RAD,
            LivingGastricPhysicsEngine.MAX_LOOK_PITCH_RAD,
        )
        dragYawOffset = clampedYaw
        dragPitchOffset = clampedPitch
        physics.targetLookYaw = clampedYaw
        physics.targetLookPitch = clampedPitch
        physics.publishTo(renderState)
    }
    val handleNudgeFreeLook: (Float, Float) -> Unit = { dYawRad, dPitchRad ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (autoTour) {
            autoTour = false
            physics.autoTourEnabled = false
        }
        physics.nudgeFreeLook(dYawRad, dPitchRad)
        dragYawOffset = physics.targetLookYaw
        dragPitchOffset = physics.targetLookPitch
        physics.publishTo(renderState)
    }
    val handleNudgeFreeForward: (Float) -> Unit = { deltaM ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (autoTour) {
            autoTour = false
            physics.autoTourEnabled = false
        }
        physics.nudgeFreeForward(deltaM)
        freeCamForwardOffsetM = physics.freeCamForwardTarget
        physics.publishTo(renderState)
    }
    val handleResetFreeCamera: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        physics.resetFreeCamera()
        dragYawOffset = 0f
        dragPitchOffset = 0f
        freeCamForwardOffsetM = 0f
        physics.publishTo(renderState)
    }
    val handleChangeMotionIntensity: (Float) -> Unit = { next ->
        val clamped = next.coerceIn(
            LivingGastricPhysicsEngine.MIN_MOTION_INTENSITY,
            LivingGastricPhysicsEngine.MAX_MOTION_INTENSITY,
        )
        motionIntensity = clamped
        physics.motionIntensity = clamped
        physics.publishTo(renderState)
    }
    val handleTriggerDigestionAction: (GastricIngestAction) -> Unit = { action ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        physics.triggerDigestionAction(action)
        physics.publishTo(renderState)
        digestionSnapshot = physics.latestDigestionSnapshot
        hudBarSnapshot = physics.toHudBarSnapshot(activeStationIdx)
        osdTickState.longValue += 1L
    }

    // Localized UI & OSD strings resolved cleanly outside DrawScope
    val stationNames = listOf(
        tr(R.string.endo_station_cardia),
        tr(R.string.endo_station_fundus),
        tr(R.string.endo_station_body),
        tr(R.string.endo_station_angle),
        tr(R.string.endo_station_antrum),
        tr(R.string.endo_station_pylorus),
        tr(R.string.endo_station_duodenum),
    )
    val zoneLabels = listOf(
        tr(R.string.endo_body_zone_upper),
        tr(R.string.endo_body_zone_mid),
        tr(R.string.endo_body_zone_lower),
    )
    val wallLabels = listOf(
        tr(R.string.endo_wall_panoramic),
        tr(R.string.endo_wall_greater),
        tr(R.string.endo_wall_lesser),
        tr(R.string.endo_wall_anterior),
        tr(R.string.endo_wall_posterior),
    )
    val duodenumLabels = listOf(
        tr(R.string.endo_duod_d1_bulb),
        tr(R.string.endo_duod_d2_papilla),
        tr(R.string.endo_duod_d3_horiz),
    )
    val duodenumSubLabels = listOf(
        tr(R.string.endo_sub_duod_d1),
        tr(R.string.endo_sub_duod_d2),
        tr(R.string.endo_sub_duod_d3),
    )
    val stationSubLabels = listOf(
        tr(R.string.endo_sub_cardia),
        tr(R.string.endo_sub_fundus),
        "${zoneLabels[bodyZone.ordinal]}·${wallLabels[bodyWall.ordinal]}",
        tr(R.string.endo_sub_angle),
        tr(R.string.endo_sub_antrum),
        tr(R.string.endo_sub_pylorus),
        duodenumSubLabels[duodenumView.ordinal],
    )
    val patientPositionLabel = tr(R.string.endo_patient_position)
    val scopeForwardLabel = tr(R.string.endo_scope_forward)
    val scopeRetroflexLabel = tr(R.string.endo_scope_retroflex)
    val hrFmt = tr(R.string.endo_osd_hr_fmt)
    val pressureFmt = tr(R.string.endo_osd_pressure_fmt)
    val mucusLakeFmt = tr(R.string.endo_osd_mucus_lake_fmt)
    val activePoolFmt = tr(R.string.endo_osd_pool_active_fmt)
    val noFluidPoolLabel = tr(R.string.endo_osd_no_fluid_pool)
    val barrierSurfacePhLabel = tr(R.string.endo_barrier_surface_ph)
    val barrierMucosalPhLabel = tr(R.string.endo_barrier_mucosal_ph)
    val barrierZLineLabel = tr(R.string.endo_barrier_zline)
    val barrierDuodenalLabel = tr(R.string.endo_barrier_duodenal)
    val barrierDuodAlkalineLabel = tr(R.string.endo_barrier_duod_alkaline)
    val resetViewHintLabel = tr(R.string.endo_reset_view_hint)

    val osdStrings = LivingGastroOsdStrings(
        stationNames = stationNames,
        scopeForward = scopeForwardLabel,
        scopeRetroflex = scopeRetroflexLabel,
        slowWaveFmt = tr(R.string.endo_osd_slow_wave_fmt),
        stateCalm = tr(R.string.endo_state_calm),
        stateSecrete = tr(R.string.endo_state_secrete),
        statePeristalsis = tr(R.string.endo_state_peristalsis),
        stateClench = tr(R.string.endo_state_clench),
        stateCardiaTone = tr(R.string.endo_state_cardia_tone),
        statePylorusClosed = tr(R.string.endo_state_pylorus_closed),
        statePylorusOpen = tr(R.string.endo_state_pylorus_open),
        stateDuodSegmentation = tr(R.string.endo_state_duod_segmentation),
    )

    val activeBarrierCue = when (activeStationIdx) {
        0 -> barrierZLineLabel
        1 -> barrierSurfacePhLabel
        5 -> barrierDuodenalLabel
        6 -> barrierDuodAlkalineLabel
        else -> barrierMucosalPhLabel
    }

    val activePhaseLabel = digestionPhaseLabel(hudBarSnapshot.phase)
    val inlineFluidLabel = when {
        hudBarSnapshot.isActiveDigestion && activeProfile.hasDependentMucusPool ->
            String.format(Locale.getDefault(), activePoolFmt, hudBarSnapshot.mucusLakeMl)
        activeProfile.hasDependentMucusPool ->
            String.format(Locale.getDefault(), mucusLakeFmt, hudBarSnapshot.mucusLakeMl)
        hudBarSnapshot.isActiveDigestion -> activePhaseLabel
        else -> noFluidPoolLabel
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(ScopeBezelHeader, ScopeBezelVoid),
                ),
            )
            .border(1.dp, ScopeBezelHairline, RoundedCornerShape(11.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // 1. Clinical Gastroscopy Anatomical Route Bar: 贲门 › 胃底 › 胃体 › 胃角 › 胃窦 › 幽门 + 巡检
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EndoscopyVisualizerMode.entries.forEachIndexed { idx, station ->
                    val selected = if (autoTour) {
                        activeStationIdx == idx
                    } else {
                        localViewMode == station
                    }
                    val isFluidLandmark = station == EndoscopyVisualizerMode.FUNDUS
                    AnatomicalStationPill(
                        label = stationNames[idx],
                        selected = selected,
                        accent = if (isFluidLandmark) MucusClearCyan else MucosaSalmonAccent,
                        container = if (isFluidLandmark) {
                            MucusClearSoft.copy(alpha = 0.78f)
                        } else {
                            MucosaSalmonSoft.copy(alpha = 0.62f)
                        },
                        onClick = { handleSelectStation(station) },
                    )
                    if (idx < EndoscopyVisualizerMode.entries.lastIndex) {
                        Text(
                            text = "›",
                            fontSize = 9.5.sp,
                            color = OsdClinicalMuted.copy(alpha = 0.34f),
                        )
                    }
                }
            }

            // Auto-Tour toggle (always reachable outside horizontal scroll)
            AnatomicalStationPill(
                label = tr(R.string.endo_auto_tour),
                selected = autoTour,
                accent = MucusClearCyan,
                container = MucusClearSoft.copy(alpha = 0.78f),
                showLiveDot = autoTour,
                onClick = handleToggleAutoTour,
            )
        }

        // 2. Contextual Gastric Body Sub-Perspective Strip (胃体 上/中/下部及四壁)
        if (localViewMode == EndoscopyVisualizerMode.BODY && !autoTour) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GastricBodyZone.entries.forEachIndexed { idx, zone ->
                    SubPerspectiveChip(
                        label = zoneLabels[idx],
                        selected = bodyZone == zone,
                        accent = MucosaSalmonAccent,
                        onClick = { handleSelectBodyZone(zone) },
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(width = 1.dp, height = 10.dp)
                        .background(ScopeBezelHairline),
                )
                GastricBodyWall.entries.forEachIndexed { idx, wall ->
                    SubPerspectiveChip(
                        label = wallLabels[idx],
                        selected = bodyWall == wall,
                        accent = MucusClearCyan,
                        onClick = { handleSelectBodyWall(wall) },
                    )
                }
            }
        }

        // 2b. Contextual Duodenum Sub-Perspective Strip (十二指肠 D1球部 / D2大乳头环皱 / D3水平部)
        if (localViewMode == EndoscopyVisualizerMode.DUODENUM && !autoTour) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GastricDuodenumView.entries.forEachIndexed { idx, preset ->
                    SubPerspectiveChip(
                        label = duodenumLabels[idx],
                        selected = duodenumView == preset,
                        accent = ColaAmberAccent,
                        onClick = { handleSelectDuodenumView(preset) },
                    )
                }
            }
        }

        // 3. Flat Non-Button Clinical Inspection Metadata Header (Patient Position, Scope Mode, Core Temp & HR)
        ClinicalMetadataHeaderRow(
            patientPositionLabel = patientPositionLabel,
            scopeMode = activeProfile.scopeMode,
            scopeForwardLabel = scopeForwardLabel,
            scopeRetroflexLabel = scopeRetroflexLabel,
            landmarkSubLabel = stationSubLabels[activeStationIdx],
            tempTenths = hudBarSnapshot.tempTenths,
            hrLabel = String.format(Locale.getDefault(), hrFmt, hudBarSnapshot.heartRateBpm),
        )

        // 4. Centered 1:1 Square Photorealistic 3D OpenGL ES 3.0 Endoscopic Viewport
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            GastricViewportCanvasSurface(
                renderState = renderState,
                physics = physics,
                osdStrings = osdStrings,
                osdTickState = osdTickState,
                dragYawOffset = dragYawOffset,
                dragPitchOffset = dragPitchOffset,
                freeCamForwardOffsetM = freeCamForwardOffsetM,
                onUpdateDragOffset = handleUpdateDragOffset,
                onResetDragOffset = handleResetFreeCamera,
                resetViewHintLabel = resetViewHintLabel,
                mountGlSurface = !isPreview && !isFullscreen,
                isPreview = isPreview,
                isFullscreen = false,
                modifier = Modifier
                    .widthIn(
                        max = if (isLandscape) {
                            GastricClinicalPhysiology.MAX_VIEWPORT_WIDTH_LANDSCAPE_DP.dp
                        } else {
                            GastricClinicalPhysiology.MAX_VIEWPORT_WIDTH_PORTRAIT_DP.dp
                        },
                    )
                    .fillMaxWidth()
                    .aspectRatio(GastricClinicalPhysiology.VIEWPORT_ASPECT_RATIO),
            )
        }

        // 5. Flat Clinical Telemetry Footer + Clickable Digest & Fullscreen Buttons
        ClinicalTelemetryFooterRow(
            hasDependentMucusPool = activeProfile.hasDependentMucusPool || hudBarSnapshot.isActiveDigestion,
            fluidStatusLabel = inlineFluidLabel,
            barrierCueLabel = activeBarrierCue,
            pressureLabel = String.format(Locale.getDefault(), pressureFmt, hudBarSnapshot.pressureMmHg),
            pressureNormalized = hudBarSnapshot.pressureNormalized,
            feedCtaLabel = tr(R.string.endo_fullscreen_feed_cta),
            fullscreenLabel = tr(R.string.endo_fullscreen_enter),
            onOpenFullscreen = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                isFullscreen = true
            },
        )
    }

    // Edge-to-Edge Fullscreen Endoscopy & Interactive Digestion Modal (single shared Filament runtime)
    if (isFullscreen) {
        GastricFullscreenDialog(
            renderState = renderState,
            physics = physics,
            digestionSnapshot = digestionSnapshot,
            hudBarSnapshot = hudBarSnapshot,
            osdStrings = osdStrings,
            osdTickState = osdTickState,
            isPreview = isPreview,
            isLandscape = isLandscape,
            selectedViewMode = localViewMode,
            activeStationIdx = activeStationIdx,
            bodyZone = bodyZone,
            bodyWall = bodyWall,
            duodenumView = duodenumView,
            autoTour = autoTour,
            dragYawOffset = dragYawOffset,
            dragPitchOffset = dragPitchOffset,
            freeCamForwardOffsetM = freeCamForwardOffsetM,
            motionIntensity = motionIntensity,
            stationNames = stationNames,
            zoneLabels = zoneLabels,
            wallLabels = wallLabels,
            duodenumLabels = duodenumLabels,
            stationSubLabels = stationSubLabels,
            activeBarrierCue = activeBarrierCue,
            onSelectStation = handleSelectStation,
            onToggleAutoTour = handleToggleAutoTour,
            onSelectBodyZone = handleSelectBodyZone,
            onSelectBodyWall = handleSelectBodyWall,
            onSelectDuodenumView = handleSelectDuodenumView,
            onUpdateDragOffset = handleUpdateDragOffset,
            onNudgeFreeLook = handleNudgeFreeLook,
            onNudgeFreeForward = handleNudgeFreeForward,
            onResetFreeCamera = handleResetFreeCamera,
            onChangeMotionIntensity = handleChangeMotionIntensity,
            onTriggerDigestionAction = handleTriggerDigestionAction,
            onDismiss = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                isFullscreen = false
            },
        )
    }
}

/**
 * Shared 1:1 square GL + Canvas OSD + Rounded-Octagon Bezel + Drag/Double-Tap viewport
 * used identically by both the inline rack monitor and [GastricFullscreenDialog].
 */
@Composable
internal fun GastricViewportCanvasSurface(
    renderState: GastricRenderState,
    physics: LivingGastricPhysicsEngine,
    osdStrings: LivingGastroOsdStrings,
    osdTickState: LongState,
    dragYawOffset: Float,
    dragPitchOffset: Float,
    freeCamForwardOffsetM: Float = 0f,
    onUpdateDragOffset: (Float, Float) -> Unit,
    onResetDragOffset: () -> Unit,
    resetViewHintLabel: String,
    mountGlSurface: Boolean,
    isPreview: Boolean,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean = false,
    actionBannerText: String? = null,
) {
    val osdWavePath = remember { Path() }
    val bezelPath = remember { Path() }
    val osdPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.03f
        }
    }
    var curYaw by remember { mutableFloatStateOf(dragYawOffset) }
    var curPitch by remember { mutableFloatStateOf(dragPitchOffset) }
    curYaw = dragYawOffset
    curPitch = dragPitchOffset

    val hasManualLookOffset = abs(dragYawOffset) > 0.02f ||
        abs(dragPitchOffset) > 0.02f ||
        abs(freeCamForwardOffsetM) > 0.002f

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ScopeBezelVoid)
            .border(0.9.dp, ScopeBezelHairline, RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onResetDragOffset() },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val scaleX = 1.65f / max(size.width.toFloat(), 120f)
                        val scaleY = 1.35f / max(size.height.toFloat(), 120f)
                        val nextYaw = (curYaw + dragAmount.x * scaleX).coerceIn(
                            -LivingGastricPhysicsEngine.MAX_LOOK_YAW_RAD,
                            LivingGastricPhysicsEngine.MAX_LOOK_YAW_RAD,
                        )
                        val nextPitch = (curPitch - dragAmount.y * scaleY).coerceIn(
                            -LivingGastricPhysicsEngine.MAX_LOOK_PITCH_RAD,
                            LivingGastricPhysicsEngine.MAX_LOOK_PITCH_RAD,
                        )
                        curYaw = nextYaw
                        curPitch = nextPitch
                        onUpdateDragOffset(nextYaw, nextPitch)
                    },
                )
            },
    ) {
        if (mountGlSurface) {
            GastricFilamentViewportHost(
                renderState = renderState,
                isFullscreen = isFullscreen,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Crisp non-intrusive Corner OSD + Clinical Rounded-Octagon Scope Aperture Bezel
        // Reads osdTickState ONLY inside DrawScope (~10 Hz redraw, zero parent recomposition!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val tick = osdTickState.longValue

            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            if (isPreview) {
                drawPreviewInspectionBackdrop()
            }

            drawClinicalOctagonApertureBezel(bezelPath)

            drawLivingGastroscopyOsd(
                physics = physics,
                telemetry = physics.latestTelemetry,
                osdStrings = osdStrings,
                osdPaint = osdPaint,
                wavePath = osdWavePath,
            )
        }

        if (!actionBannerText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp, start = 14.dp, end = 14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ScopeBezelVoid.copy(alpha = 0.80f))
                    .border(0.75.dp, MucusClearCyan.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = actionBannerText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OsdClinicalPearl,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (hasManualLookOffset) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
                    .heightIn(min = 28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ScopeBezelVoid.copy(alpha = 0.78f))
                    .border(0.7.dp, MucusClearCyan.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .clickable(onClick = onResetDragOffset)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = resetViewHintLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.8.sp,
                    fontWeight = FontWeight.Medium,
                    color = OsdClinicalCyan,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FullscreenTriggerButton(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 30.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(MucusClearSoft.copy(alpha = 0.72f))
                .border(0.75.dp, MucusClearCyan.copy(alpha = 0.72f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.5.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Fullscreen,
                contentDescription = label,
                tint = OsdClinicalCyan,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 8.6.sp,
                fontWeight = FontWeight.Bold,
                color = OsdClinicalCyan,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun ClinicalMetadataHeaderRow(
    patientPositionLabel: String,
    scopeMode: EndoscopyScopeMode,
    scopeForwardLabel: String,
    scopeRetroflexLabel: String,
    landmarkSubLabel: String,
    tempTenths: Int,
    hrLabel: String,
) {
    val isRetro = scopeMode == EndoscopyScopeMode.RETROFLEXION
    val scopeAccent = if (isRetro) RetroflexPearlAccent else MucusClearCyan
    val scopeContainer = if (isRetro) RetroflexPearlSoft.copy(alpha = 0.65f) else MucusClearSoft.copy(alpha = 0.45f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // Flat inline clinical telemetry tags (distinct from interactive bordered buttons)
            Text(
                text = patientPositionLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 8.8.sp,
                color = OsdClinicalMuted.copy(alpha = 0.78f),
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(scopeContainer)
                    .padding(horizontal = 4.5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isRetro) scopeRetroflexLabel else scopeForwardLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.6.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scopeAccent,
                    maxLines = 1,
                )
            }
            Text(
                text = landmarkSubLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.0.sp,
                color = OsdClinicalPearl.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = String.format(Locale.US, "%.1f°C", tempTenths / 10f),
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 9.0.sp,
                fontWeight = FontWeight.Medium,
                color = OsdClinicalPearl.copy(alpha = 0.90f),
                maxLines = 1,
            )
            Text(
                text = hrLabel,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 8.8.sp,
                fontWeight = FontWeight.Medium,
                color = MucosaSalmonAccent.copy(alpha = 0.92f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ClinicalTelemetryFooterRow(
    hasDependentMucusPool: Boolean,
    fluidStatusLabel: String,
    barrierCueLabel: String,
    pressureLabel: String,
    pressureNormalized: Float,
    feedCtaLabel: String,
    fullscreenLabel: String,
    onOpenFullscreen: () -> Unit,
) {
    val pressureAccent = if (pressureNormalized >= 0.60f) MucosaSalmonAccent else OsdClinicalCyan
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: flat non-button clinical readout strip
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(4.5.dp)
                        .clip(CircleShape)
                        .background(if (hasDependentMucusPool) MucusClearCyan else OsdClinicalMuted.copy(alpha = 0.45f)),
                )
                Text(
                    text = fluidStatusLabel,
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 8.6.sp,
                    fontWeight = if (hasDependentMucusPool) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (hasDependentMucusPool) OsdClinicalCyan else OsdClinicalMuted.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
            Text(
                text = "·",
                fontSize = 9.sp,
                color = OsdClinicalMuted.copy(alpha = 0.40f),
            )
            Text(
                text = barrierCueLabel,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 8.5.sp,
                color = OsdClinicalPearl.copy(alpha = 0.76f),
                maxLines = 1,
            )
            Text(
                text = "·",
                fontSize = 9.sp,
                color = OsdClinicalMuted.copy(alpha = 0.40f),
            )
            Text(
                text = pressureLabel,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 8.6.sp,
                fontWeight = if (pressureNormalized >= 0.55f) FontWeight.SemiBold else FontWeight.Medium,
                color = pressureAccent,
                maxLines = 1,
            )
        }

        // Right: unmistakable clickable Digest + Fullscreen buttons (>= 30dp touch targets)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .clickable(onClick = onOpenFullscreen)
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(MucosaSalmonSoft.copy(alpha = 0.58f))
                        .border(0.75.dp, MucosaSalmonAccent.copy(alpha = 0.68f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.5.dp, vertical = 2.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restaurant,
                        contentDescription = feedCtaLabel,
                        tint = MucosaSalmonAccent,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = feedCtaLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.6.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OsdClinicalPearl,
                        maxLines = 1,
                    )
                }
            }

            FullscreenTriggerButton(
                label = fullscreenLabel,
                onClick = onOpenFullscreen,
            )
        }
    }
}

@Composable
internal fun GastricGl3ViewportHost(
    renderState: GastricRenderState,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var glViewRef by remember { mutableStateOf<GastricEndoscopyTextureView?>(null) }

    DisposableEffect(lifecycleOwner, glViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    glViewRef?.setHostPaused(false)
                    glViewRef?.requestImmediateRefresh()
                }
                Lifecycle.Event.ON_PAUSE -> glViewRef?.setHostPaused(true)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glViewRef?.setHostPaused(true)
        }
    }

    AndroidView(
        factory = { context ->
            GastricEndoscopyTextureView(context = context, renderState = renderState).also { view ->
                view.isClickable = false
                view.isFocusable = false
                glViewRef = view
                view.requestImmediateRefresh()
            }
        },
        modifier = modifier,
        onRelease = { view ->
            view.setHostPaused(true)
            if (glViewRef === view) glViewRef = null
        },
    )
}

internal fun DrawScope.drawPreviewInspectionBackdrop() {
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF421C1D),
            0.38f to Color(0xFFC86C5E),
            0.76f to Color(0xFF7B312E),
            1.00f to Color(0xFF0A0506),
            center = Offset(size.width * 0.44f, size.height * 0.46f),
            radius = max(size.width, size.height) * 0.66f,
        ),
    )
}

/**
 * Draws a non-intrusive clinical rounded-octagon endoscopic monitor rim inside the 1:1 square
 * viewport, complementing the GLSL optical vignette without obscuring anatomical landmarks.
 */
internal fun DrawScope.drawClinicalOctagonApertureBezel(path: Path) {
    val w = size.width
    val h = size.height
    val inset = 2.dp.toPx()
    val c = min(w, h) * 0.14f
    val r = min(w, h) * 0.032f

    val l = inset
    val t = inset
    val ri = w - inset
    val b = h - inset

    path.reset()
    path.moveTo(l + c + r, t)
    path.lineTo(ri - c - r, t)
    path.quadraticTo(ri - c, t, ri - c + r * 0.72f, t + r * 0.72f)
    path.lineTo(ri - r * 0.72f, t + c - r * 0.72f)
    path.quadraticTo(ri, t + c, ri, t + c + r)
    path.lineTo(ri, b - c - r)
    path.quadraticTo(ri, b - c, ri - r * 0.72f, b - c + r * 0.72f)
    path.lineTo(ri - c + r * 0.72f, b - r * 0.72f)
    path.quadraticTo(ri - c, b, ri - c - r, b)
    path.lineTo(l + c + r, b)
    path.quadraticTo(l + c, b, l + c - r * 0.72f, b - r * 0.72f)
    path.lineTo(l + r * 0.72f, b - c + r * 0.72f)
    path.quadraticTo(l, b - c, l, b - c - r)
    path.lineTo(l, t + c + r)
    path.quadraticTo(l, t + c, l + r * 0.72f, t + c - r * 0.72f)
    path.lineTo(l + c - r * 0.72f, t + r * 0.72f)
    path.quadraticTo(l + c, t, l + c + r, t)
    path.close()

    drawPath(
        path = path,
        color = Color(0x663B252A),
        style = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round),
    )
    drawRoundRect(
        color = Color(0x6A040203),
        topLeft = Offset(0.5f, 0.5f),
        size = Size(w - 1f, h - 1f),
        cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx()),
        style = Stroke(width = 1.5.dp.toPx()),
    )
}

@Composable
internal fun AnatomicalStationPill(
    label: String,
    selected: Boolean,
    accent: Color,
    container: Color,
    showLiveDot: Boolean = false,
    largeTouchTarget: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    // Generous outer touch target wrapper keeps pill visual sleek while ensuring 100% reliable finger taps
    Box(
        modifier = Modifier
            .heightIn(min = if (largeTouchTarget) 38.dp else 32.dp)
            .clickable(onClick = onClick)
            .padding(vertical = if (largeTouchTarget) 3.dp else 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) container else Color.Transparent)
                .border(
                    width = if (selected) 0.9.dp else 0.55.dp,
                    color = if (selected) accent.copy(alpha = 0.84f) else ScopeBezelHairline.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(6.dp),
                )
                .padding(
                    horizontal = if (largeTouchTarget) 6.5.dp else 4.dp,
                    vertical = if (largeTouchTarget) 4.5.dp else 3.5.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        ) {
            if (showLiveDot) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = if (largeTouchTarget) 9.8.sp else 8.8.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else palette.textSecondary.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
internal fun SubPerspectiveChip(
    label: String,
    selected: Boolean,
    accent: Color,
    largeTouchTarget: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Box(
        modifier = Modifier
            .heightIn(min = if (largeTouchTarget) 34.dp else 30.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (selected) accent.copy(alpha = 0.24f) else ScopeBezelVoid.copy(alpha = 0.72f))
                .border(
                    width = if (selected) 0.85.dp else 0.55.dp,
                    color = if (selected) accent.copy(alpha = 0.72f) else ScopeBezelHairline.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(5.dp),
                )
                .padding(
                    horizontal = if (largeTouchTarget) 8.dp else 6.5.dp,
                    vertical = if (largeTouchTarget) 4.dp else 2.5.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = if (largeTouchTarget) 9.8.sp else 8.8.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) accent else palette.textSecondary.copy(alpha = 0.80f),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun digestionPhaseLabel(phase: GastricDigestionPhase): String = when (phase) {
    GastricDigestionPhase.FASTING_REST -> tr(R.string.endo_phase_fasting)
    GastricDigestionPhase.SWALLOWING_ENTRY -> tr(R.string.endo_phase_swallowing)
    GastricDigestionPhase.RECEPTIVE_RELAXATION -> tr(R.string.endo_phase_accommodation)
    GastricDigestionPhase.ACID_SECRETION -> tr(R.string.endo_phase_secretion)
    GastricDigestionPhase.ANTRAL_GRINDING -> tr(R.string.endo_phase_grinding)
    GastricDigestionPhase.PYLORIC_EMPTYING -> tr(R.string.endo_phase_emptying)
}

@Immutable
internal data class LivingGastroOsdStrings(
    val stationNames: List<String>,
    val scopeForward: String,
    val scopeRetroflex: String,
    val slowWaveFmt: String,
    val stateCalm: String,
    val stateSecrete: String,
    val statePeristalsis: String,
    val stateClench: String,
    val stateCardiaTone: String,
    val statePylorusClosed: String,
    val statePylorusOpen: String,
    val stateDuodSegmentation: String = "",
)

// =============================================================================
// VISCOELASTIC CAMERA + COUPLED DIGESTION ENGINE BRIDGE (PURE JVM TESTABLE)
// =============================================================================

internal class OrganicViscoSpring(initial: Float = 0f) {
    var value: Float = initial
    var velocity: Float = 0f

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

internal class LivingGastricPhysicsEngine(
    initialStation: Float = 2f,
    isPreview: Boolean = false,
    val digestionEngine: GastricDigestionEngine = GastricDigestionEngine(
        initialTimeSec = if (isPreview) 3.1f else 0.6f,
    ),
) {
    companion object {
        const val MAX_LOOK_YAW_RAD: Float = 1.25f
        const val MAX_LOOK_PITCH_RAD: Float = 0.85f
        const val MAX_FREE_CAM_FORWARD_M: Float = 0.065f
        const val MIN_MOTION_INTENSITY: Float = 0.0f
        const val DEFAULT_MOTION_INTENSITY: Float = 1.40f
        const val MAX_MOTION_INTENSITY: Float = 2.5f
        const val BODY_WALL_TRANSITION_DURATION_SEC: Float = 0.45f
    }

    @Volatile var latestTelemetry: AudioTelemetrySnapshot = AudioTelemetrySnapshot.Silent
    @Volatile var latestBands: AudioBandEnergies = AudioBandEnergies.Silent
    @Volatile var latestReverbWet: Float = 0.35f
    @Volatile var latestReverbTime: Float = 1.2f
    @Volatile var latestStereoWidth: Float = 0.85f
    @Volatile var latestIsPlaying: Boolean = isPreview
    @Volatile var reducedMotion: Boolean = false
    @Volatile var autoTourEnabled: Boolean = false
    @Volatile var targetStationIndex: Float = initialStation.coerceIn(0f, 6f)
    @Volatile var targetBodyZone: Float = 0.50f
    @Volatile var targetBodyWallPreset: Int = 0
    @Volatile var targetDuodenumPreset: Int = 1

    @Volatile private var _targetLookYaw: Float = 0f
    var targetLookYaw: Float
        get() = _targetLookYaw
        set(value) {
            _targetLookYaw = value.coerceIn(-MAX_LOOK_YAW_RAD, MAX_LOOK_YAW_RAD)
        }

    @Volatile private var _targetLookPitch: Float = 0f
    var targetLookPitch: Float
        get() = _targetLookPitch
        set(value) {
            _targetLookPitch = value.coerceIn(-MAX_LOOK_PITCH_RAD, MAX_LOOK_PITCH_RAD)
        }

    @Volatile private var _freeCamForwardTarget: Float = 0f
    var freeCamForwardTarget: Float
        get() = _freeCamForwardTarget
        set(value) {
            _freeCamForwardTarget = value.coerceIn(-MAX_FREE_CAM_FORWARD_M, MAX_FREE_CAM_FORWARD_M)
        }

    @Volatile private var _motionIntensity: Float = DEFAULT_MOTION_INTENSITY
    var motionIntensity: Float
        get() = _motionIntensity
        set(value) {
            _motionIntensity = value.coerceIn(MIN_MOTION_INTENSITY, MAX_MOTION_INTENSITY)
        }

    private var tourPhase: Float = initialStation.coerceIn(0f, 6f)
    private val initialIdx = initialStation.roundToInt().coerceIn(0, 6)
    private val initialProfile = GastricClinicalPhysiology.profileForStation(initialIdx)

    // Smooth camera & anatomical position springs (supports rapid-click interruption without snapping)
    private val stationSpring = OrganicViscoSpring(initialStation.coerceIn(0f, 6f))
    private val bodyZoneSpring = OrganicViscoSpring(0.50f)
    private val duodenumSpring = OrganicViscoSpring(1.0f)
    private val lookYawSpring = OrganicViscoSpring(0f)
    private val lookPitchSpring = OrganicViscoSpring(0f)
    private val freeCamForwardSpring = OrganicViscoSpring(0f)
    private val tremorSpring = OrganicViscoSpring(if (isPreview) 0.20f else 0.05f)
    private val transitionFovSpring = OrganicViscoSpring(0f)
    private val transitionVignetteSpring = OrganicViscoSpring(0f)

    // Smooth Body 5-wall preset crossfade state (cubic smoothstep applied in GastricCameraRig)
    private var activeBodyWallPreset: Int = 0
    var prevBodyWallPreset: Int = 0
        private set
    private var rawBodyWallTransitionT: Float = 1.0f

    // Smooth station-transition springs for HUD pH & pressure
    private val phSpring = OrganicViscoSpring(initialProfile.baselineLuminalPh)
    private val pressureSpring = OrganicViscoSpring(initialProfile.basalPressureMmHg + 1.5f)
    private var prevLowBass: Float = 0f

    @Volatile
    var latestDigestionSnapshot: GastricDigestionSnapshot = digestionEngine.snapshot(initialIdx)
        private set

    // Read-only live physics state for GPU renderer, OSD & JVM tests
    val timeSec: Float get() = latestDigestionSnapshot.timeSec
    val stationPos: Float get() = stationSpring.value.coerceIn(0f, 6f)
    val bodyZone: Float get() = bodyZoneSpring.value.coerceIn(0f, 1f)
    val bodyWallPreset: Int get() = activeBodyWallPreset
    val bodyWallTransitionT: Float get() = rawBodyWallTransitionT.coerceIn(0f, 1f)
    val duodenumPreset: Int get() = if (autoTourEnabled) 1 else targetDuodenumPreset.coerceIn(0, 2)
    val smoothDuodenumPreset: Float get() = duodenumSpring.value.coerceIn(0f, 2f)
    val lookYaw: Float get() = lookYawSpring.value.coerceIn(-MAX_LOOK_YAW_RAD, MAX_LOOK_YAW_RAD)
    val lookPitch: Float get() = lookPitchSpring.value.coerceIn(-MAX_LOOK_PITCH_RAD, MAX_LOOK_PITCH_RAD)
    val freeCamForwardM: Float get() = freeCamForwardSpring.value.coerceIn(-MAX_FREE_CAM_FORWARD_M, MAX_FREE_CAM_FORWARD_M)
    val transitionFovBoostDeg: Float get() = transitionFovSpring.value.coerceIn(0f, 6.0f)
    val transitionVignetteBoost: Float get() = transitionVignetteSpring.value.coerceIn(0f, 0.14f)
    val hrPulseWave: Float get() = digestionEngine.hrPulseWave
    val audioEnvelope: Float get() = latestDigestionSnapshot.audioEnvelope.coerceIn(0f, 1f)
    val rugaeAmplitude: Float get() = latestDigestionSnapshot.rugaeUndulation.coerceIn(0.08f, 1f)
    val waveAmp: Float get() = rugaeAmplitude
    val clench: Float
        get() = max(
            latestDigestionSnapshot.rugaeContraction,
            latestDigestionSnapshot.peristalsisWaveStrength * 0.82f,
        ).coerceIn(0f, 1f)
    val waveFreq: Float get() = latestDigestionSnapshot.waveFreq.coerceIn(0.65f, 1.85f)
    val peristalsisPhase: Float get() = latestDigestionSnapshot.peristalsisPhase
    val pylorusAperture: Float get() = latestDigestionSnapshot.pylorusAperture.coerceIn(0f, 1f)
    val fluidLevel: Float get() = latestDigestionSnapshot.fluidLevelNormalized.coerceIn(0.12f, 0.95f)
    val sloshTilt: Float get() = latestDigestionSnapshot.fluidSloshTilt.coerceIn(-0.14f, 0.14f)
    val tremor: Float get() = tremorSpring.value.coerceIn(0f, 1f)
    val bubbleActivity: Float get() = latestDigestionSnapshot.bubbleActivity.coerceIn(0f, 1f)

    // Calibrated clinical readouts
    val dynamicPh: Float get() = phSpring.value.coerceIn(1.35f, 7.0f)
    val bodyTempC: Float
        get() = latestDigestionSnapshot.coreTempC.coerceIn(
            GastricClinicalPhysiology.CORE_TEMP_MIN_C,
            GastricClinicalPhysiology.CORE_TEMP_MAX_C,
        )
    val slowWaveCpm: Float
        get() = latestDigestionSnapshot.slowWaveCpm.coerceIn(
            GastricClinicalPhysiology.SLOW_WAVE_MIN_CPM,
            GastricClinicalPhysiology.SLOW_WAVE_MAX_CPM,
        )
    val duodenalSegmentationCpm: Float
        get() = latestDigestionSnapshot.duodenalSegmentationCpm.coerceIn(10.0f, 12.5f)
    val heartRateBpm: Int
        get() = latestDigestionSnapshot.heartRateBpm.coerceIn(
            GastricClinicalPhysiology.HEART_RATE_MIN_BPM,
            GastricClinicalPhysiology.HEART_RATE_MAX_BPM,
        )
    val intraluminalPressureMmHg: Float get() = pressureSpring.value.coerceIn(4f, 180f)
    val mucusLakeVolumeMl: Int get() = latestDigestionSnapshot.fluidVolumeMl.roundToInt().coerceAtLeast(0)

    // Organ-carried camera motion springs (breathing heave, peristaltic/duodenal wall nudge, cardiac impulse & FOV squeeze)
    private val camBreathHeaveSpring = OrganicViscoSpring(0f)
    private val camOrganPitchSpring = OrganicViscoSpring(0f)
    private val camOrganYawSpring = OrganicViscoSpring(0f)
    private val camOrganFovSpring = OrganicViscoSpring(0f)

    // Organic organ-carried endoscope displacement & tilt (x, y, roll, breath heave, pitch, yaw, FOV delta)
    var camShakeX: Float = 0f
        private set
    var camShakeY: Float = 0f
        private set
    var camRollRad: Float = 0f
        private set
    var camBreathHeaveM: Float = 0f
        private set
    var camOrganPitchRad: Float = 0f
        private set
    var camOrganYawRad: Float = 0f
        private set
    var camOrganFovDeltaDeg: Float = 0f
        private set

    // Zone-accurate, hysteresis-stabilized physiological motility state
    private var lastBioStationIdx: Int = initialIdx
    var bioStateIndex: Int = GastricClinicalPhysiology.resolveMotilityState(
        stationIndex = lastBioStationIdx,
        clench = clench,
        rugaeAmplitude = rugaeAmplitude,
        bubbleActivity = bubbleActivity,
        pylorusAperture = pylorusAperture,
    ).index
        private set
    val motilityState: GastricMotilityState get() = GastricMotilityState.fromIndex(bioStateIndex)
    private var stateHoldSec: Float = 0f

    fun nudgeFreeLook(dYawRad: Float, dPitchRad: Float) {
        targetLookYaw = (targetLookYaw + dYawRad).coerceIn(-MAX_LOOK_YAW_RAD, MAX_LOOK_YAW_RAD)
        targetLookPitch = (targetLookPitch + dPitchRad).coerceIn(-MAX_LOOK_PITCH_RAD, MAX_LOOK_PITCH_RAD)
    }

    fun nudgeFreeForward(deltaM: Float) {
        freeCamForwardTarget = (freeCamForwardTarget + deltaM)
            .coerceIn(-MAX_FREE_CAM_FORWARD_M, MAX_FREE_CAM_FORWARD_M)
    }

    fun resetFreeCamera() {
        targetLookYaw = 0f
        targetLookPitch = 0f
        freeCamForwardTarget = 0f
    }

    fun triggerDigestionAction(action: GastricIngestAction) {
        digestionEngine.triggerAction(action)
        val stIdx = stationPos.roundToInt().coerceIn(0, 6)
        latestDigestionSnapshot = digestionEngine.snapshot(stIdx)
    }

    private fun syncBodyWallTarget() {
        val desiredWall = if (autoTourEnabled) 0 else targetBodyWallPreset.coerceIn(0, 4)
        if (desiredWall != activeBodyWallPreset) {
            if (desiredWall == prevBodyWallPreset && rawBodyWallTransitionT < 1f) {
                // Reversing mid-transition: mirror t so cubic smoothstep resumes from the exact current pose
                prevBodyWallPreset = activeBodyWallPreset
                activeBodyWallPreset = desiredWall
                rawBodyWallTransitionT = (1f - rawBodyWallTransitionT).coerceIn(0f, 1f)
            } else {
                prevBodyWallPreset = if (rawBodyWallTransitionT >= 0.5f) {
                    activeBodyWallPreset
                } else {
                    prevBodyWallPreset
                }
                activeBodyWallPreset = desiredWall
                rawBodyWallTransitionT = 0f
            }
        }
    }

    internal fun toHudBarSnapshot(stationIndex: Int): ClinicalHudBarSnapshot {
        val profile = GastricClinicalPhysiology.profileForStation(stationIndex)
        val snap = latestDigestionSnapshot
        val pMmHg = intraluminalPressureMmHg.roundToInt().coerceIn(4, 180)
        val norm = ((intraluminalPressureMmHg - profile.basalPressureMmHg) /
            max(profile.peakPressureMmHg - profile.basalPressureMmHg, 1f)).coerceIn(0f, 1f)
        val activeDigest = snap.phase != GastricDigestionPhase.FASTING_REST ||
            snap.totalVolumeMl > GastricDigestionEngine.FASTING_FLUID_ML + 12f ||
            snap.bolusCount > 0 || snap.chymeCount > 0
        return ClinicalHudBarSnapshot(
            stationIndex = profile.stationIndex,
            tempTenths = (bodyTempC * 10f).roundToInt(),
            heartRateBpm = heartRateBpm,
            pressureMmHg = pMmHg,
            mucusLakeMl = mucusLakeVolumeMl,
            pressureNormalized = (norm * 20f).roundToInt() / 20f,
            phase = snap.phase,
            capacityPercent = snap.capacityPercent,
            isActiveDigestion = activeDigest,
        )
    }

    fun publishTo(target: GastricRenderState) {
        syncBodyWallTarget()
        val snap = latestDigestionSnapshot
        target.timeSec = snap.timeSec
        target.clench = clench
        target.waveAmp = snap.rugaeUndulation
        target.waveFreq = snap.waveFreq
        target.fluidLevel = snap.fluidLevelNormalized
        target.sloshTilt = snap.fluidSloshTilt
        target.stationPos = stationPos
        target.bodyZone = bodyZone
        target.lookYaw = lookYaw
        target.lookPitch = lookPitch
        target.freeCamForwardM = freeCamForwardM
        target.smoothDuodenumPreset = smoothDuodenumPreset
        target.bodyWallTransitionT = bodyWallTransitionT
        target.prevBodyWallPreset = prevBodyWallPreset
        target.transitionVignetteBoost = transitionVignetteBoost
        target.transitionFovBoostDeg = transitionFovBoostDeg
        target.camShakeX = camShakeX
        target.camShakeY = camShakeY
        target.camRollRad = camRollRad
        target.camBreathHeaveM = camBreathHeaveM
        target.camOrganPitchRad = camOrganPitchRad
        target.camOrganYawRad = camOrganYawRad
        target.camOrganFovDeltaDeg = camOrganFovDeltaDeg
        target.reverbWet = latestReverbWet
        target.bubbleActivity = snap.bubbleActivity
        target.reducedMotion = reducedMotion

        target.audioEnvelope = snap.audioEnvelope
        target.motionIntensity = motionIntensity
        target.hrPulseWave = hrPulseWave
        target.rugaeAmplitude = snap.rugaeUndulation
        target.peristalsisPhase = snap.peristalsisPhase
        target.pylorusAperture = snap.pylorusAperture
        target.bodyWallPreset = bodyWallPreset
        target.duodenumPreset = duodenumPreset

        // Phase 2/4/v4 Coupled Organ Motility (Multi-Wave 3.0 cpm Gastric + Breathing + Systole + 11.5 cpm Duodenal)
        target.rugaeContraction = snap.rugaeContraction
        target.peristalsisWaveS = snap.peristalsisWaveS
        target.secondaryWaveS = snap.secondaryWaveS
        target.peristalsisWaveStrength = snap.peristalsisWaveStrength
        target.breathPhaseWave = snap.breathPhaseWave
        target.antralSystole = snap.antralSystole
        target.duodSurge = snap.duodSurge
        target.cardiaAperture = snap.cardiaAperture
        target.esophagusWaveU = snap.esophagusWaveU
        target.esophagusWaveStrength = snap.esophagusWaveStrength
        target.cavityDistension = snap.cavityDistension
        target.audioBeatPulse = snap.audioBeatPulse
        target.duodenalSegmentationPhase = snap.duodenalSegmentationPhase

        // Phase 2 Dynamic Fluid Chemistry & Emptying Flow
        target.fluidVolumeMl = snap.fluidVolumeMl
        target.fluidLevelY = snap.fluidLevelY
        target.fluidColorTintR = snap.fluidColorTintR
        target.fluidColorTintG = snap.fluidColorTintG
        target.fluidColorTintB = snap.fluidColorTintB
        target.fluidTurbidity = snap.fluidTurbidity
        target.fluidCarbonation = snap.fluidCarbonation
        target.fluidEmptyingFlow = snap.fluidEmptyingFlow

        // Phase 2 Zero-Alloc Thread-Safe Instanced 3D Bolus / Chyme / CO2 Buffer
        target.updateBolusInstances { buf -> digestionEngine.packBolusRenderData(buf) }
    }

    fun step(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0.0005f, 0.10f)
        val active = latestIsPlaying
        val b = latestBands

        // 1. Continuous Anatomical Camera Glide (All 7 Stations + D1/D2/D3 + Body 5-Walls + Tour)
        val desiredStation = if (autoTourEnabled) {
            tourPhase = (tourPhase + dt * 0.18f) % 12f
            if (tourPhase <= 6f) tourPhase else (12f - tourPhase)
        } else {
            tourPhase = targetStationIndex.coerceIn(0f, 6f)
            tourPhase
        }
        stationSpring.step(desiredStation, dt, stiffnessIn = 7.6f, stiffnessOut = 7.6f, dampingRatio = 0.96f)
        if (stationSpring.value !in 0f..6f) {
            stationSpring.value = stationSpring.value.coerceIn(0f, 6f)
            stationSpring.velocity = 0f
        }

        bodyZoneSpring.step(targetBodyZone.coerceIn(0f, 1f), dt, stiffnessIn = 7.8f, stiffnessOut = 7.8f, dampingRatio = 0.95f)
        if (bodyZoneSpring.value !in 0f..1f) {
            bodyZoneSpring.value = bodyZoneSpring.value.coerceIn(0f, 1f)
            bodyZoneSpring.velocity = 0f
        }

        val desiredDuod = if (autoTourEnabled) 1f else targetDuodenumPreset.coerceIn(0, 2).toFloat()
        duodenumSpring.step(desiredDuod, dt, stiffnessIn = 8.5f, stiffnessOut = 8.5f, dampingRatio = 0.95f)
        if (duodenumSpring.value !in 0f..2f) {
            duodenumSpring.value = duodenumSpring.value.coerceIn(0f, 2f)
            duodenumSpring.velocity = 0f
        }

        syncBodyWallTarget()
        if (rawBodyWallTransitionT < 1f) {
            rawBodyWallTransitionT = (rawBodyWallTransitionT + dt / BODY_WALL_TRANSITION_DURATION_SEC)
                .coerceAtMost(1f)
            if (rawBodyWallTransitionT >= 1f) {
                prevBodyWallPreset = activeBodyWallPreset
            }
        }

        // Velocity-driven lightweight optical lens breath (NO fullscreen blur!)
        val wallBreathPulse = if (rawBodyWallTransitionT < 1f) {
            sin(rawBodyWallTransitionT * PI.toFloat()) * 0.55f
        } else {
            0f
        }
        val transitionSpeed = (
            abs(stationSpring.velocity) * 0.32f +
                abs(duodenumSpring.velocity) * 0.24f +
                abs(bodyZoneSpring.velocity) * 0.28f +
                wallBreathPulse
            ).coerceIn(0f, 1f)
        val targetFovBoost = if (reducedMotion) 0f else (transitionSpeed * 5.2f).coerceIn(0f, 6.0f)
        val targetVigBoost = if (reducedMotion) 0f else (transitionSpeed * 0.11f).coerceIn(0f, 0.14f)
        transitionFovSpring.step(targetFovBoost, dt, stiffnessIn = 14f, stiffnessOut = 10f, dampingRatio = 0.96f)
        transitionVignetteSpring.step(targetVigBoost, dt, stiffnessIn = 14f, stiffnessOut = 10f, dampingRatio = 0.96f)

        val stIdx = stationPos.roundToInt().coerceIn(0, 6)

        // 2. Step Coupled Digestion, Audio-Reactive Motility & 3D Bolus Physics Engine
        val snap = digestionEngine.step(
            dtSec = dt,
            bands = b,
            isAudioPlaying = active,
            reverbWet = latestReverbWet,
            stationIndex = stIdx,
        )
        latestDigestionSnapshot = snap

        // Smooth free-camera look & wall-safe forward/backward spring
        val desiredYaw = if (autoTourEnabled) sin(snap.timeSec * 0.34f) * 0.14f else targetLookYaw
        val desiredPitch = if (autoTourEnabled) cos(snap.timeSec * 0.27f) * 0.08f else targetLookPitch
        val desiredForward = if (autoTourEnabled) 0f else freeCamForwardTarget
        lookYawSpring.step(desiredYaw, dt, stiffnessIn = 12f, stiffnessOut = 12f, dampingRatio = 0.92f)
        lookPitchSpring.step(desiredPitch, dt, stiffnessIn = 12f, stiffnessOut = 12f, dampingRatio = 0.92f)
        freeCamForwardSpring.step(desiredForward, dt, stiffnessIn = 12f, stiffnessOut = 12f, dampingRatio = 0.94f)
        if (lookYawSpring.value !in -MAX_LOOK_YAW_RAD..MAX_LOOK_YAW_RAD) {
            lookYawSpring.value = lookYawSpring.value.coerceIn(-MAX_LOOK_YAW_RAD, MAX_LOOK_YAW_RAD)
            lookYawSpring.velocity = 0f
        }
        if (lookPitchSpring.value !in -MAX_LOOK_PITCH_RAD..MAX_LOOK_PITCH_RAD) {
            lookPitchSpring.value = lookPitchSpring.value.coerceIn(-MAX_LOOK_PITCH_RAD, MAX_LOOK_PITCH_RAD)
            lookPitchSpring.velocity = 0f
        }
        if (freeCamForwardSpring.value !in -MAX_FREE_CAM_FORWARD_M..MAX_FREE_CAM_FORWARD_M) {
            freeCamForwardSpring.value = freeCamForwardSpring.value.coerceIn(-MAX_FREE_CAM_FORWARD_M, MAX_FREE_CAM_FORWARD_M)
            freeCamForwardSpring.velocity = 0f
        }

        // 3. Organ-Carried Camera Motion: Breathing Heave + Passing Peristaltic/Duodenal Wall Nudge + Cardiac Impulse + Audio Sway
        val lowDelta = (b.lowBass - prevLowBass).coerceAtLeast(0f)
        prevLowBass += (b.lowBass - prevLowBass) * (dt * 7.5f).coerceAtMost(1f)
        val tremorTarget = if (active) {
            (0.14f + b.lowBass * 0.38f + lowDelta * 1.05f + snap.audioBeatPulse * 0.24f).coerceIn(0.08f, 0.95f)
        } else {
            0.10f
        }
        tremorSpring.step(tremorTarget, dt, stiffnessIn = 36f, stiffnessOut = 11f, dampingRatio = 0.82f)
        val shakeScale = motionIntensity.coerceIn(0f, MAX_MOTION_INTENSITY)
        if (reducedMotion || shakeScale <= 1e-3f) {
            camShakeX = 0f
            camShakeY = 0f
            camRollRad = 0f
            camBreathHeaveSpring.step(0f, dt, 14f, 14f, 0.95f)
            camOrganPitchSpring.step(0f, dt, 14f, 14f, 0.95f)
            camOrganYawSpring.step(0f, dt, 14f, 14f, 0.95f)
            camOrganFovSpring.step(0f, dt, 14f, 14f, 0.95f)
            camBreathHeaveM = 0f
            camOrganPitchRad = 0f
            camOrganYawRad = 0f
            camOrganFovDeltaDeg = 0f
        } else {
            val carryScale = shakeScale.coerceIn(0f, 2.25f)
            val sp = stationPos
            // Estimate camera's current axial s along GI tract for wave-proximity wall nudge coupling
            val camS = when {
                sp < 0.7f -> 0.08f
                sp < 1.5f -> 0.08f
                sp < 2.6f -> 0.135f + bodyZone * 0.120f
                sp < 3.5f -> 0.3787f
                sp < 4.5f -> 0.445f
                sp < 5.3f -> 0.495f
                else -> 0.56f + smoothDuodenumPreset * 0.15f
            }
            val inStomach = if (sp in 1.2f..5.35f) 1f else 0.25f
            val dW1 = (camS - snap.peristalsisWaveS) / 0.075f
            val dW2 = (camS - snap.secondaryWaveS) / 0.080f
            val waveAtCam = max(kotlin.math.exp(-dW1 * dW1), 0.82f * kotlin.math.exp(-dW2 * dW2)) *
                snap.peristalsisWaveStrength * inStomach
            val systoleAtCam = if (sp in 2.6f..5.35f) snap.antralSystole else snap.antralSystole * 0.22f
            val gastricSurge = (waveAtCam * 0.90f + systoleAtCam * 0.65f).coerceIn(0f, 1.35f)

            val duodWeight = ((sp - 5.15f) / 0.45f).coerceIn(0f, 1f)
            val duodCamPhase = snap.duodenalSegmentationPhase - smoothDuodenumPreset * 1.92f
            val duodOsc = sin(duodCamPhase)
            val duodSqueeze = (0.5f + 0.5f * duodOsc) * snap.duodSurge * duodWeight

            // Cardiac/aortic micro-bump is strongest in Fundus/Upper Body near the descending aorta
            val aorticGain = if (sp in 0.7f..3.2f) 1.0f else 0.48f
            val cardiacBump = hrPulseWave * aorticGain

            // 1. Soft-tissue lateral/vertical camera carry (up to ±5 mm in Stomach; strictly capped <= 2.0 mm in narrow Duodenum!)
            val duodNarrowClamp = ((sp - 5.2f) / 0.35f).coerceIn(0f, 1f)
            val shakeLatLimit = 0.095f + (0.036f - 0.095f) * duodNarrowClamp // 0.036 * 0.055 = 1.98 mm <= 2.0 mm in D1-D3!
            val audioSway = (0.014f + tremor * 0.026f + snap.audioEnvelope * 0.016f) * carryScale * (1f - duodNarrowClamp * 0.50f)
            val waveNudgeX = (sin(snap.peristalsisPhase * 1.05f + 0.4f) * gastricSurge * 0.036f +
                duodOsc * snap.duodSurge * duodWeight * 0.018f) * carryScale.coerceAtMost(1.85f)
            val waveNudgeY = (cos(snap.peristalsisPhase * 0.92f) * gastricSurge * 0.032f +
                cos(duodCamPhase) * snap.duodSurge * duodWeight * 0.016f +
                cardiacBump * 0.012f * carryScale.coerceAtMost(1.6f)) * carryScale.coerceAtMost(1.85f)

            camShakeX = (
                (sin(snap.timeSec * 1.9f) * 0.52f + sin(snap.timeSec * 5.2f + 1.1f) * 0.26f +
                    sin(snap.timeSec * 11.4f) * 0.16f * tremor) * audioSway +
                    waveNudgeX + b.stereoTilt * 0.014f * carryScale.coerceAtMost(1.5f) * (1f - duodNarrowClamp * 0.5f)
                ).coerceIn(-shakeLatLimit, shakeLatLimit)
            camShakeY = (
                (cos(snap.timeSec * 1.6f + 0.5f) * 0.52f + cos(snap.timeSec * 4.7f) * 0.26f +
                    cos(snap.timeSec * 10.2f) * 0.16f * tremor) * audioSway +
                    waveNudgeY
                ).coerceIn(-shakeLatLimit, shakeLatLimit)

            // 2. Organic roll coupled to diaphragmatic breathing, passing waves & duodenal accordion twist
            val breathRoll = snap.breathPhaseWave * 0.016f
            val waveRoll = sin(snap.peristalsisPhase * 0.85f) * gastricSurge * 0.032f +
                duodOsc * snap.duodSurge * duodWeight * 0.042f
            val audioRoll = sin(snap.timeSec * 2.8f) * 0.014f * tremor
            camRollRad = ((breathRoll + waveRoll + audioRoll) * carryScale.coerceAtMost(1.75f))
                .coerceIn(-0.088f, 0.088f)

            // 3. Viscoelastic breathing heave, pitch/yaw rock, and brief dynamic FOV tightening as walls surge close!
            val targetBreathHeave = (snap.breathPhaseWave * 0.0021f + cardiacBump * 0.00035f) *
                carryScale.coerceAtMost(1.55f) * (1f - duodNarrowClamp * 0.55f)
            val targetOrganPitch = (snap.breathPhaseWave * 0.026f +
                (gastricSurge - 0.35f) * 0.030f +
                duodOsc * duodWeight * 0.034f +
                cardiacBump * 0.007f) * carryScale.coerceAtMost(1.65f)
            val targetOrganYaw = (sin(snap.peristalsisPhase * 0.78f + 1.2f) * gastricSurge * 0.028f +
                cos(duodCamPhase) * duodWeight * 0.036f +
                b.stereoTilt * 0.022f) * carryScale.coerceAtMost(1.65f)
            // Negative FOV delta gently tightens lens as a contraction ring or duodenal accordion closes in!
            val squeezePulse = max(gastricSurge * 0.72f, duodSqueeze * 0.95f)
            val targetOrganFov = ((0.65f - squeezePulse * 3.8f + snap.breathPhaseWave * 0.55f) *
                carryScale.coerceAtMost(1.45f)).coerceIn(-5.0f, 1.8f)

            camBreathHeaveM = camBreathHeaveSpring.step(targetBreathHeave, dt, 10f, 8f, 0.90f)
                .coerceIn(-0.0035f, 0.0035f)
            camOrganPitchRad = camOrganPitchSpring.step(targetOrganPitch, dt, 11f, 8f, 0.88f)
                .coerceIn(-0.088f, 0.088f)
            camOrganYawRad = camOrganYawSpring.step(targetOrganYaw, dt, 11f, 8f, 0.88f)
                .coerceIn(-0.080f, 0.080f)
            camOrganFovDeltaDeg = camOrganFovSpring.step(targetOrganFov, dt, 9f, 6.5f, 0.92f)
                .coerceIn(-5.2f, 2.0f)
        }

        // 4. Smooth Zone-Specific Luminal pH & Intraluminal Pressure (mmHg) from Digestion Engine
        val phTarget = digestionEngine.computeStationLuminalPh(stIdx)
        phSpring.step(phTarget, dt, stiffnessIn = 11f, stiffnessOut = 11f, dampingRatio = 0.96f)

        val pressureTarget = digestionEngine.computeStationPressureMmHg(stIdx)
        pressureSpring.step(pressureTarget, dt, stiffnessIn = 12f, stiffnessOut = 9f, dampingRatio = 0.92f)

        // 5. Zone-accurate physiological motility status (updates immediately on station change)
        stateHoldSec += dt
        val minHold = if (stIdx == 5) 0.45f else 0.95f
        if (stIdx != lastBioStationIdx || stateHoldSec >= minHold) {
            stateHoldSec = 0f
            lastBioStationIdx = stIdx
            bioStateIndex = GastricClinicalPhysiology.resolveMotilityState(
                stationIndex = stIdx,
                clench = clench,
                rugaeAmplitude = rugaeAmplitude,
                bubbleActivity = bubbleActivity,
                pylorusAperture = pylorusAperture,
            ).index
        }
    }
}

// =============================================================================
// SHADOWED CLINICAL GASTROSCOPY CORNER OSD OVERLAY (INSIDE 1:1 SQUARE VIEWPORT)
// =============================================================================

internal fun DrawScope.drawLivingGastroscopyOsd(
    physics: LivingGastricPhysicsEngine,
    telemetry: AudioTelemetrySnapshot,
    osdStrings: LivingGastroOsdStrings,
    osdPaint: Paint,
    wavePath: Path,
) {
    val w = size.width
    val h = size.height
    val padX = 10.dp.toPx()
    val topY = 14.dp.toPx()
    val botY = h - 9.dp.toPx()

    val stIdx = physics.stationPos.roundToInt().coerceIn(0, 6)
    val profile = GastricClinicalPhysiology.profileForStation(stIdx)
    val stName = osdStrings.stationNames.getOrElse(stIdx) { osdStrings.stationNames.last() }
    val scopeModeText = if (profile.scopeMode == EndoscopyScopeMode.RETROFLEXION) {
        osdStrings.scopeRetroflex
    } else {
        osdStrings.scopeForward
    }

    // Top-left: pulsing living indicator + station name + scope orientation
    val pulseAlpha = (0.55f + 0.40f * sin(physics.timeSec * 3.0f) + physics.tremor * 0.2f).coerceIn(0.35f, 0.96f)
    drawCircle(
        color = MucosaSalmonAccent.copy(alpha = pulseAlpha),
        radius = 2.6.dp.toPx(),
        center = Offset(padX + 2.6.dp.toPx(), topY - 3.dp.toPx()),
    )
    drawOsdTextShadowed(
        paint = osdPaint,
        text = "$stName · $scopeModeText",
        x = padX + 8.5.dp.toPx(),
        y = topY,
        sizePx = 8.4.sp.toPx(),
        color = OsdClinicalPearl.copy(alpha = 0.92f),
        bold = false,
        align = Paint.Align.LEFT,
    )

    // Top-right: Anatomical spatial luminal pH (live digestion-aware) + delicate audio envelope trace
    val phText = GastricClinicalPhysiology.formatLuminalPh(stIdx, physics.dynamicPh)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = phText,
        x = w - padX,
        y = topY,
        sizePx = 8.4.sp.toPx(),
        color = OsdClinicalCyan.copy(alpha = 0.92f),
        bold = false,
        align = Paint.Align.RIGHT,
    )
    drawMinimalCornerWaveform(
        startX = w - padX - 40.dp.toPx(),
        width = 40.dp.toPx(),
        centerY = topY + 8.dp.toPx(),
        maxAmp = 3.4.dp.toPx(),
        telemetry = telemetry,
        isPlaying = physics.latestIsPlaying,
        timeSec = physics.timeSec,
        color = MucosaSalmonAccent.copy(alpha = 0.62f),
        path = wavePath,
    )

    // Bottom-left: Gastric slow wave (3.0 cpm) or Duodenal segmentation (11.5 cpm) + live intraluminal pressure (mmHg)
    val activeCpm = if (stIdx == 6) physics.duodenalSegmentationCpm else physics.slowWaveCpm
    val slowWaveText = String.format(Locale.US, osdStrings.slowWaveFmt, activeCpm)
    val pressureInt = physics.intraluminalPressureMmHg.roundToInt().coerceIn(4, 180)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = "$slowWaveText · $pressureInt mmHg",
        x = padX,
        y = botY - 6.dp.toPx(),
        sizePx = 8.1.sp.toPx(),
        color = OsdClinicalPearl.copy(alpha = 0.90f),
        bold = false,
        align = Paint.Align.LEFT,
    )

    val pressureFrac = ((physics.intraluminalPressureMmHg - profile.basalPressureMmHg) /
        max(profile.peakPressureMmHg - profile.basalPressureMmHg, 1f)).coerceIn(0.06f, 1f)
    val barW = min(w * 0.34f, 100.dp.toPx())
    val barH = 2.2.dp.toPx()
    val barTop = botY - 1.8.dp.toPx()
    drawRoundRect(
        color = OsdClinicalPearl.copy(alpha = 0.16f),
        topLeft = Offset(padX, barTop),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(1.1.dp.toPx(), 1.1.dp.toPx()),
    )
    val fillW = (barW * pressureFrac).coerceAtLeast(3.dp.toPx())
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(MucusClearCyan, MucosaSalmonAccent, OsdClinicalPearl),
            startX = padX,
            endX = padX + max(barW, 1f),
        ),
        topLeft = Offset(padX, barTop),
        size = Size(fillW, barH),
        cornerRadius = CornerRadius(1.1.dp.toPx(), 1.1.dp.toPx()),
    )

    // Bottom-right: Zone-accurate real-time gastric motility / sphincter state
    val motilityState = physics.motilityState
    val stateText = when (motilityState) {
        GastricMotilityState.MUCUS_RIPPLE -> osdStrings.stateSecrete
        GastricMotilityState.RUGAE_MOTION -> osdStrings.statePeristalsis
        GastricMotilityState.ANTRAL_CONTRACTION -> osdStrings.stateClench
        GastricMotilityState.CARDIA_TONE -> osdStrings.stateCardiaTone
        GastricMotilityState.PYLORUS_CLOSED -> osdStrings.statePylorusClosed
        GastricMotilityState.PYLORUS_OPEN -> osdStrings.statePylorusOpen
        GastricMotilityState.DUODENAL_SEGMENTATION ->
            osdStrings.stateDuodSegmentation.ifEmpty { osdStrings.stateCalm }
        GastricMotilityState.BASAL_SLOW_WAVE -> osdStrings.stateCalm
    }
    val stateColor = when (motilityState) {
        GastricMotilityState.MUCUS_RIPPLE, GastricMotilityState.PYLORUS_OPEN -> OsdClinicalCyan.copy(alpha = 0.94f)
        GastricMotilityState.ANTRAL_CONTRACTION, GastricMotilityState.PYLORUS_CLOSED, GastricMotilityState.CARDIA_TONE ->
            MucosaSalmonAccent.copy(alpha = 0.96f)
        GastricMotilityState.DUODENAL_SEGMENTATION -> ColaAmberAccent.copy(alpha = 0.96f)
        GastricMotilityState.RUGAE_MOTION, GastricMotilityState.BASAL_SLOW_WAVE -> OsdClinicalPearl.copy(alpha = 0.92f)
    }
    drawOsdTextShadowed(
        paint = osdPaint,
        text = stateText,
        x = w - padX,
        y = botY,
        sizePx = 8.4.sp.toPx(),
        color = stateColor,
        bold = true,
        align = Paint.Align.RIGHT,
    )
}

private fun DrawScope.drawMinimalCornerWaveform(
    startX: Float,
    width: Float,
    centerY: Float,
    maxAmp: Float,
    telemetry: AudioTelemetrySnapshot,
    isPlaying: Boolean,
    timeSec: Float,
    color: Color,
    path: Path,
) {
    val scopeL = telemetry.scopeL
    val scopeR = telemetry.scopeR
    val sampleN = min(scopeL.size, scopeR.size)
    val pts = 24
    path.reset()
    for (i in 0 until pts) {
        val u = i.toFloat() / (pts - 1)
        val x = startX + u * width
        val env = sin(u * PI.toFloat()).pow(0.6f)
        val v = if (isPlaying && sampleN >= 8) {
            val si = (u * (sampleN - 1)).toInt().coerceIn(0, sampleN - 1)
            (scopeL[si] + scopeR[si]) * 0.65f
        } else {
            sin(u * 12f - timeSec * 2.5f) * 0.25f
        }
        val y = centerY - (v * env * maxAmp).coerceIn(-maxAmp, maxAmp)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawOsdTextShadowed(
    paint: Paint,
    text: String,
    x: Float,
    y: Float,
    sizePx: Float,
    color: Color,
    bold: Boolean,
    align: Paint.Align,
) {
    paint.textSize = sizePx
    paint.isFakeBoldText = bold
    paint.textAlign = align
    val off = 1.dp.toPx()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        paint.color = 0xD8050203.toInt()
        native.drawText(text, x + off, y + off, paint)
        paint.color = color.toArgb()
        native.drawText(text, x, y, paint)
    }
}

// =============================================================================
// COMPOSE PREVIEWS (1:1 Square Multi-Station Clinical Gastroscopy)
// =============================================================================

private fun sampleLivingGastroTelemetry(): AudioTelemetrySnapshot {
    val n = 64
    val sL = List(n) { i ->
        val t = i.toFloat() / n
        (sin(t * 2f * PI.toFloat() * 2f) * 0.62f +
            sin(t * 2f * PI.toFloat() * 9f) * 0.28f +
            cos(t * 2f * PI.toFloat() * 18f) * 0.18f).coerceIn(-0.95f, 0.95f)
    }
    val sR = List(n) { i ->
        val t = i.toFloat() / n
        (sin(t * 2f * PI.toFloat() * 2f + 0.4f) * 0.56f +
            cos(t * 2f * PI.toFloat() * 11f) * 0.30f).coerceIn(-0.95f, 0.95f)
    }
    return AudioTelemetrySnapshot(
        peakL = 0.76f,
        peakR = 0.68f,
        rmsL = 0.48f,
        rmsR = 0.42f,
        peakHoldL = 0.82f,
        peakHoldR = 0.74f,
        activeVoices = 5,
        stereoCorrelation = 0.64f,
        scopeL = sL,
        scopeR = sR,
    )
}

@Preview(name = "Clinical Gastroscopy - 胃体 (Square)", widthDp = 390, heightDp = 460, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewLivingStomachBody() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleLivingGastroTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.BODY,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "Clinical Gastroscopy - 胃底穹顶 (Square)", widthDp = 390, heightDp = 435, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewLivingStomachFundus() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleLivingGastroTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.FUNDUS,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "Clinical Gastroscopy - 幽门环 (Landscape Square)", widthDp = 460, heightDp = 365, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewLivingStomachPylorusLandscape() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleLivingGastroTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.PYLORUS,
            onSelectViewMode = {},
            isLandscape = true,
            modifier = Modifier.padding(8.dp),
        )
    }
}
