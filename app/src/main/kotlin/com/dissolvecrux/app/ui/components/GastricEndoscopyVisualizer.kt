package com.dissolvecrux.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Organic living gastroscopy bezel & OSD palette tokens (zero neon/cyberpunk tones)
private val ScopeBezelVoid = Color(0xFF080405)
private val ScopeBezelHeader = Color(0xFF150C0E)
private val ScopeBezelHairline = Color(0xFF331D22)
private val MucosaCoralAccent = Color(0xFFE0887E)
private val MucosaCoralSoft = Color(0xFF6B282A)
private val GastricFluidGold = Color(0xFFD9AE4C)
private val GastricFluidSoft = Color(0xFF4A3510)
private val OsdWarmIvory = Color(0xFFF4E4DA)
private val OsdWarmRose = Color(0xFFE8C8BC)
private val OsdWarmAmber = Color(0xFFF5DFB0)

/**
 * Sub-zone along the Gastric Body (胃体上/中/下部).
 */
private enum class GastricBodyZone(val zoneValue: Float) {
    UPPER(0.14f),
    MID(0.50f),
    LOWER(0.88f),
}

/**
 * Four anatomical wall observation perspectives inside the Gastric Body (胃体四壁 + 全景).
 */
private enum class GastricBodyWall(val yawRad: Float, val pitchRad: Float) {
    PANORAMIC(-0.14f, -0.06f),
    GREATER(-0.46f, -0.22f),   // 大弯侧：粗大纵行皱襞与积液槽
    LESSER(0.46f, 0.24f),      // 小弯侧：光滑弓形拱壁
    ANTERIOR(-0.34f, 0.16f),   // 前壁
    POSTERIOR(0.34f, -0.18f),  // 后壁
}

