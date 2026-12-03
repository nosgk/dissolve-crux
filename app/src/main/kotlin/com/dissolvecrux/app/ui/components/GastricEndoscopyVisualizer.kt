package com.dissolvecrux.app.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Organic living gastroscopy palette tokens (zero cyberpunk/neon tones)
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
 * Immersive Real-Scene 3D Living Gastric Endoscopy Engine ("沉浸式生物胃内实景视图").
 *
 * Replaces flat concentric rings and dual-view splits with a unified 3D living gastric cavity
 * following the clinical gastroscopy route:
 *   贲门 (Cardia) → 胃底 (Fundus / 粘液湖) → 胃体 (Body · 上/中/下部及四壁)
 *   → 胃角 (Gastric Angle) → 胃窦 (Antrum) → 幽门 (Pylorus)
 *
 * Full audio-driven living dynamics:
 * - Gastric fluid secretes and rises rhythmically along the 3D concave stomach floor
 * - Mucosal rugae folds undulate with real-time audio amplitude & spectral frequency
 * - Natural viscoelastic smooth-muscle wall contraction & sphincter opening/closing
 * - Subtle organic handheld endoscope camera micro-tremor + touch-drag 3D look pan/tilt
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

    // Pre-allocated 18-band spectrum scratch & unified living gastric physics engine
    val scratchBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    val physics = remember { LivingGastricPhysicsEngine(initialStation = viewMode.stationIndex.toFloat(), isPreview = isPreview) }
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

    // Animation loop (read ONLY inside Canvas DrawScope to avoid Compose layout overhead)
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion, isPreview) {
        if (isPreview) return@LaunchedEffect
        if (reducedMotion) {
            while (true) {
                delay(160L)
                physics.step(0.05f)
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

    // Compile Real-Time 3D Living Stomach AGSL RuntimeShader on Android 13+ (API 33-35)
    val agslHolder = remember(isPreview) {
        if (!isPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createLivingStomachAgslHolder(AGSL_LIVING_STOMACH_3D) }.getOrNull()
        } else {
            null
        }
    }

    // Fallback 3D Procedural Texture Cache for API 26-32 & Compose Preview (lazy-cached per station)
    val activeStationIdx = if (autoTour) autoTourStationIdx else viewMode.stationIndex
    var fallbackTexture by remember(activeStationIdx, isPreview) {
        mutableStateOf(
            if (isPreview) {
                LivingStomachTextureCache.getOrCreateSync(activeStationIdx)
            } else {
                LivingStomachTextureCache.peek(activeStationIdx)
            },
        )
    }
    LaunchedEffect(activeStationIdx, agslHolder, isPreview) {
        if (agslHolder == null && fallbackTexture == null && !isPreview) {
            fallbackTexture = withContext(Dispatchers.Default) {
                LivingStomachTextureCache.getOrCreateSync(activeStationIdx)
            }
        }
    }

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

    // Reusable paths & shadowed gastroscopy OSD Paint
    val pathA = remember { Path() }
    val pathB = remember { Path() }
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

        // 3. Full-Bleed Immersive Living Gastric Cavity 3D Viewport (drag gently to look around 4 walls!)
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick

                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                // 1) Primary 3D Real-Scene Living Gastric Cavity + Rising 3D Gastric Fluid
                val usedAgsl = if (agslHolder != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    drawLivingStomachAgsl(agslHolder, physics)
                } else {
                    false
                }

                if (!usedAgsl) {
                    drawLivingStomachProceduralFallback(
                        physics = physics,
                        texture = fallbackTexture,
                        wavePath = pathA,
                        crestPath = pathB,
                    )
                }

                // 2) Audio-Driven Dynamic Rising Surface Bubbles & Shoreline Froth Micro-Ripples
                drawDynamicSurfaceBubblesAndFroth(physics = physics)

                // 3) Subtle Warm Cavity Vapor Mist + Authentic Out-of-Focus Endoscopic Lens Bokeh Droplets
                drawCavityMistAndLensBokeh(physics = physics)

                // 4) Low-Intrusion Shadowed Gastroscopy Corner OSD (Anatomical Position + Live Bio-Telemetry)
                drawLivingGastroscopyOsd(
                    physics = physics,
                    telemetry = telemetry,
                    osdStrings = osdStrings,
                    osdPaint = osdPaint,
                    wavePath = pathB,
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

private class SurfaceFluidBubble(
    var xNorm: Float = 0.5f,
    var depthFrac: Float = 0.5f, // 0 = near foreground bottom, 1 = deep rear shoreline
    var radiusFrac: Float = 0.024f,
    var driftPhase: Float = 0f,
    var state: Int = 0, // 0 = swelling translucent dome, 1 = popping ripple
    var progress: Float = 0f,
    var lifeSpeed: Float = 0.45f,
)

private class CavityMistWisp(
    var xNorm: Float = 0.5f,
    var yNorm: Float = 0.5f,
    var vx: Float = 0f,
    var vy: Float = -0.04f,
    var radiusFrac: Float = 0.16f,
    var age: Float = 0f,
    var life: Float = 4f,
    var peakAlpha: Float = 0.08f,
)

private class LensBokehDroplet(
    val homeX: Float,
    val homeY: Float,
    val radiusDp: Float,
    val phase: Float,
    val alphaScale: Float,
)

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
    private val fluidLevelSpring = OrganicViscoSpring(if (isPreview) 0.56f else 0.28f)
    private val sloshTiltSpring = OrganicViscoSpring(if (isPreview) 0.05f else 0f)
    private val tremorSpring = OrganicViscoSpring(if (isPreview) 0.32f else 0.05f)
    private val bubbleActSpring = OrganicViscoSpring(if (isPreview) 0.65f else 0.18f)
    private val phSpring = OrganicViscoSpring(if (isPreview) 1.45f else 1.88f)
    private val tempSpring = OrganicViscoSpring(if (isPreview) 38.4f else 37.7f)
    private val bpmSpring = OrganicViscoSpring(if (isPreview) 74f else 62f)

    // Rhythmic secretion reservoir: climbs organically on audio beats, gently settles when silent
    private var secretionReservoir: Float = if (isPreview) 0.58f else 0.26f
    private var prevLowBass: Float = 0f
    private var prevEnergy: Float = 0f
    private var rngState: Int = 0x6C8E9CF5

    // Read-only live physics state for GPU shader & Canvas overlays
    val stationPos: Float get() = stationSpring.value.coerceIn(0f, 5f)
    val bodyZone: Float get() = bodyZoneSpring.value.coerceIn(0f, 1f)
    val lookYaw: Float get() = lookYawSpring.value.coerceIn(-0.65f, 0.65f)
    val lookPitch: Float get() = lookPitchSpring.value.coerceIn(-0.45f, 0.45f)
    val clench: Float get() = clenchSpring.value.coerceIn(0f, 1.05f)
    val waveAmp: Float get() = waveAmpSpring.value.coerceIn(0f, 1.05f)
    val waveFreq: Float get() = waveFreqSpring.value.coerceIn(0.65f, 1.95f)
    val fluidLevel: Float get() = fluidLevelSpring.value.coerceIn(0.12f, 0.96f)
    val sloshTilt: Float get() = sloshTiltSpring.value.coerceIn(-0.18f, 0.18f)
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

    // Pre-allocated live surface bubbles, subtle cavity vapor wisps, and lens bokeh water rings
    val surfaceBubbles = Array(20) { i ->
        SurfaceFluidBubble().also { b ->
            b.xNorm = 0.18f + (i / 19f) * 0.64f + (nextUnit() - 0.5f) * 0.08f
            b.depthFrac = 0.08f + nextUnit() * 0.82f
            b.radiusFrac = 0.012f + nextUnit() * 0.028f
            b.driftPhase = nextUnit() * 6.283f
            b.state = if (isPreview && i % 5 == 0) 1 else 0
            b.progress = nextUnit() * 0.8f
            b.lifeSpeed = 0.28f + nextUnit() * 0.42f
        }
    }

    val mistWisps = Array(10) { i ->
        CavityMistWisp().also { m ->
            m.xNorm = 0.14f + (i / 9f) * 0.72f
            m.yNorm = 0.30f + nextUnit() * 0.48f
            m.vx = (nextUnit() - 0.5f) * 0.022f
            m.vy = -(0.028f + nextUnit() * 0.032f)
            m.radiusFrac = 0.12f + nextUnit() * 0.11f
            m.life = 3.6f + nextUnit() * 2.8f
            m.age = nextUnit() * m.life
            m.peakAlpha = 0.055f + nextUnit() * 0.055f
        }
    }

    // Authentic subtle out-of-focus circular lens moisture bokeh rings (inspired by real scope frames)
    val bokehDroplets = arrayOf(
        LensBokehDroplet(homeX = 0.83f, homeY = 0.28f, radiusDp = 11.5f, phase = 0.4f, alphaScale = 0.85f),
        LensBokehDroplet(homeX = 0.89f, homeY = 0.36f, radiusDp = 7.2f, phase = 1.9f, alphaScale = 0.70f),
        LensBokehDroplet(homeX = 0.76f, homeY = 0.21f, radiusDp = 6.0f, phase = 3.1f, alphaScale = 0.55f),
        LensBokehDroplet(homeX = 0.13f, homeY = 0.68f, radiusDp = 8.4f, phase = 4.6f, alphaScale = 0.62f),
        LensBokehDroplet(homeX = 0.93f, homeY = 0.22f, radiusDp = 5.4f, phase = 5.3f, alphaScale = 0.58f),
    )

    private fun nextUnit(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0x00FFFFFF).toFloat() / 16777216f
    }

    /**
     * Approximate screen-space Y coordinate (0=top, 1=bottom) of the 3D fluid foreground horizon,
     * synchronized with the 3D raymarcher's stationBias and rising fluidLevel.
     */
    fun approxFluidHorizonYNorm(): Float {
        val s = stationPos
        val fundusWeight = (1f - abs(s - 1f)).coerceIn(0f, 1f)
        val cardiaWeight = (1f - abs(s - 0f)).coerceIn(0f, 1f)
        val pylorusWeight = (1f - abs(s - 5f)).coerceIn(0f, 1f)
        val base = 0.76f - fluidLevel * 0.24f - fundusWeight * 0.13f + cardiaWeight * 0.14f + pylorusWeight * 0.08f
        return (base - lookPitch * 0.22f).coerceIn(0.42f, 0.94f)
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
            (0.14f + pacemaker * 0.12f + b.lowBass * 0.68f + lowDelta * 0.55f + wet * 0.12f).coerceIn(0.12f, 1.0f)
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

        // 4. Gastric Fluid Secretion & Rising Level driven by Audio Rhythm!
        // Rhythmic impulses actively secrete fluid upward; gentle outflow brings it back slowly during quiet intervals
        if (active) {
            val beatSecretion = (b.overallEnergy * 0.14f + energyDelta * 0.72f + b.highBubble * 0.12f + wet * 0.06f) * dt
            val equilibrium = (0.38f + b.overallEnergy * 0.44f + wet * 0.14f).coerceIn(0.32f, 0.92f)
            secretionReservoir += beatSecretion
            secretionReservoir += (equilibrium - secretionReservoir) * (dt * 0.42f)
        } else {
            val restingLevel = 0.24f + 0.04f * pacemaker
            secretionReservoir += (restingLevel - secretionReservoir) * (dt * 0.25f)
        }
        secretionReservoir = secretionReservoir.coerceIn(0.16f, 0.94f)
        val fluidRhythmPulse = if (active) (lowDelta * 0.10f + sin(timeSec * 1.4f) * 0.025f) else 0f
        fluidLevelSpring.step(
            (secretionReservoir + fluidRhythmPulse).coerceIn(0.14f, 0.96f),
            dt,
            stiffnessIn = 8.5f,
            stiffnessOut = 3.2f,
            dampingRatio = 0.92f,
        )

        val tiltTarget = if (active) {
            (b.stereoTilt * 0.12f + sin(timeSec * 0.85f) * (0.025f + b.lowBass * 0.04f))
        } else {
            sin(timeSec * 0.55f) * 0.018f
        }
        sloshTiltSpring.step(tiltTarget, dt, stiffnessIn = 10f, stiffnessOut = 8f, dampingRatio = 0.72f)

        // 5. Bubble & Froth Activity
        val bubTarget = if (active) {
            (0.20f + b.highBubble * 0.65f + b.midPeristalsis * 0.30f).coerceIn(0.15f, 1f)
        } else {
            0.16f + 0.05f * pacemaker
        }
        bubbleActSpring.step(bubTarget, dt, stiffnessIn = 16f, stiffnessOut = 5f, dampingRatio = 0.88f)

        // 6. Subtle Organic Handheld Endoscope Camera Micro-Tremor ("镜头轻微抖动")
        val tremorTarget = if (active) {
            (0.12f + b.lowBass * 0.48f + lowDelta * 1.45f).coerceIn(0.08f, 1f)
        } else {
            0.08f
        }
        tremorSpring.step(tremorTarget, dt, stiffnessIn = 46f, stiffnessOut = 12f, dampingRatio = 0.78f)
        if (reducedMotion) {
            camShakeX = 0f
            camShakeY = 0f
            camRollRad = 0f
        } else {
            val driftAmt = 0.012f + tremor * 0.022f
            camShakeX = (sin(timeSec * 2.3f) * 0.55f + sin(timeSec * 6.7f + 1.2f) * 0.25f + sin(timeSec * 14.5f) * 0.20f * tremor) * driftAmt
            camShakeY = (cos(timeSec * 1.9f + 0.5f) * 0.55f + cos(timeSec * 5.9f) * 0.25f + cos(timeSec * 12.8f) * 0.20f * tremor) * driftAmt
            camRollRad = (sin(timeSec * 0.85f) * 0.014f + sin(timeSec * 3.6f) * 0.010f * tremor).coerceIn(-0.032f, 0.032f)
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

        // 8. Advance Dynamic Surface Bubbles on the Rising Gastric Fluid
        val bubSpeedMul = 0.55f + bubbleActivity * 1.85f
        for (bub in surfaceBubbles) {
            bub.driftPhase += dt * (1.2f + bubbleActivity * 1.4f)
            bub.progress += bub.lifeSpeed * bubSpeedMul * dt
            if (bub.state == 0 && bub.progress >= 1f) {
                bub.state = 1
                bub.progress = 0f
            } else if (bub.state == 1 && bub.progress >= 1f) {
                bub.state = 0
                bub.progress = 0f
                bub.xNorm = 0.16f + nextUnit() * 0.68f
                bub.depthFrac = 0.06f + nextUnit() * 0.84f
                bub.radiusFrac = (0.010f + nextUnit() * 0.026f) * (0.85f + bubbleActivity * 0.35f)
                bub.lifeSpeed = 0.30f + nextUnit() * 0.48f
            }
        }

        // 9. Advance Subtle Warm Cavity Mist Wisps
        val mistMul = 0.55f + fluidLevel * 0.85f
        for (m in mistWisps) {
            m.age += dt * mistMul
            m.xNorm += (m.vx + sin(timeSec * 0.7f + m.yNorm * 5f) * 0.014f) * dt
            m.yNorm += m.vy * mistMul * dt
            if (m.age >= m.life || m.yNorm < -0.10f) {
                m.xNorm = 0.14f + nextUnit() * 0.72f
                m.yNorm = approxFluidHorizonYNorm() + 0.02f
                m.vx = (nextUnit() - 0.5f) * 0.024f
                m.vy = -(0.026f + nextUnit() * 0.036f)
                m.radiusFrac = 0.11f + nextUnit() * 0.10f
                m.life = 3.2f + nextUnit() * 2.8f
                m.age = 0f
                m.peakAlpha = (0.045f + nextUnit() * 0.055f) * (0.65f + fluidLevel * 0.55f)
            }
        }
    }
}

// =============================================================================
// OVERLAY RENDERERS: 2.5D SURFACE BUBBLES, CAVITY MIST, LENS BOKEH & CORNER OSD
// =============================================================================

private fun DrawScope.drawDynamicSurfaceBubblesAndFroth(physics: LivingGastricPhysicsEngine) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)
    val horizonY = physics.approxFluidHorizonYNorm() * h
    if (horizonY >= h * 0.93f) return

    val poolSpanY = (h - horizonY).coerceAtLeast(10f)
    val fundusBoost = (1f - abs(physics.stationPos - 1f)).coerceIn(0f, 1f)
    val visibleCount = (8 + (physics.bubbleActivity * 10f).roundToInt() + (fundusBoost * 4f).roundToInt())
        .coerceIn(6, physics.surfaceBubbles.size)

    for (i in 0 until visibleCount) {
        val bub = physics.surfaceBubbles[i]
        // Perspective foreshortening inside the 3D fluid trough (narrower near rear horizon, wider in foreground)
        val depth = bub.depthFrac.coerceIn(0.05f, 0.95f) // 0=near bottom, 1=far horizon
        val perspScale = 1.0f - depth * 0.62f
        val halfSpan = w * (0.44f - depth * 0.24f + fundusBoost * 0.12f)
        val bx = w * 0.5f + (bub.xNorm - 0.5f) * 2f * halfSpan + sin(bub.driftPhase) * 2.dp.toPx() * perspScale
        val sloshOff = ((bx / w) - 0.5f) * h * physics.sloshTilt * 0.55f
        val by = (horizonY + (1f - depth) * poolSpanY * 0.92f + sloshOff).coerceIn(horizonY + 2f, h - 2f)

        val baseR = (bub.radiusFrac * minDim * perspScale).coerceIn(1.6.dp.toPx(), 10.5.dp.toPx())
        val squash = (0.42f + (1f - depth) * 0.34f).coerceIn(0.38f, 0.78f)

        if (bub.state == 0) {
            val grow = sin(bub.progress.coerceIn(0f, 1f) * PI.toFloat() * 0.5f).coerceIn(0.25f, 1f)
            val r = baseR * (0.65f + 0.45f * grow)
            val alphaScale = (0.55f + 0.45f * grow) * (0.55f + 0.45f * perspScale)

            // Translucent glassy amber dome belly
            drawOval(
                brush = Brush.radialGradient(
                    0.00f to Color(0x28FFF6CC).copy(alpha = 0.26f * alphaScale),
                    0.58f to Color(0x4054350C).copy(alpha = 0.34f * alphaScale),
                    0.90f to Color(0x88E5C36A).copy(alpha = 0.52f * alphaScale),
                    1.00f to Color(0xBBFFF1BC).copy(alpha = 0.62f * alphaScale),
                    center = Offset(bx - r * 0.24f, by - r * squash * 0.26f),
                    radius = r.coerceAtLeast(1f),
                ),
                topLeft = Offset(bx - r, by - r * squash),
                size = Size(r * 2f, r * 2f * squash),
            )
            // Crisp twin-LED specular pinpoint reflection on wet bubble crown (matches Photo 2 c5426da1!)
            drawOval(
                color = Color(0xE8FFFDF2).copy(alpha = 0.82f * alphaScale),
                topLeft = Offset(bx - r * 0.44f, by - r * squash * 0.54f),
                size = Size((r * 0.36f).coerceAtLeast(1.2f), (r * squash * 0.26f).coerceAtLeast(1f)),
            )
        } else {
            // Bursting viscous bubble ring ripple
            val p = bub.progress.coerceIn(0f, 1f)
            val fade = (1f - p).pow(1.4f) * (0.55f + 0.45f * perspScale)
            val rr = baseR * (1.1f + p * 1.45f)
            drawOval(
                color = Color(0xFFFFEAAC).copy(alpha = 0.54f * fade),
                topLeft = Offset(bx - rr, by - rr * squash * 0.65f),
                size = Size(rr * 2f, rr * 2f * squash * 0.65f),
                style = Stroke(width = (1.1.dp.toPx() * fade).coerceAtLeast(0.45f)),
            )
        }
    }
}

