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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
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
import com.dissolvecrux.app.ui.gastric3d.GastricEndoscopyTextureView
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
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

// Clinical white-light gastroscopy bezel & OSD palette tokens (clean mucosa, clear mucus, zero bile-yellow tinting)
private val ScopeBezelVoid = Color(0xFF070506)
private val ScopeBezelHeader = Color(0xFF140E10)
private val ScopeBezelHairline = Color(0xFF322227)
private val MucosaSalmonAccent = Color(0xFFE6978B)
private val MucosaSalmonSoft = Color(0xFF5A2A2B)
private val MucusClearCyan = Color(0xFF8CD3DE)
private val MucusClearSoft = Color(0xFF16353D)
private val RetroflexPearlAccent = Color(0xFFD6B5E8)
private val RetroflexPearlSoft = Color(0xFF342240)
private val OsdClinicalPearl = Color(0xFFF4ECE8)
private val OsdClinicalMuted = Color(0xFFCBBDB7)
private val OsdClinicalCyan = Color(0xFFA6E3EC)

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
    CARDIA_TONE(6);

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
    const val MAX_VIEWPORT_WIDTH_PORTRAIT_DP: Float = 312f
    const val MAX_VIEWPORT_WIDTH_LANDSCAPE_DP: Float = 264f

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

    // Fasting healthy residual clear mucus lake volume in left lateral decubitus (~25 mL)
    const val FASTING_MUCUS_LAKE_MIN_ML: Int = 18
    const val FASTING_MUCUS_LAKE_NOMINAL_ML: Int = 25
    const val FASTING_MUCUS_LAKE_MAX_ML: Int = 35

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
        // 1: FUNDUS (J-Turn Retroflexion) — Closed blind dome + dependent clear mucus lake (~25 mL)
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
        // 5: PYLORUS (Forward) — Pyloric Ring / Duodenal bulb neutralization (~4.2), closure peak 120..180 mmHg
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
                dynamicPh.coerceIn(2.0f, 2.4f),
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
        // Maps resting fluidLevel (~0.35) to exact ~25 mL within healthy fasting 18..35 mL range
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
)

