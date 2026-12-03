package com.dissolvecrux.app.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioBandEnergies
import com.dissolvecrux.app.audio.AudioSpectrumAnalyzer
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.DissolveTheme
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Organic dark-flesh & restrained gastroscopy OSD color tokens (zero neon/cyberpunk tones)
private val BezelVoid = Color(0xFF070405)
private val BezelHeader = Color(0xFF140B0E)
private val BezelHairline = Color(0xFF341C22)
private val ChamberAccent = Color(0xFFD96A6C)
private val ChamberAccentSoft = Color(0xFF8C2B32)
private val AcidAccent = Color(0xFFE5B14B)
private val AcidAccentDeep = Color(0xFFD97841)
private val OsdWarmIvory = Color(0xFFF3E2DA)
private val OsdWarmRose = Color(0xFFE7C7BC)
private val OsdWarmAmber = Color(0xFFF6DFB2)

/**
 * Dual-View Biological Gastric Endoscopy Audio Visualizer ("二视图生物胃内窥引擎").
 *
 * View 1 —「胃体」(STOMACH_CHAMBER):
 *   First-person hot, claustrophobic living gastric chamber with thick oiled/saliva-slick rugae folds,
 *   viscoelastic smooth-muscle bass clenching, muffled heartbeat tremor, asymmetric mid/high peristalsis waves,
 *   and low-intrusion corner OSD showing Clench/Pressure, Body Temp (37.5–39.5°C), BPM, and Compression Stage.
 *
 * View 2 —「胃液」(GASTRIC_FLUID):
 *   Semi-submerged stomach fundus view framed by squeezing wet crimson stomach walls,
 *   translucent boiling golden-amber viscous digestive acid with tapered mucus strands,
 *   audio-driven rising/inflating/bursting viscous bubbles, drifting hot steam plumes,
 *   breathing humid lens condensation fog + slow sliding edge droplets, and dynamic pH (1.1–2.2) OSD.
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

    // Smooth organic crossfade between View 1 (0f = 胃体) and View 2 (1f = 胃液)
    val fluidBlend by animateFloatAsState(
        targetValue = if (viewMode == EndoscopyVisualizerMode.GASTRIC_FLUID) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 180 else 520, easing = FastOutSlowInEasing),
        label = "gastric_dual_view_blend",
    )

    // Pre-allocated spectrum scratch & shared viscoelastic smooth-muscle physics engine
    val scratchBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    val physics = remember { GastricBioPhysicsEngine(isPreview = isPreview) }
    val isLiveSignal = isPlaying || telemetry.peakL > 0.004f || telemetry.peakR > 0.004f
    val bandEnergies = remember(telemetry, isLiveSignal) {
        if (isLiveSignal) {
            AudioSpectrumAnalyzer.computeBandEnergies(telemetry, scratchBands)
        } else {
            AudioBandEnergies.Silent
        }
    }

    // Feed live targets into physics engine without recomposing the frame loop
    physics.latestBands = bandEnergies
    physics.latestReverbWet = reverbWet.coerceIn(0f, 1f)
    physics.latestReverbTime = reverbTimeSec.coerceIn(0.1f, 5f)
    physics.latestStereoWidth = stereoWidth.coerceIn(0f, 1f)
    physics.latestIsPlaying = isLiveSignal
    physics.reducedMotion = reducedMotion

    // Frame tick state read only inside Canvas DrawScope (minimizes Compose recomposition overhead)
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion, isPreview) {
        if (isPreview) return@LaunchedEffect
        if (reducedMotion) {
            while (true) {
                delay(160L)
                physics.step(0.05f)
                frameTick += 1L
            }
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    physics.step(dt)
                    frameTick = nowNs
                }
                lastNs = nowNs
            }
        }
    }

    // Lazily pre-generate CPU procedural normal-mapped biological textures (API 26-32 & Preview)
    var textures by remember {
        mutableStateOf(
            if (isPreview) OrganicMucosaTextureCache.getOrCreateSync() else OrganicMucosaTextureCache.peek(),
        )
    }
    LaunchedEffect(isPreview) {
        if (textures == null) {
            textures = withContext(Dispatchers.Default) {
                OrganicMucosaTextureCache.getOrCreateSync()
            }
        }
    }

    // Compile AGSL GPU RuntimeShaders on Android 13+ (API 33-35) at runtime
    val chamberShader = remember(isPreview) {
        if (!isPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createGastricAgslHolder(AGSL_STOMACH_CHAMBER) }.getOrNull()
        } else {
            null
        }
    }
    val fluidShader = remember(isPreview) {
        if (!isPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createGastricAgslHolder(AGSL_GASTRIC_FLUID) }.getOrNull()
        } else {
            null
        }
    }

    // Localized OSD strings resolved cleanly outside DrawScope
    val osdStrings = GastricOsdStrings(
        chamberTag = tr(R.string.endo_osd_chamber_tag),
        clenchFmt = tr(R.string.endo_osd_clench_fmt),
        stageWarmEmbrace = tr(R.string.endo_stage_warm_embrace),
        stageGastricClasp = tr(R.string.endo_stage_gastric_clasp),
        stageActiveChurn = tr(R.string.endo_stage_active_churn),
        stageDeepCrush = tr(R.string.endo_stage_deep_crush),
        acidActFmt = tr(R.string.endo_osd_acid_act_fmt),
        submersionFmt = tr(R.string.endo_osd_submersion_fmt),
        fluidSoak = tr(R.string.endo_fluid_stage_soak),
        fluidSurge = tr(R.string.endo_fluid_stage_surge),
        fluidBoil = tr(R.string.endo_fluid_stage_boil),
        fluidDissolve = tr(R.string.endo_fluid_stage_dissolve),
    )

    // Reusable paths & shadowed gastroscopy OSD Paint
    val pathA = remember { Path() }
    val pathB = remember { Path() }
    val osdPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.05f
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(BezelHeader, BezelVoid),
                ),
            )
            .border(1.dp, BezelHairline, RoundedCornerShape(11.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Understated dark-organic endoscopic control strip (2 focused views: 胃体 | 胃液)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                val dotColor = if (viewMode == EndoscopyVisualizerMode.STOMACH_CHAMBER) {
                    ChamberAccent
                } else {
                    AcidAccent
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = if (isLiveSignal) 0.92f else 0.50f)),
                )
                Text(
                    text = tr(R.string.endo_monitor_title),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OsdWarmRose.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(BezelVoid.copy(alpha = 0.85f))
                    .border(0.75.dp, BezelHairline, RoundedCornerShape(7.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OrganicViewTabPill(
                    label = tr(R.string.endo_view_chamber),
                    selected = viewMode == EndoscopyVisualizerMode.STOMACH_CHAMBER,
                    accent = ChamberAccent,
                    container = ChamberAccentSoft.copy(alpha = 0.42f),
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.STOMACH_CHAMBER) },
                )
                OrganicViewTabPill(
                    label = tr(R.string.endo_view_fluid),
                    selected = viewMode == EndoscopyVisualizerMode.GASTRIC_FLUID,
                    accent = AcidAccent,
                    container = Color(0xFF4A2E0B).copy(alpha = 0.55f),
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.GASTRIC_FLUID) },
                )
            }
        }

        // Full-Width Claustrophobic Living Gastroscopy Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isLandscape) 142.dp else 206.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(BezelVoid)
                .border(0.85.dp, Color(0xFF281318), RoundedCornerShape(9.dp))
                .clickable {
                    val next = if (viewMode == EndoscopyVisualizerMode.STOMACH_CHAMBER) {
                        EndoscopyVisualizerMode.GASTRIC_FLUID
                    } else {
                        EndoscopyVisualizerMode.STOMACH_CHAMBER
                    }
                    onSelectViewMode(next)
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Subscribe DrawScope cleanly to animation frame tick
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick

                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                val chamberAlpha = (1f - fluidBlend).coerceIn(0f, 1f)
                val fluidAlpha = fluidBlend.coerceIn(0f, 1f)

                // Render View 1 (「胃体」) whenever visible or crossfading
                if (chamberAlpha > 0.01f) {
                    drawWithLayerAlpha(chamberAlpha) {
                        drawStomachChamberView(
                            physics = physics,
                            telemetry = telemetry,
                            chamberShader = chamberShader,
                            textures = textures,
                            osdStrings = osdStrings,
                            pathA = pathA,
                            pathB = pathB,
                            osdPaint = osdPaint,
                        )
                    }
                }

                // Render View 2 (「胃液」) whenever visible or crossfading
                if (fluidAlpha > 0.01f) {
                    drawWithLayerAlpha(fluidAlpha) {
                        drawGastricFluidView(
                            physics = physics,
                            fluidShader = fluidShader,
                            textures = textures,
                            osdStrings = osdStrings,
                            pathA = pathA,
                            pathB = pathB,
                            osdPaint = osdPaint,
                        )
                    }
                }

                // Subtle rounded internal gastroscope rim shadow unifying the viewport bezel
                drawRoundRect(
                    color = Color(0x66040102),
                    topLeft = Offset(0.5f, 0.5f),
                    size = Size(w - 1f, h - 1f),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun OrganicViewTabPill(
    label: String,
    selected: Boolean,
    accent: Color,
    container: Color,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) container else Color.Transparent)
            .border(
                width = if (selected) 0.85.dp else 0.dp,
                color = if (selected) accent.copy(alpha = 0.72f) else Color.Transparent,
                shape = RoundedCornerShape(5.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else palette.textSecondary.copy(alpha = 0.78f),
            maxLines = 1,
        )
    }
}

private data class GastricOsdStrings(
    val chamberTag: String,
    val clenchFmt: String,
    val stageWarmEmbrace: String,
    val stageGastricClasp: String,
    val stageActiveChurn: String,
    val stageDeepCrush: String,
    val acidActFmt: String,
    val submersionFmt: String,
    val fluidSoak: String,
    val fluidSurge: String,
    val fluidBoil: String,
    val fluidDissolve: String,
)

private inline fun DrawScope.drawWithLayerAlpha(alpha: Float, block: DrawScope.() -> Unit) {
    if (alpha >= 0.995f) {
        block()
        return
    }
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val saveCount = native.saveLayerAlpha(
            0f,
            0f,
            size.width,
            size.height,
            (alpha.coerceIn(0f, 1f) * 255f).roundToInt(),
        )
        block()
        native.restoreToCount(saveCount)
    }
}

// =============================================================================
// VISCOELASTIC SMOOTH-MUSCLE & BOILING FLUID PHYSICS ENGINE (ZERO LINEAR JITTER)
// =============================================================================

private class OrganicSpring(initial: Float = 0f) {
    var value: Float = initial
    var velocity: Float = 0f

    /**
     * Damped spring with asymmetric organic viscosity:
     * contracts decisively on muscle squeeze, relaxes slowly through viscous smooth-muscle resistance.
     */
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