private fun DrawScope.drawCavityMistAndLensBokeh(physics: LivingGastricPhysicsEngine) {
    val w = size.width
    val h = size.height
    val minDim = min(w, h)

    // 1. Subtle warm humid vapor wisps rising gently off the warm digestive fluid
    for (m in physics.mistWisps) {
        val frac = (m.age / m.life).coerceIn(0f, 1f)
        val env = sin(frac * PI.toFloat()).pow(0.9f)
        val alpha = (m.peakAlpha * env).coerceIn(0f, 0.11f)
        if (alpha <= 0.004f) continue
        val sx = m.xNorm * w
        val sy = m.yNorm * h
        val rx = m.radiusFrac * minDim * 1.35f
        val ry = m.radiusFrac * minDim * 0.85f
        drawOval(
            brush = Brush.radialGradient(
                0.00f to Color(0xFFF5DFD0).copy(alpha = alpha),
                0.55f to Color(0xFFE7C5B4).copy(alpha = alpha * 0.42f),
                1.00f to Color.Transparent,
                center = Offset(sx, sy),
                radius = rx.coerceAtLeast(1f),
            ),
            topLeft = Offset(sx - rx, sy - ry),
            size = Size(rx * 2f, ry * 2f),
        )
    }

    // 2. Authentic soft out-of-focus circular lens moisture bokeh rings near edges (matching real gastroscope video frames!)
    val bokehBoost = (0.45f + physics.fluidLevel * 0.55f)
    val jitterPxX = physics.camShakeX * w * 0.45f
    val jitterPxY = physics.camShakeY * h * 0.45f
    for (d in physics.bokehDroplets) {
        val bx = d.homeX * w + jitterPxX + sin(physics.timeSec * 0.55f + d.phase) * 2.dp.toPx()
        val by = d.homeY * h + jitterPxY + cos(physics.timeSec * 0.48f + d.phase) * 2.dp.toPx()
        val r = d.radiusDp.dp.toPx()
        val a = (0.14f * d.alphaScale * bokehBoost).coerceIn(0.04f, 0.22f)

        // Soft defocused circular bokeh disk with faint bright optical diffraction rim
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color(0xFFFFF4EE).copy(alpha = a * 0.38f),
                0.68f to Color(0xFFFFEDE2).copy(alpha = a * 0.52f),
                0.86f to Color(0xFFFFFFFF).copy(alpha = a * 0.95f),
                1.00f to Color.Transparent,
                center = Offset(bx, by),
                radius = r,
            ),
            radius = r,
            center = Offset(bx, by),
        )
    }
}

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
// ENGINE A: REAL-TIME 60FPS 3D LIVING GASTRIC CAVITY AGSL SHADER (API 33-35)
// =============================================================================