/**
 * Photorealistic 3D Living Gastric Endoscopy Engine ("沉浸式生物胃内实景视图").
 *
 * Powered by a dedicated OpenGL ES 3.0 multi-pass rendering pipeline (`GastricEndoscopyTextureView`):
 * - Real-gastroscopy seamlessly tiled PBR textures (`mucosa_albedo.png`, `mucosa_normal.png`,
 *   `mucosa_height.png`, `mucosa_roughness.png`, `foam_bubble.png`) sampled via 3D Triplanar Mapping
 * - High-density 160x320 closed anatomical cavity mesh across all 6 clinical gastroscopy landmarks
 *   with strict <= 20% local lumen radius peristaltic clamp & real-time smooth normal recomputation
 * - Biological mucosa curvature coloration, hemoglobin wrap + thickness SSS, and dual-layer wet
 *   mucus clearcoat pinpoint speculars
 * - High-subdivision 96x160 dynamic meniscus fluid with screen-space refraction, depth-feathered
 *   capillary climb into rugae crevices, Voronoi bubble domes & real extracted foam
 * - Coaxial endoscope point light (ambient < 0.06, steep inverse-square attenuation) + optical
 *   post-processing (barrel distortion, vignette, specular bloom halation, lens mist & bokeh)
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

    // Contextual sub-perspective controls for 胃体 (上/中/下部 & 四壁) + Auto-Tour + Touch-drag look offset
    var bodyZone by remember { mutableStateOf(GastricBodyZone.MID) }
    var bodyWall by remember { mutableStateOf(GastricBodyWall.PANORAMIC) }
    var autoTour by remember { mutableStateOf(false) }
    var autoTourStationIdx by remember { mutableIntStateOf(viewMode.stationIndex) }
    var dragYawOffset by remember { mutableFloatStateOf(0f) }
    var dragPitchOffset by remember { mutableFloatStateOf(0f) }

    // Pre-allocated 18-band spectrum scratch, viscoelastic physics engine & lock-free GL state bridge
    val scratchBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    val physics = remember { LivingGastricPhysicsEngine(initialStation = viewMode.stationIndex.toFloat(), isPreview = isPreview) }
    val renderState = remember { GastricRenderState() }

    val isLiveSignal = isPlaying || telemetry.peakL > 0.004f || telemetry.peakR > 0.004f
    val bandEnergies = remember(telemetry, isLiveSignal) {
        if (isLiveSignal) {
            AudioSpectrumAnalyzer.computeBandEnergies(telemetry, scratchBands)
        } else {
            AudioBandEnergies.Silent
        }
    }

    // Feed live targets into physics engine cleanly (zero recomposition loop)
    physics.latestBands = bandEnergies
    physics.latestReverbWet = reverbWet.coerceIn(0f, 1f)
    physics.latestReverbTime = reverbTimeSec.coerceIn(0.1f, 5f)
    physics.latestStereoWidth = stereoWidth.coerceIn(0f, 1f)
    physics.latestIsPlaying = isLiveSignal
    physics.reducedMotion = reducedMotion
    physics.autoTourEnabled = autoTour
    physics.targetStationIndex = viewMode.stationIndex.toFloat()
    physics.targetBodyZone = bodyZone.zoneValue
    val baseYaw = when (viewMode) {
        EndoscopyVisualizerMode.BODY -> bodyWall.yawRad
        EndoscopyVisualizerMode.FUNDUS -> 0.04f
        else -> 0f
    }
    val basePitch = when (viewMode) {
        EndoscopyVisualizerMode.BODY -> bodyWall.pitchRad
        EndoscopyVisualizerMode.FUNDUS -> -0.14f
        else -> 0f
    }
    physics.targetLookYaw = (baseYaw + dragYawOffset).coerceIn(-0.62f, 0.62f)
    physics.targetLookPitch = (basePitch + dragPitchOffset).coerceIn(-0.42f, 0.42f)
    physics.publishTo(renderState)

    // Physics + OSD animation loop (drives lock-free GL3 uniforms at 60 FPS without Compose layout churn)
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion, isPreview) {
        if (isPreview) return@LaunchedEffect
        if (reducedMotion) {
            while (true) {
                delay(120L)
                physics.step(0.05f)
                physics.publishTo(renderState)
                if (physics.autoTourEnabled) {
                    val idx = physics.stationPos.roundToInt().coerceIn(0, 5)
                    if (idx != autoTourStationIdx) autoTourStationIdx = idx
                }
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
                    if (physics.autoTourEnabled) {
                        val idx = physics.stationPos.roundToInt().coerceIn(0, 5)
                        if (idx != autoTourStationIdx) autoTourStationIdx = idx
                    }
                    frameTick = nowNs
                }
                lastNs = nowNs
            }
        }
    }

    val activeStationIdx = if (autoTour) autoTourStationIdx else viewMode.stationIndex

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
    val osdStrings = LivingGastroOsdStrings(
        stationNames = stationNames,
        stationSubLabels = listOf(
            tr(R.string.endo_sub_cardia),
            tr(R.string.endo_sub_fundus),
            "${zoneLabels[bodyZone.ordinal]}·${wallLabels[bodyWall.ordinal]}",
            tr(R.string.endo_sub_angle),
            tr(R.string.endo_sub_antrum),
            tr(R.string.endo_sub_pylorus),
        ),
        fluidFmt = tr(R.string.endo_osd_fluid_fmt),
        contractFmt = tr(R.string.endo_osd_contract_fmt),
        stateCalm = tr(R.string.endo_state_calm),
        stateSecrete = tr(R.string.endo_state_secrete),
        statePeristalsis = tr(R.string.endo_state_peristalsis),
        stateClench = tr(R.string.endo_state_clench),
    )

    // Reusable OSD waveform path & shadowed gastroscopy OSD Paint
    val osdWavePath = remember { Path() }
    val osdPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.04f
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
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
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
                        accent = if (isFluidLandmark) GastricFluidGold else MucosaCoralAccent,
                        container = if (isFluidLandmark) {
                            GastricFluidSoft.copy(alpha = 0.62f)
                        } else {
                            MucosaCoralSoft.copy(alpha = 0.52f)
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
                            color = OsdWarmRose.copy(alpha = 0.32f),
                            modifier = Modifier.padding(horizontal = 1.dp),
                        )
                    }
                }
            }

            // Auto-Tour (continuous anatomical scope glide from Cardia → Pylorus)
            AnatomicalStationPill(
                label = tr(R.string.endo_auto_tour),
                selected = autoTour,
                accent = GastricFluidGold,
                container = GastricFluidSoft.copy(alpha = 0.65f),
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
                        accent = MucosaCoralAccent,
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
                        accent = GastricFluidGold,
                        onClick = {
                            bodyWall = wall
                            dragYawOffset = 0f
                            dragPitchOffset = 0f
                        },
                    )
                }
            }
        }

        // 3. Full-Bleed Photorealistic 3D OpenGL ES 3.0 Living Gastric Cavity Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isLandscape) 146.dp else 214.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(ScopeBezelVoid)
                .border(0.85.dp, Color(0xFF2A1519), RoundedCornerShape(9.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val scaleX = 1.15f / max(size.width.toFloat(), 120f)
                            val scaleY = 0.90f / max(size.height.toFloat(), 120f)
                            dragYawOffset = (dragYawOffset + dragAmount.x * scaleX).coerceIn(-0.48f, 0.48f)
                            dragPitchOffset = (dragPitchOffset - dragAmount.y * scaleY).coerceIn(-0.34f, 0.34f)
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

            // Crisp non-intrusive Gastroscopy Corner OSD + Aperture Bezel (and IDE preview placeholder)
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick

                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                if (isPreview) {
                    drawPreviewInspectionBackdrop()
                }

                drawLivingGastroscopyOsd(
                    physics = physics,
                    telemetry = telemetry,
                    osdStrings = osdStrings,
                    osdPaint = osdPaint,
                    wavePath = osdWavePath,
                )

                // Subtle dark endoscopic aperture bezel rim
                drawRoundRect(
                    color = Color(0x6E040102),
                    topLeft = Offset(0.5f, 0.5f),
                    size = Size(w - 1f, h - 1f),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }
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
            0.00f to Color(0xFF1A070A),
            0.42f to Color(0xFF8C3B38),
            0.78f to Color(0xFF561D20),
            1.00f to Color(0xFF0A0304),
            center = Offset(size.width * 0.48f, size.height * 0.44f),
            radius = max(size.width, size.height) * 0.65f,
        ),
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
            color = if (selected) accent else palette.textSecondary.copy(alpha = 0.80f),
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
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else palette.textSecondary.copy(alpha = 0.74f),
            maxLines = 1,
        )
    }
}

private data class LivingGastroOsdStrings(
    val stationNames: List<String>,
    val stationSubLabels: List<String>,
    val fluidFmt: String,
    val contractFmt: String,
    val stateCalm: String,
    val stateSecrete: String,
    val statePeristalsis: String,
    val stateClench: String,
)

// =============================================================================
// VISCOELASTIC SMOOTH-MUSCLE, SECRETION & CAMERA JITTER PHYSICS ENGINE
// =============================================================================

private class OrganicViscoSpring(initial: Float = 0f) {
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

private class LivingGastricPhysicsEngine(
    initialStation: Float,
    isPreview: Boolean,
) {
    @Volatile var latestBands: AudioBandEnergies = AudioBandEnergies.Silent
    @Volatile var latestReverbWet: Float = 0.35f
    @Volatile var latestReverbTime: Float = 1.2f
    @Volatile var latestStereoWidth: Float = 0.85f
    @Volatile var latestIsPlaying: Boolean = isPreview
    @Volatile var reducedMotion: Boolean = false
    @Volatile var autoTourEnabled: Boolean = false
    @Volatile var targetStationIndex: Float = initialStation
    @Volatile var targetBodyZone: Float = 0.50f
    @Volatile var targetLookYaw: Float = -0.14f
    @Volatile var targetLookPitch: Float = -0.06f

    var timeSec: Float = if (isPreview) 3.1f else 0.6f
    private var tourPhase: Float = initialStation

    // Smooth camera & anatomical position springs
    private val stationSpring = OrganicViscoSpring(initialStation)
    private val bodyZoneSpring = OrganicViscoSpring(0.50f)
    private val lookYawSpring = OrganicViscoSpring(if (isPreview) -0.14f else 0f)
    private val lookPitchSpring = OrganicViscoSpring(if (isPreview) -0.06f else 0f)

    // Biological smooth-muscle & audio-driven physiological springs
    private val clenchSpring = OrganicViscoSpring(if (isPreview) 0.50f else 0.18f)
    private val waveAmpSpring = OrganicViscoSpring(if (isPreview) 0.62f else 0.16f)
    private val waveFreqSpring = OrganicViscoSpring(if (isPreview) 1.15f else 0.88f)
    private val fluidLevelSpring = OrganicViscoSpring(if (isPreview) 0.56f else 0.34f)
    private val sloshTiltSpring = OrganicViscoSpring(if (isPreview) 0.05f else 0f)
    private val tremorSpring = OrganicViscoSpring(if (isPreview) 0.32f else 0.05f)
    private val bubbleActSpring = OrganicViscoSpring(if (isPreview) 0.65f else 0.24f)
    private val phSpring = OrganicViscoSpring(if (isPreview) 1.45f else 1.88f)
    private val tempSpring = OrganicViscoSpring(if (isPreview) 38.4f else 37.7f)
    private val bpmSpring = OrganicViscoSpring(if (isPreview) 74f else 62f)

    // Rhythmic secretion reservoir: climbs organically on audio beats, gently settles when silent
    private var secretionReservoir: Float = if (isPreview) 0.58f else 0.34f
    private var prevLowBass: Float = 0f
    private var prevEnergy: Float = 0f

    // Read-only live physics state for GPU renderer & OSD
    val stationPos: Float get() = stationSpring.value.coerceIn(0f, 5f)
    val bodyZone: Float get() = bodyZoneSpring.value.coerceIn(0f, 1f)
    val lookYaw: Float get() = lookYawSpring.value.coerceIn(-0.65f, 0.65f)
    val lookPitch: Float get() = lookPitchSpring.value.coerceIn(-0.45f, 0.45f)
    val clench: Float get() = clenchSpring.value.coerceIn(0f, 1.0f)
    val waveAmp: Float get() = waveAmpSpring.value.coerceIn(0f, 1.0f)
    val waveFreq: Float get() = waveFreqSpring.value.coerceIn(0.65f, 1.95f)
    val fluidLevel: Float get() = fluidLevelSpring.value.coerceIn(0.14f, 0.94f)
    val sloshTilt: Float get() = sloshTiltSpring.value.coerceIn(-0.16f, 0.16f)
    val tremor: Float get() = tremorSpring.value.coerceIn(0f, 1f)
    val bubbleActivity: Float get() = bubbleActSpring.value.coerceIn(0f, 1f)
    val dynamicPh: Float get() = phSpring.value.coerceIn(1.1f, 2.2f)
    val bodyTempC: Float get() = tempSpring.value.coerceIn(37.5f, 39.4f)
    val bpm: Int get() = bpmSpring.value.roundToInt().coerceIn(54, 114)

    // Subtle organic handheld endoscope micro-jitter (x, y, roll)
    var camShakeX: Float = 0f
        private set
    var camShakeY: Float = 0f
        private set
    var camRollRad: Float = 0f
        private set

    // Hysteresis-stabilized physiological status label index
    var bioStateIndex: Int = if (isPreview) 2 else 0
        private set
    private var stateHoldSec: Float = 0f

    fun publishTo(target: GastricRenderState) {
        target.timeSec = timeSec
        target.clench = clench
        target.waveAmp = waveAmp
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
    }

    fun step(dt: Float) {
        val active = latestIsPlaying
        val b = latestBands
        val wet = latestReverbWet
        val speedMul = if (active) (0.85f + b.overallEnergy * 0.65f) else 0.45f
        timeSec = (timeSec + dt * speedMul) % 10_000f

        // 1. Continuous Anatomical Camera Glide (Manual station selection OR Auto-Tour Cardia -> Pylorus -> Cardia)
        val desiredStation = if (autoTourEnabled) {
            tourPhase = (tourPhase + dt * 0.19f) % 10f
            if (tourPhase <= 5f) tourPhase else (10f - tourPhase)
        } else {
            tourPhase = targetStationIndex
            targetStationIndex
        }
        stationSpring.step(desiredStation, dt, stiffnessIn = 6.5f, stiffnessOut = 6.5f, dampingRatio = 0.92f)
        bodyZoneSpring.step(targetBodyZone, dt, stiffnessIn = 7.5f, stiffnessOut = 7.5f, dampingRatio = 0.92f)

        val autoYaw = if (autoTourEnabled) sin(timeSec * 0.38f) * 0.18f else targetLookYaw
        val autoPitch = if (autoTourEnabled) cos(timeSec * 0.29f) * 0.10f - 0.05f else targetLookPitch
        lookYawSpring.step(autoYaw, dt, stiffnessIn = 10f, stiffnessOut = 10f, dampingRatio = 0.88f)
        lookPitchSpring.step(autoPitch, dt, stiffnessIn = 10f, stiffnessOut = 10f, dampingRatio = 0.88f)

        // 2. Natural Smooth-Muscle Slow-Wave Pacemaker (3-cpm biological baseline) + Audio Wall Contraction
        val pacemaker = 0.5f + 0.5f * sin(timeSec * 0.68f)
        val lowDelta = (b.lowBass - prevLowBass).coerceAtLeast(0f)
        prevLowBass += (b.lowBass - prevLowBass) * (dt * 7f).coerceAtMost(1f)
        val energyDelta = (b.overallEnergy - prevEnergy).coerceAtLeast(0f)
        prevEnergy += (b.overallEnergy - prevEnergy) * (dt * 6f).coerceAtMost(1f)

        val clenchTarget = if (active) {
            (0.14f + pacemaker * 0.12f + b.lowBass * 0.66f + lowDelta * 0.50f + wet * 0.12f).coerceIn(0.12f, 1.0f)
        } else {
            0.14f + pacemaker * 0.10f
        }
        clenchSpring.step(clenchTarget, dt, stiffnessIn = 22f, stiffnessOut = 5.2f, dampingRatio = 0.88f)

        // 3. Mucosal Rugae Fold Peristalsis driven by Audio Amplitude & Spectral Frequency
        val waveAmpTarget = if (active) {
            (0.16f + b.overallEnergy * 0.56f + b.midPeristalsis * 0.44f).coerceIn(0.14f, 1.0f)
        } else {
            0.14f + 0.08f * sin(timeSec * 0.8f)
        }
        waveAmpSpring.step(waveAmpTarget, dt, stiffnessIn = 18f, stiffnessOut = 6.0f, dampingRatio = 0.86f)

        val waveFreqTarget = if (active) {
            (0.78f + b.spectralCentroid * 0.78f + b.highBubble * 0.32f).coerceIn(0.70f, 1.88f)
        } else {
            0.84f
        }
        waveFreqSpring.step(waveFreqTarget, dt, stiffnessIn = 8f, stiffnessOut = 4.5f, dampingRatio = 0.94f)

        // 4. Gastric Fluid Secretion & Rising Level driven by Audio Rhythm
        if (active) {
            val beatSecretion = (b.overallEnergy * 0.14f + energyDelta * 0.72f + b.highBubble * 0.12f + wet * 0.06f) * dt
            val equilibrium = (0.40f + b.overallEnergy * 0.42f + wet * 0.14f).coerceIn(0.34f, 0.90f)
            secretionReservoir += beatSecretion
            secretionReservoir += (equilibrium - secretionReservoir) * (dt * 0.42f)
        } else {
            val restingLevel = 0.30f + 0.04f * pacemaker
            secretionReservoir += (restingLevel - secretionReservoir) * (dt * 0.25f)
        }
        secretionReservoir = secretionReservoir.coerceIn(0.18f, 0.92f)
        val fluidRhythmPulse = if (active) (lowDelta * 0.09f + sin(timeSec * 1.4f) * 0.022f) else 0f
        fluidLevelSpring.step(
            (secretionReservoir + fluidRhythmPulse).coerceIn(0.14f, 0.94f),
            dt,
            stiffnessIn = 8.5f,
            stiffnessOut = 3.2f,
            dampingRatio = 0.92f,
        )

        val tiltTarget = if (active) {
            (b.stereoTilt * 0.11f + sin(timeSec * 0.85f) * (0.024f + b.lowBass * 0.036f))
        } else {
            sin(timeSec * 0.55f) * 0.016f
        }
        sloshTiltSpring.step(tiltTarget, dt, stiffnessIn = 10f, stiffnessOut = 8f, dampingRatio = 0.72f)

        // 5. Bubble & Froth Activity
        val bubTarget = if (active) {
            (0.24f + b.highBubble * 0.62f + b.midPeristalsis * 0.28f).coerceIn(0.18f, 1f)
        } else {
            0.22f + 0.05f * pacemaker
        }
        bubbleActSpring.step(bubTarget, dt, stiffnessIn = 16f, stiffnessOut = 5f, dampingRatio = 0.88f)

        // 6. Subtle Organic Handheld Endoscope Camera Micro-Tremor
        val tremorTarget = if (active) {
            (0.12f + b.lowBass * 0.46f + lowDelta * 1.35f).coerceIn(0.08f, 1f)
        } else {
            0.08f
        }
        tremorSpring.step(tremorTarget, dt, stiffnessIn = 46f, stiffnessOut = 12f, dampingRatio = 0.78f)
        if (reducedMotion) {
            camShakeX = 0f
            camShakeY = 0f
            camRollRad = 0f
        } else {
            val driftAmt = 0.011f + tremor * 0.020f
            camShakeX = (sin(timeSec * 2.3f) * 0.55f + sin(timeSec * 6.7f + 1.2f) * 0.25f + sin(timeSec * 14.5f) * 0.20f * tremor) * driftAmt
            camShakeY = (cos(timeSec * 1.9f + 0.5f) * 0.55f + cos(timeSec * 5.9f) * 0.25f + cos(timeSec * 12.8f) * 0.20f * tremor) * driftAmt
            camRollRad = (sin(timeSec * 0.85f) * 0.013f + sin(timeSec * 3.6f) * 0.009f * tremor).coerceIn(-0.030f, 0.030f)
        }

        // 7. Physiological Metrics (pH, Body Temp, BPM & Activity State with hysteresis)
        val phTarget = if (active) {
            (2.02f - fluidLevel * 0.58f - bubbleActivity * 0.26f - wet * 0.14f).coerceIn(1.1f, 2.2f)
        } else {
            1.92f + 0.08f * sin(timeSec * 0.35f)
        }
        phSpring.step(phTarget, dt, stiffnessIn = 2.4f, stiffnessOut = 2.0f, dampingRatio = 1.0f)

        val tempTarget = (37.65f + waveAmp * 1.05f + clench * 0.45f + 0.10f * sin(timeSec * 0.4f)).coerceIn(37.5f, 39.4f)
        tempSpring.step(tempTarget, dt, stiffnessIn = 1.8f, stiffnessOut = 1.4f, dampingRatio = 1.0f)

        val bpmTarget = (58f + clench * 30f + waveAmp * 16f).coerceIn(56f, 112f)
        bpmSpring.step(bpmTarget, dt, stiffnessIn = 3.0f, stiffnessOut = 2.0f, dampingRatio = 1.0f)

        stateHoldSec += dt
        if (stateHoldSec >= 1.15f) {
            stateHoldSec = 0f
            bioStateIndex = when {
                !active && waveAmp < 0.20f -> 0
                clench >= 0.62f -> 3
                fluidLevel >= 0.58f && (bubbleActivity >= 0.46f || energyDelta > 0.05f) -> 1
                waveAmp >= 0.38f -> 2
                else -> 0
            }
        }
    }
}

// =============================================================================
// SHADOWED GASTROSCOPY CORNER OSD OVERLAY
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
    val padX = 9.dp.toPx()
    val topY = 14.dp.toPx()
    val botY = h - 9.dp.toPx()

    val stIdx = physics.stationPos.roundToInt().coerceIn(0, 5)
    val stName = osdStrings.stationNames[stIdx]
    val stSub = osdStrings.stationSubLabels[stIdx]

    // Top-left: pulsing living indicator + anatomical landmark + living cavity temperature
    val pulseAlpha = (0.55f + 0.40f * sin(physics.timeSec * 3.0f) + physics.tremor * 0.2f).coerceIn(0.35f, 0.96f)
    drawCircle(
        color = MucosaCoralAccent.copy(alpha = pulseAlpha),
        radius = 2.8.dp.toPx(),
        center = Offset(padX + 2.8.dp.toPx(), topY - 3.dp.toPx()),
    )
    val locText = String.format(Locale.US, "%s · %s · %.1f°C", stName, stSub, physics.bodyTempC)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = locText,
        x = padX + 9.dp.toPx(),
        y = topY,
        sizePx = 8.6.sp.toPx(),
        color = OsdWarmIvory.copy(alpha = 0.86f),
        bold = false,
        align = Paint.Align.LEFT,
    )

    // Top-right: pH & peristalsis BPM + ultra-subtle hairline audio envelope trace
    val rightMeta = String.format(Locale.US, "pH %.1f · %d BPM", physics.dynamicPh, physics.bpm)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = rightMeta,
        x = w - padX,
        y = topY,
        sizePx = 8.4.sp.toPx(),
        color = OsdWarmAmber.copy(alpha = 0.84f),
        bold = false,
        align = Paint.Align.RIGHT,
    )
    drawMinimalCornerWaveform(
        startX = w - padX - 44.dp.toPx(),
        width = 44.dp.toPx(),
        centerY = topY + 8.dp.toPx(),
        maxAmp = 3.8.dp.toPx(),
        telemetry = telemetry,
        isPlaying = physics.latestIsPlaying,
        timeSec = physics.timeSec,
        color = MucosaCoralAccent.copy(alpha = 0.54f),
        path = wavePath,
    )

    // Bottom-left: Rising Gastric Fluid Secretion % + Smooth-Muscle Contraction % + delicate filament bar
    val fluidPct = (physics.fluidLevel * 100f).roundToInt().coerceIn(10, 100)
    val clenchPct = (physics.clench * 100f).roundToInt().coerceIn(8, 100)
    val leftStat = "${String.format(Locale.getDefault(), osdStrings.fluidFmt, fluidPct)} · " +
        String.format(Locale.getDefault(), osdStrings.contractFmt, clenchPct)
    drawOsdTextShadowed(
        paint = osdPaint,
        text = leftStat,
        x = padX,
        y = botY - 6.dp.toPx(),
        sizePx = 8.4.sp.toPx(),
        color = OsdWarmIvory.copy(alpha = 0.85f),
        bold = false,
        align = Paint.Align.LEFT,
    )
    val barW = min(w * 0.30f, 102.dp.toPx())
    val barH = 2.3.dp.toPx()
    val barTop = botY - 2.dp.toPx()
    drawRoundRect(
        color = OsdWarmAmber.copy(alpha = 0.16f),
        topLeft = Offset(padX, barTop),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF8C5B18), GastricFluidGold, OsdWarmAmber),
            startX = padX,
            endX = padX + barW * (fluidPct / 100f),
        ),
        topLeft = Offset(padX, barTop),
        size = Size((barW * (fluidPct / 100f)).coerceAtLeast(3.dp.toPx()), barH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )

    // Bottom-right: Real-time physiological motility / secretion state
    val stateText = when (physics.bioStateIndex) {
        1 -> osdStrings.stateSecrete
        2 -> osdStrings.statePeristalsis
        3 -> osdStrings.stateClench
        else -> osdStrings.stateCalm
    }
    drawOsdTextShadowed(
        paint = osdPaint,
        text = stateText,
        x = w - padX,
        y = botY,
        sizePx = 9.0.sp.toPx(),
        color = if (physics.bioStateIndex == 1) OsdWarmAmber.copy(alpha = 0.90f) else OsdWarmIvory.copy(alpha = 0.88f),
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
            sin(u * 12f - timeSec * 2.5f) * 0.28f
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
        paint.color = 0xD0060102.toInt()
        native.drawText(text, x + off, y + off, paint)
        paint.color = color.toArgb()
        native.drawText(text, x, y, paint)
    }
}

// =============================================================================
// COMPOSE PREVIEWS (Multi-Station Living Gastroscopy)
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

@Preview(name = "Living Gastroscopy - 胃体 (Body)", widthDp = 390, heightDp = 285, showBackground = true, backgroundColor = 0xFF0B0D10)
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

@Preview(name = "Living Gastroscopy - 胃底粘液湖 (Fundus)", widthDp = 390, heightDp = 265, showBackground = true, backgroundColor = 0xFF0B0D10)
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

@Preview(name = "Living Gastroscopy - 胃角 (Landscape)", widthDp = 480, heightDp = 195, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewLivingStomachAngleLandscape() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = sampleLivingGastroTelemetry(),
            reverbWet = 0.58f,
            reverbTimeSec = 1.8f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.ANGLE,
            onSelectViewMode = {},
            isLandscape = true,
            modifier = Modifier.padding(8.dp),
        )
    }
}