private class ViscousBubble(
    var xNorm: Float = 0.5f,
    var yNorm: Float = 0.9f,
    var radiusFrac: Float = 0.025f,
    var riseSpeed: Float = 0.14f,
    var wobblePhase: Float = 0f,
    var state: Int = 0,      // 0 = rising, 1 = swelling dome on surface, 2 = bursting ripple
    var stateProgress: Float = 0f,
    var burstX: Float = 0.5f,
    var burstY: Float = 0.55f,
    var burstRadiusFrac: Float = 0.04f,
)

private class SteamPuff(
    var xNorm: Float = 0.5f,
    var yNorm: Float = 0.5f,
    var vx: Float = 0f,
    var vy: Float = -0.08f,
    var radiusFrac: Float = 0.16f,
    var age: Float = 0f,
    var life: Float = 4f,
    var peakAlpha: Float = 0.14f,
)

private class LensDroplet(
    var xNorm: Float = 0.15f,
    var yNorm: Float = 0.18f,
    var homeYNorm: Float = 0.18f,
    var radiusDp: Float = 3.6f,
    var slipping: Boolean = false,
    var slipVel: Float = 0f,
    var trailTopYNorm: Float = 0.12f,
    var cooldownSec: Float = 4f,
)

private class GastricBioPhysicsEngine(isPreview: Boolean) {
    @Volatile var latestBands: AudioBandEnergies = AudioBandEnergies.Silent
    @Volatile var latestReverbWet: Float = 0.35f
    @Volatile var latestReverbTime: Float = 1.2f
    @Volatile var latestStereoWidth: Float = 0.85f
    @Volatile var latestIsPlaying: Boolean = isPreview
    @Volatile var reducedMotion: Boolean = false

    var timeSec: Float = if (isPreview) 2.4f else 0.5f

    // Damped viscoelastic muscle & fluid springs
    private val clenchSpring = OrganicSpring(if (isPreview) 0.64f else 0.18f)
    private val tremorSpring = OrganicSpring(if (isPreview) 0.42f else 0.04f)
    private val overallSpring = OrganicSpring(if (isPreview) 0.58f else 0.12f)
    private val sloshTiltSpring = OrganicSpring(if (isPreview) 0.045f else 0.0f)
    private val sloshSurgeSpring = OrganicSpring(if (isPreview) 0.55f else 0.14f)
    private val acidActivitySpring = OrganicSpring(if (isPreview) 0.72f else 0.18f)
    private val lensFogSpring = OrganicSpring(if (isPreview) 0.56f else 0.24f)
    private val phSpring = OrganicSpring(if (isPreview) 1.35f else 1.85f)
    private val tempSpring = OrganicSpring(if (isPreview) 38.6f else 37.8f)
    private val bpmSpring = OrganicSpring(if (isPreview) 76f else 62f)

    // 6 independent sectoral peristalsis & local spasm springs around the 360-degree gastric wall
    private val sectorSprings = Array(6) { idx ->
        OrganicSpring(if (isPreview) 0.35f + 0.18f * sin(idx * 1.1f) else 0.1f)
    }
    private val spasmSprings = Array(6) { OrganicSpring(0f) }

    private var prevMidHigh: Float = 0f
    private var prevLow: Float = 0f
    private var rngState: Int = 0x5A17C3E9

    // Public read-only smoothed telemetry values for rendering
    val clench: Float get() = clenchSpring.value.coerceIn(0f, 1.15f)
    val tremor: Float get() = tremorSpring.value.coerceIn(0f, 1f)
    val overallSmoothed: Float get() = overallSpring.value.coerceIn(0f, 1f)
    val sloshTilt: Float get() = sloshTiltSpring.value.coerceIn(-0.18f, 0.18f)
    val sloshSurge: Float get() = sloshSurgeSpring.value.coerceIn(0f, 1.1f)
    val acidActivity: Float get() = acidActivitySpring.value.coerceIn(0f, 1f)
    val lensFog: Float get() = lensFogSpring.value.coerceIn(0.08f, 0.85f)
    val dynamicPh: Float get() = phSpring.value.coerceIn(1.1f, 2.2f)
    val bodyTempC: Float get() = tempSpring.value.coerceIn(37.5f, 39.5f)
    val bpm: Int get() = bpmSpring.value.roundToInt().coerceIn(54, 118)
    val submersionNorm: Float get() = (0.44f + latestReverbWet * 0.15f + clench * 0.08f).coerceIn(0.38f, 0.68f)

    fun sectorWave(i: Int): Float = sectorSprings[i.coerceIn(0, 5)].value.coerceIn(-0.2f, 1.2f)
    fun sectorSpasm(i: Int): Float = spasmSprings[i.coerceIn(0, 5)].value.coerceIn(0f, 1f)
    val maxSpasm: Float
        get() {
            var m = 0f
            for (s in spasmSprings) if (s.value > m) m = s.value
            return m.coerceIn(0f, 1f)
        }

    // Hysteresis-stabilized Vore chamber & chemical stages (prevents rapid text flicker)
    var chamberStageIndex: Int = if (isPreview) 3 else 0
        private set
    var fluidStageIndex: Int = if (isPreview) 2 else 0
        private set
    private var stageHoldTimer: Float = 0f

    // Pre-allocated particle pools (zero GC allocation during animation)
    val bubbles = Array(24) { i ->
        ViscousBubble().also { b ->
            val u = (i + 0.5f) / 24f
            b.xNorm = (0.12f + u * 0.76f + (nextUnit() - 0.5f) * 0.08f).coerceIn(0.08f, 0.92f)
            b.yNorm = if (isPreview && i % 4 == 0) 0.55f else 0.58f + nextUnit() * 0.36f
            b.radiusFrac = 0.014f + nextUnit() * 0.036f
            b.riseSpeed = 0.09f + nextUnit() * 0.12f
            b.wobblePhase = nextUnit() * 6.283f
            b.state = if (isPreview && i == 5) 2 else if (isPreview && i % 4 == 0) 1 else 0
            b.stateProgress = if (isPreview && i == 5) 0.45f else nextUnit() * 0.65f
            b.burstX = b.xNorm
            b.burstY = 0.54f
            b.burstRadiusFrac = 0.042f
        }
    }

    val steamPuffs = Array(14) { i ->
        SteamPuff().also { p ->
            p.xNorm = 0.14f + (i / 13f) * 0.72f + (nextUnit() - 0.5f) * 0.08f
            p.yNorm = 0.18f + nextUnit() * 0.34f
            p.vx = (nextUnit() - 0.5f) * 0.025f
            p.vy = -(0.045f + nextUnit() * 0.045f)
            p.radiusFrac = 0.13f + nextUnit() * 0.12f
            p.life = 3.2f + nextUnit() * 2.8f
            p.age = nextUnit() * p.life
            p.peakAlpha = 0.08f + nextUnit() * 0.07f
        }
    }

    val lensDroplets = arrayOf(
        LensDroplet(xNorm = 0.13f, yNorm = 0.24f, homeYNorm = 0.14f, radiusDp = 4.2f, slipping = isPreview, trailTopYNorm = 0.08f, cooldownSec = 3.5f),
        LensDroplet(xNorm = 0.21f, yNorm = 0.15f, homeYNorm = 0.15f, radiusDp = 2.8f, cooldownSec = 7.2f),
        LensDroplet(xNorm = 0.85f, yNorm = 0.21f, homeYNorm = 0.16f, radiusDp = 4.0f, cooldownSec = 5.4f),
        LensDroplet(xNorm = 0.90f, yNorm = 0.34f, homeYNorm = 0.28f, radiusDp = 2.9f, cooldownSec = 9.1f),
        LensDroplet(xNorm = 0.09f, yNorm = 0.41f, homeYNorm = 0.36f, radiusDp = 3.2f, cooldownSec = 6.8f),
        LensDroplet(xNorm = 0.78f, yNorm = 0.13f, homeYNorm = 0.12f, radiusDp = 2.6f, cooldownSec = 11.0f),
    )