private class LivingStomachAgslHolder(
    val shader: RuntimeShader,
    val paint: Paint,
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLivingStomachAgslHolder(source: String): LivingStomachAgslHolder {
    val shader = RuntimeShader(source)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    return LivingStomachAgslHolder(shader, paint)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawLivingStomachAgsl(
    holder: LivingStomachAgslHolder,
    physics: LivingGastricPhysicsEngine,
): Boolean {
    return runCatching {
        holder.shader.setFloatUniform("uRes", size.width, size.height)
        holder.shader.setFloatUniform(
            "uTimeAudio",
            physics.timeSec,
            physics.clench,
            physics.waveAmp,
            physics.waveFreq,
        )
        holder.shader.setFloatUniform(
            "uFluidCam",
            physics.fluidLevel,
            physics.sloshTilt,
            physics.stationPos,
            physics.bodyZone,
        )
        holder.shader.setFloatUniform(
            "uLookShake",
            physics.lookYaw,
            physics.lookPitch,
            physics.camShakeX,
            physics.camShakeY,
        )
        holder.shader.setFloatUniform(
            "uRollWet",
            physics.camRollRad,
            physics.latestReverbWet,
        )
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, holder.paint)
        }
        true
    }.getOrDefault(false)
}

private const val AGSL_LIVING_STOMACH_3D = """
uniform float2 uRes;
uniform float4 uTimeAudio; // x=time, y=clench, z=waveAmp, w=waveFreq
uniform float4 uFluidCam;  // x=fluidLevel, y=sloshTilt, z=station(0..5), w=bodyZone(0..1)
uniform float4 uLookShake; // x=lookYaw, y=lookPitch, z=shakeX, w=shakeY
uniform float2 uRollWet;   // x=camRollRad, y=reverbWet

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise2(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm2(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise2(p);
        p = p * 2.02 + float2(13.7, 27.3);
        a *= 0.5;
    }
    return v;
}

float vnoise3(float3 p) {
    float iz = floor(p.z);
    float fz = p.z - iz;
    fz = fz * fz * (3.0 - 2.0 * fz);
    float a = vnoise2(p.xy + float2(iz * 19.19, iz * 37.41));
    float b = vnoise2(p.xy + float2((iz + 1.0) * 19.19, (iz + 1.0) * 37.41));
    return mix(a, b, fz);
}

float fbm3(float3 p) {
    float v = 0.0;
    float a = 0.52;
    for (int i = 0; i < 3; i++) {
        v += a * vnoise3(p);
        p = p * 2.01 + float3(11.3, 23.7, 7.1);
        a *= 0.48;
    }
    return v;
}

// Connected Worley F2-F1 cellular edge distance for authentic Y-branching submucosal capillary trees
float worleyEdge2D(float2 p) {
    float2 i = floor(p);
    float2 f = p - i;
    float f1 = 8.0;
    float f2 = 8.0;
    for (int oy = -1; oy <= 1; oy++) {
        for (int ox = -1; ox <= 1; ox++) {
            float2 c = i + float2(float(ox), float(oy));
            float2 r = float2(float(ox), float(oy)) + float2(
                0.15 + 0.70 * hash21(c),
                0.15 + 0.70 * hash21(c + float2(17.1, 31.7))
            );
            float2 d = r - f;
            float d2 = dot(d, d);
            if (d2 < f1) {
                f2 = f1;
                f1 = d2;
            } else if (d2 < f2) {
                f2 = d2;
            }
        }
    }
    return sqrt(max(f2, 0.0001)) - sqrt(max(f1, 0.0001));
}

// Seamless 3D two-scale dendritic submucosal capillary tree (projected without polar seams)
float vascularTree3D(float3 p) {
    float3 warp = float3(
        vnoise3(p * 1.8 + float3(2.1, 5.3, 0.0)) - 0.5,
        vnoise3(p * 1.8 + float3(8.7, 1.9, 3.4)) - 0.5,
        vnoise3(p * 1.8 + float3(4.2, 7.6, 9.1)) - 0.5
    ) * 0.72;
    float3 q = p + warp;
    float2 projA = q.xy + float2(q.z * 0.76, -q.z * 0.62);
    float2 projB = q.xz * 1.12 + float2(-q.y * 0.64, q.y * 0.78);
    float e1 = min(worleyEdge2D(projA * 1.85), worleyEdge2D(projB * 1.85));
    float primary = exp(-(e1 * e1) * 195.0) * 0.86;
    float e2 = worleyEdge2D(projA * 4.35 + float2(5.1, 2.7));
    float fine = exp(-(e2 * e2) * 520.0) * 0.65;
    float bed = smoothstep(0.20, 0.75, vnoise3(p * 1.2 + float3(1.7, 6.4, 0.0)));
    return clamp((primary + fine * (0.45 + 0.55 * primary)) * (0.35 + 0.65 * bed), 0.0, 1.0);
}

// Plump convex living flesh ridge with narrow, deep, C-infinity tucked crevice (0=crevice .. 1=plump crest)
float plumpFoldWave(float phase, float sharpness) {
    float s = sin(phase);
    float v = sqrt(s * s + sharpness);
    float lo = sqrt(sharpness);
    float hi = sqrt(1.0 + sharpness);
    return clamp((v - lo) / (hi - lo), 0.0, 1.0);
}

// 3D bulbous irregular mucosal cushions
float bulbousLobes3D(float3 p) {
    float2 w = float2(
        vnoise3(p * 0.9 + float3(1.1, 3.7, 0.0)) - 0.5,
        vnoise3(p * 0.9 + float3(5.3, 2.2, 4.1)) - 0.5
    ) * 0.65;
    float n = vnoise3(float3((p.x + w.x) * 1.85, (p.y + w.y) * 1.85, p.z * 1.65)) * 2.0 - 1.0;
    float s = sqrt(n * n + 0.032);
    return clamp((s - 0.178) / 0.84, 0.0, 1.0);
}

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float wStation(float s, float idx) {
    float t = clamp(1.0 - abs(s - idx), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

float2 spineOffset(float z, float s, float bodyZone) {
    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float zOff = (bodyZone - 0.5) * 1.15;
    float2 c0 = float2(0.36 * z, -0.06 * z);
    float2 c1 = float2(0.22 * z + 0.08 * sin(z * 0.7), 0.05 * z - 0.06 * z * z);
    float2 c2 = float2(-0.20 * z + 0.08 * z * z + 0.12 * sin(z * 0.65 + zOff), -0.04 * z * z - 0.04 * z + 0.07 * (bodyZone - 0.5) * z);
    float2 c3 = float2(-0.38 * z - 0.06 * z * z, -0.04 * z);
    float2 c4 = float2(-0.16 * z + 0.06 * sin(z * 0.8), -0.13 * z - 0.03 * z * z);
    float2 c5 = float2(-0.12 * z, -0.16 * z);
    return w0 * c0 + w1 * c1 + w2 * c2 + w3 * c3 + w4 * c4 + w5 * c5;
}

// Returns float2(sdf > 0 inside open cavity, foldCrest 0 in crevice .. 1 on bulbous ridge crown)
float2 mapStomach(float3 p, float highDetail) {
    float time = uTimeAudio.x;
    float clench = uTimeAudio.y;
    float waveAmp = uTimeAudio.z;
    float waveFreq = uTimeAudio.w;
    float s = uFluidCam.z;
    float bodyZone = uFluidCam.w;

    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float2 spXY = spineOffset(p.z, s, bodyZone);
    float2 lxy = p.xy - spXY;

    float sx = 1.0 - 0.14 * w1 - 0.10 * w2 + 0.04 * w4;
    float sy = 1.0 + 0.06 * w1 + 0.08 * w2 + 0.04 * w4;
    float2 exy = float2(lxy.x * sx, lxy.y * sy);
    float r = max(length(exy), 0.002);
    float ang = atan(exy.y, exy.x);
    float cA = exy.x / r;
    float sA = exy.y / r;

    float rad0 = mix(1.12, 0.34, smoothstep(0.15, 2.35, p.z)) * (1.0 - 0.14 * clench);
    float domeArg = max((p.z - 0.35) / 2.85, 0.0001);
    float rad1 = 1.42 * sqrt(clamp(1.0 - pow(domeArg, 2.1), 0.10, 1.0));
    float zoneScale = mix(1.08, 0.94, bodyZone);
    float rad2 = (1.30 * zoneScale - 0.07 * p.z) * (1.0 - 0.14 * clench);
    float rad3 = (1.24 - 0.09 * p.z) * (1.0 - 0.12 * clench);
    float rad4 = mix(1.18, 0.38, smoothstep(0.08, 3.60, p.z)) * (1.0 - 0.14 * clench);
    float pyloricCycle = 0.5 + 0.5 * sin(time * 1.05);
    float pyloricOpen = clamp(0.24 + 0.18 * pyloricCycle - 0.12 * clench, 0.18, 0.44);
    float rad5 = mix(1.12, pyloricOpen, smoothstep(0.12, 2.35, p.z));

    float baseRad = w0 * rad0 + w1 * rad1 + w2 * rad2 + w3 * rad3 + w4 * rad4 + w5 * rad5;

    float periSpeed = time * (1.15 + 0.65 * waveFreq);
    float orificeGuard = smoothstep(0.22, 0.70, r);
    float foldInward = 0.0;
    float crestAccum = 0.0;
    float crestWeight = 0.0;

    // 0) CARDIA: Swollen lobular cushions framing off-center right moist cardiac orifice
    if (w0 > 0.001) {
        float lobes = bulbousLobes3D(p * float3(1.25, 1.25, 1.15) + float3(0.7, 0.4, 0.0));
        float warpAng = (vnoise3(p * 1.3) - 0.5) * 1.05;
        float ringFold = plumpFoldWave(p.z * 2.1 + warpAng * 0.7 - time * 0.45, 0.028);
        float radFold = plumpFoldWave(ang * 3.0 + warpAng + p.z * 0.45, 0.032);
        float combined = mix(lobes, radFold * 0.60 + ringFold * 0.40, 0.52);
        float openFade = smoothstep(0.18, 0.62, r);
        float disp = combined * (0.19 + 0.05 * waveAmp) * openFade + ringFold * 0.055 * openFade;
        foldInward += w0 * disp;
        crestAccum += w0 * (combined * openFade);
        crestWeight += w0;
    }

    // 1) FUNDUS: Luminous vascularized upper cushions curving into deep concave Mucus Lake basin
    if (w1 > 0.001) {
        float leftWallMask = smoothstep(0.40, -0.50, cA * 0.72 - sA * 0.35);
        float cushions = bulbousLobes3D(p * float3(1.15, 1.15, 1.05) + float3(1.8, -0.6, 0.0));
        float archCrease = plumpFoldWave(ang * 2.0 + p.z * 0.95 + cushions * 0.65, 0.035);
        float combined = mix(cushions, archCrease, 0.45);
        float basinDip = smoothstep(-0.02, -0.80, sA) * 0.24;
        float disp = combined * (0.11 + 0.09 * leftWallMask) * orificeGuard - basinDip;
        foldInward += w1 * disp;
        crestAccum += w1 * (0.28 + 0.72 * combined);
        crestWeight += w1;
    }

    // 2) GASTRIC BODY: Thick, deep, sweeping longitudinal parallel cerebriform rugae cords!
    if (w2 > 0.001) {
        float greaterMask = smoothstep(0.62, -0.42, sA * 0.65 + cA * 0.55);
        float zoneRich = mix(0.86, 1.18, 1.0 - abs(bodyZone - 0.48));
        float noiseWarp = (vnoise3(float3(p.x * 1.15 + 1.4, p.y * 1.15 + 2.8, p.z * 0.95 - time * 0.14)) - 0.5) * 1.35;
        float meander = sin(p.z * (1.25 + 0.35 * waveFreq) - periSpeed * 0.65) * (0.35 + 0.28 * waveAmp);
        float primaryCords = plumpFoldWave(ang * 3.0 + noiseWarp + meander + p.z * 0.48, 0.022);
        float secondaryCords = plumpFoldWave(ang * 6.0 - noiseWarp * 0.80 + p.z * 0.88 - meander * 0.65, 0.032);
        float transWave = plumpFoldWave(p.z * (1.65 + 0.35 * waveFreq) - periSpeed * 0.72 + noiseWarp * 0.35, 0.045);

        float rugaeShape = primaryCords * 0.70 + secondaryCords * 0.20 + transWave * 0.10;
        float cordThick = (0.14 + 0.16 * greaterMask) * zoneRich * (0.88 + 0.25 * waveAmp);
        float disp = (primaryCords * cordThick + secondaryCords * 0.052 * greaterMask + transWave * (0.052 + 0.052 * waveAmp)) * orificeGuard;
        foldInward += w2 * disp;
        crestAccum += w2 * mix(0.68, rugaeShape, 0.42 + 0.58 * greaterMask);
        crestWeight += w2;
    }

    // 3) GASTRIC ANGLE: Deep corrugated upper cavity on left behind smooth luminous incisura arch on right
    if (w3 > 0.001) {
        float warp = (vnoise3(p * float3(1.3, 1.3, 1.1)) - 0.5) * 0.85;
        float leftFolds = plumpFoldWave(ang * 3.0 + p.z * 0.85 + warp, 0.026);
        float ringSqueeze = plumpFoldWave(p.z * 1.8 - periSpeed * 0.7, 0.05);
        foldInward += w3 * (leftFolds * 0.12 * orificeGuard + ringSqueeze * (0.055 + 0.05 * waveAmp));
        crestAccum += w3 * (0.35 + 0.65 * leftFolds);
        crestWeight += w3;
    }

    // 4) GASTRIC ANTRUM: Thick overlapping annular muscular peristaltic contraction rings!
    if (w4 > 0.001) {
        float orgTilt = 0.28 * sin(ang * 2.0 + 0.6) + 0.16 * cos(ang * 3.0 - 0.5)
                      + (vnoise3(p * float3(1.2, 1.2, 0.9)) - 0.5) * 0.55;
        float ringPhase = p.z * (2.65 + 0.45 * waveFreq) - periSpeed * 0.72 + orgTilt;
        float ringBulge = plumpFoldWave(ringPhase, 0.018);
        float longiFull = plumpFoldWave(ang * 3.0 + orgTilt * 0.5, 0.05);
        foldInward += w4 * (ringBulge * (0.20 + 0.080 * waveAmp + 0.052 * clench) + longiFull * 0.045 * orificeGuard);
        crestAccum += w4 * ringBulge;
        crestWeight += w4;
    }

    // 5) PYLORUS: Swollen fleshy sphincter cushions curling smoothly into rhythmic muscular valve
    if (w5 > 0.001) {
        float nearValve = smoothstep(0.25, 2.05, p.z);
        float warp = (vnoise3(p * float3(1.35, 1.35, 1.2) + float3(3.2, 1.1, 0.0)) - 0.5) * 0.90;
        float twist = sin(p.z * 1.2 + time * 0.38) * 0.28;
        float lobesA = plumpFoldWave(ang * 2.0 + twist + warp * 0.85, 0.022);
        float lobesB = plumpFoldWave(ang * 4.0 - twist * 0.6 + p.z * 0.65, 0.030);
        float antralRing = plumpFoldWave(p.z * 2.4 - periSpeed * 0.65 + warp * 0.4, 0.024);
        float combined = lobesA * 0.58 + lobesB * 0.20 + antralRing * 0.22;
        float valveGuard = smoothstep(0.26, 0.78, r);
        float disp = (lobesA * 0.19 + lobesB * 0.05) * valveGuard * (0.50 + 0.55 * nearValve)
                   + antralRing * (0.12 + 0.045 * waveAmp) * (0.45 + 0.55 * (1.0 - nearValve));
        foldInward += w5 * disp;
        crestAccum += w5 * (combined * valveGuard);
        crestWeight += w5;
    }

    float macroOrg = (vnoise3(float3(p.x * 1.4 + 1.3, p.y * 1.4 + 2.7, p.z * 1.3 - time * 0.08)) - 0.5) * 0.075;
    float fineDetail = 0.0;
    if (highDetail > 0.5) {
        float midDimple = (vnoise3(p * 5.2 + float3(7.1, 1.9, 0.0)) - 0.5) * 0.022;
        float cobble = (vnoise3(p * 14.0 + float3(2.3, 5.7, 0.0)) - 0.5) * 0.014;
        fineDetail = midDimple + cobble;
    }

    float dTube = (baseRad - foldInward - macroOrg - fineDetail) - r;
    float crest = (crestWeight > 0.001) ? (crestAccum / crestWeight) : 0.7;

    // Prominent sweeping bulbous incisura angularis crescent arch in GASTRIC ANGLE (w3)
    if (w3 > 0.01) {
        float archSway = sin(time * 1.0) * (0.032 + 0.045 * waveAmp);
        float archCrease = plumpFoldWave(p.y * 2.2 + p.z * 1.5 + 0.5, 0.035);
        float archOrg = (vnoise3(p * 1.9 + float3(3.1, 1.4, 0.0)) - 0.5) * 0.065;
        float ax = p.x - (0.76 - 0.13 * clench + archSway - 0.18 * p.y * p.y);
        float az = p.z - (1.20 + 0.16 * p.y);
        float archDist = sqrt(ax * ax + az * az * 1.35) - (0.56 + 0.05 * clench) + archOrg - archCrease * 0.045 + fineDetail * 0.85;
        float onArch = smoothstep(0.18, -0.08, archDist - dTube);
        crest = mix(crest, 0.72 + 0.25 * archCrease, onArch * w3);
        float dWithArch = smin(dTube, archDist, 0.26);
        dTube = mix(dTube, dWithArch, w3);
    }

    float farCap = 4.5 - p.z;
    farCap = mix(farCap, 3.15 - p.z, w0);
    farCap = mix(farCap, 3.05 - p.z, w1);
    farCap = mix(farCap, 3.20 - p.z, w5);
    return float2(smin(dTube, farCap, 0.34), clamp(crest, 0.0, 1.0));
}

float fluidBaseY(float x, float z) {
    float time = uTimeAudio.x;
    float waveAmp = uTimeAudio.z;
    float waveFreq = uTimeAudio.w;
    float fluidLevel = uFluidCam.x;
    float sloshTilt = uFluidCam.y;
    float s = uFluidCam.z;

    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float stationBias = -0.34 * w0 + 0.40 * w1 + 0.06 * w2 - 0.02 * w3 + 0.04 * w4 - 0.14 * w5;
    float baseH = -0.96 + fluidLevel * 0.58 + stationBias;
    float waveA = 0.016 + 0.028 * waveAmp;
    float t = time * (1.25 + 0.58 * waveFreq);
    float ripples = sin(x * 3.1 + z * 1.9 + t) * waveA + cos(x * 4.9 - z * 3.3 - t * 1.15) * waveA * 0.42;
    float swell = (vnoise2(float2(x * 2.2 + time * 0.12, z * 2.2 - time * 0.15)) - 0.5) * 0.032;
    return baseH + x * sloshTilt + ripples + swell;
}

// Physical 3D bulging hemispherical fluid bubbles: float4(domeH, gradX, gradZ, rimMask)
float4 fluidBubbleDomes(float2 xz, float scale, float time) {
    float2 g = xz * scale;
    float2 cell = floor(g);
    float2 f = g - cell;
    float bestH = 0.0;
    float2 bestD = float2(0.0);
    float bestRim = 0.0;
    for (int oz = -1; oz <= 1; oz++) {
        for (int ox = -1; ox <= 1; ox++) {
            float2 c = cell + float2(float(ox), float(oz));
            float h1 = hash21(c);
            float h2 = hash21(c + float2(19.3, 43.1));
            float h3 = hash21(c + float2(57.7, 13.9));
            if (h3 > 0.34) {
                float2 j = float2(float(ox), float(oz)) + float2(0.16 + 0.68 * h1, 0.16 + 0.68 * h2)
                         + float2(sin(time * 0.85 + h2 * 6.28), cos(time * 0.75 + h1 * 6.28)) * 0.07;
                float2 d = f - j;
                float rad = 0.16 + 0.32 * pow(max(h3, 0.0001), 1.35);
                float d2 = dot(d, d);
                float r2 = rad * rad;
                if (d2 < r2) {
                    float u2 = d2 / r2;
                    float dome = sqrt(max(0.0, 1.0 - u2));
                    if (dome > bestH) {
                        bestH = dome;
                        bestD = d / (max(0.22, dome) * rad);
                        bestRim = smoothstep(0.62, 0.96, sqrt(max(u2, 0.0001)));
                    }
                }
            }
        }
    }
    return float4(bestH, bestD.x, bestD.y, bestRim);
}

float3 shadeMucosa(float3 hPos, float3 rd, float dist) {
    float time = uTimeAudio.x;
    float s = uFluidCam.z;
    float bodyZone = uFluidCam.w;
    float fluidLevel = uFluidCam.x;
    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float e = 0.014;
    float2 m0 = mapStomach(hPos, 1.0);
    float h0 = m0.x;
    float crest = m0.y;
    float3 n = normalize(float3(
        mapStomach(hPos + float3(e, 0.0, 0.0), 1.0).x - h0,
        mapStomach(hPos + float3(0.0, e, 0.0), 1.0).x - h0,
        mapStomach(hPos + float3(0.0, 0.0, e), 1.0).x - h0
    ) + float3(1e-5));

    // 3-tap multi-scale Cavity Ambient Occlusion for crisp deep inter-fold shadow valleys
    float ao1 = clamp(mapStomach(hPos + n * 0.045, 0.0).x / 0.045, 0.0, 1.0);
    float ao2 = clamp(mapStomach(hPos + n * 0.13, 0.0).x / 0.13, 0.0, 1.0);
    float ao3 = clamp(mapStomach(hPos + n * 0.28, 0.0).x / 0.28, 0.0, 1.0);
    float geoAo = clamp(ao1 * 0.42 + ao2 * 0.36 + ao3 * 0.22, 0.12, 1.0);
    float creviceShadow = clamp(geoAo * (0.28 + 0.78 * smoothstep(0.02, 0.62, crest)), 0.14, 1.0);

    // Offset Dual Fiber-Optic Endoscope LEDs casting directional 3D fold modeling & soft self-shadows
    float3 l1 = normalize(float3(-0.26, 0.20, -0.06) - hPos);
    float3 l2 = normalize(float3(0.24, -0.14, -0.06) - hPos);

    float softShadow = 1.0;
    float stT = 0.04;
    for (int si = 0; si < 4; si++) {
        float sd = mapStomach(hPos + l1 * stT, 0.0).x;
        softShadow = min(softShadow, clamp(0.32 + 4.8 * sd / stT, 0.32, 1.0));
        stT += 0.075;
    }

    float mottle = fbm3(hPos * float3(2.6, 2.6, 2.4) + float3(1.9, 6.1, 0.0));
    float microGrain = vnoise3(hPos * 15.0 + float3(2.3, 5.7, 0.0));

    float crownMix = smoothstep(0.08, 0.78, crest) * (0.45 + 0.55 * geoAo);
    float3 baseCol = mix(float3(0.34, 0.11, 0.12), float3(0.90, 0.50, 0.45), crownMix);
    baseCol *= float3(0.90 + 0.18 * mottle, 0.86 + 0.22 * mottle, 0.86 + 0.20 * (1.0 - mottle));

    float paleShift = 0.075 * (w0 + w1 + w3 + w4);
    baseCol += float3(paleShift * 0.42, paleShift * 0.58, paleShift * 0.50);

    float bodyCap = mix(0.65, 0.26, bodyZone);
    float capStrength = clamp(0.95 * w0 + 0.96 * w1 + bodyCap * w2 + 0.26 * w3 + 0.22 * w4 + 0.34 * w5, 0.0, 1.0);
    if (capStrength > 0.05) {
        float vein = vascularTree3D(hPos * float3(1.45, 1.45, 1.35)) * capStrength * smoothstep(3.2, 0.30, dist);
        baseCol = mix(baseCol, float3(0.54, 0.085, 0.095), vein * 0.78);
    }
    baseCol *= (0.92 + 0.16 * microGrain);

    // Subtle pooled glossy saliva & micro-froth nestled in deep mucosal crevices
    float inCrevice = 1.0 - smoothstep(0.0, 0.26, crest);
    float salivaPool = inCrevice * smoothstep(0.42, 0.78, vnoise3(hPos * 4.5));
    float frothCrev = salivaPool * smoothstep(0.45, 0.82, vnoise3(hPos * 24.0)) * (0.35 + 0.45 * fluidLevel);

    float atten = clamp(1.62 / (0.68 + 0.40 * dist + 0.30 * dist * dist), 0.05, 1.52);
    float ndl1 = clamp(dot(n, l1), 0.0, 1.0);
    float ndl2 = clamp(dot(n, l2), 0.0, 1.0);
    float diff = 0.62 * ndl1 * softShadow + 0.38 * ndl2;
    float wrapSss = clamp((ndl1 + 0.42) / 1.42, 0.0, 1.0) * (0.45 + 0.55 * crownMix);

    float3 v = -rd;
    float3 mn = normalize(n + (float3(
        vnoise3(hPos * 13.0),
        vnoise3(hPos * 13.0 + float3(7.0, 3.0, 0.0)),
        vnoise3(hPos * 13.0 + float3(2.0, 9.0, 0.0))
    ) - 0.5) * 0.16);
    float ndh1 = max(dot(mn, normalize(l1 + v)), 0.0001);
    float ndh2 = max(dot(mn, normalize(l2 + v)), 0.0001);

    float wetBoost = 0.92 + uRollWet.y * 0.24;
    float wetPatch = smoothstep(0.38, 0.82, vnoise3(hPos * 6.0 + float3(time * 0.05, 0.0, 0.0)));
    float wetSpark = smoothstep(0.55, 0.88, vnoise3(hPos * 22.0 + float3(1.3, 4.7, 0.0)));
    float glintBoost = 0.10 + 3.2 * wetPatch * wetSpark + 2.2 * salivaPool;
    float crispDots = clamp((pow(ndh1, 220.0) + pow(ndh2, 220.0) * 0.90) * glintBoost * 2.2 * wetBoost, 0.0, 2.4);
    float softSheen = (pow(ndh1, 26.0) * 0.085 + pow(ndh2, 22.0) * 0.055) * (0.45 + 0.55 * wetPatch) * wetBoost;

    float ndv = clamp(dot(n, v), 0.0, 1.0);
    float fresnel = pow(max(1.0 - ndv, 0.0001), 3.8) * 0.14;

    float lit = (0.14 + 0.88 * diff) * atten * creviceShadow;
    float sssLit = wrapSss * 0.26 * atten * (0.35 + 0.65 * creviceShadow);
    float fY = fluidBaseY(hPos.x, hPos.z);
    float fluidBounce = clamp(1.0 - abs(hPos.y - fY) * 2.5, 0.0, 1.0) * 0.14 * atten * creviceShadow;

    float3 col = baseCol * lit + float3(0.84, 0.25, 0.23) * sssLit + float3(0.78, 0.56, 0.18) * fluidBounce;
    col = mix(col, float3(0.86, 0.80, 0.74) * atten, frothCrev * 0.48);
    col += (float3(1.0, 0.98, 0.96) * crispDots + float3(0.95, 0.84, 0.80) * (softSheen + fresnel)) * atten * 0.85;

    float fogT = smoothstep(1.30, 4.4, dist);
    return mix(col, float3(0.068, 0.022, 0.026), fogT * 0.86);
}

float3 filmicTone(float3 c) {
    c = max(c, float3(0.0));
    return (c * (1.0 + c * 0.14)) / (1.0 + c * 0.68);
}

half4 main(float2 fragCoord) {
    float2 uv = (fragCoord - uRes * 0.5) / max(uRes.y * 0.5, 1.0);
    uv.y = -uv.y;

    float cR = cos(uRollWet.x);
    float sR = sin(uRollWet.x);
    uv = float2(uv.x * cR - uv.y * sR, uv.x * sR + uv.y * cR);

    float barrel = 1.0 + 0.13 * dot(uv, uv);
    float3 rd = normalize(float3(uv * barrel * 0.72, 1.0));

    float cp = cos(uLookShake.y), sp = sin(uLookShake.y);
    float cy = cos(uLookShake.x), sy = sin(uLookShake.x);
    rd = float3(rd.x, rd.y * cp - rd.z * sp, rd.y * sp + rd.z * cp);
    rd = float3(rd.x * cy + rd.z * sy, rd.y, -rd.x * sy + rd.z * cy);

    float w2 = wStation(uFluidCam.z, 2.0);
    float3 ro = float3(
        uLookShake.z + uLookShake.x * 0.26 * w2,
        0.04 + uLookShake.w + uLookShake.y * 0.20 * w2,
        0.0
    );

    // 1. Lipschitz-safe sphere trace + 3-step exact binary bisection (ZERO grazing fold smudges!)
    float tWall = 0.10;
    float prevT = 0.10;
    float crossed = 0.0;
    for (int i = 0; i < 34; i++) {
        float d = mapStomach(ro + rd * tWall, 0.0).x;
        if (d < 0.0) {
            crossed = 1.0;
            break;
        }
        if (d < 0.006) break;
        prevT = tWall;
        tWall += max(0.016, d * 0.56);
        if (tWall > 4.7) break;
    }
    if (crossed > 0.5) {
        float lo = prevT;
        float hi = tWall;
        for (int bi = 0; bi < 3; bi++) {
            float mid = 0.5 * (lo + hi);
            float dm = mapStomach(ro + rd * mid, 0.0).x;
            if (dm < 0.0) hi = mid; else lo = mid;
        }
        tWall = 0.5 * (lo + hi);
    }

    // 2. Analytic + Newton intersection with dynamic rising 3D gastric fluid surface
    float hitFluid = 0.0;
    float tFluid = 99.0;
    if (rd.y < -0.015) {
        float fBase = fluidBaseY(ro.x, ro.z + 1.2);
        float tEst = (fBase - ro.y) / rd.y;
        if (tEst > 0.12 && tEst < tWall) {
            for (int it = 0; it < 3; it++) {
                float3 fp = ro + rd * tEst;
                float err = fp.y - fluidBaseY(fp.x, fp.z);
                tEst -= err / (rd.y - 0.01);
            }
            if (tEst > 0.12 && tEst < tWall) {
                float3 fp = ro + rd * tEst;
                if (mapStomach(fp, 0.0).x > -0.025) {
                    hitFluid = 1.0;
                    tFluid = tEst;
                }
            }
        }
    }

    float3 hWall = ro + rd * tWall;
    float3 col = shadeMucosa(hWall, rd, tWall);

    // 3. Glossy golden-amber rising gastric fluid + 2-layer 3D glassy bubble domes + lacy snowy shoreline foam
    if (hitFluid > 0.5) {
        float3 fp = ro + rd * tFluid;
        float subDist = max(0.004, tWall - tFluid);
        float wallProx = clamp(mapStomach(fp, 0.0).x, 0.0, 1.0);
        float depthFrac = clamp(subDist * 1.12, 0.0, 1.0);
        float w1 = wStation(uFluidCam.z, 1.0);

        float4 bubBig = fluidBubbleDomes(fp.xz, 3.8, uTimeAudio.x);
        float4 bubMed = fluidBubbleDomes(fp.xz + float2(2.9, 4.3), 8.6, uTimeAudio.x * 1.25);

        float fe = 0.018;
        float f0 = fluidBaseY(fp.x, fp.z);
        float dfx = (fluidBaseY(fp.x + fe, fp.z) - f0) / fe;
        float dfz = (fluidBaseY(fp.x, fp.z + fe) - f0) / fe;
        float bubAct = clamp(0.55 + 0.55 * uTimeAudio.z + 0.45 * w1, 0.0, 1.25);
        float2 bd = (bubBig.yz * 0.72 + bubMed.yz * 0.45) * bubAct;
        float3 fn = normalize(float3(-(dfx + bd.x), 1.0, -(dfz + bd.y)));

        float refractT = clamp(subDist * 0.16 + (bubBig.x + bubMed.x * 0.5) * 0.08, 0.0, 0.24);
        float3 subCol = shadeMucosa(hWall + float3(fn.x * refractT, 0.0, fn.z * refractT), rd, tWall);

        float swirl = fbm2(fp.xz * 3.5 + float2(uTimeAudio.x * 0.16, -uTimeAudio.x * 0.20));
        float attenF = clamp(1.62 / (0.66 + 0.40 * tFluid + 0.26 * tFluid * tFluid), 0.08, 1.55);
        float3 liqCol = mix(float3(0.88, 0.71, 0.24), float3(0.36, 0.25, 0.06), depthFrac) * (0.88 + 0.24 * swirl) * attenF;

        float edgeFeather = smoothstep(0.0, 0.048, subDist);
        float absorb = clamp((0.38 + 0.54 * smoothstep(0.0, 0.62, depthFrac)) * edgeFeather, 0.0, 0.92);
        col = mix(subCol * float3(0.96, 0.90, 0.64), liqCol, absorb);

        // Refracted dark base rim + curved upper-dome wet glint on swollen 3D bubbles
        float shadowRim = clamp((bubBig.w * bubBig.x * 0.55 + bubMed.w * bubMed.x * 0.42) * bubAct * edgeFeather, 0.0, 0.52);
        col *= (1.0 - float3(0.55, 0.62, 0.72) * shadowRim);
        float archGlint = smoothstep(0.35, 0.85, bubBig.x) * smoothstep(0.15, 0.75, -bubBig.y * 0.6 - bubBig.z * 0.8) * edgeFeather;
        col += float3(0.35, 0.34, 0.28) * archGlint * attenF;

        // Dense lacy snowy-cream micro-foam clusters hugging curved fleshy shorelines & between bubbles
        float shoreBand = exp(-wallProx * 7.2) * 0.92 + exp(-subDist * 5.5) * 0.75;
        float foamIslands = smoothstep(0.46, 0.78, fbm2(fp.xz * 3.6 + float2(-uTimeAudio.x * 0.10, uTimeAudio.x * 0.12)));
        float microA = smoothstep(0.35, 0.80, vnoise2(fp.xz * 36.0 + float2(uTimeAudio.x * 0.2, 0.0)));
        float microB = smoothstep(0.42, 0.84, vnoise2(fp.xz * 64.0 + float2(-2.1, uTimeAudio.x * 0.15)));
        float lacyCells = clamp(microA * 0.65 + microB * 0.55, 0.0, 1.0);
        float clearCenter = 1.0 - smoothstep(0.45, 0.85, bubBig.x);
        float foamAmt = clamp((shoreBand + foamIslands * (0.40 + 0.38 * uTimeAudio.z) * clearCenter) * (0.32 + 0.68 * lacyCells), 0.0, 0.90);
        col = mix(col, float3(0.95, 0.90, 0.74) * attenF, foamAmt * 0.80);

        // Twin-LED crisp liquid & swollen bubble dome specular glints
        float3 l1 = normalize(float3(-0.26, 0.20, -0.06) - fp);
        float3 l2 = normalize(float3(0.24, -0.14, -0.06) - fp);
        float ndh1 = max(dot(fn, normalize(l1 - rd)), 0.0001);
        float ndh2 = max(dot(fn, normalize(l2 - rd)), 0.0001);
        float domeSpecBoost = 0.85 + 2.4 * (bubBig.x + bubMed.x * 0.85);
        float liqSpec = clamp((pow(ndh1, 130.0) + pow(ndh2, 130.0) * 0.88) * 1.65 * domeSpecBoost * attenF + pow(ndh1, 18.0) * 0.14 * attenF, 0.0, 2.5);
        col += float3(1.0, 0.98, 0.90) * liqSpec;
    }

    float2 vn = (fragCoord / max(uRes, float2(1.0)) - 0.5) * 2.0;
    float vig = 1.0 - smoothstep(0.70, 1.40, length(float2(vn.x * 0.85, vn.y * 0.94))) * 0.74;
    col = filmicTone(col * vig);
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
"""