/**
 * Clinical 3D Living Gastric Endoscopy Monitor ("活体胃内窥实景").
 *
 * Renders a centered 1:1 square endoscopic viewport (`aspectRatio(1f)`) powered by OpenGL ES 3.0
 * (`GastricEndoscopyTextureView`) with clinically calibrated physiological telemetry, Left Lateral
 * Decubitus patient metadata, Forward vs J-Turn Retroflexion scope orientation indicators, and
 * smooth audio-reactive rugae & pyloric sphincter dynamics.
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

    // Contextual sub-perspective controls for 胃体 (上/中/下部 & 四壁) + Auto-Tour + Additive touch-drag look offset
    var bodyZone by remember { mutableStateOf(GastricBodyZone.MID) }
    var bodyWall by remember { mutableStateOf(GastricBodyWall.PANORAMIC) }
    var autoTour by remember { mutableStateOf(false) }
    var autoTourStationIdx by remember { mutableIntStateOf(viewMode.stationIndex) }
    var dragYawOffset by remember { mutableFloatStateOf(0f) }
    var dragPitchOffset by remember { mutableFloatStateOf(0f) }

    // Pre-allocated 18-band spectrum scratch, viscoelastic physics engine & lock-free GL state bridge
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
    // lookYaw/lookPitch are strictly additive touch-drag offsets starting at 0f, 0f)
    physics.latestBands = bandEnergies
    physics.latestReverbWet = reverbWet.coerceIn(0f, 1f)
    physics.latestReverbTime = reverbTimeSec.coerceIn(0.1f, 5f)
    physics.latestStereoWidth = stereoWidth.coerceIn(0f, 1f)
    physics.latestIsPlaying = isLiveSignal
    physics.reducedMotion = reducedMotion
    physics.autoTourEnabled = autoTour
    physics.targetStationIndex = viewMode.stationIndex.toFloat()
    physics.targetBodyZone = bodyZone.zoneValue
    physics.targetBodyWallPreset = if (autoTour) GastricBodyWall.PANORAMIC.presetIndex else bodyWall.presetIndex
    physics.targetLookYaw = dragYawOffset.coerceIn(-0.55f, 0.55f)
    physics.targetLookPitch = dragPitchOffset.coerceIn(-0.40f, 0.40f)
    physics.publishTo(renderState)

    // Throttled header/footer snapshot (updates only when displayed clinical digits change; zero 60fps layout churn)
    var hudBarSnapshot by remember {
        mutableStateOf(physics.toHudBarSnapshot(viewMode.stationIndex))
    }

    // Physics + OSD animation loop (drives lock-free GL3 uniforms at 60 FPS without Compose layout churn)
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion, isPreview) {
        if (isPreview) return@LaunchedEffect
        var hudSyncAccumSec = 0f
        if (reducedMotion) {
            while (true) {
                delay(120L)
                physics.step(0.05f)
                physics.publishTo(renderState)
                val currentIdx = physics.stationPos.roundToInt().coerceIn(0, 5)
                if (physics.autoTourEnabled && currentIdx != autoTourStationIdx) {
                    autoTourStationIdx = currentIdx
                }
                val nextSnap = physics.toHudBarSnapshot(currentIdx)
                if (nextSnap != hudBarSnapshot) hudBarSnapshot = nextSnap
                frameTick += 1L
            }
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    physics.step(dt)
                    physics.publishTo(renderState)
                    val currentIdx = physics.stationPos.roundToInt().coerceIn(0, 5)
                    if (physics.autoTourEnabled && currentIdx != autoTourStationIdx) {
                        autoTourStationIdx = currentIdx
                    }
                    hudSyncAccumSec += dt
                    if (hudSyncAccumSec >= 0.20f) {
                        hudSyncAccumSec = 0f
                        val nextSnap = physics.toHudBarSnapshot(currentIdx)
                        if (nextSnap != hudBarSnapshot) hudBarSnapshot = nextSnap
                    }
                    frameTick = nowNs
                }
                lastNs = nowNs
            }
        }
    }

    val activeStationIdx = if (autoTour) autoTourStationIdx else viewMode.stationIndex
    val activeProfile = GastricClinicalPhysiology.profileForStation(activeStationIdx)

    // Localized UI & OSD strings resolved cleanly outside DrawScope
    val stationNames = listOf(
        tr(R.string.endo_station_cardia),
        tr(R.string.endo_station_fundus),
        tr(R.string.endo_station_body),
        tr(R.string.endo_station_angle),
        tr(R.string.endo_station_antrum),
        tr(R.string.endo_station_pylorus),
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
    val stationSubLabels = listOf(
        tr(R.string.endo_sub_cardia),
        tr(R.string.endo_sub_fundus),
        "${zoneLabels[bodyZone.ordinal]}·${wallLabels[bodyWall.ordinal]}",
        tr(R.string.endo_sub_angle),
        tr(R.string.endo_sub_antrum),
        tr(R.string.endo_sub_pylorus),
    )
    val patientPositionLabel = tr(R.string.endo_patient_position)
    val scopeForwardLabel = tr(R.string.endo_scope_forward)
    val scopeRetroflexLabel = tr(R.string.endo_scope_retroflex)
    val hrFmt = tr(R.string.endo_osd_hr_fmt)
    val pressureFmt = tr(R.string.endo_osd_pressure_fmt)
    val mucusLakeFmt = tr(R.string.endo_osd_mucus_lake_fmt)
    val noFluidPoolLabel = tr(R.string.endo_osd_no_fluid_pool)
    val barrierSurfacePhLabel = tr(R.string.endo_barrier_surface_ph)
    val barrierMucosalPhLabel = tr(R.string.endo_barrier_mucosal_ph)
    val barrierZLineLabel = tr(R.string.endo_barrier_zline)
    val barrierDuodenalLabel = tr(R.string.endo_barrier_duodenal)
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
    )

    val hasManualLookOffset = abs(dragYawOffset) > 0.02f || abs(dragPitchOffset) > 0.02f
    val activeBarrierCue = when (activeStationIdx) {
        0 -> barrierZLineLabel
        1 -> barrierSurfacePhLabel
        5 -> barrierDuodenalLabel
        else -> barrierMucosalPhLabel
    }

    // Reusable OSD paths & shadowed gastroscopy OSD Paint
    val osdWavePath = remember { Path() }
    val bezelPath = remember { Path() }
    val osdPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.03f
        }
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
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // 1. Clinical Gastroscopy Anatomical Route Bar: 贲门 › 胃底 › 胃体 › 胃角 › 胃窦 › 幽门 + 巡检
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EndoscopyVisualizerMode.entries.forEachIndexed { idx, station ->
                    val selected = if (autoTour) {
                        activeStationIdx == idx
                    } else {
                        viewMode == station
                    }
                    val isFluidLandmark = station == EndoscopyVisualizerMode.FUNDUS
                    AnatomicalStationPill(
                        label = stationNames[idx],
                        selected = selected,
                        accent = if (isFluidLandmark) MucusClearCyan else MucosaSalmonAccent,
                        container = if (isFluidLandmark) {
                            MucusClearSoft.copy(alpha = 0.72f)
                        } else {
                            MucosaSalmonSoft.copy(alpha = 0.56f)
                        },
                        onClick = {
                            autoTour = false
                            dragYawOffset = 0f
                            dragPitchOffset = 0f
                            onSelectViewMode(station)
                        },
                    )
                    if (idx < EndoscopyVisualizerMode.entries.lastIndex) {
                        Text(
                            text = "›",
                            fontSize = 10.sp,
                            color = OsdClinicalMuted.copy(alpha = 0.34f),
                            modifier = Modifier.padding(horizontal = 1.dp),
                        )
                    }
                }
            }

            // Auto-Tour (continuous anatomical scope glide Cardia -> Pylorus -> Cardia)
            AnatomicalStationPill(
                label = tr(R.string.endo_auto_tour),
                selected = autoTour,
                accent = MucusClearCyan,
                container = MucusClearSoft.copy(alpha = 0.74f),
                showLiveDot = autoTour,
                onClick = {
                    autoTour = !autoTour
                    if (autoTour) {
                        dragYawOffset = 0f
                        dragPitchOffset = 0f
                    }
                },
            )
        }

        // 2. Contextual Gastric Body Sub-Perspective Strip (胃体 上/中/下部及四壁)
        if (viewMode == EndoscopyVisualizerMode.BODY && !autoTour) {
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
                        onClick = { bodyZone = zone },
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
                        onClick = {
                            bodyWall = wall
                            dragYawOffset = 0f
                            dragPitchOffset = 0f
                        },
                    )
                }
            }
        }

        // 3. Clinical Inspection Metadata Header (Patient Position, Scope Mode, Core Temp ~37.0°C & Labeled HR)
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
            Box(
                modifier = Modifier
                    .widthIn(
                        max = if (isLandscape) {
                            GastricClinicalPhysiology.MAX_VIEWPORT_WIDTH_LANDSCAPE_DP.dp
                        } else {
                            GastricClinicalPhysiology.MAX_VIEWPORT_WIDTH_PORTRAIT_DP.dp
                        },
                    )
                    .fillMaxWidth()
                    .aspectRatio(GastricClinicalPhysiology.VIEWPORT_ASPECT_RATIO)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ScopeBezelVoid)
                    .border(0.9.dp, ScopeBezelHairline, RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                dragYawOffset = 0f
                                dragPitchOffset = 0f
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val scaleX = 1.15f / max(size.width.toFloat(), 120f)
                                val scaleY = 1.00f / max(size.height.toFloat(), 120f)
                                dragYawOffset = (dragYawOffset + dragAmount.x * scaleX).coerceIn(-0.52f, 0.52f)
                                dragPitchOffset = (dragPitchOffset - dragAmount.y * scaleY).coerceIn(-0.38f, 0.38f)
                            },
                        )
                    },
            ) {
                if (!isPreview) {
                    GastricGl3ViewportHost(
                        renderState = renderState,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Crisp non-intrusive Corner OSD + Clinical Rounded-Octagon Scope Aperture Bezel
                Canvas(modifier = Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE")
                    val tick = frameTick

                    val w = size.width
                    val h = size.height
                    if (w <= 4f || h <= 4f) return@Canvas

                    if (isPreview) {
                        drawPreviewInspectionBackdrop()
                    }

                    drawClinicalOctagonApertureBezel(bezelPath)

                    drawLivingGastroscopyOsd(
                        physics = physics,
                        telemetry = telemetry,
                        osdStrings = osdStrings,
                        osdPaint = osdPaint,
                        wavePath = osdWavePath,
                    )
                }

                if (hasManualLookOffset) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(ScopeBezelVoid.copy(alpha = 0.72f))
                            .border(0.6.dp, MucusClearCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .clickable {
                                dragYawOffset = 0f
                                dragPitchOffset = 0f
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = resetViewHintLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.5.sp,
                            color = OsdClinicalCyan,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 5. Clinical Physiological Telemetry Footer (Context-Aware Fasting Fluid mL, Barrier Cue, Luminal mmHg)
        ClinicalTelemetryFooterRow(
            hasDependentMucusPool = activeProfile.hasDependentMucusPool,
            fluidStatusLabel = if (activeProfile.hasDependentMucusPool) {
                String.format(Locale.getDefault(), mucusLakeFmt, hudBarSnapshot.mucusLakeMl)
            } else {
                noFluidPoolLabel
            },
            barrierCueLabel = activeBarrierCue,
            pressureLabel = String.format(Locale.getDefault(), pressureFmt, hudBarSnapshot.pressureMmHg),
            pressureNormalized = hudBarSnapshot.pressureNormalized,
        )
    }
}

@Composable
private fun ClinicalMetadataHeaderRow(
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
    val scopeContainer = if (isRetro) RetroflexPearlSoft.copy(alpha = 0.78f) else MucusClearSoft.copy(alpha = 0.62f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ClinicalMetaBadge(
                text = patientPositionLabel,
                textColor = OsdClinicalMuted,
                borderColor = ScopeBezelHairline,
                containerColor = ScopeBezelVoid.copy(alpha = 0.75f),
            )
            ClinicalMetaBadge(
                text = if (isRetro) scopeRetroflexLabel else scopeForwardLabel,
                textColor = scopeAccent,
                borderColor = scopeAccent.copy(alpha = 0.58f),
                containerColor = scopeContainer,
                bold = true,
            )
            Text(
                text = landmarkSubLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.2.sp,
                color = OsdClinicalPearl.copy(alpha = 0.86f),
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
                fontSize = 9.2.sp,
                fontWeight = FontWeight.Medium,
                color = OsdClinicalPearl.copy(alpha = 0.90f),
                maxLines = 1,
            )
            Text(
                text = hrLabel,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 9.0.sp,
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
) {
    val pressureAccent = if (pressureNormalized >= 0.60f) MucosaSalmonAccent else OsdClinicalCyan
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Context-aware clear fasting mucus lake readout (mL in Fundus/Body vs No Pool in Cardia/Angle/Antrum/Pylorus)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(
                    if (hasDependentMucusPool) MucusClearSoft.copy(alpha = 0.62f) else ScopeBezelVoid.copy(alpha = 0.72f),
                )
                .border(
                    width = 0.6.dp,
                    color = if (hasDependentMucusPool) MucusClearCyan.copy(alpha = 0.55f) else ScopeBezelHairline.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(5.dp),
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                fontSize = 8.8.sp,
                fontWeight = if (hasDependentMucusPool) FontWeight.SemiBold else FontWeight.Normal,
                color = if (hasDependentMucusPool) OsdClinicalCyan else OsdClinicalMuted.copy(alpha = 0.78f),
                maxLines = 1,
            )
        }

        // Mucus-bicarbonate barrier / anatomical junction cue
        ClinicalMetaBadge(
            text = barrierCueLabel,
            textColor = OsdClinicalPearl.copy(alpha = 0.84f),
            borderColor = ScopeBezelHairline.copy(alpha = 0.72f),
            containerColor = ScopeBezelVoid.copy(alpha = 0.72f),
        )

        // Intraluminal contraction pressure in mmHg
        ClinicalMetaBadge(
            text = pressureLabel,
            textColor = pressureAccent,
            borderColor = pressureAccent.copy(alpha = 0.50f),
            containerColor = if (pressureNormalized >= 0.60f) {
                MucosaSalmonSoft.copy(alpha = 0.52f)
            } else {
                ScopeBezelVoid.copy(alpha = 0.75f)
            },
            bold = pressureNormalized >= 0.55f,
        )
    }
}

@Composable
private fun ClinicalMetaBadge(
    text: String,
    textColor: Color,
    borderColor: Color,
    containerColor: Color,
    bold: Boolean = false,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(containerColor)
            .border(0.6.dp, borderColor, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.5.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 8.8.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun GastricGl3ViewportHost(
    renderState: GastricRenderState,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var glViewRef by remember { mutableStateOf<GastricEndoscopyTextureView?>(null) }

    DisposableEffect(lifecycleOwner, glViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glViewRef?.setHostPaused(false)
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
            GastricEndoscopyTextureView(context = context, renderState = renderState).also {
                glViewRef = it
            }
        },
        modifier = modifier,
        onRelease = { view ->
            view.setHostPaused(true)
            if (glViewRef === view) glViewRef = null
        },
    )
}

private fun DrawScope.drawPreviewInspectionBackdrop() {
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF421C1D),
            0.38f to Color(0xFFD17D70),
            0.76f to Color(0xFF8C413C),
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
private fun DrawScope.drawClinicalOctagonApertureBezel(path: Path) {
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
private fun AnatomicalStationPill(
    label: String,
    selected: Boolean,
    accent: Color,
    container: Color,
    showLiveDot: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) container else Color.Transparent)
            .border(
                width = if (selected) 0.85.dp else 0.5.dp,
                color = if (selected) accent.copy(alpha = 0.78f) else ScopeBezelHairline.copy(alpha = 0.55f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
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
            fontSize = 9.8.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else palette.textSecondary.copy(alpha = 0.82f),
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun SubPerspectiveChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else ScopeBezelVoid.copy(alpha = 0.7f))
            .border(
                width = if (selected) 0.75.dp else 0.5.dp,
                color = if (selected) accent.copy(alpha = 0.65f) else ScopeBezelHairline.copy(alpha = 0.45f),
                shape = RoundedCornerShape(5.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 5.5.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 8.8.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else palette.textSecondary.copy(alpha = 0.76f),
            maxLines = 1,
        )
    }
}

private data class LivingGastroOsdStrings(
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
)

// =============================================================================
// VISCOELASTIC SMOOTH-MUSCLE, RUGAE UNDULATION, PYLORIC SPHINCTER & CLINICAL PHYSICS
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
) {
    @Volatile var latestBands: AudioBandEnergies = AudioBandEnergies.Silent
    @Volatile var latestReverbWet: Float = 0.35f
    @Volatile var latestReverbTime: Float = 1.2f
    @Volatile var latestStereoWidth: Float = 0.85f
    @Volatile var latestIsPlaying: Boolean = isPreview
    @Volatile var reducedMotion: Boolean = false
    @Volatile var autoTourEnabled: Boolean = false
    @Volatile var targetStationIndex: Float = initialStation.coerceIn(0f, 5f)
    @Volatile var targetBodyZone: Float = 0.50f
    @Volatile var targetBodyWallPreset: Int = 0
    @Volatile var targetLookYaw: Float = 0f
    @Volatile var targetLookPitch: Float = 0f

    var timeSec: Float = if (isPreview) 3.1f else 0.6f
    private var tourPhase: Float = initialStation.coerceIn(0f, 5f)

    // Continuously advancing peristalsis & pyloric sphincter opening/closing phases (radians)
    var peristalsisPhase: Float = if (isPreview) 1.4f else 0.0f
        private set
    private var pylorusCyclePhase: Float = if (isPreview) 0.65f else 0.35f

    private val initialProfile = GastricClinicalPhysiology.profileForStation(initialStation.roundToInt())

    // Smooth camera & anatomical position springs
    private val stationSpring = OrganicViscoSpring(initialStation.coerceIn(0f, 5f))
    private val bodyZoneSpring = OrganicViscoSpring(0.50f)
    private val lookYawSpring = OrganicViscoSpring(0f)
    private val lookPitchSpring = OrganicViscoSpring(0f)

    // Smooth-muscle, audio-driven rugae, pyloric sphincter & physiological telemetry springs
    private val audioEnvSpring = OrganicViscoSpring(if (isPreview) 0.42f else 0.14f)
    private val clenchSpring = OrganicViscoSpring(if (isPreview) 0.34f else 0.14f)
    private val rugaeAmpSpring = OrganicViscoSpring(if (isPreview) 0.48f else 0.18f)
    private val waveFreqSpring = OrganicViscoSpring(if (isPreview) 1.05f else 0.88f)
    private val pylorusApertureSpring = OrganicViscoSpring(if (isPreview) 0.72f else 0.78f)
    private val fluidLevelSpring = OrganicViscoSpring(0.35f)
    private val sloshTiltSpring = OrganicViscoSpring(0f)
    private val tremorSpring = OrganicViscoSpring(if (isPreview) 0.20f else 0.05f)
    private val bubbleActSpring = OrganicViscoSpring(if (isPreview) 0.38f else 0.20f)

    // Calibrated clinical telemetry springs
    private val phSpring = OrganicViscoSpring(initialProfile.baselineLuminalPh)
    private val tempSpring = OrganicViscoSpring(GastricClinicalPhysiology.CORE_TEMP_NOMINAL_C)
    private val slowWaveSpring = OrganicViscoSpring(GastricClinicalPhysiology.SLOW_WAVE_NOMINAL_CPM)
    private val heartRateSpring = OrganicViscoSpring(GastricClinicalPhysiology.HEART_RATE_NOMINAL_BPM.toFloat())
    private val pressureSpring = OrganicViscoSpring(initialProfile.basalPressureMmHg + 1.5f)

    private var prevLowBass: Float = 0f
    private var prevEnergy: Float = 0f

    // Read-only live physics state for GPU renderer, OSD & JVM tests
    val stationPos: Float get() = stationSpring.value.coerceIn(0f, 5f)
    val bodyZone: Float get() = bodyZoneSpring.value.coerceIn(0f, 1f)
    val bodyWallPreset: Int get() = if (autoTourEnabled) 0 else targetBodyWallPreset.coerceIn(0, 4)
    val lookYaw: Float get() = lookYawSpring.value.coerceIn(-0.60f, 0.60f)
    val lookPitch: Float get() = lookPitchSpring.value.coerceIn(-0.42f, 0.42f)
    val audioEnvelope: Float get() = audioEnvSpring.value.coerceIn(0f, 1f)
    val clench: Float get() = clenchSpring.value.coerceIn(0f, 1f)
    val rugaeAmplitude: Float get() = rugaeAmpSpring.value.coerceIn(0.08f, 1f)
    val waveAmp: Float get() = rugaeAmplitude
    val waveFreq: Float get() = waveFreqSpring.value.coerceIn(0.65f, 1.85f)
    val pylorusAperture: Float get() = pylorusApertureSpring.value.coerceIn(0f, 1f)
    val fluidLevel: Float get() = fluidLevelSpring.value.coerceIn(0.20f, 0.62f)
    val sloshTilt: Float get() = sloshTiltSpring.value.coerceIn(-0.12f, 0.12f)
    val tremor: Float get() = tremorSpring.value.coerceIn(0f, 1f)
    val bubbleActivity: Float get() = bubbleActSpring.value.coerceIn(0f, 1f)

    // Calibrated clinical readouts
    val dynamicPh: Float get() = phSpring.value.coerceIn(1.5f, 4.6f)
    val bodyTempC: Float
        get() = tempSpring.value.coerceIn(
            GastricClinicalPhysiology.CORE_TEMP_MIN_C,
            GastricClinicalPhysiology.CORE_TEMP_MAX_C,
        )
    val slowWaveCpm: Float
        get() = slowWaveSpring.value.coerceIn(
            GastricClinicalPhysiology.SLOW_WAVE_MIN_CPM,
            GastricClinicalPhysiology.SLOW_WAVE_MAX_CPM,
        )
    val heartRateBpm: Int
        get() = heartRateSpring.value.roundToInt().coerceIn(
            GastricClinicalPhysiology.HEART_RATE_MIN_BPM,
            GastricClinicalPhysiology.HEART_RATE_MAX_BPM,
        )
    val intraluminalPressureMmHg: Float get() = pressureSpring.value.coerceIn(4f, 180f)
    val mucusLakeVolumeMl: Int get() = GastricClinicalPhysiology.computeMucusLakeVolumeMl(fluidLevel)

    // Subtle organic handheld endoscope micro-jitter (x, y, roll)
    var camShakeX: Float = 0f
        private set
    var camShakeY: Float = 0f
        private set
    var camRollRad: Float = 0f
        private set

    // Zone-accurate, hysteresis-stabilized physiological motility state
    private var lastBioStationIdx: Int = initialStation.roundToInt().coerceIn(0, 5)
    var bioStateIndex: Int = GastricClinicalPhysiology.resolveMotilityState(
        stationIndex = lastBioStationIdx,
        clench = clenchSpring.value,
        rugaeAmplitude = rugaeAmpSpring.value,
        bubbleActivity = bubbleActSpring.value,
        pylorusAperture = pylorusApertureSpring.value,
    ).index
        private set
    val motilityState: GastricMotilityState get() = GastricMotilityState.fromIndex(bioStateIndex)
    private var stateHoldSec: Float = 0f

    internal fun toHudBarSnapshot(stationIndex: Int): ClinicalHudBarSnapshot {
        val profile = GastricClinicalPhysiology.profileForStation(stationIndex)
        val pMmHg = intraluminalPressureMmHg.roundToInt().coerceIn(4, 180)
        val norm = ((intraluminalPressureMmHg - profile.basalPressureMmHg) /
            max(profile.peakPressureMmHg - profile.basalPressureMmHg, 1f)).coerceIn(0f, 1f)
        return ClinicalHudBarSnapshot(
            stationIndex = profile.stationIndex,
            tempTenths = (bodyTempC * 10f).roundToInt(),
            heartRateBpm = heartRateBpm,
            pressureMmHg = pMmHg,
            mucusLakeMl = mucusLakeVolumeMl,
            pressureNormalized = (norm * 20f).roundToInt() / 20f,
        )
    }

    fun publishTo(target: GastricRenderState) {
        target.timeSec = timeSec
        target.clench = clench
        target.waveAmp = rugaeAmplitude
        target.waveFreq = waveFreq
        target.fluidLevel = fluidLevel
        target.sloshTilt = sloshTilt
        target.stationPos = stationPos
        target.bodyZone = bodyZone
        target.lookYaw = lookYaw
        target.lookPitch = lookPitch
        target.camShakeX = camShakeX
        target.camShakeY = camShakeY
        target.camRollRad = camRollRad
        target.reverbWet = latestReverbWet
        target.bubbleActivity = bubbleActivity
        target.reducedMotion = reducedMotion
        target.audioEnvelope = audioEnvelope
        target.rugaeAmplitude = rugaeAmplitude
        target.peristalsisPhase = peristalsisPhase
        target.pylorusAperture = pylorusAperture
        target.bodyWallPreset = bodyWallPreset
    }

    fun step(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0.0005f, 0.10f)
        val active = latestIsPlaying
        val b = latestBands
        val wet = latestReverbWet
        val speedMul = if (active) (0.85f + b.overallEnergy * 0.45f) else 0.65f
        timeSec = (timeSec + dt * speedMul) % 10_000f

        // 1. Continuous Anatomical Camera Glide (Manual station selection OR Auto-Tour Cardia <-> Pylorus)
        val desiredStation = if (autoTourEnabled) {
            tourPhase = (tourPhase + dt * 0.18f) % 10f
            if (tourPhase <= 5f) tourPhase else (10f - tourPhase)
        } else {
            tourPhase = targetStationIndex.coerceIn(0f, 5f)
            tourPhase
        }
        stationSpring.step(desiredStation, dt, stiffnessIn = 6.8f, stiffnessOut = 6.8f, dampingRatio = 0.92f)
        bodyZoneSpring.step(targetBodyZone.coerceIn(0f, 1f), dt, stiffnessIn = 7.5f, stiffnessOut = 7.5f, dampingRatio = 0.92f)

        val desiredYaw = if (autoTourEnabled) sin(timeSec * 0.34f) * 0.14f else targetLookYaw
        val desiredPitch = if (autoTourEnabled) cos(timeSec * 0.27f) * 0.08f else targetLookPitch
        lookYawSpring.step(desiredYaw, dt, stiffnessIn = 11f, stiffnessOut = 11f, dampingRatio = 0.90f)
        lookPitchSpring.step(desiredPitch, dt, stiffnessIn = 11f, stiffnessOut = 11f, dampingRatio = 0.90f)

        // 2. Smooth Broadband Audio Envelope & Spectral Onsets
        val lowDelta = (b.lowBass - prevLowBass).coerceAtLeast(0f)
        prevLowBass += (b.lowBass - prevLowBass) * (dt * 7.5f).coerceAtMost(1f)
        val energyDelta = (b.overallEnergy - prevEnergy).coerceAtLeast(0f)
        prevEnergy += (b.overallEnergy - prevEnergy) * (dt * 6.5f).coerceAtMost(1f)

        val pacemaker = 0.5f + 0.5f * sin(peristalsisPhase)
        val envTarget = if (active) {
            (b.overallEnergy * 0.54f + b.lowBass * 0.26f + b.midPeristalsis * 0.20f + energyDelta * 0.25f)
                .coerceIn(0.08f, 1.0f)
        } else {
            0.08f + 0.05f * pacemaker
        }
        audioEnvSpring.step(envTarget, dt, stiffnessIn = 18f, stiffnessOut = 5.5f, dampingRatio = 0.88f)

        // 3. Physiological 3-cpm Slow-Wave Pacemaker & Peristalsis Phase
        val slowWaveOmega = 2f * PI.toFloat() * (slowWaveCpm / 60f) // ~0.314 rad/s (20 s physiological cycle)
        val phaseRate = if (active) (slowWaveOmega * 2.1f + audioEnvelope * 1.45f) else (slowWaveOmega * 1.6f)
        peristalsisPhase = (peristalsisPhase + dt * phaseRate) % (2f * PI.toFloat() * 1000f)

        // 4. Organic Audio-Reactive Rugae Undulation (随音频上下起伏, smoothly damped, zero jitter)
        val rugaeTarget = if (active) {
            (0.16f + b.midPeristalsis * 0.42f + b.overallEnergy * 0.34f + b.lowBass * 0.16f +
                0.06f * sin(peristalsisPhase)).coerceIn(0.12f, 1.0f)
        } else {
            0.14f + 0.07f * pacemaker
        }
        rugaeAmpSpring.step(rugaeTarget, dt, stiffnessIn = 14f, stiffnessOut = 4.6f, dampingRatio = 0.90f)

        val waveFreqTarget = if (active) {
            (0.80f + b.spectralCentroid * 0.68f + b.highBubble * 0.26f).coerceIn(0.72f, 1.80f)
        } else {
            0.86f
        }
        waveFreqSpring.step(waveFreqTarget, dt, stiffnessIn = 8f, stiffnessOut = 4.5f, dampingRatio = 0.94f)

        // 5. Smooth-Muscle Antral/Wall Peristaltic Contraction Envelope
        val peristalticCrest = pacemaker.pow(1.45f)
        val clenchTarget = if (active) {
            (0.14f + peristalticCrest * 0.24f + b.lowBass * 0.46f + lowDelta * 0.38f + b.midPeristalsis * 0.18f)
                .coerceIn(0.10f, 1.0f)
        } else {
            0.10f + peristalticCrest * 0.14f
        }
        clenchSpring.step(clenchTarget, dt, stiffnessIn = 16f, stiffnessOut = 5.0f, dampingRatio = 0.90f)

        // 6. Pyloric Sphincter Full Closure & Reopening Cycle (随音频起伏一张一合: 0.0 closed rosette <-> 1.0 wide open)
        val cycleOmega = if (active) (0.72f + audioEnvelope * 0.60f) else 0.55f
        pylorusCyclePhase = (pylorusCyclePhase + dt * cycleOmega) % (2f * PI.toFloat() * 1000f)
        val rawCycle = 0.5f - 0.5f * cos(pylorusCyclePhase) // 0=relaxed open, 1=peak contraction
        val smoothCycle = rawCycle * rawCycle * (3f - 2f * rawCycle)
        val closureTarget = if (active) {
            val bassPulse = b.lowBass * 0.78f + lowDelta * 0.85f + b.overallEnergy * 0.26f
            val rhythmicWave = smoothCycle * 0.88f
            val combined = bassPulse * 0.82f + rhythmicWave - 0.20f
            val directBassClose = (b.lowBass - 0.38f) * 1.85f
            val raw = max(combined, directBassClose).coerceIn(0f, 1f)
            (raw * 1.12f - 0.06f).coerceIn(0f, 1f)
        } else {
            // Calm resting motility: dwells mostly wide open exposing duodenal bulb, with periodic full closure
            (smoothCycle.pow(1.45f) * 0.96f).coerceIn(0f, 0.98f)
        }
        val apertureTarget = (1f - closureTarget).coerceIn(0f, 1f)
        // Brisk muscular sphincter contraction (stiffnessOut=13.5), smoother elastic reopening (stiffnessIn=6.8)
        pylorusApertureSpring.step(apertureTarget, dt, stiffnessIn = 6.8f, stiffnessOut = 13.5f, dampingRatio = 0.90f)

        // 7. Gravity-Locked Fasting Mucus Lake Level (stable ~25 mL baseline around fluidLevel=0.35, subtle capillary ripple)
        val fluidTarget = if (active) {
            (0.32f + b.overallEnergy * 0.14f + wet * 0.07f + 0.02f * sin(timeSec * 1.1f)).coerceIn(0.24f, 0.56f)
        } else {
            0.35f + 0.015f * sin(timeSec * 0.45f)
        }
        fluidLevelSpring.step(fluidTarget, dt, stiffnessIn = 4.5f, stiffnessOut = 2.8f, dampingRatio = 0.94f)

        val tiltTarget = if (active) {
            (b.stereoTilt * 0.06f + sin(timeSec * 0.80f) * (0.014f + b.lowBass * 0.020f)).coerceIn(-0.10f, 0.10f)
        } else {
            sin(timeSec * 0.50f) * 0.010f
        }
        sloshTiltSpring.step(tiltTarget, dt, stiffnessIn = 8f, stiffnessOut = 7f, dampingRatio = 0.80f)

        val bubTarget = if (active) {
            (0.20f + b.highBubble * 0.52f + b.midPeristalsis * 0.22f).coerceIn(0.16f, 0.92f)
        } else {
            0.18f + 0.04f * pacemaker
        }
        bubbleActSpring.step(bubTarget, dt, stiffnessIn = 12f, stiffnessOut = 4.5f, dampingRatio = 0.90f)

        // 8. Subtle Organic Handheld Endoscope Micro-Tremor
        val tremorTarget = if (active) {
            (0.10f + b.lowBass * 0.34f + lowDelta * 0.95f).coerceIn(0.06f, 0.85f)
        } else {
            0.06f
        }
        tremorSpring.step(tremorTarget, dt, stiffnessIn = 36f, stiffnessOut = 11f, dampingRatio = 0.82f)
        if (reducedMotion) {
            camShakeX = 0f
            camShakeY = 0f
            camRollRad = 0f
        } else {
            val driftAmt = 0.008f + tremor * 0.015f
            camShakeX = (sin(timeSec * 2.1f) * 0.58f + sin(timeSec * 6.1f + 1.2f) * 0.24f +
                sin(timeSec * 13.5f) * 0.18f * tremor) * driftAmt
            camShakeY = (cos(timeSec * 1.8f + 0.5f) * 0.58f + cos(timeSec * 5.4f) * 0.24f +
                cos(timeSec * 11.9f) * 0.18f * tremor) * driftAmt
            camRollRad = (sin(timeSec * 0.82f) * 0.010f + sin(timeSec * 3.2f) * 0.007f * tremor)
                .coerceIn(-0.024f, 0.024f)
        }

        // 9. Calibrated Clinical Telemetry Springs (Normothermic 36.9-37.1°C, 2.8-3.2 cpm, Spatial pH, mmHg, Labeled HR)
        val stIdx = stationPos.roundToInt().coerceIn(0, 5)
        val phTarget = GastricClinicalPhysiology.computeZoneLuminalPh(stIdx, pylorusAperture, timeSec)
        phSpring.step(phTarget, dt, stiffnessIn = 11f, stiffnessOut = 11f, dampingRatio = 0.96f)

        val tempTarget = (36.98f + rugaeAmplitude * 0.05f + clench * 0.03f + 0.02f * sin(timeSec * 0.22f))
            .coerceIn(GastricClinicalPhysiology.CORE_TEMP_MIN_C, GastricClinicalPhysiology.CORE_TEMP_MAX_C)
        tempSpring.step(tempTarget, dt, stiffnessIn = 1.6f, stiffnessOut = 1.4f, dampingRatio = 1.0f)

        val slowWaveTarget = (2.94f + rugaeAmplitude * 0.14f + clench * 0.08f + 0.03f * sin(timeSec * 0.18f))
            .coerceIn(GastricClinicalPhysiology.SLOW_WAVE_MIN_CPM, GastricClinicalPhysiology.SLOW_WAVE_MAX_CPM)
        slowWaveSpring.step(slowWaveTarget, dt, stiffnessIn = 2.0f, stiffnessOut = 1.8f, dampingRatio = 1.0f)

        val hrTarget = if (active) {
            (66f + audioEnvelope * 10f + b.lowBass * 4f + 1.2f * sin(timeSec * 0.28f))
                .coerceIn(
                    GastricClinicalPhysiology.HEART_RATE_MIN_BPM.toFloat(),
                    GastricClinicalPhysiology.HEART_RATE_MAX_BPM.toFloat(),
                )
        } else {
            65.5f + 1.2f * sin(timeSec * 0.25f)
        }
        heartRateSpring.step(hrTarget, dt, stiffnessIn = 2.4f, stiffnessOut = 1.8f, dampingRatio = 1.0f)

        val pressureTarget = GastricClinicalPhysiology.computeIntraluminalPressureMmHg(
            stationIndex = stIdx,
            clench = clench,
            rugaeAmplitude = rugaeAmplitude,
            pylorusAperture = pylorusAperture,
        )
        pressureSpring.step(pressureTarget, dt, stiffnessIn = 12f, stiffnessOut = 9f, dampingRatio = 0.92f)

        // Zone-accurate physiological motility status (updates immediately on station change; hysteresis within station)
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

private fun DrawScope.drawLivingGastroscopyOsd(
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

    val stIdx = physics.stationPos.roundToInt().coerceIn(0, 5)
    val profile = GastricClinicalPhysiology.profileForStation(stIdx)
    val stName = osdStrings.stationNames[stIdx]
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
        color = OsdClinicalPearl.copy(alpha = 0.90f),
        bold = false,
        align = Paint.Align.LEFT,
    )

    // Top-right: Anatomical spatial luminal pH (e.g. pH 4.8->2.2, pH 1.7, pH 4.2) + delicate audio envelope trace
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
        color = MucosaSalmonAccent.copy(alpha = 0.60f),
        path = wavePath,
    )

    // Bottom-left: Gastric slow wave (3.0 cpm) + live intraluminal pressure (mmHg) + slim dynamic pressure bar
    val slowWaveText = String.format(Locale.US, osdStrings.slowWaveFmt, physics.slowWaveCpm)
    val pressureInt = physics.intraluminalPressureMmHg.roundToInt().coerceIn(4, 180)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = "$slowWaveText · $pressureInt mmHg",
        x = padX,
        y = botY - 6.dp.toPx(),
        sizePx = 8.1.sp.toPx(),
        color = OsdClinicalPearl.copy(alpha = 0.88f),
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
        GastricMotilityState.BASAL_SLOW_WAVE -> osdStrings.stateCalm
    }
    val stateColor = when (motilityState) {
        GastricMotilityState.MUCUS_RIPPLE, GastricMotilityState.PYLORUS_OPEN -> OsdClinicalCyan.copy(alpha = 0.94f)
        GastricMotilityState.ANTRAL_CONTRACTION, GastricMotilityState.PYLORUS_CLOSED, GastricMotilityState.CARDIA_TONE ->
            MucosaSalmonAccent.copy(alpha = 0.96f)
        GastricMotilityState.RUGAE_MOTION, GastricMotilityState.BASAL_SLOW_WAVE -> OsdClinicalPearl.copy(alpha = 0.90f)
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

@Preview(name = "Clinical Gastroscopy - 胃体 (Square)", widthDp = 390, heightDp = 470, showBackground = true, backgroundColor = 0xFF0B0D10)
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

@Preview(name = "Clinical Gastroscopy - 胃底倒镜 (Square)", widthDp = 390, heightDp = 445, showBackground = true, backgroundColor = 0xFF0B0D10)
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

@Preview(name = "Clinical Gastroscopy - 幽门环 (Landscape Square)", widthDp = 460, heightDp = 370, showBackground = true, backgroundColor = 0xFF0B0D10)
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