    private fun nextUnit(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0x00FFFFFF).toFloat() / 16777216f
    }

    fun fluidSurfaceYNorm(xNorm: Float): Float {
        val nx = (xNorm - 0.5f) * 2f
        val baseSurface = 1f - submersionNorm
        val waveAmp = 0.016f + sloshSurge * 0.042f
        return baseSurface +
            nx * sloshTilt +
            sin(nx * 3.3f + timeSec * 1.65f) * waveAmp +
            sin(nx * 7.4f - timeSec * 2.45f) * waveAmp * 0.32f
    }

    fun step(dt: Float) {
        val active = latestIsPlaying
        val b = latestBands
        val wet = latestReverbWet
        val speedMul = if (active) (0.85f + b.overallEnergy * 0.75f) else 0.42f
        timeSec = (timeSec + dt * speedMul) % 10_000f

        // 1. Calm resting bio-rhythm when paused vs vivid audio-driven dynamics when playing
        val breathCycle = 0.5f + 0.5f * sin(timeSec * 0.85f)
        val idlePulse = 0.08f + 0.07f * breathCycle

        val targetOverall = if (active) b.overallEnergy else idlePulse
        overallSpring.step(targetOverall, dt, stiffnessIn = 18f, stiffnessOut = 6f, dampingRatio = 0.92f)

        // Low-frequency bass clench (hydraulic squeeze-in, slow viscous release!)
        val lowDelta = (b.lowBass - prevLow).coerceAtLeast(0f)
        prevLow = prevLow + (b.lowBass - prevLow) * (dt * 7f).coerceAtMost(1f)
        val clenchTarget = if (active) {
            (b.lowBass * 0.88f + wet * 0.20f + lowDelta * 0.65f).coerceIn(0.10f, 1.08f)
        } else {
            0.14f + 0.09f * breathCycle
        }
        clenchSpring.step(clenchTarget, dt, stiffnessIn = 26f, stiffnessOut = 5.5f, dampingRatio = 0.88f)

        // Muffled heartbeat tremor ("闷雷心跳")
        val tremorTarget = if (active) {
            (lowDelta * 2.4f + b.lowBass * 0.45f).coerceIn(0f, 1f)
        } else {
            val hb = exp(-((timeSec * 1.05f) % 1f - 0.15f).pow(2) * 55f)
            hb * 0.14f
        }
        tremorSpring.step(tremorTarget, dt, stiffnessIn = 64f, stiffnessOut = 14f, dampingRatio = 0.78f)

        // 2. Mid/High asymmetric sectoral peristalsis waves + sudden volume-surge local spasms
        val midHigh = (b.midPeristalsis * 0.62f + b.highBubble * 0.52f).coerceIn(0f, 1f)
        val surgeImpulse = ((midHigh - prevMidHigh) * 2.6f).coerceIn(0f, 1f)
        prevMidHigh = prevMidHigh + (midHigh - prevMidHigh) * (dt * 6f).coerceAtMost(1f)

        val spasmFocusSector = ((floor(timeSec * 1.3f).toInt() + (if (b.stereoTilt >= 0f) 1 else 4)) % 6 + 6) % 6
        for (i in 0 until 6) {
            val angle = i * (PI.toFloat() / 3f)
            val stereoBias = (cos(angle) * b.stereoTilt * 0.28f)
            val travelingWave = 0.5f + 0.5f * sin(timeSec * 1.45f - angle * 1.6f)
            val secTarget = if (active) {
                (midHigh * (0.45f + 0.65f * travelingWave) + stereoBias).coerceIn(0f, 1.15f)
            } else {
                0.08f + 0.10f * travelingWave
            }
            sectorSprings[i].step(secTarget, dt, stiffnessIn = 22f, stiffnessOut = 6.5f, dampingRatio = 0.86f)

            val localSpasmTarget = if (active && (i == spasmFocusSector || i == (spasmFocusSector + 1) % 6) && surgeImpulse > 0.16f) {
                (surgeImpulse * 1.25f).coerceIn(0f, 1f)
            } else {
                0f
            }
            spasmSprings[i].step(localSpasmTarget, dt, stiffnessIn = 52f, stiffnessOut = 7.5f, dampingRatio = 0.72f)
        }

        // 3. Viscous liquid slosh inertia (heavy slow momentum!)
        val tiltTarget = if (active) {
            (b.stereoTilt * 0.11f + sin(timeSec * 0.92f) * (0.025f + b.lowBass * 0.045f))
        } else {
            sin(timeSec * 0.65f) * 0.022f
        }
        sloshTiltSpring.step(tiltTarget, dt, stiffnessIn = 11f, stiffnessOut = 9f, dampingRatio = 0.68f)

        val surgeTarget = if (active) {
            (b.lowBass * 0.55f + b.midPeristalsis * 0.55f).coerceIn(0.12f, 1.05f)
        } else {
            0.14f + 0.06f * sin(timeSec * 0.7f)
        }
        sloshSurgeSpring.step(surgeTarget, dt, stiffnessIn = 14f, stiffnessOut = 5.5f, dampingRatio = 0.82f)

        // 4. Boiling acid bubble activity (high + mid frequencies)
        val acidTarget = if (active) {
            (b.highBubble * 0.72f + b.midPeristalsis * 0.42f + wet * 0.14f).coerceIn(0.14f, 1f)
        } else {
            0.16f + 0.06f * breathCycle
        }
        acidActivitySpring.step(acidTarget, dt, stiffnessIn = 20f, stiffnessOut = 5.0f, dampingRatio = 0.90f)

        // 5. Breathing humid lens condensation fog (slow organic heat cycle + audio warmth, safely capped)
        val fogBreath = 0.5f + 0.5f * sin(timeSec * 0.54f + 0.8f)
        val fogWave2 = 0.5f + 0.5f * sin(timeSec * 0.23f - 1.2f)
        val fogTarget = (0.20f + fogBreath * 0.22f + fogWave2 * 0.14f + overallSmoothed * 0.22f + wet * 0.12f)
            .coerceIn(0.14f, 0.82f)
        lensFogSpring.step(fogTarget, dt, stiffnessIn = 2.8f, stiffnessOut = 1.6f, dampingRatio = 1.0f)

        // 6. Vore physiological & chemical metrics (slow, organic thermal/chemical drift)
        val targetPh = if (active) {
            (2.05f - overallSmoothed * 0.62f - acidActivity * 0.28f - wet * 0.18f).coerceIn(1.1f, 2.2f)
        } else {
            (1.92f + 0.14f * sin(timeSec * 0.35f)).coerceIn(1.75f, 2.15f)
        }
        phSpring.step(targetPh, dt, stiffnessIn = 2.5f, stiffnessOut = 2.2f, dampingRatio = 1.0f)

        val targetTemp = (37.65f + overallSmoothed * 1.15f + clench * 0.48f + 0.12f * sin(timeSec * 0.4f))
            .coerceIn(37.5f, 39.5f)
        tempSpring.step(targetTemp, dt, stiffnessIn = 1.8f, stiffnessOut = 1.4f, dampingRatio = 1.0f)

        val targetBpm = (58f + clench * 32f + overallSmoothed * 18f).coerceIn(56f, 112f)
        bpmSpring.step(targetBpm, dt, stiffnessIn = 3.2f, stiffnessOut = 2.0f, dampingRatio = 1.0f)

        // Update compression & dissolution stage strings with 1.1s hysteresis so text never jitters
        stageHoldTimer += dt
        if (stageHoldTimer >= 1.1f) {
            stageHoldTimer = 0f
            chamberStageIndex = when {
                !active && overallSmoothed < 0.18f -> 0
                clench >= 0.62f || (clench >= 0.48f && maxSpasm > 0.35f) -> 3
                midHigh >= 0.38f || overallSmoothed >= 0.42f -> 2
                else -> 1
            }
            fluidStageIndex = when {
                !active && acidActivity < 0.22f -> 0
                dynamicPh <= 1.38f || (acidActivity >= 0.68f && overallSmoothed >= 0.55f) -> 3
                acidActivity >= 0.46f -> 2
                else -> 1
            }
        }

        // 7. Advance Viscous Acid Bubble Pool
        val bubbleRateMul = 0.45f + acidActivity * 2.15f
        for (bub in bubbles) {
            val surfY = fluidSurfaceYNorm(bub.xNorm)
            when (bub.state) {
                0 -> {
                    // Rising sluggishly through thick syrupy digestive acid
                    bub.yNorm -= bub.riseSpeed * bubbleRateMul * dt
                    bub.wobblePhase += (2.4f + acidActivity * 2.2f) * dt
                    bub.xNorm = (bub.xNorm + sin(bub.wobblePhase) * 0.018f * dt).coerceIn(0.06f, 0.94f)
                    if (bub.yNorm <= surfY + 0.012f) {
                        bub.yNorm = surfY + 0.008f
                        bub.state = 1
                        bub.stateProgress = 0f
                    }
                }
                1 -> {
                    // Swelling/inflating viscous dome perched right on the acid meniscus
                    bub.yNorm = surfY + 0.006f
                    bub.stateProgress += (0.95f + acidActivity * 1.45f) * dt
                    if (bub.stateProgress >= 1f) {
                        bub.state = 2
                        bub.stateProgress = 0f
                        bub.burstX = bub.xNorm
                        bub.burstY = surfY
                        bub.burstRadiusFrac = bub.radiusFrac * 1.45f
                    }
                }
                else -> {
                    // Bursting crater ripple & airborne micro-droplets -> respawn deep at stomach floor
                    bub.stateProgress += (1.35f + acidActivity * 0.85f) * dt
                    if (bub.stateProgress >= 1f) {
                        bub.state = 0
                        bub.stateProgress = 0f
                        bub.xNorm = 0.08f + nextUnit() * 0.84f
                        bub.yNorm = 0.96f + nextUnit() * 0.14f
                        bub.radiusFrac = (0.012f + nextUnit() * 0.032f) * (0.85f + acidActivity * 0.42f)
                        bub.riseSpeed = 0.08f + nextUnit() * 0.13f
                        bub.wobblePhase = nextUnit() * 6.283f
                    }
                }
            }
        }

        // 8. Advance Random Hot Steam Plumes rising off the boiling acid pool
        val steamRateMul = 0.55f + overallSmoothed * 0.95f + acidActivity * 0.45f
        for (p in steamPuffs) {
            p.age += dt * steamRateMul
            p.xNorm += (p.vx + sin(timeSec * 0.8f + p.yNorm * 6f) * 0.018f) * dt
            p.yNorm += p.vy * steamRateMul * dt
            p.radiusFrac += 0.016f * dt
            if (p.age >= p.life || p.yNorm < -0.15f) {
                p.xNorm = 0.10f + nextUnit() * 0.80f
                p.yNorm = fluidSurfaceYNorm(p.xNorm) - 0.01f
                p.vx = (nextUnit() - 0.5f) * 0.032f
                p.vy = -(0.042f + nextUnit() * 0.052f)
                p.radiusFrac = 0.10f + nextUnit() * 0.09f
                p.life = 2.8f + nextUnit() * 2.6f
                p.age = 0f
                p.peakAlpha = (0.07f + nextUnit() * 0.08f) * (0.7f + lensFog * 0.55f)
            }
        }

        // 9. Advance Slow Sliding Lens Condensation Droplets
        for (d in lensDroplets) {
            if (d.slipping) {
                // Viscous gravity crawl with gentle stick-slip friction
                d.slipVel = (d.slipVel + 0.045f * dt).coerceAtMost(0.085f)
                d.yNorm += d.slipVel * dt
                d.trailTopYNorm += d.slipVel * 0.35f * dt
                if (d.yNorm > 0.72f) {
                    d.slipping = false
                    d.slipVel = 0f
                    d.yNorm = d.homeYNorm
                    d.trailTopYNorm = d.homeYNorm
                    d.cooldownSec = 5.5f + nextUnit() * 8.0f
                }
            } else {
                d.cooldownSec -= dt * (0.65f + lensFog * 0.95f)
                if (d.cooldownSec <= 0f) {
                    d.slipping = true
                    d.slipVel = 0.014f
                    d.trailTopYNorm = (d.yNorm - 0.04f).coerceAtLeast(0.04f)
                }
            }
        }
    }
}

// =============================================================================
// VIEW 1 RENDERER: 「胃体」视图 (LIVING STOMACH CHAMBER × PERISTALTIC CLENCH)
// =============================================================================