// =============================================================================
// ENGINE B: PROCEDURAL 3D TEXTURE CACHE + LIVE DYNAMIC FALLBACK (API 26-32 & PREVIEW)
// =============================================================================

private fun DrawScope.drawLivingStomachProceduralFallback(
    physics: LivingGastricPhysicsEngine,
    texture: ImageBitmap?,
    wavePath: Path,
    crestPath: Path,
) {
    val w = size.width
    val h = size.height

    val panPxX = -physics.lookYaw * w * 0.12f + physics.camShakeX * w * 0.45f
    val panPxY = physics.lookPitch * h * 0.12f + physics.camShakeY * h * 0.45f

    if (texture != null) {
        // Organic visceral contraction & peristalsis zoom breathing + subtle handheld camera micro-jitter
        val scale = 1.14f - physics.clench * 0.06f + sin(physics.timeSec * (1.1f + physics.waveFreq * 0.4f)) * (0.012f + physics.waveAmp * 0.016f)
        val dw = (w * scale).roundToInt().coerceAtLeast(1)
        val dh = (h * scale).roundToInt().coerceAtLeast(1)
        val ox = ((w - dw) * 0.5f + panPxX).roundToInt()
        val oy = ((h - dh) * 0.5f + panPxY).roundToInt()
        drawImage(
            image = texture,
            dstOffset = IntOffset(ox, oy),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.Medium,
        )
    } else {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF140609), Color(0xFF7D3434), Color(0xFF280D11)),
            ),
        )
    }

    // Live audio-driven rising translucent golden-amber gastric fluid surge when secretion climbs!
    val horizonY = physics.approxFluidHorizonYNorm() * h
    if (horizonY < h * 0.90f) {
        val steps = 36
        wavePath.reset()
        crestPath.reset()
        val waveAmpPx = h * (0.010f + physics.waveAmp * 0.028f)
        val t = physics.timeSec * (1.25f + physics.waveFreq * 0.6f)
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = u * w
            val nx = (u - 0.5f) * 2f
            val y = horizonY + nx * h * physics.sloshTilt * 0.65f +
                sin(nx * 3.4f + t) * waveAmpPx +
                cos(nx * 6.8f - t * 1.3f) * waveAmpPx * 0.30f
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

        val surgeAlpha = (0.34f + physics.fluidLevel * 0.34f).coerceIn(0.28f, 0.68f)
        drawPath(
            path = wavePath,
            brush = Brush.verticalGradient(
                0.00f to Color(0xFFD2A43A).copy(alpha = surgeAlpha * 0.85f),
                0.38f to Color(0xFF8E5E16).copy(alpha = surgeAlpha),
                1.00f to Color(0xFF2D1606).copy(alpha = surgeAlpha * 1.15f),
                startY = horizonY - waveAmpPx,
                endY = h,
            ),
        )
        drawPath(
            path = crestPath,
            color = Color(0xFFF3DFA0).copy(alpha = 0.42f + physics.bubbleActivity * 0.25f),
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // Subtle organic muscular contraction peripheral shading
    drawRect(
        brush = Brush.radialGradient(
            0.00f to Color.Transparent,
            0.58f to Color(0xFF1A0609).copy(alpha = 0.14f + physics.clench * 0.14f),
            1.00f to Color(0xFF060203).copy(alpha = 0.66f + physics.clench * 0.16f),
            center = Offset(w * 0.5f + panPxX * 0.3f, h * 0.5f + panPxY * 0.3f),
            radius = hypot(w, h) * 0.56f,
        ),
    )
}

private object LivingStomachTextureCache {
    private val cache = arrayOfNulls<ImageBitmap>(6)

    fun peek(stationIdx: Int): ImageBitmap? = cache[stationIdx.coerceIn(0, 5)]

    fun getOrCreateSync(stationIdx: Int): ImageBitmap {
        val idx = stationIdx.coerceIn(0, 5)
        cache[idx]?.let { return it }
        synchronized(this) {
            cache[idx]?.let { return it }
            val img = renderStation3D(280, 158, idx)
            cache[idx] = img
            return img
        }
    }

    private fun clamp(v: Float, lo: Float, hi: Float): Float = if (v < lo) lo else if (v > hi) hi else v
    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = clamp((x - e0) / (e1 - e0), 0f, 1f)
        return t * t * (3f - 2f * t)
    }
    private fun fract(x: Float): Float = x - floor(x)

    private fun hash21(px: Float, py: Float): Float {
        var x = fract(px * 123.34f)
        var y = fract(py * 456.21f)
        val d = x * (x + 45.32f) + y * (y + 45.32f)
        x += d; y += d
        return fract(x * y)
    }

    private fun vnoise2(px: Float, py: Float): Float {
        val ix = floor(px); val iy = floor(py)
        var fx = px - ix; var fy = py - iy
        fx = fx * fx * (3f - 2f * fx)
        fy = fy * fy * (3f - 2f * fy)
        val a = hash21(ix, iy)
        val b = hash21(ix + 1f, iy)
        val c = hash21(ix, iy + 1f)
        val d = hash21(ix + 1f, iy + 1f)
        return mix(mix(a, b, fx), mix(c, d, fx), fy)
    }

    private fun vnoise3(x: Float, y: Float, z: Float): Float {
        val iz = floor(z)
        var fz = z - iz
        fz = fz * fz * (3f - 2f * fz)
        return mix(vnoise2(x + iz * 19.19f, y + iz * 37.41f), vnoise2(x + (iz + 1f) * 19.19f, y + (iz + 1f) * 37.41f), fz)
    }

    private fun worleyEdge2D(px: Float, py: Float): Float {
        val ix = floor(px); val iy = floor(py)
        val fx = px - ix; val fy = py - iy
        var f1 = 8f; var f2 = 8f
        for (oy in -1..1) {
            for (ox in -1..1) {
                val cx = ix + ox; val cy = iy + oy
                val rx = ox + 0.15f + 0.70f * hash21(cx, cy)
                val ry = oy + 0.15f + 0.70f * hash21(cx + 17.1f, cy + 31.7f)
                val dx = rx - fx; val dy = ry - fy
                val d2 = dx * dx + dy * dy
                if (d2 < f1) {
                    f2 = f1; f1 = d2
                } else if (d2 < f2) {
                    f2 = d2
                }
            }
        }
        return sqrt(max(f2, 1e-4f)) - sqrt(max(f1, 1e-4f))
    }

    private fun vascularTree3D(x: Float, y: Float, z: Float): Float {
        val wx = (vnoise3(x * 1.8f + 2.1f, y * 1.8f + 5.3f, z * 1.8f) - 0.5f) * 0.72f
        val wy = (vnoise3(x * 1.8f + 8.7f, y * 1.8f + 1.9f, z * 1.8f + 3.4f) - 0.5f) * 0.72f
        val wz = (vnoise3(x * 1.8f + 4.2f, y * 1.8f + 7.6f, z * 1.8f + 9.1f) - 0.5f) * 0.72f
        val qx = x + wx; val qy = y + wy; val qz = z + wz
        val pAx = qx + qz * 0.76f; val pAy = qy - qz * 0.62f
        val pBx = qx * 1.12f - qy * 0.64f; val pBy = qz * 1.12f + qy * 0.78f
        val e1 = min(worleyEdge2D(pAx * 1.85f, pAy * 1.85f), worleyEdge2D(pBx * 1.85f, pBy * 1.85f))
        val primary = exp(-(e1 * e1) * 195f) * 0.86f
        val e2 = worleyEdge2D(pAx * 4.35f + 5.1f, pAy * 4.35f + 2.7f)
        val fine = exp(-(e2 * e2) * 520f) * 0.65f
        val bed = smoothstep(0.20f, 0.75f, vnoise3(x * 1.2f + 1.7f, y * 1.2f + 6.4f, z * 1.2f))
        return clamp((primary + fine * (0.45f + 0.55f * primary)) * (0.35f + 0.65f * bed), 0f, 1f)
    }

    private fun plumpFoldWave(phase: Float, sharpness: Float): Float {
        val s = sin(phase)
        val v = sqrt(s * s + sharpness)
        val lo = sqrt(sharpness)
        val hi = sqrt(1f + sharpness)
        return clamp((v - lo) / (hi - lo), 0f, 1f)
    }

    private fun bulbousLobes3D(x: Float, y: Float, z: Float): Float {
        val wx = (vnoise3(x * 0.9f + 1.1f, y * 0.9f + 3.7f, z * 0.9f) - 0.5f) * 0.65f
        val wy = (vnoise3(x * 0.9f + 5.3f, y * 0.9f + 2.2f, z * 0.9f + 4.1f) - 0.5f) * 0.65f
        val n = vnoise3((x + wx) * 1.85f, (y + wy) * 1.85f, z * 1.65f) * 2f - 1f
        val s = sqrt(n * n + 0.032f)
        return clamp((s - 0.178f) / 0.84f, 0f, 1f)
    }

    private fun fluidBubbleDomes(x: Float, z: Float, scale: Float, out4: FloatArray) {
        val gx = x * scale; val gz = z * scale
        val ix = floor(gx); val iz = floor(gz)
        val fx = gx - ix; val fz = gz - iz
        var bestH = 0f; var bestDx = 0f; var bestDz = 0f; var bestRim = 0f
        for (oz in -1..1) {
            for (ox in -1..1) {
                val cx = ix + ox; val cz = iz + oz
                val h1 = hash21(cx, cz)
                val h2 = hash21(cx + 19.3f, cz + 43.1f)
                val h3 = hash21(cx + 57.7f, cz + 13.9f)
                if (h3 > 0.34f) {
                    val jx = ox + 0.16f + 0.68f * h1
                    val jz = oz + 0.16f + 0.68f * h2
                    val dx = fx - jx; val dz = fz - jz
                    val rad = 0.16f + 0.32f * max(h3, 1e-4f).pow(1.35f)
                    val d2 = dx * dx + dz * dz
                    val r2 = rad * rad
                    if (d2 < r2) {
                        val u2 = d2 / r2
                        val dome = sqrt(max(0f, 1f - u2))
                        if (dome > bestH) {
                            bestH = dome
                            val inv = 1f / (max(0.22f, dome) * rad)
                            bestDx = dx * inv; bestDz = dz * inv
                            bestRim = smoothstep(0.62f, 0.96f, sqrt(max(u2, 1e-4f)))
                        }
                    }
                }
            }
        }
        out4[0] = bestH; out4[1] = bestDx; out4[2] = bestDz; out4[3] = bestRim
    }

    private fun smin(a: Float, b: Float, k: Float): Float {
        val h = clamp(0.5f + 0.5f * (b - a) / k, 0f, 1f)
        return mix(b, a, h) - k * h * (1f - h)
    }

    private fun mapStation(px: Float, py: Float, pz: Float, st: Int, detail: Boolean, outDC: FloatArray) {
        val spX = when (st) {
            0 -> 0.36f * pz
            1 -> 0.22f * pz + 0.08f * sin(pz * 0.7f)
            2 -> -0.20f * pz + 0.08f * pz * pz + 0.12f * sin(pz * 0.65f)
            3 -> -0.38f * pz - 0.06f * pz * pz
            4 -> -0.16f * pz + 0.06f * sin(pz * 0.8f)
            else -> -0.12f * pz
        }
        val spY = when (st) {
            0 -> -0.06f * pz
            1 -> 0.05f * pz - 0.06f * pz * pz
            2 -> -0.04f * pz * pz - 0.04f * pz
            3 -> -0.04f * pz
            4 -> -0.13f * pz - 0.03f * pz * pz
            else -> -0.16f * pz
        }
        val lx = px - spX; val ly = py - spY
        val sx = if (st == 1) 0.86f else if (st == 2) 0.90f else if (st == 4) 1.04f else 1f
        val sy = if (st == 1) 1.06f else if (st == 2) 1.08f else if (st == 4) 1.04f else 1f
        val ex = lx * sx; val ey = ly * sy
        val r = sqrt(ex * ex + ey * ey + 1e-6f)
        val ang = atan2(ey, ex)
        val cA = ex / r; val sA = ey / r
        val guard = smoothstep(0.22f, 0.70f, r)

        val baseRad = when (st) {
            0 -> mix(1.12f, 0.34f, smoothstep(0.15f, 2.35f, pz)) * 0.93f
            1 -> 1.42f * sqrt(clamp(1f - max((pz - 0.35f) / 2.85f, 1e-4f).pow(2.1f), 0.10f, 1f))
            2 -> (1.30f - 0.07f * pz) * 0.93f
            3 -> (1.24f - 0.09f * pz) * 0.94f
            4 -> mix(1.18f, 0.38f, smoothstep(0.08f, 3.60f, pz)) * 0.93f
            else -> mix(1.12f, 0.28f, smoothstep(0.12f, 2.35f, pz))
        }

        var foldIn = 0f
        var crest = 0.7f
        when (st) {
            0 -> {
                val lobes = bulbousLobes3D(px * 1.25f + 0.7f, py * 1.25f + 0.4f, pz * 1.15f)
                val wA = (vnoise3(px * 1.3f, py * 1.3f, pz * 1.3f) - 0.5f) * 1.05f
                val rF = plumpFoldWave(pz * 2.1f + wA * 0.7f - 1.2f, 0.028f)
                val radF = plumpFoldWave(ang * 3f + wA + pz * 0.45f, 0.032f)
                val comb = mix(lobes, radF * 0.60f + rF * 0.40f, 0.52f)
                val oFade = smoothstep(0.18f, 0.62f, r)
                foldIn = comb * 0.22f * oFade + rF * 0.055f * oFade
                crest = comb * oFade
            }
            1 -> {
                val lMask = smoothstep(0.40f, -0.50f, cA * 0.72f - sA * 0.35f)
                val cush = bulbousLobes3D(px * 1.15f + 1.8f, py * 1.15f - 0.6f, pz * 1.05f)
                val arch = plumpFoldWave(ang * 2f + pz * 0.95f + cush * 0.65f, 0.035f)
                val comb = mix(cush, arch, 0.45f)
                foldIn = comb * (0.11f + 0.09f * lMask) * guard - smoothstep(-0.02f, -0.80f, sA) * 0.24f
                crest = 0.28f + 0.72f * comb
            }
            2 -> {
                val gMask = smoothstep(0.62f, -0.42f, sA * 0.65f + cA * 0.55f)
                val nW = (vnoise3(px * 1.15f + 1.4f, py * 1.15f + 2.8f, pz * 0.95f - 0.4f) - 0.5f) * 1.35f
                val meand = sin(pz * 1.65f - 2.6f) * 0.52f
                val pC = plumpFoldWave(ang * 3f + nW + meand + pz * 0.48f, 0.022f)
                val sC = plumpFoldWave(ang * 6f - nW * 0.80f + pz * 0.88f - meand * 0.65f, 0.032f)
                val tW = plumpFoldWave(pz * 2.0f - 2.8f + nW * 0.35f, 0.045f)
                val rShape = pC * 0.70f + sC * 0.20f + tW * 0.10f
                foldIn = (pC * (0.16f + 0.18f * gMask) + sC * 0.052f * gMask + tW * 0.085f) * guard
                crest = mix(0.68f, rShape, 0.42f + 0.58f * gMask)
            }
            3 -> {
                val wA = (vnoise3(px * 1.3f, py * 1.3f, pz * 1.1f) - 0.5f) * 0.85f
                val lF = plumpFoldWave(ang * 3f + pz * 0.85f + wA, 0.026f)
                foldIn = lF * 0.12f * guard + plumpFoldWave(pz * 1.8f - 2.2f, 0.05f) * 0.085f
                crest = 0.35f + 0.65f * lF
            }
            4 -> {
                val tilt = 0.28f * sin(ang * 2f + 0.6f) + 0.16f * cos(ang * 3f - 0.5f) +
                    (vnoise3(px * 1.2f, py * 1.2f, pz * 0.9f) - 0.5f) * 0.55f
                val rB = plumpFoldWave(pz * 3.15f - 3.2f + tilt, 0.018f)
                foldIn = rB * 0.275f + plumpFoldWave(ang * 3f + tilt * 0.5f, 0.05f) * 0.045f * guard
                crest = rB
            }
            else -> {
                val nearV = smoothstep(0.25f, 2.05f, pz)
                val wA = (vnoise3(px * 1.35f + 3.2f, py * 1.35f + 1.1f, pz * 1.2f) - 0.5f) * 0.90f
                val tw = sin(pz * 1.2f + 1.4f) * 0.28f
                val lA = plumpFoldWave(ang * 2f + tw + wA * 0.85f, 0.022f)
                val lB = plumpFoldWave(ang * 4f - tw * 0.6f + pz * 0.65f, 0.030f)
                val aR = plumpFoldWave(pz * 2.4f - 2.5f + wA * 0.4f, 0.024f)
                val comb = lA * 0.58f + lB * 0.20f + aR * 0.22f
                val vG = smoothstep(0.26f, 0.78f, r)
                foldIn = (lA * 0.19f + lB * 0.05f) * vG * (0.50f + 0.55f * nearV) + aR * 0.145f * (0.45f + 0.55f * (1f - nearV))
                crest = comb * vG
            }
        }

        val org = (vnoise3(px * 1.4f + 1.3f, py * 1.4f + 2.7f, pz * 1.3f) - 0.5f) * 0.075f
        val fine = if (detail) {
            (vnoise3(px * 5.2f + 7.1f, py * 5.2f + 1.9f, pz * 5.2f) - 0.5f) * 0.022f +
                (vnoise3(px * 14f + 2.3f, py * 14f + 5.7f, pz * 14f) - 0.5f) * 0.014f
        } else 0f
        var dTube = (baseRad - foldIn - org - fine) - r

        if (st == 3) {
            val archCrease = plumpFoldWave(py * 2.2f + pz * 1.5f + 0.5f, 0.035f)
            val archOrg = (vnoise3(px * 1.9f + 3.1f, py * 1.9f + 1.4f, pz * 1.9f) - 0.5f) * 0.065f
            val ax = px - (0.70f - 0.18f * py * py)
            val az = pz - (1.20f + 0.16f * py)
            val archDist = sqrt(ax * ax + az * az * 1.35f) - 0.58f + archOrg - archCrease * 0.045f + fine * 0.85f
            val onArch = smoothstep(0.18f, -0.08f, archDist - dTube)
            crest = mix(crest, 0.72f + 0.25f * archCrease, onArch)
            dTube = smin(dTube, archDist, 0.26f)
        }

        val farCap = when (st) {
            0 -> 3.15f - pz
            1 -> 3.05f - pz
            5 -> 3.20f - pz
            else -> 4.5f - pz
        }
        outDC[0] = smin(dTube, farCap, 0.34f)
        outDC[1] = clamp(crest, 0f, 1f)
    }

    private fun fluidY(x: Float, z: Float, st: Int): Float {
        val bias = when (st) {
            0 -> -0.34f
            1 -> 0.42f
            2 -> 0.08f
            3 -> -0.02f
            4 -> 0.04f
            else -> -0.14f
        }
        return -0.68f + bias + sin(x * 3.1f + z * 1.9f + 2.0f) * 0.028f +
            (vnoise2(x * 2.2f + 0.4f, z * 2.2f - 0.5f) - 0.5f) * 0.032f
    }

    private fun filmic(x: Float): Float {
        val c = x.coerceAtLeast(0f)
        return (c * (1f + c * 0.14f)) / (1f + c * 0.68f)
    }

    private fun renderStation3D(w: Int, h: Int, st: Int): ImageBitmap {
        val pixels = IntArray(w * h)
        val yaw = if (st == 2) -0.22f else 0f
        val pitch = if (st == 1) -0.14f else 0f
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        val dc = FloatArray(2)
        val bubBig = FloatArray(4)
        val bubMed = FloatArray(4)

        for (py in 0 until h) {
            val v = -(py - h * 0.5f) / (h * 0.5f)
            val row = py * w
            for (px in 0 until w) {
                val u = (px - w * 0.5f) / (h * 0.5f)
                val barrel = 1f + 0.13f * (u * u + v * v)
                var rdx = u * barrel * 0.72f
                var rdy = v * barrel * 0.72f
                var rdz = 1f
                val rl = sqrt(rdx * rdx + rdy * rdy + rdz * rdz)
                rdx /= rl; rdy /= rl; rdz /= rl

                val rdy1 = rdy * cp - rdz * sp
                val rdz1 = rdy * sp + rdz * cp
                val rdx2 = rdx * cy + rdz1 * sy
                val rdz2 = -rdx * sy + rdz1 * cy
                rdx = rdx2; rdy = rdy1; rdz = rdz2

                // Lipschitz-safe sphere trace + 3-step binary bisection
                var tWall = 0.10f
                var prevT = 0.10f
                var crossed = false
                for (step in 0 until 32) {
                    mapStation(rdx * tWall, 0.04f + rdy * tWall, rdz * tWall, st, false, dc)
                    if (dc[0] < 0f) {
                        crossed = true; break
                    }
                    if (dc[0] < 0.007f) break
                    prevT = tWall
                    tWall += max(0.018f, dc[0] * 0.58f)
                    if (tWall > 4.6f) break
                }
                if (crossed) {
                    var lo = prevT; var hi = tWall
                    for (bi in 0 until 3) {
                        val mid = 0.5f * (lo + hi)
                        mapStation(rdx * mid, 0.04f + rdy * mid, rdz * mid, st, false, dc)
                        if (dc[0] < 0f) hi = mid else lo = mid
                    }
                    tWall = 0.5f * (lo + hi)
                }

                var hitFluid = false
                var tFluid = 99f
                if (rdy < -0.02f) {
                    val fBase = fluidY(0f, 1.2f, st)
                    var tEst = (fBase - 0.04f) / rdy
                    if (tEst > 0.12f && tEst < tWall) {
                        for (it in 0 until 3) {
                            val fx = rdx * tEst; val fy = 0.04f + rdy * tEst; val fz = rdz * tEst
                            tEst -= (fy - fluidY(fx, fz, st)) / (rdy - 0.01f)
                        }
                        if (tEst > 0.12f && tEst < tWall) {
                            mapStation(rdx * tEst, 0.04f + rdy * tEst, rdz * tEst, st, false, dc)
                            if (dc[0] > -0.025f) {
                                hitFluid = true; tFluid = tEst
                            }
                        }
                    }
                }

                val hx = rdx * tWall; val hy = 0.04f + rdy * tWall; val hz = rdz * tWall
                val e = 0.016f
                mapStation(hx, hy, hz, st, true, dc)
                val h0 = dc[0]; val crest = dc[1]
                mapStation(hx + e, hy, hz, st, true, dc); var nx = dc[0] - h0
                mapStation(hx, hy + e, hz, st, true, dc); var ny = dc[0] - h0
                mapStation(hx, hy, hz + e, st, true, dc); var nz = dc[0] - h0
                val nl = sqrt(nx * nx + ny * ny + nz * nz + 1e-8f)
                nx /= nl; ny /= nl; nz /= nl

                // 3-tap multi-scale Cavity AO + crevice darkening
                mapStation(hx + nx * 0.045f, hy + ny * 0.045f, hz + nz * 0.045f, st, false, dc)
                val ao1 = clamp(dc[0] / 0.045f, 0f, 1f)
                mapStation(hx + nx * 0.14f, hy + ny * 0.14f, hz + nz * 0.14f, st, false, dc)
                val ao2 = clamp(dc[0] / 0.14f, 0f, 1f)
                val geoAo = clamp(ao1 * 0.52f + ao2 * 0.48f, 0.14f, 1f)
                val crevShad = clamp(geoAo * (0.28f + 0.78f * smoothstep(0.02f, 0.62f, crest)), 0.14f, 1f)

                // Offset dual LEDs + 3-step directional soft fold shadow
                var l1x = -0.26f - hx; var l1y = 0.20f - hy; var l1z = -0.06f - hz
                val d1 = sqrt(l1x * l1x + l1y * l1y + l1z * l1z + 1e-6f)
                l1x /= d1; l1y /= d1; l1z /= d1
                var l2x = 0.24f - hx; var l2y = -0.14f - hy; var l2z = -0.06f - hz
                val d2 = sqrt(l2x * l2x + l2y * l2y + l2z * l2z + 1e-6f)
                l2x /= d2; l2y /= d2; l2z /= d2

                var softShad = 1f
                var stT = 0.05f
                for (si in 0 until 3) {
                    mapStation(hx + l1x * stT, hy + l1y * stT, hz + l1z * stT, st, false, dc)
                    softShad = min(softShad, clamp(0.32f + 4.8f * dc[0] / stT, 0.32f, 1f))
                    stT += 0.09f
                }

                val mottle = vnoise3(hx * 2.6f + 1.9f, hy * 2.6f + 6.1f, hz * 2.4f)
                val crownMix = smoothstep(0.08f, 0.78f, crest) * (0.45f + 0.55f * geoAo)
                var bR = mix(0.34f, 0.90f, crownMix) * (0.90f + 0.18f * mottle)
                var bG = mix(0.11f, 0.50f, crownMix) * (0.86f + 0.22f * mottle)
                var bB = mix(0.12f, 0.45f, crownMix) * (0.86f + 0.20f * (1f - mottle))

                val capStr = when (st) {
                    0, 1 -> 0.94f
                    2 -> 0.50f
                    else -> 0.26f
                }
                val vein = vascularTree3D(hx * 1.45f, hy * 1.45f, hz * 1.35f) * capStr * smoothstep(3.2f, 0.30f, tWall)
                bR = mix(bR, 0.54f, vein * 0.76f)
                bG = mix(bG, 0.085f, vein * 0.85f)
                bB = mix(bB, 0.095f, vein * 0.80f)

                val atten = clamp(1.62f / (0.68f + 0.40f * tWall + 0.30f * tWall * tWall), 0.05f, 1.52f)
                val ndl1 = clamp(nx * l1x + ny * l1y + nz * l1z, 0f, 1f)
                val ndl2 = clamp(nx * l2x + ny * l2y + nz * l2z, 0f, 1f)
                val diff = 0.62f * ndl1 * softShad + 0.38f * ndl2
                val wrap = clamp((ndl1 + 0.42f) / 1.42f, 0f, 1f) * (0.45f + 0.55f * crownMix)

                var hfx = l1x - rdx; var hfy = l1y - rdy; var hfz = l1z - rdz
                val hfl = sqrt(hfx * hfx + hfy * hfy + hfz * hfz + 1e-6f)
                hfx /= hfl; hfy /= hfl; hfz /= hfl
                val ndh = max(nx * hfx + ny * hfy + nz * hfz, 1e-4f)
                val pinGate = smoothstep(0.54f, 0.86f, vnoise3(hx * 20f, hy * 20f, hz * 20f))
                val spec = clamp(ndh.pow(200f) * (0.10f + 3.0f * pinGate) * 2.0f, 0f, 2.2f) + ndh.pow(24f) * 0.085f

                val lit = (0.14f + 0.88f * diff) * atten * crevShad
                val sss = wrap * 0.26f * atten * (0.35f + 0.65f * crevShad)
                var colR = bR * lit + 0.84f * sss + spec * atten * 0.84f
                var colG = bG * lit + 0.25f * sss + spec * atten * 0.80f
                var colB = bB * lit + 0.23f * sss + spec * atten * 0.76f

                val fogT = smoothstep(1.30f, 4.4f, tWall)
                colR = mix(colR, 0.068f, fogT * 0.86f)
                colG = mix(colG, 0.022f, fogT * 0.88f)
                colB = mix(colB, 0.026f, fogT * 0.86f)

                if (hitFluid) {
                    val fx = rdx * tFluid; val fy = 0.04f + rdy * tFluid; val fz = rdz * tFluid
                    val subDist = max(0.004f, tWall - tFluid)
                    mapStation(fx, fy, fz, st, false, dc)
                    val wallProx = clamp(dc[0], 0f, 1f)
                    val depthFrac = clamp(subDist * 1.12f, 0f, 1f)
                    val attenF = clamp(1.62f / (0.66f + 0.40f * tFluid + 0.26f * tFluid * tFluid), 0.08f, 1.55f)
                    val swirl = vnoise2(fx * 3.5f + 1.2f, fz * 3.5f - 0.8f)
                    val edgeF = smoothstep(0f, 0.048f, subDist)
                    val absb = clamp((0.38f + 0.54f * smoothstep(0f, 0.62f, depthFrac)) * edgeF, 0f, 0.92f)

                    fluidBubbleDomes(fx, fz, 3.8f, bubBig)
                    fluidBubbleDomes(fx + 2.9f, fz + 4.3f, 8.6f, bubMed)

                    colR = mix(colR * 0.96f, mix(0.88f, 0.36f, depthFrac) * (0.88f + 0.24f * swirl) * attenF, absb)
                    colG = mix(colG * 0.90f, mix(0.71f, 0.25f, depthFrac) * (0.86f + 0.26f * swirl) * attenF, absb)
                    colB = mix(colB * 0.64f, mix(0.24f, 0.06f, depthFrac) * (0.85f + 0.20f * swirl) * attenF, absb)

                    val sRim = clamp((bubBig[3] * bubBig[0] * 0.55f + bubMed[3] * bubMed[0] * 0.40f) * edgeF, 0f, 0.50f)
                    colR *= (1f - sRim * 0.55f); colG *= (1f - sRim * 0.62f); colB *= (1f - sRim * 0.72f)
                    val archG = smoothstep(0.35f, 0.85f, bubBig[0]) * smoothstep(0.15f, 0.75f, -bubBig[1] * 0.6f - bubBig[2] * 0.8f) * edgeF
                    colR += archG * 0.35f * attenF; colG += archG * 0.34f * attenF; colB += archG * 0.28f * attenF

                    val shore = exp(-wallProx * 7.2f) * 0.92f + exp(-subDist * 5.5f) * 0.75f
                    val foamCells = smoothstep(0.35f, 0.82f, vnoise2(fx * 36f, fz * 36f))
                    val foam = clamp(shore * (0.34f + 0.66f * foamCells), 0f, 0.90f)
                    colR = mix(colR, 0.95f * attenF, foam * 0.80f)
                    colG = mix(colG, 0.90f * attenF, foam * 0.80f)
                    colB = mix(colB, 0.74f * attenF, foam * 0.80f)
                }

                val vxN = (px / w.toFloat() - 0.5f) * 2f
                val vyN = (py / h.toFloat() - 0.5f) * 2f
                val vig = 1f - smoothstep(0.70f, 1.40f, sqrt(vxN * vxN * 0.85f + vyN * vyN * 0.94f)) * 0.74f
                val ri = (clamp(filmic(colR * vig), 0f, 1f) * 255f).roundToInt()
                val gi = (clamp(filmic(colG * vig), 0f, 1f) * 255f).roundToInt()
                val bi = (clamp(filmic(colB * vig), 0f, 1f) * 255f).roundToInt()
                pixels[row + px] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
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