private fun DrawScope.drawStomachChamberView(
    physics: GastricBioPhysicsEngine,
    telemetry: AudioTelemetrySnapshot,
    chamberShader: GastricAgslHolder?,
    textures: OrganicMucosaTextureBundle?,
    osdStrings: GastricOsdStrings,
    pathA: Path,
    pathB: Path,
    osdPaint: Paint,
) {
    val w = size.width
    val h = size.height

    // Subtle muffled heartbeat tremor micro-displacement ("闷雷心跳"; suppressed in reducedMotion)
    val tremorPx = if (physics.reducedMotion) 0f else physics.tremor * 2.2.dp.toPx()
    val shakeX = sin(physics.timeSec * 19f) * tremorPx * 0.55f
    val shakeY = cos(physics.timeSec * 15.5f) * tremorPx * 0.55f

    // 1. Living Wet Rugose Mucosa Layer (GPU AGSL on API 33+, or Procedural Normal-Mapped + Dynamic Folds on API 26-32)
    val usedAgsl = if (chamberShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        drawChamberAgslShader(chamberShader, physics)
    } else {
        false
    }

    if (!usedAgsl) {
        drawChamberProceduralFallback(
            physics = physics,
            textures = textures,
            shakeX = shakeX,
            shakeY = shakeY,
            foldPath = pathA,
        )
    }

    // 2. Live Organic Peristaltic Wall-Clench Pressure Overlay (subtle hydraulic inward darkening + wet rim shimmer)
    val cx = w * 0.5f + shakeX
    val cy = h * 0.5f + shakeY
    val clenchTighten = (0.14f + physics.clench * 0.22f).coerceIn(0.10f, 0.42f)
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color(0xFF060102).copy(alpha = 0.22f + physics.clench * 0.26f),
            0.26f to Color.Transparent,
            0.66f to Color(0xFF1A0408).copy(alpha = clenchTighten * 0.55f),
            1.00f to Color(0xFF040102).copy(alpha = 0.68f + physics.clench * 0.22f),
            center = Offset(cx, cy),
            radius = hypot(w, h) * 0.56f,
        ),
    )

    // 3. Restrained Corner Endoscopy OSD (Physical & Chamber State ONLY — strictly NO pH!)
    val padX = 9.dp.toPx()
    val topY = 14.dp.toPx()
    val botY = h - 9.dp.toPx()

    // Top-left: soft breathing crimson indicator + chamber label + hot living temperature (37.5–39.5°C)
    val recAlpha = (0.55f + 0.40f * sin(physics.timeSec * 3.2f) + physics.tremor * 0.2f).coerceIn(0.35f, 0.95f)
    drawCircle(
        color = ChamberAccent.copy(alpha = recAlpha),
        radius = 2.8.dp.toPx(),
        center = Offset(padX + 2.8.dp.toPx(), topY - 3.dp.toPx()),
    )
    val tempLabel = String.format(Locale.US, "%s · %.1f°C", osdStrings.chamberTag, physics.bodyTempC)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = tempLabel,
        x = padX + 9.dp.toPx(),
        y = topY,
        sizePx = 8.8.sp.toPx(),
        color = OsdWarmIvory.copy(alpha = 0.84f),
        bold = false,
        align = Paint.Align.LEFT,
    )

    // Top-right: Peristalsis / Heartbeat BPM + tiny understated hairline pulse
    val bpmText = "${physics.bpm} BPM"
    drawOsdTextShadowed(
        paint = osdPaint,
        text = bpmText,
        x = w - padX,
        y = topY,
        sizePx = 8.8.sp.toPx(),
        color = OsdWarmRose.copy(alpha = 0.82f),
        bold = false,
        align = Paint.Align.RIGHT,
    )
    drawMinimalCornerPulse(
        startX = w - padX - 42.dp.toPx(),
        width = 42.dp.toPx(),
        centerY = topY + 8.dp.toPx(),
        maxAmp = 4.dp.toPx(),
        telemetry = telemetry,
        isPlaying = physics.latestIsPlaying,
        timeSec = physics.timeSec,
        color = ChamberAccent.copy(alpha = 0.52f),
        path = pathB,
    )

    // Bottom-left: Clench % & Intracavity Pressure (mmHg) + razor-thin pressure filament bar
    val clenchPct = (physics.clench * 92f).roundToInt().coerceIn(8, 100)
    val pressureMmHg = (16f + physics.clench * 46f + physics.maxSpasm * 14f).roundToInt()
    val clenchText = String.format(Locale.getDefault(), osdStrings.clenchFmt, clenchPct, pressureMmHg)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = clenchText,
        x = padX,
        y = botY - 6.dp.toPx(),
        sizePx = 8.6.sp.toPx(),
        color = OsdWarmIvory.copy(alpha = 0.85f),
        bold = false,
        align = Paint.Align.LEFT,
    )
    val barW = min(w * 0.28f, 96.dp.toPx())
    val barH = 2.4.dp.toPx()
    val barTop = botY - 2.dp.toPx()
    drawRoundRect(
        color = OsdWarmRose.copy(alpha = 0.18f),
        topLeft = Offset(padX, barTop),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(ChamberAccentSoft, ChamberAccent, OsdWarmRose),
            startX = padX,
            endX = padX + barW * (clenchPct / 100f),
        ),
        topLeft = Offset(padX, barTop),
        size = Size((barW * (clenchPct / 100f)).coerceAtLeast(3.dp.toPx()), barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )

    // Bottom-right: Compression phase indicator
    val stageLabel = when (physics.chamberStageIndex) {
        0 -> osdStrings.stageWarmEmbrace
        1 -> osdStrings.stageGastricClasp
        2 -> osdStrings.stageActiveChurn
        else -> osdStrings.stageDeepCrush
    }
    drawOsdTextShadowed(
        paint = osdPaint,
        text = stageLabel,
        x = w - padX,
        y = botY,
        sizePx = 9.4.sp.toPx(),
        color = OsdWarmIvory.copy(alpha = 0.88f),
        bold = true,
        align = Paint.Align.RIGHT,
    )
}

private fun DrawScope.drawChamberProceduralFallback(
    physics: GastricBioPhysicsEngine,
    textures: OrganicMucosaTextureBundle?,
    shakeX: Float,
    shakeY: Float,
    foldPath: Path,
) {
    val w = size.width
    val h = size.height
    if (textures != null) {
        // Organic inward clench & smooth-muscle breathing scale (zooms slightly outward/inward smoothly)
        val scale = 1.08f - physics.clench * 0.065f + sin(physics.timeSec * 1.15f) * 0.015f
        val dw = (w * scale).roundToInt().coerceAtLeast(1)
        val dh = (h * scale).roundToInt().coerceAtLeast(1)
        val ox = ((w - dw) * 0.5f + shakeX).roundToInt()
        val oy = ((h - dh) * 0.5f + shakeY).roundToInt()
        drawImage(
            image = textures.stomachChamber,
            dstOffset = IntOffset(ox, oy),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.Medium,
        )
    } else {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF0A0204), Color(0xFF56121C), Color(0xFF1A0408)),
            ),
        )
    }

    // Dynamic asymmetric live mucosal wall-fold cushions moving with the 6 sectoral smooth-muscle springs!
    val cx = w * 0.5f + shakeX
    val cy = h * 0.5f + shakeY
    val rxBase = w * 0.44f * (1f - physics.clench * 0.14f)
    val ryBase = h * 0.43f * (1f - physics.clench * 0.14f)
    val pts = 48

    for (layer in 0 until 2) {
        val layerScale = if (layer == 0) 0.96f else 0.58f
        val rx = rxBase * layerScale
        val ry = ryBase * layerScale
        foldPath.reset()
        for (i in 0..pts) {
            val idx = i % pts
            val theta = (idx.toFloat() / pts) * 2f * PI.toFloat()
            val secF = ((theta / (2f * PI.toFloat())) * 6f).coerceIn(0f, 5.999f)
            val s0 = secF.toInt()
            val s1 = (s0 + 1) % 6
            val frac = secF - s0
            val wave = physics.sectorWave(s0) * (1f - frac) + physics.sectorWave(s1) * frac
            val spasm = physics.sectorSpasm(s0) * (1f - frac) + physics.sectorSpasm(s1) * frac
            val organicLobe = sin(theta * 5f + physics.timeSec * 0.85f + layer * 1.4f) * 0.055f +
                cos(theta * 3f - physics.timeSec * 0.6f) * 0.045f
            val rFactor = (1f + organicLobe - wave * 0.11f - spasm * 0.10f).coerceIn(0.62f, 1.24f)
            val px = cx + cos(theta) * rx * rFactor
            val py = cy + sin(theta) * ry * rFactor
            if (i == 0) foldPath.moveTo(px, py) else foldPath.lineTo(px, py)
        }
        foldPath.close()

        // Deep shadowed fold crease + glossy wet saliva highlight rim
        drawPath(
            path = foldPath,
            color = Color(0xFF1F0409).copy(alpha = if (layer == 0) 0.36f else 0.44f),
            style = Stroke(width = (if (layer == 0) 10.dp else 7.dp).toPx(), join = StrokeJoin.Round),
        )
        drawPath(
            path = foldPath,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFFFDFD6).copy(alpha = 0.16f + physics.overallSmoothed * 0.16f),
                    Color(0xFFB54045).copy(alpha = 0.12f),
                    Color(0xFFFFE4DC).copy(alpha = 0.10f + physics.maxSpasm * 0.14f),
                ),
            ),
            style = Stroke(width = (if (layer == 0) 2.2.dp else 1.5.dp).toPx(), join = StrokeJoin.Round),
        )
    }
}

// =============================================================================
// VIEW 2 RENDERER: 「胃液」视图 (BOILING VISCOUS ACID × STEAM × LENS FOG × pH)
// =============================================================================

private fun DrawScope.drawGastricFluidView(
    physics: GastricBioPhysicsEngine,
    fluidShader: GastricAgslHolder?,
    textures: OrganicMucosaTextureBundle?,
    osdStrings: GastricOsdStrings,
    pathA: Path,
    pathB: Path,
    osdPaint: Paint,
) {
    val w = size.width
    val h = size.height

    // 1. Living Overhanging Wet Gastric Wall + Translucent Swirling Acid Base (GPU AGSL on API 33+, or Procedural Fallback)
    val usedAgsl = if (fluidShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        drawFluidAgslShader(fluidShader, physics)
    } else {
        false
    }

    if (!usedAgsl) {
        drawFluidProceduralFallback(
            physics = physics,
            textures = textures,
            wavePath = pathA,
            crestPath = pathB,
        )
    }

    // 2. Tapered Organic Viscous Mucus Strands ("半透明拉丝质感") stretching from squeezing side folds to liquid meniscus
    drawOrganicMucusStrands(physics = physics, path = pathA)

    // 3. Audio-Driven Viscous Boiling Acid Bubbles (rising, inflating as domes on surface, bursting into ripples!)
    drawViscousAcidBubbles(physics = physics)

    // 4. Random Hot Steam Plumes rising off the boiling acid surface
    drawHotSteamPlumes(physics = physics)

    // 5. Dynamic Breathing Humid Lens Fog / Condensation Mask + Slow Sliding Edge Droplets
    drawDynamicLensFogAndCondensation(physics = physics, usedAgslEdgeFog = usedAgsl)

    // 6. Claustrophobic Dark Peripheral Vignette
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color.Transparent,
            0.62f to Color(0xFF140406).copy(alpha = 0.18f),
            1.00f to Color(0xFF050102).copy(alpha = 0.78f),
            center = Offset(w * 0.5f, h * 0.5f),
            radius = hypot(w, h) * 0.56f,
        ),
    )

    // 7. Crisp Chemical & Dissolution Corner OSD (ALWAYS rendered sharp ABOVE the lens fog!)
    val padX = 9.dp.toPx()
    val topY = 14.dp.toPx()
    val botY = h - 9.dp.toPx()

    // Top-left: Dynamic pH readout (1.1–2.2) with subtle acid-strength state indicator dot
    val ph = physics.dynamicPh
    val acidDotColor = if (ph <= 1.38f) AcidAccentDeep else AcidAccent
    drawCircle(
        color = acidDotColor.copy(alpha = 0.92f),
        radius = 3.2.dp.toPx(),
        center = Offset(padX + 3.2.dp.toPx(), topY - 3.5.dp.toPx()),
    )
    drawOsdTextShadowed(
        paint = osdPaint,
        text = String.format(Locale.US, "pH %.1f", ph),
        x = padX + 10.dp.toPx(),
        y = topY + 0.5.dp.toPx(),
        sizePx = 10.6.sp.toPx(),
        color = OsdWarmAmber.copy(alpha = 0.94f),
        bold = true,
        align = Paint.Align.LEFT,
    )

    // Top-right: Acid boiling activity %
    val acidActPct = (physics.acidActivity * 100f).roundToInt().coerceIn(5, 100)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = String.format(Locale.getDefault(), osdStrings.acidActFmt, acidActPct),
        x = w - padX,
        y = topY,
        sizePx = 8.6.sp.toPx(),
        color = OsdWarmAmber.copy(alpha = 0.84f),
        bold = false,
        align = Paint.Align.RIGHT,
    )

    // Bottom-left: Submersion depth % + razor-thin translucent golden-amber bar
    val subPct = (physics.submersionNorm * 100f).roundToInt().coerceIn(25, 85)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = String.format(Locale.getDefault(), osdStrings.submersionFmt, subPct),
        x = padX,
        y = botY - 6.dp.toPx(),
        sizePx = 8.6.sp.toPx(),
        color = OsdWarmAmber.copy(alpha = 0.85f),
        bold = false,
        align = Paint.Align.LEFT,
    )
    val barW = min(w * 0.28f, 96.dp.toPx())
    val barH = 2.4.dp.toPx()
    val barTop = botY - 2.dp.toPx()
    drawRoundRect(
        color = OsdWarmAmber.copy(alpha = 0.18f),
        topLeft = Offset(padX, barTop),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF9E5A14), AcidAccent, OsdWarmAmber),
            startX = padX,
            endX = padX + barW * (subPct / 100f),
        ),
        topLeft = Offset(padX, barTop),
        size = Size((barW * (subPct / 100f)).coerceAtLeast(3.dp.toPx()), barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )

    // Bottom-right: Chemical dissolution stage
    val fluidStage = when (physics.fluidStageIndex) {
        0 -> osdStrings.fluidSoak
        1 -> osdStrings.fluidSurge
        2 -> osdStrings.fluidBoil
        else -> osdStrings.fluidDissolve
    }
    drawOsdTextShadowed(
        paint = osdPaint,
        text = fluidStage,
        x = w - padX,
        y = botY,
        sizePx = 9.4.sp.toPx(),
        color = OsdWarmAmber.copy(alpha = 0.90f),
        bold = true,
        align = Paint.Align.RIGHT,
    )
}

private fun DrawScope.drawFluidProceduralFallback(
    physics: GastricBioPhysicsEngine,
    textures: OrganicMucosaTextureBundle?,
    wavePath: Path,
    crestPath: Path,
) {
    val w = size.width
    val h = size.height

    // 1. Living surrounding wet stomach wall squeezing gently inward around the acid pool
    if (textures != null) {
        val scale = 1.07f - physics.clench * 0.055f + sin(physics.timeSec * 0.95f) * 0.012f
        val dw = (w * scale).roundToInt().coerceAtLeast(1)
        val dh = (h * scale).roundToInt().coerceAtLeast(1)
        val ox = ((w - dw) * 0.5f).roundToInt()
        val oy = ((h - dh) * 0.35f).roundToInt()
        drawImage(
            image = textures.fluidSurroundingWall,
            dstOffset = IntOffset(ox, oy),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.Medium,
        )
    } else {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF420C14), Color(0xFF6B1D24), Color(0xFF21070A)),
            ),
        )
    }

    // 2. Back translucent amber acid wave (gives depth behind primary boiling surface)
    val steps = 44
    wavePath.reset()
    val backBase = (1f - physics.submersionNorm) * h - h * 0.025f
    val waveAmpPx = h * (0.014f + physics.sloshSurge * 0.036f)
    for (i in 0..steps) {
        val u = i.toFloat() / steps
        val x = u * w
        val nx = (u - 0.5f) * 2f
        val y = backBase +
            nx * h * physics.sloshTilt * 0.62f +
            sin(nx * 3.9f - physics.timeSec * 1.35f + 1.1f) * waveAmpPx * 0.78f +
            cos(nx * 7.2f + physics.timeSec * 1.95f) * waveAmpPx * 0.25f
        if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
    }
    wavePath.lineTo(w, h)
    wavePath.lineTo(0f, h)
    wavePath.close()
    drawPath(
        path = wavePath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xA6C98722),
                Color(0xBD783A10),
                Color(0xDF2E0F07),
            ),
            startY = backBase - waveAmpPx,
            endY = h,
        ),
    )

    // 3. Front thick syrupy translucent boiling acid pool + luminous meniscus
    wavePath.reset()
    crestPath.reset()
    val frontBase = (1f - physics.submersionNorm) * h
    for (i in 0..steps) {
        val u = i.toFloat() / steps
        val x = u * w
        val y = physics.fluidSurfaceYNorm(u) * h
        if (i == 0) {
            wavePath.moveTo(x, y)
            crestPath.moveTo(x, y)
        } else {
            wavePath.lineTo(x, y)
            crestPath.lineTo(x, y)
        }
    }
    wavePath.lineTo(w, h)
    wavePath.lineTo(0f, h)
    wavePath.close()

    drawPath(
        path = wavePath,
        brush = Brush.verticalGradient(
            0.00f to Color(0xC9E4AF3C),
            0.26f to Color(0xD6AE6918),
            0.64f to Color(0xE863270D),
            1.00f to Color(0xF5210805),
            startY = frontBase - waveAmpPx,
            endY = h,
        ),
    )

    // Subsurface swirling warm golden caustic eddies inside the thick fluid
    val swirlX1 = w * (0.36f + 0.12f * sin(physics.timeSec * 0.55f))
    val swirlX2 = w * (0.64f + 0.10f * cos(physics.timeSec * 0.48f))
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x52FFE08C), Color(0x22C8801C), Color.Transparent),
            center = Offset(swirlX1, frontBase + h * 0.18f),
            radius = w * 0.34f,
        ),
        radius = w * 0.34f,
        center = Offset(swirlX1, frontBase + h * 0.18f),
        blendMode = BlendMode.Screen,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x3DFFD26E), Color.Transparent),
            center = Offset(swirlX2, frontBase + h * 0.24f),
            radius = w * 0.28f,
        ),
        radius = w * 0.28f,
        center = Offset(swirlX2, frontBase + h * 0.24f),
        blendMode = BlendMode.Screen,
    )

    // Luminous viscous golden-cream surface meniscus highlight
    drawPath(
        path = crestPath,
        color = Color(0x88FFE69B),
        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = crestPath,
        color = Color(0xCCFFF6D6),
        style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/**
 * Draws seamlessly-fading tapered hourglass translucent viscous mucus/acid strands
 * peeling off the overhanging squeezing lateral mucosa walls into the sloshing fluid meniscus.
 */
private fun DrawScope.drawOrganicMucusStrands(
    physics: GastricBioPhysicsEngine,
    path: Path,
) {
    val w = size.width
    val h = size.height
    val squeezeShift = physics.clench * 0.025f

    // (anchorXNorm, anchorYNorm, dropXNorm, topWidthDp, midWidthDp, botWidthDp, swayPhase)
    val strands = arrayOf(
        floatArrayOf(0.08f + squeezeShift, 0.20f, 0.15f + squeezeShift, 5.4f, 1.1f, 4.4f, 0.0f),
        floatArrayOf(0.16f + squeezeShift, 0.29f, 0.21f + squeezeShift, 3.8f, 0.8f, 3.2f, 1.7f),
        floatArrayOf(0.91f - squeezeShift, 0.22f, 0.83f - squeezeShift, 5.2f, 1.0f, 4.2f, 3.1f),
        floatArrayOf(0.82f - squeezeShift, 0.31f, 0.77f - squeezeShift, 3.6f, 0.8f, 3.0f, 4.5f),
    )

    for (s in strands) {
        val x0 = s[0] * w
        val y0 = s[1] * h
        val x1 = s[2] * w
        val y1 = (physics.fluidSurfaceYNorm(s[2]) * h + 2.dp.toPx()).coerceAtLeast(y0 + 14.dp.toPx())
        val sway = sin(physics.timeSec * 1.4f + s[6]) * 3.dp.toPx() + physics.sloshTilt * 18.dp.toPx()
        val mx = (x0 + x1) * 0.5f + sway
        val my = (y0 + y1) * 0.5f + 5.dp.toPx()

        val wTop = s[3].dp.toPx()
        val wMid = s[4].dp.toPx()
        val wBot = s[5].dp.toPx()

        path.reset()
        path.moveTo(x0 - wTop * 0.5f, y0)
        path.quadraticTo(mx - wMid * 0.5f, my, x1 - wBot * 0.5f, y1)
        path.lineTo(x1 + wBot * 0.5f, y1)
        path.quadraticTo(mx + wMid * 0.5f, my, x0 + wTop * 0.5f, y0)
        path.close()

        // Smooth 4-stop alpha fade at upper attachment & soft melt into meniscus (zero abrupt edges!)
        drawPath(
            path = path,
            brush = Brush.verticalGradient(
                0.00f to Color(0x00D88878),
                0.22f to Color(0x66D68B72),
                0.76f to Color(0x88E5B85A),
                1.00f to Color(0x44F0C86B),
                startY = y0,
                endY = y1,
            ),
        )

        // Glistening wet specular filament along the stretched strand
        path.reset()
        path.moveTo(x0, y0 + 4.dp.toPx())
        path.quadraticTo(mx - wMid * 0.12f, my, x1, y1 - 2.dp.toPx())
        drawPath(
            path = path,
            brush = Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.35f to Color(0x80FFF4D4),
                0.85f to Color(0x66FFF0C2),
                1.00f to Color.Transparent,
                startY = y0,
                endY = y1,
            ),
            style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawViscousAcidBubbles(physics: GastricBioPhysicsEngine) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)

    for (bub in physics.bubbles) {
        when (bub.state) {
            0, 1 -> {
                val bx = bub.xNorm * w
                val by = bub.yNorm * h
                val inflate = if (bub.state == 1) (1f + bub.stateProgress * 0.45f) else 1f
                val br = (bub.radiusFrac * minDim * inflate).coerceIn(2.dp.toPx(), 13.dp.toPx())
                val domeSquash = if (bub.state == 1) 0.82f else 0.94f

                // Soft dark amber depth shadow under swollen viscous bubble
                drawOval(
                    color = Color(0x4D2A0D04),
                    topLeft = Offset(bx - br * 0.92f, by - br * domeSquash * 0.65f + br * 0.34f),
                    size = Size(br * 1.84f, br * domeSquash * 1.50f),
                )

                // Translucent golden-ochre viscous dome body
                drawOval(
                    brush = Brush.radialGradient(
                        0.00f to Color(0x6CFFF5C8),
                        0.54f to Color(0x36D89526),
                        0.86f to Color(0x786A2E0B),
                        1.00f to Color(0xB8FFE69E),
                        center = Offset(bx - br * 0.28f, by - br * 0.30f),
                        radius = br * 1.05f,
                    ),
                    topLeft = Offset(bx - br, by - br * domeSquash),
                    size = Size(br * 2f, br * 2f * domeSquash),
                )

                // Delicate wet rim highlight
                drawOval(
                    color = Color(0x8CFFEBA8),
                    topLeft = Offset(bx - br, by - br * domeSquash),
                    size = Size(br * 2f, br * 2f * domeSquash),
                    style = Stroke(width = 0.75.dp.toPx()),
                )

                // Crisp specular pinpoint reflection
                drawOval(
                    color = Color(0xDCFFFDF0),
                    topLeft = Offset(bx - br * 0.46f, by - br * domeSquash * 0.56f),
                    size = Size(br * 0.40f, br * domeSquash * 0.28f),
                )
            }

            else -> {
                // Bursting viscous crater ripple + 2 tiny airborne acid micro-droplets
                val p = bub.stateProgress.coerceIn(0f, 1f)
                val cx = bub.burstX * w
                val cy = bub.burstY * h
                val maxR = bub.burstRadiusFrac * minDim * (1.2f + p * 1.6f)
                val fade = (1f - p).pow(1.35f)

                drawOval(
                    color = Color(0xFFFFE59E).copy(alpha = 0.65f * fade),
                    topLeft = Offset(cx - maxR, cy - maxR * 0.28f),
                    size = Size(maxR * 2f, maxR * 0.56f),
                    style = Stroke(width = (1.3.dp.toPx() * fade).coerceAtLeast(0.5f)),
                )
                drawOval(
                    color = Color(0xFFFFD878).copy(alpha = 0.34f * fade),
                    topLeft = Offset(cx - maxR * 1.45f, cy - maxR * 0.40f),
                    size = Size(maxR * 2.90f, maxR * 0.80f),
                    style = Stroke(width = 0.7.dp.toPx()),
                )

                // Parabolic airborne viscous micro-droplets snapping upward from burst
                val arcH = sin(p * PI.toFloat()) * (10.dp.toPx() + bub.burstRadiusFrac * minDim * 0.7f)
                val dropR = (1.6.dp.toPx() * (1f - p * 0.5f)).coerceAtLeast(0.7f)
                drawCircle(
                    color = Color(0xFFFFE7A3).copy(alpha = 0.82f * fade),
                    radius = dropR,
                    center = Offset(cx - maxR * 0.38f, cy - arcH),
                )
                drawCircle(
                    color = Color(0xFFFFE08C).copy(alpha = 0.72f * fade),
                    radius = dropR * 0.78f,
                    center = Offset(cx + maxR * 0.42f, cy - arcH * 0.76f),
                )
            }
        }
    }
}

private fun DrawScope.drawHotSteamPlumes(physics: GastricBioPhysicsEngine) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)
    for (p in physics.steamPuffs) {
        val lifeFrac = (p.age / p.life).coerceIn(0f, 1f)
        // Smooth organic fade-in & lazy fade-out
        val alphaEnv = sin(lifeFrac * PI.toFloat()).pow(0.85f)
        val alpha = (p.peakAlpha * alphaEnv).coerceIn(0f, 0.18f)
        if (alpha <= 0.004f) continue
        val sx = p.xNorm * w
        val sy = p.yNorm * h
        val rx = p.radiusFrac * minDim * 1.35f
        val ry = p.radiusFrac * minDim * 0.90f
        drawOval(
            brush = Brush.radialGradient(
                0.00f to Color(0xFFF6E4D2).copy(alpha = alpha),
                0.52f to Color(0xFFEBCFB6).copy(alpha = alpha * 0.45f),
                1.00f to Color.Transparent,
                center = Offset(sx, sy),
                radius = rx.coerceAtLeast(1f),
            ),
            topLeft = Offset(sx - rx, sy - ry),
            size = Size(rx * 2f, ry * 2f),
        )
    }
}

/**
 * Dynamic breathing humid lens fog / condensation veil + slow sliding edge condensation droplets.
 * Opacity is carefully restrained so the boiling acid & OSD pH readout stay unmistakably clear.
 */
private fun DrawScope.drawDynamicLensFogAndCondensation(
    physics: GastricBioPhysicsEngine,
    usedAgslEdgeFog: Boolean,
) {
    val w = size.width
    val h = size.height
    val fog = physics.lensFog // 0.14..0.82

    // 1. Breathing humid condensation fog veil hugging edges & corners (center kept crisp!)
    val edgeAlpha = (fog * (if (usedAgslEdgeFog) 0.16f else 0.34f)).coerceIn(0.04f, 0.32f)
    val centerHaze = (fog * 0.085f).coerceIn(0.01f, 0.08f)
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color(0xFFF3DDD0).copy(alpha = centerHaze),
            0.46f to Color(0xFFEBCBB8).copy(alpha = edgeAlpha * 0.38f),
            0.82f to Color(0xFFDAB6A4).copy(alpha = edgeAlpha * 0.85f),
            1.00f to Color(0xFFC29A8B).copy(alpha = edgeAlpha),
            center = Offset(w * (0.50f + 0.05f * sin(physics.timeSec * 0.33f)), h * 0.52f),
            radius = max(w, h) * 0.66f,
        ),
    )

    // Localized slow-drifting warm condensation cloud pockets near upper corners
    val pocketAlpha = (fog * 0.18f).coerceIn(0.02f, 0.16f)
    val leftCloudR = w * 0.36f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFF2D9C8).copy(alpha = pocketAlpha), Color.Transparent),
            center = Offset(w * 0.12f, h * (0.14f + 0.04f * sin(physics.timeSec * 0.42f))),
            radius = leftCloudR,
        ),
        radius = leftCloudR,
        center = Offset(w * 0.12f, h * (0.14f + 0.04f * sin(physics.timeSec * 0.42f))),
    )
    val rightCloudR = w * 0.32f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFEED3BF).copy(alpha = pocketAlpha * 0.85f), Color.Transparent),
            center = Offset(w * 0.88f, h * (0.18f + 0.04f * cos(physics.timeSec * 0.37f))),
            radius = rightCloudR,
        ),
        radius = rightCloudR,
        center = Offset(w * 0.88f, h * (0.18f + 0.04f * cos(physics.timeSec * 0.37f))),
    )

    // 2. Subtle glossy lens condensation droplets + slow moist drip streak when sliding
    for (d in physics.lensDroplets) {
        val dx = d.xNorm * w
        val dy = d.yNorm * h
        val r = d.radiusDp.dp.toPx()

        if (d.slipping && dy > d.trailTopYNorm * h + 4f) {
            val topY = d.trailTopYNorm * h
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0x55FFF0E0)),
                    startY = topY,
                    endY = dy,
                ),
                start = Offset(dx, topY),
                end = Offset(dx, dy),
                strokeWidth = (r * 0.52f).coerceAtLeast(1.2.dp.toPx()),
                cap = StrokeCap.Round,
            )
        }

        // Contact shadow
        drawOval(
            color = Color(0x55160503),
            topLeft = Offset(dx - r + 0.8.dp.toPx(), dy - r + 1.2.dp.toPx()),
            size = Size(r * 2f, r * 2.15f),
        )
        // Translucent moist glass bead
        drawOval(
            brush = Brush.radialGradient(
                0.00f to Color(0x58FFF8F0),
                0.68f to Color(0x34B87860),
                1.00f to Color(0x88FFE0B0),
                center = Offset(dx - r * 0.25f, dy - r * 0.25f),
                radius = r,
            ),
            topLeft = Offset(dx - r, dy - r),
            size = Size(r * 2f, r * 2.12f),
        )
        // Bright tiny specular dot
        drawCircle(
            color = Color(0xD8FFFFFF),
            radius = (r * 0.24f).coerceAtLeast(0.8f),
            center = Offset(dx - r * 0.34f, dy - r * 0.34f),
        )
    }
}

// =============================================================================
// RESTRAINED CORNER OSD DRAWING HELPERS
// =============================================================================

private fun DrawScope.drawMinimalCornerPulse(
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
            sin(u * 12f - timeSec * 2.8f) * 0.32f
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
        paint.color = 0xCC060102.toInt()
        native.drawText(text, x + off, y + off, paint)
        paint.color = color.toArgb()
        native.drawText(text, x, y, paint)
    }
}

// =============================================================================
// ENGINE A: REAL-TIME 60FPS GPU AGSL SHADERS (Android 13+ / API 33-35)
// =============================================================================

private class GastricAgslHolder(
    val shader: RuntimeShader,
    val paint: Paint,
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createGastricAgslHolder(source: String): GastricAgslHolder {
    val shader = RuntimeShader(source)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    return GastricAgslHolder(shader, paint)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawChamberAgslShader(
    holder: GastricAgslHolder,
    physics: GastricBioPhysicsEngine,
): Boolean {
    return runCatching {
        holder.shader.setFloatUniform("uRes", size.width, size.height)
        holder.shader.setFloatUniform("uTime", physics.timeSec)
        holder.shader.setFloatUniform("uClench", physics.clench)
        holder.shader.setFloatUniform("uTremor", if (physics.reducedMotion) 0f else physics.tremor)
        holder.shader.setFloatUniform(
            "uWaveA",
            physics.sectorWave(0) + physics.sectorSpasm(0) * 1.15f,
            physics.sectorWave(1) + physics.sectorSpasm(1) * 1.15f,
            physics.sectorWave(2) + physics.sectorSpasm(2) * 1.15f,
            physics.sectorWave(3) + physics.sectorSpasm(3) * 1.15f,
        )
        holder.shader.setFloatUniform(
            "uWaveB",
            physics.sectorWave(4) + physics.sectorSpasm(4) * 1.15f,
            physics.sectorWave(5) + physics.sectorSpasm(5) * 1.15f,
            physics.maxSpasm,
            physics.latestReverbWet,
        )
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, holder.paint)
        }
        true
    }.getOrDefault(false)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawFluidAgslShader(
    holder: GastricAgslHolder,
    physics: GastricBioPhysicsEngine,
): Boolean {
    return runCatching {
        holder.shader.setFloatUniform("uRes", size.width, size.height)
        holder.shader.setFloatUniform("uTime", physics.timeSec)
        holder.shader.setFloatUniform("uClench", physics.clench)
        holder.shader.setFloatUniform("uSubmersion", physics.submersionNorm)
        holder.shader.setFloatUniform("uTilt", physics.sloshTilt)
        holder.shader.setFloatUniform("uSurge", physics.sloshSurge)
        holder.shader.setFloatUniform("uFog", physics.lensFog)
        holder.shader.setFloatUniform("uAcidAct", physics.acidActivity)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, holder.paint)
        }
        true
    }.getOrDefault(false)
}

private const val AGSL_ORGANIC_COMMON = """
float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float fbm3(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise(p);
        p = p * 2.02 + float2(13.7, 27.3);
        a *= 0.5;
    }
    return v;
}
float smoothPillowFbm(float2 p) {
    float v = 0.0;
    float a = 0.56;
    for (int i = 0; i < 3; i++) {
        float n = vnoise(p) * 2.0 - 1.0;
        float sAbs = sqrt(n * n + 0.055);
        float pillow = clamp(1.06 - sAbs, 0.0, 1.0);
        pillow = pillow * pillow * (3.0 - 2.0 * pillow);
        v += a * pillow;
        p = p * 1.94 + float2(19.3, 7.9);
        a *= 0.44;
    }
    return clamp(v, 0.0, 1.0);
}
float3 filmicTone(float3 c) {
    c = max(c, float3(0.0));
    return (c * (1.0 + c * 0.12)) / (1.0 + c * 0.58);
}
"""

private const val AGSL_STOMACH_CHAMBER = """
uniform float2 uRes;
uniform float uTime;
uniform float uClench;
uniform float uTremor;
uniform float4 uWaveA;
uniform float4 uWaveB;
""" + AGSL_ORGANIC_COMMON + """
float sectorDisplace(float ang) {
    float w = 0.0;
    w += uWaveA.x * max(0.0, cos(ang - 0.0));
    w += uWaveA.y * max(0.0, cos(ang - 1.0472));
    w += uWaveA.z * max(0.0, cos(ang - 2.0944));
    w += uWaveA.w * max(0.0, cos(ang - 3.1416));
    w += uWaveB.x * max(0.0, cos(ang - 4.1888));
    w += uWaveB.y * max(0.0, cos(ang - 5.2360));
    return w * 0.095;
}
float rugaeHeight(float2 p) {
    float2 warp = float2(
        fbm3(p * 1.65 + float2(2.3, 1.1)) - 0.5,
        fbm3(p * 1.65 + float2(7.8, 5.4)) - 0.5
    ) * 0.36;
    float2 q = p + warp;
    float r = max(length(q), 0.002);
    float cA = q.x / r;
    float sA = q.y / r;
    float ang = atan(sA, cA);
    float asym = sectorDisplace(ang) + 0.045 * sin(ang * 3.0 + uTime * 1.05) + 0.03 * cos(ang * 5.0 - uTime * 1.45);
    float rEff = max(0.002, r * (1.0 - uClench * 0.18 - uWaveB.z * 0.07 + asym));
    float logZ = -log(rEff + 0.095);
    float foldWarp = (fbm3(float2(cA * 2.0 + logZ * 0.52 + 3.1, sA * 2.0 - logZ * 0.40 + 1.9)) - 0.5) * 2.5;
    float nested = pow(clamp(0.5 + 0.5 * sin(logZ * 10.2 - uTime * 1.05 + foldWarp), 0.0001, 1.0), 0.56);
    float pillows = smoothPillowFbm(q * 2.55 + float2(4.1, 2.7));
    float fine = fbm3(q * 7.2 + float2(-1.5, 6.2));
    float outerM = smoothstep(0.24, 0.94, r);
    return nested * (0.60 - 0.16 * outerM) + pillows * (0.30 + 0.24 * outerM) + fine * 0.10;
}
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uRes, float2(1.0));
    float2 tremorOff = float2(sin(uTime * 19.0), cos(uTime * 15.5)) * (uTremor * 0.012);
    float2 p = float2(
        ((fragCoord.x - uRes.x * 0.5) / max(uRes.y, 1.0)) * 1.44,
        ((fragCoord.y - uRes.y * 0.5) / max(uRes.y, 1.0)) * 1.68
    ) + tremorOff;
    float r = length(p);

    float eps = 0.018;
    float hC = rugaeHeight(p);
    float gx = (rugaeHeight(p + float2(eps, 0.0)) - hC) / eps;
    float gy = (rugaeHeight(p + float2(0.0, eps)) - hC) / eps;

    float3 n = normalize(float3(-gx * 0.22 - p.x * 0.34, -gy * 0.22 - p.y * 0.34, 0.80));
    float3 l1 = normalize(float3(-p.x * 0.36 - 0.16, -p.y * 0.36 - 0.22, 1.0));
    float3 l2 = normalize(float3(-p.x * 0.26 + 0.26, -p.y * 0.26 + 0.18, 0.92));
    float3 h1 = normalize(l1 + float3(0.0, 0.0, 1.0));
    float3 h2 = normalize(l2 + float3(0.0, 0.0, 1.0));

    float diff = clamp(dot(n, l1), 0.0, 1.0);
    float ndh1 = max(dot(n, h1), 0.0001);
    float ndh2 = max(dot(n, h2), 0.0001);

    float ridgeM = smoothstep(0.46, 0.86, hC);
    float wetMul = 0.92 + uWaveB.w * 0.24;
    float specOil = (pow(ndh1, 64.0) * 0.88 + pow(ndh2, 48.0) * 0.38) * ridgeM * wetMul;
    float specWet = (pow(ndh1, 16.0) * 0.18 + pow(ndh2, 12.0) * 0.08) * wetMul;

    float coreDark = smoothstep(0.08, 0.66, r);
    float ao = 0.32 + 0.68 * smoothstep(0.18, 0.80, hC);
    float mottle = fbm3(p * 4.5 + float2(1.9, 8.1));

    float3 creviceCol = float3(0.21, 0.035, 0.068);
    float3 midCol = float3(0.68, 0.20, 0.22);
    float3 crestCol = float3(0.88, 0.44, 0.43);
    float3 baseCol = mix(creviceCol, midCol, smoothstep(0.18, 0.64, hC));
    baseCol = mix(baseCol, crestCol, smoothstep(0.62, 0.96, hC));
    baseCol.r *= (0.86 + 0.24 * mottle);
    baseCol.g *= (0.80 + 0.24 * mottle);
    baseCol.b *= (0.94 + 0.16 * (1.0 - mottle));

    float sss = (1.0 - diff) * 0.22 * coreDark;
    float lit = (0.24 + 0.86 * diff) * (0.08 + 0.95 * coreDark) * ao;
    float specVis = smoothstep(0.16, 0.56, r);

    float3 col = baseCol * lit + float3(0.52, 0.11, 0.15) * sss;
    col += (float3(1.0, 0.91, 0.89) * specOil + float3(1.0, 0.82, 0.78) * specWet) * specVis;

    float2 sn = (uv - 0.5) * 2.0;
    float vig = 1.0 - smoothstep(0.54, 1.30, length(float2(sn.x * 0.88, sn.y * 0.96))) * (0.82 + uClench * 0.10);
    col = filmicTone(col * vig);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val AGSL_GASTRIC_FLUID = """
uniform float2 uRes;
uniform float uTime;
uniform float uClench;
uniform float uSubmersion;
uniform float uTilt;
uniform float uSurge;
uniform float uFog;
uniform float uAcidAct;
""" + AGSL_ORGANIC_COMMON + """
float wallHeight(float2 p) {
    float2 warp = float2(
        fbm3(p * 1.65 + float2(2.3, 1.1)) - 0.5,
        fbm3(p * 1.65 + float2(7.8, 5.4)) - 0.5
    ) * 0.34;
    float2 q = p + warp;
    float r = max(length(q), 0.002);
    float cA = q.x / r;
    float sA = q.y / r;
    float ang = atan(sA, cA);
    float wallWave = 0.045 * (0.4 + uSurge) * sin(ang * 3.0 + uTime * 1.25);
    float rEff = max(0.002, r * (1.0 - uClench * 0.14 + wallWave));
    float logZ = -log(rEff + 0.095);
    float foldWarp = (fbm3(float2(cA * 2.0 + logZ * 0.50 + 3.1, sA * 2.0 - logZ * 0.38 + 1.9)) - 0.5) * 2.4;
    float nested = pow(clamp(0.5 + 0.5 * sin(logZ * 9.8 - uTime * 0.75 + foldWarp), 0.0001, 1.0), 0.56);
    float pillows = smoothPillowFbm(q * 2.55 + float2(4.1, 2.7));
    float outerM = smoothstep(0.24, 0.94, r);
    return nested * (0.60 - 0.16 * outerM) + pillows * (0.30 + 0.24 * outerM) + fbm3(q * 7.2) * 0.10;
}
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uRes, float2(1.0));
    float2 p = float2(
        ((fragCoord.x - uRes.x * 0.5) / max(uRes.y, 1.0)) * 1.46,
        ((fragCoord.y - uRes.y * 0.40) / max(uRes.y, 1.0)) * 1.65
    );
    float nxSpan = (uv.x - 0.5) * 2.0;
    float waveAmp = 0.016 + uSurge * 0.042;
    float surfY = (1.0 - uSubmersion) + nxSpan * uTilt
        + sin(nxSpan * 3.3 + uTime * 1.65) * waveAmp
        + sin(nxSpan * 7.4 - uTime * 2.45) * waveAmp * 0.32;
    float backSurfY = (1.0 - uSubmersion) - 0.028 + nxSpan * uTilt * 0.62
        + sin(nxSpan * 3.9 - uTime * 1.35 + 1.1) * waveAmp * 0.78;

    float subDepth = max(0.0, uv.y - surfY);
    float2 refr = subDepth > 0.0
        ? float2(fbm3(p * 4.2 + float2(uTime * 0.38, 0.0)) - 0.5, fbm3(p * 4.2 + float2(5.0, -uTime * 0.45)) - 0.5) * 0.13
        : float2(0.0);

    float2 wp = (p + refr) * 0.94 + float2(0.0, 0.14);
    float r = length(p);
    float eps = 0.018;
    float hC = wallHeight(wp);
    float gx = (wallHeight(wp + float2(eps, 0.0)) - hC) / eps;
    float gy = (wallHeight(wp + float2(0.0, eps)) - hC) / eps;

    float3 n = normalize(float3(-gx * 0.21 - p.x * 0.32, -gy * 0.21 - p.y * 0.28, 0.80));
    float3 l = normalize(float3(-p.x * 0.34 - 0.12, -p.y * 0.34 - 0.24, 1.0));
    float3 hv = normalize(l + float3(0.0, 0.0, 1.0));
    float diff = clamp(dot(n, l), 0.0, 1.0);
    float ndh = max(dot(n, hv), 0.0001);
    float spec = (pow(ndh, 58.0) * 0.86 + pow(ndh, 14.0) * 0.18) * smoothstep(0.44, 0.85, hC);

    float tMid = smoothstep(0.18, 0.65, hC);
    float3 col = mix(float3(0.21, 0.038, 0.068), float3(0.64, 0.19, 0.21), tMid);
    col = mix(col, float3(0.84, 0.41, 0.41), smoothstep(0.62, 0.96, hC));
    float lit = (0.26 + 0.82 * diff) * (0.20 + 0.84 * smoothstep(0.06, 0.70, r)) * (0.38 + 0.62 * tMid);
    float bounce = smoothstep(0.18, 0.68, uv.y) * (0.14 + uAcidAct * 0.08);
    col = col * lit + float3(0.85, 0.52, 0.14) * bounce + float3(0.98, 0.88, 0.80) * spec;

    if (uv.y > backSurfY && uv.y <= surfY) {
        float backT = smoothstep(backSurfY, backSurfY + 0.04, uv.y) * 0.62;
        col = mix(col, float3(0.68, 0.42, 0.10), backT);
    }

    if (uv.y > surfY) {
        float depthFrac = clamp(subDepth / max(0.08, 1.0 - surfY), 0.0, 1.0);
        float swirl1 = fbm3(float2(uv.x * 5.2 + uTime * 0.22, uv.y * 6.5 - uTime * 0.35));
        float swirl2 = fbm3(float2(uv.x * 10.5 - uTime * 0.38 + swirl1 * 1.4, uv.y * 8.5 + uTime * 0.28));
        float caustic = smoothstep(0.45, 0.78, swirl2) * (1.0 - depthFrac * 0.72) * (0.85 + uAcidAct * 0.40);

        float3 acidCol = mix(float3(0.88, 0.62, 0.15), float3(0.18, 0.05, 0.02), pow(max(depthFrac, 0.0001), 0.85));
        acidCol += float3(0.42, 0.34, 0.10) * caustic + float3(0.18, 0.14, 0.04) * (swirl1 - 0.5);

        float opacity = 0.66 + 0.32 * smoothstep(0.0, 0.68, depthFrac);
        col = mix(col, acidCol, opacity);

        float meniscus = exp(-subDepth * 62.0);
        col += float3(0.58, 0.46, 0.18) * meniscus;
    }

    // Breathing organic humid condensation edge fog (keeps center clear)
    float2 sn = (uv - 0.5) * 2.0;
    float fogNoise = fbm3(uv * 3.2 + float2(uTime * 0.06, -uTime * 0.08));
    float edgeRad = length(float2(sn.x * 0.86, sn.y * 0.94));
    float fogAmt = smoothstep(0.44, 1.18, edgeRad + (fogNoise - 0.5) * 0.28) * (uFog * 0.42);
    col = mix(col, float3(0.86, 0.72, 0.62), clamp(fogAmt, 0.0, 0.32));

    col = filmicTone(col);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

// =============================================================================
// ENGINE B: PROCEDURAL NORMAL-MAPPED ORGANIC TEXTURE CACHE (API 26-32 & PREVIEW)
// =============================================================================

private class OrganicMucosaTextureBundle(
    val stomachChamber: ImageBitmap,
    val fluidSurroundingWall: ImageBitmap,
)

private object OrganicMucosaTextureCache {
    @Volatile
    private var cached: OrganicMucosaTextureBundle? = null

    fun peek(): OrganicMucosaTextureBundle? = cached

    fun getOrCreateSync(): OrganicMucosaTextureBundle {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val bundle = OrganicMucosaTextureBundle(
                stomachChamber = generateOrganicWallTexture(300, 168, forFluidBg = false),
                fluidSurroundingWall = generateOrganicWallTexture(300, 168, forFluidBg = true),
            )
            cached = bundle
            return bundle
        }
    }

    private fun hash21(ix: Int, iy: Int): Float {
        var n = ix * 374761393 + iy * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun vnoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val a = hash21(ix, iy)
        val b = hash21(ix + 1, iy)
        val c = hash21(ix, iy + 1)
        val d = hash21(ix + 1, iy + 1)
        return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy
    }

    private fun fbm3(x0: Float, y0: Float): Float {
        var x = x0
        var y = y0
        var v = 0f
        var amp = 0.5f
        for (i in 0 until 3) {
            v += amp * vnoise(x, y)
            x = x * 2.02f + 13.7f
            y = y * 2.02f + 27.3f
            amp *= 0.5f
        }
        return v
    }

    private fun smoothPillowFbm(x0: Float, y0: Float): Float {
        var x = x0
        var y = y0
        var v = 0f
        var amp = 0.56f
        for (i in 0 until 3) {
            val n = vnoise(x, y) * 2f - 1f
            val sAbs = sqrt(n * n + 0.055f)
            var pillow = (1.06f - sAbs).coerceIn(0f, 1f)
            pillow = pillow * pillow * (3f - 2f * pillow)
            v += amp * pillow
            x = x * 1.94f + 19.3f
            y = y * 1.94f + 7.9f
            amp *= 0.44f
        }
        return v.coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun filmicTone(x: Float): Float {
        val c = x.coerceAtLeast(0f)
        return (c * (1f + c * 0.12f)) / (1f + c * 0.58f)
    }

    private fun packFilmic(r: Float, g: Float, b: Float): Int {
        val ri = (filmicTone(r).coerceIn(0f, 1f) * 255f).roundToInt()
        val gi = (filmicTone(g).coerceIn(0f, 1f) * 255f).roundToInt()
        val bi = (filmicTone(b).coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun rugaeHeight(px: Float, py: Float, clench: Float): Float {
        val wX = (fbm3(px * 1.65f + 2.3f, py * 1.65f + 1.1f) - 0.5f) * 0.36f
        val wY = (fbm3(px * 1.65f + 7.8f, py * 1.65f + 5.4f) - 0.5f) * 0.36f
        val qx = px + wX
        val qy = py + wY
        val r = hypot(qx, qy).coerceAtLeast(0.002f)
        val cA = qx / r
        val sA = qy / r
        val ang = atan2(sA, cA)
        val asym = 0.065f * sin(ang * 3f + 1.1f) + 0.04f * cos(ang * 5f - 1.6f)
        val rEff = (r * (1f - clench * 0.15f + asym)).coerceAtLeast(0.002f)
        val logZ = -ln(rEff + 0.095f)
        val foldWarp = (fbm3(cA * 2.0f + logZ * 0.52f + 3.1f, sA * 2.0f - logZ * 0.40f + 1.9f) - 0.5f) * 2.5f
        val nested = (0.5f + 0.5f * sin(logZ * 10.2f - 1.1f + foldWarp)).coerceIn(0f, 1f).pow(0.56f)
        val pillows = smoothPillowFbm(qx * 2.55f + 4.1f, qy * 2.55f + 2.7f)
        val fine = fbm3(qx * 7.2f - 1.5f, qy * 7.2f + 6.2f)
        val outerM = smoothstep(0.24f, 0.94f, r)
        return nested * (0.60f - 0.16f * outerM) + pillows * (0.30f + 0.24f * outerM) + fine * 0.10f
    }

    private fun generateOrganicWallTexture(w: Int, h: Int, forFluidBg: Boolean): ImageBitmap {
        val pixels = IntArray(w * h)
        val invH = 1f / h.toFloat()
        val eps = 0.018f
        val centerYFrac = if (forFluidBg) 0.40f else 0.50f
        val clenchBias = if (forFluidBg) 0.36f else 0.52f

        for (y in 0 until h) {
            val uvY = y * invH
            val py = ((y - h * centerYFrac) * invH) * 1.66f
            val row = y * w
            for (x in 0 until w) {
                val px = ((x - w * 0.5f) * invH) * 1.44f
                val r = hypot(px, py)
                val sx = if (forFluidBg) px * 0.94f else px
                val sy = if (forFluidBg) py * 0.94f + 0.14f else py

                val hC = rugaeHeight(sx, sy, clenchBias)
                val gx = (rugaeHeight(sx + eps, sy, clenchBias) - hC) / eps
                val gy = (rugaeHeight(sx, sy + eps, clenchBias) - hC) / eps

                var nx = -gx * 0.22f - px * 0.34f
                var ny = -gy * 0.22f - py * 0.32f
                var nz = 0.80f
                val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
                nx /= nl; ny /= nl; nz /= nl

                var lx = -px * 0.36f - 0.16f
                var ly = -py * 0.36f - 0.22f
                var lz = 1.0f
                val ll = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-4f)
                lx /= ll; ly /= ll; lz /= ll

                var l2x = -px * 0.26f + 0.26f
                var l2y = -py * 0.26f + 0.18f
                var l2z = 0.92f
                val l2l = sqrt(l2x * l2x + l2y * l2y + l2z * l2z).coerceAtLeast(1e-4f)
                l2x /= l2l; l2y /= l2l; l2z /= l2l

                var hx = lx
                var hy = ly
                var hz = lz + 1f
                val hl = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-4f)
                hx /= hl; hy /= hl; hz /= hl

                var h2x = l2x
                var h2y = l2y
                var h2z = l2z + 1f
                val h2l = sqrt(h2x * h2x + h2y * h2y + h2z * h2z).coerceAtLeast(1e-4f)
                h2x /= h2l; h2y /= h2l; h2z /= h2l

                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val ndh1 = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                val ndh2 = (nx * h2x + ny * h2y + nz * h2z).coerceIn(0f, 1f)

                val ridgeM = smoothstep(0.46f, 0.86f, hC)
                val specOil = (ndh1.pow(64f) * 0.88f + ndh2.pow(48f) * 0.38f) * ridgeM
                val specWet = ndh1.pow(16f) * 0.18f + ndh2.pow(12f) * 0.08f

                val coreDark = smoothstep(0.08f, 0.66f, r)
                val ao = 0.32f + 0.68f * smoothstep(0.18f, 0.80f, hC)
                val mottle = fbm3(px * 4.5f + 1.9f, py * 4.5f + 8.1f)

                val tMid = smoothstep(0.18f, 0.64f, hC)
                val tCrest = smoothstep(0.62f, 0.96f, hC)
                var cr = 0.21f + (0.68f - 0.21f) * tMid
                var cg = 0.035f + (0.20f - 0.035f) * tMid
                var cb = 0.068f + (0.22f - 0.068f) * tMid
                cr += (0.88f - cr) * tCrest
                cg += (0.44f - cg) * tCrest
                cb += (0.43f - cb) * tCrest

                cr *= (0.86f + 0.24f * mottle)
                cg *= (0.80f + 0.24f * mottle)
                cb *= (0.94f + 0.16f * (1f - mottle))

                val sss = (1f - diff) * 0.22f * coreDark
                val lit = (0.24f + 0.86f * diff) * ((if (forFluidBg) 0.18f else 0.08f) + 0.94f * coreDark) * ao
                val specVis = smoothstep(0.14f, 0.56f, r)

                cr = cr * lit + sss * 0.52f + (specOil + specWet) * specVis
                cg = cg * lit + sss * 0.11f + (specOil * 0.91f + specWet * 0.82f) * specVis
                cb = cb * lit + sss * 0.15f + (specOil * 0.89f + specWet * 0.78f) * specVis

                if (forFluidBg) {
                    val bounce = smoothstep(0.18f, 0.68f, uvY) * 0.16f
                    cr += bounce * 0.85f
                    cg += bounce * 0.52f
                    cb += bounce * 0.14f
                }

                pixels[row + x] = packFilmic(cr, cg, cb)
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }
}

// =============================================================================
// COMPOSE PREVIEWS (Dual-View: 胃体 & 胃液)
// =============================================================================

private fun sampleDualPreviewTelemetry(): AudioTelemetrySnapshot {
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

@Preview(name = "View 1 - 胃体 (Portrait)", widthDp = 390, heightDp = 255, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewStomachChamberPortrait() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleDualPreviewTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.STOMACH_CHAMBER,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "View 2 - 胃液 (Portrait)", widthDp = 390, heightDp = 255, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricFluidPortrait() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleDualPreviewTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.GASTRIC_FLUID,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "View 1 - 胃体 (Landscape)", widthDp = 480, heightDp = 190, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewStomachChamberLandscape() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleDualPreviewTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.STOMACH_CHAMBER,
            onSelectViewMode = {},
            isLandscape = true,
            modifier = Modifier.padding(8.dp),
        )
    }
}
