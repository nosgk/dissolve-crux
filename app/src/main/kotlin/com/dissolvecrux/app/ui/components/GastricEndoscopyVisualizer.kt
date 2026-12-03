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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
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
import com.dissolvecrux.app.audio.AudioSpectrumAnalyzer
import com.dissolvecrux.app.audio.AudioTelemetrySnapshot
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.DissolveTheme
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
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

private enum class GastricCameraView {
    ENDOSCOPY_SCAN, // View 01: Medical Endoscopy Scan (mint-cyan HUD)
    PROBE_VIEW,     // View 02: Probe View & Scan (amber-gold + cyan dual ribbon)
    GASTRIC_FLUID,  // View 03: Gastric Fluid & Motion Monitor (golden fluid + dual gauges)
}

// Signature medical HUD color tokens
private val HudMintBright = Color(0xFF8CFFDF)
private val HudMint = Color(0xFF47F0BF)
private val HudMintDim = Color(0xFF1D7A62)

private val HudGoldBright = Color(0xFFFFE57F)
private val HudGold = Color(0xFFF3C24A)
private val HudGoldDim = Color(0xFF8A6519)

private val HudCyanBright = Color(0xFF9DF2FF)
private val HudCyan = Color(0xFF4BD2EA)
private val HudBlue = Color(0xFF3E9BD6)

private val ChassisDark = Color(0xFF06080B)
private val ChassisOuter = Color(0xFF171B22)
private val ChassisBevel = Color(0xFF3B4352)
private val ChassisInner = Color(0xFF0B0E13)

/**
 * Upgraded Biological Gastric Endoscopy Three-View Audio Visualizer for the top of Reverb Space.
 *
 * Features all 3 endoscopic diagnostic feeds:
 * - View 01: Medical Endoscopy Scan (wet gastric lumen rugae + mint-cyan scanner reticle & EEG/audio trace)
 * - View 02: Probe View & Scan (illuminated cavity + 3D optical probe + amber radar & dual gold/cyan ribbon)
 * - View 03: Gastric Fluid & Motion Monitor (glass dome + sloshing amber gastric fluid + condensation droplets + dual rings & spectrum)
 * - Tri-View Mode: renders all 3 live endoscopic cameras simultaneously; tap any feed to focus full-width.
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
    val palette = StudioTheme.colors
    val isPreview = LocalInspectionMode.current

    // Smooth phase clock for peristalsis, radar sweeps, fluid waves & bubbles
    var phaseSec by remember { mutableFloatStateOf(if (isPreview) 2.35f else 0.4f) }
    LaunchedEffect(isPlaying, reducedMotion, isPreview) {
        if (reducedMotion || isPreview) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speed = if (isPlaying) 1.0f else 0.32f
                    phaseSec = (phaseSec + dt * speed) % 10_000f
                }
                lastNs = nowNs
            }
        }
    }

    // Reusable spectrum & smoothed bands (zero per-frame heap churn)
    val rawBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    val smoothBands = remember { FloatArray(AudioSpectrumAnalyzer.BAND_COUNT) }
    AudioSpectrumAnalyzer.extractBands(telemetry, rawBands)
    val isLiveSignal = isPlaying || telemetry.peakL > 0.004f || telemetry.peakR > 0.004f
    for (i in smoothBands.indices) {
        val target = if (isLiveSignal) {
            rawBands[i]
        } else {
            // Subtle calibrated idle bio-noise floor so the monitor feels alive when idle
            val idleWave = 0.055f + 0.035f * sin(phaseSec * 1.9f + i * 0.65f)
            idleWave.coerceIn(0.02f, 0.12f)
        }
        val prev = smoothBands[i]
        val alpha = if (target > prev) 0.48f else 0.16f
        smoothBands[i] = prev + (target - prev) * alpha
    }

    // Lazily pre-generate CPU procedural biological textures (used on API 26-32 & Compose Preview)
    var textures by remember {
        mutableStateOf(
            if (isPreview) EndoscopyTextureCache.getOrCreateSync() else EndoscopyTextureCache.peek(),
        )
    }
    LaunchedEffect(isPreview) {
        if (textures == null) {
            textures = withContext(Dispatchers.Default) {
                EndoscopyTextureCache.getOrCreateSync()
            }
        }
    }

    val liveEnergy = ((telemetry.rmsL + telemetry.rmsR) * 0.55f + max(telemetry.peakL, telemetry.peakR) * 0.45f)
        .coerceIn(0f, 1.2f)
    val stereoTilt = (telemetry.peakR - telemetry.peakL).coerceIn(-1f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF101319), ChassisDark),
                ),
            )
            .border(1.dp, ChassisBevel.copy(alpha = 0.72f), RoundedCornerShape(11.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Integrated Endoscopic Camera Switcher Bezel Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f),
            ) {
                val ledAlpha = if (isLiveSignal) {
                    (0.65f + 0.35f * sin(phaseSec * 5.2f)).coerceIn(0.35f, 1f)
                } else {
                    0.55f
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (isLiveSignal) HudMint.copy(alpha = ledAlpha) else HudGold.copy(alpha = 0.65f),
                        ),
                )
                Text(
                    text = tr(R.string.endo_monitor_title),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EndoscopyModeChip(
                    label = tr(R.string.endo_view_tri),
                    selected = viewMode == EndoscopyVisualizerMode.TRI_VIEW,
                    accent = palette.goldBright,
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.TRI_VIEW) },
                )
                EndoscopyModeChip(
                    label = tr(R.string.endo_view_scan_short),
                    selected = viewMode == EndoscopyVisualizerMode.ENDOSCOPY_SCAN,
                    accent = HudMint,
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.ENDOSCOPY_SCAN) },
                )
                EndoscopyModeChip(
                    label = tr(R.string.endo_view_probe_short),
                    selected = viewMode == EndoscopyVisualizerMode.PROBE_VIEW,
                    accent = HudGoldBright,
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.PROBE_VIEW) },
                )
                EndoscopyModeChip(
                    label = tr(R.string.endo_view_fluid_short),
                    selected = viewMode == EndoscopyVisualizerMode.GASTRIC_FLUID,
                    accent = HudCyan,
                    onClick = { onSelectViewMode(EndoscopyVisualizerMode.GASTRIC_FLUID) },
                )
            }
        }

        // Viewport Canvas Area
        when (viewMode) {
            EndoscopyVisualizerMode.TRI_VIEW -> {
                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        EndoscopyViewportCanvas(
                            camera = GastricCameraView.ENDOSCOPY_SCAN,
                            telemetry = telemetry,
                            bands = smoothBands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbWet = reverbWet,
                            reverbTimeSec = reverbTimeSec,
                            stereoWidth = stereoWidth,
                            isPlaying = isLiveSignal,
                            phaseSec = phaseSec,
                            compact = true,
                            textures = textures,
                            onClick = { onSelectViewMode(EndoscopyVisualizerMode.ENDOSCOPY_SCAN) },
                            modifier = Modifier
                                .weight(1f)
                                .height(112.dp),
                        )
                        EndoscopyViewportCanvas(
                            camera = GastricCameraView.PROBE_VIEW,
                            telemetry = telemetry,
                            bands = smoothBands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbWet = reverbWet,
                            reverbTimeSec = reverbTimeSec,
                            stereoWidth = stereoWidth,
                            isPlaying = isLiveSignal,
                            phaseSec = phaseSec,
                            compact = true,
                            textures = textures,
                            onClick = { onSelectViewMode(EndoscopyVisualizerMode.PROBE_VIEW) },
                            modifier = Modifier
                                .weight(1f)
                                .height(112.dp),
                        )
                        EndoscopyViewportCanvas(
                            camera = GastricCameraView.GASTRIC_FLUID,
                            telemetry = telemetry,
                            bands = smoothBands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbWet = reverbWet,
                            reverbTimeSec = reverbTimeSec,
                            stereoWidth = stereoWidth,
                            isPlaying = isLiveSignal,
                            phaseSec = phaseSec,
                            compact = true,
                            textures = textures,
                            onClick = { onSelectViewMode(EndoscopyVisualizerMode.GASTRIC_FLUID) },
                            modifier = Modifier
                                .weight(1f)
                                .height(112.dp),
                        )
                    }
                } else {
                    // Portrait Tri-View: Widescreen Hero CAM 01 on top + Dual Widescreen CAM 02 / CAM 03 below
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        EndoscopyViewportCanvas(
                            camera = GastricCameraView.ENDOSCOPY_SCAN,
                            telemetry = telemetry,
                            bands = smoothBands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbWet = reverbWet,
                            reverbTimeSec = reverbTimeSec,
                            stereoWidth = stereoWidth,
                            isPlaying = isLiveSignal,
                            phaseSec = phaseSec,
                            compact = false,
                            textures = textures,
                            onClick = { onSelectViewMode(EndoscopyVisualizerMode.ENDOSCOPY_SCAN) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(116.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            EndoscopyViewportCanvas(
                                camera = GastricCameraView.PROBE_VIEW,
                                telemetry = telemetry,
                                bands = smoothBands,
                                liveEnergy = liveEnergy,
                                stereoTilt = stereoTilt,
                                reverbWet = reverbWet,
                                reverbTimeSec = reverbTimeSec,
                                stereoWidth = stereoWidth,
                                isPlaying = isLiveSignal,
                                phaseSec = phaseSec,
                                compact = true,
                                textures = textures,
                                onClick = { onSelectViewMode(EndoscopyVisualizerMode.PROBE_VIEW) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(102.dp),
                            )
                            EndoscopyViewportCanvas(
                                camera = GastricCameraView.GASTRIC_FLUID,
                                telemetry = telemetry,
                                bands = smoothBands,
                                liveEnergy = liveEnergy,
                                stereoTilt = stereoTilt,
                                reverbWet = reverbWet,
                                reverbTimeSec = reverbTimeSec,
                                stereoWidth = stereoWidth,
                                isPlaying = isLiveSignal,
                                phaseSec = phaseSec,
                                compact = true,
                                textures = textures,
                                onClick = { onSelectViewMode(EndoscopyVisualizerMode.GASTRIC_FLUID) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(102.dp),
                            )
                        }
                    }
                }
            }

            EndoscopyVisualizerMode.ENDOSCOPY_SCAN,
            EndoscopyVisualizerMode.PROBE_VIEW,
            EndoscopyVisualizerMode.GASTRIC_FLUID,
            -> {
                val activeCam = when (viewMode) {
                    EndoscopyVisualizerMode.ENDOSCOPY_SCAN -> GastricCameraView.ENDOSCOPY_SCAN
                    EndoscopyVisualizerMode.PROBE_VIEW -> GastricCameraView.PROBE_VIEW
                    else -> GastricCameraView.GASTRIC_FLUID
                }
                val nextModeOnTap = when (viewMode) {
                    EndoscopyVisualizerMode.ENDOSCOPY_SCAN -> EndoscopyVisualizerMode.PROBE_VIEW
                    EndoscopyVisualizerMode.PROBE_VIEW -> EndoscopyVisualizerMode.GASTRIC_FLUID
                    else -> EndoscopyVisualizerMode.TRI_VIEW
                }
                EndoscopyViewportCanvas(
                    camera = activeCam,
                    telemetry = telemetry,
                    bands = smoothBands,
                    liveEnergy = liveEnergy,
                    stereoTilt = stereoTilt,
                    reverbWet = reverbWet,
                    reverbTimeSec = reverbTimeSec,
                    stereoWidth = stereoWidth,
                    isPlaying = isLiveSignal,
                    phaseSec = phaseSec,
                    compact = false,
                    textures = textures,
                    onClick = { onSelectViewMode(nextModeOnTap) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isLandscape) 128.dp else 186.dp),
                )
            }
        }
    }
}

@Composable
private fun EndoscopyModeChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else palette.surfaceCard.copy(alpha = 0.72f))
            .border(
                width = if (selected) 1.dp else 0.75.dp,
                color = if (selected) accent.copy(alpha = 0.85f) else palette.borderSubtle,
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else palette.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun EndoscopyViewportCanvas(
    camera: GastricCameraView,
    telemetry: AudioTelemetrySnapshot,
    bands: FloatArray,
    liveEnergy: Float,
    stereoTilt: Float,
    reverbWet: Float,
    reverbTimeSec: Float,
    stereoWidth: Float,
    isPlaying: Boolean,
    phaseSec: Float,
    compact: Boolean,
    textures: EndoscopyTextureBundle?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPreview = LocalInspectionMode.current

    // Compile AGSL RuntimeShader lazily on Android 13+ (API 33+) at runtime
    val agslHolder = remember(camera, isPreview) {
        if (!isPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { createAgslShaderHolder(camera) }.getOrNull()
        } else {
            null
        }
    }

    // Reusable paths & native Paint objects to keep 60fps drawing allocation-free
    val pathA = remember { Path() }
    val pathB = remember { Path() }
    val clipCirclePath = remember { Path() }
    val hudTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.06f
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ChassisDark)
            .clickable(onClick = onClick),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            val pad = if (compact) 2.5.dp.toPx() else 3.5.dp.toPx()
            val innerRect = Rect(pad, pad, w - pad, h - pad)

            // 1. Draw recessed dark screen interior clipped to chamfered monitor shape
            buildChamferedFramePath(pathA, innerRect, bevel = if (compact) 6.dp.toPx() else 9.dp.toPx())
            clipPath(pathA) {
                drawRect(color = ChassisDark)

                // 2. Biological Backdrop (Live AGSL GPU shader on API 33+, or Procedural Normal-Mapped Texture + Live Motion)
                val usedGpuShader = if (agslHolder != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    drawAgslBackdrop(
                        holder = agslHolder,
                        phaseSec = phaseSec,
                        energy = liveEnergy,
                        tilt = stereoTilt,
                        wet = reverbWet,
                        room = (reverbTimeSec / 5f).coerceIn(0.1f, 1f),
                        compact = compact,
                    )
                } else {
                    false
                }

                if (!usedGpuShader) {
                    drawProceduralBackdropFallback(
                        camera = camera,
                        textures = textures,
                        phaseSec = phaseSec,
                        energy = liveEnergy,
                        reverbWet = reverbWet,
                        compact = compact,
                    )
                }

                // 3. Camera-Specific Dynamic Biological & HUD Layers
                when (camera) {
                    GastricCameraView.ENDOSCOPY_SCAN -> {
                        drawEndoscopyScanDynamicAndHud(
                            rect = innerRect,
                            telemetry = telemetry,
                            liveEnergy = liveEnergy,
                            reverbWet = reverbWet,
                            reverbTimeSec = reverbTimeSec,
                            stereoWidth = stereoWidth,
                            isPlaying = isPlaying,
                            phaseSec = phaseSec,
                            compact = compact,
                            wavePath = pathB,
                            clipPathCircle = clipCirclePath,
                            textPaint = hudTextPaint,
                        )
                    }

                    GastricCameraView.PROBE_VIEW -> {
                        drawProbeViewDynamicAndHud(
                            rect = innerRect,
                            telemetry = telemetry,
                            bands = bands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbTimeSec = reverbTimeSec,
                            isPlaying = isPlaying,
                            phaseSec = phaseSec,
                            compact = compact,
                            wavePath = pathB,
                            auxPath = clipCirclePath,
                            textPaint = hudTextPaint,
                        )
                    }

                    GastricCameraView.GASTRIC_FLUID -> {
                        drawGastricFluidDynamicAndHud(
                            rect = innerRect,
                            telemetry = telemetry,
                            bands = bands,
                            liveEnergy = liveEnergy,
                            stereoTilt = stereoTilt,
                            reverbWet = reverbWet,
                            isPlaying = isPlaying,
                            phaseSec = phaseSec,
                            compact = compact,
                            wavePath = pathB,
                            clipPathCircle = clipCirclePath,
                            textPaint = hudTextPaint,
                        )
                    }
                }

                // Subtle CRT / endoscopic optical scanlines & peripheral vignette
                drawMedicalOpticsOverlay(innerRect, compact)
            }

            // 4. Chamfered Metallic Hardware Medical Monitor Bezel
            drawMedicalHardwareBezel(
                outerW = w,
                outerH = h,
                innerRect = innerRect,
                bevel = if (compact) 6.dp.toPx() else 9.dp.toPx(),
                accent = when (camera) {
                    GastricCameraView.ENDOSCOPY_SCAN -> HudMint
                    GastricCameraView.PROBE_VIEW -> HudGold
                    GastricCameraView.GASTRIC_FLUID -> HudCyan
                },
                framePath = pathA,
                compact = compact,
            )
        }
    }
}

// =============================================================================
// VIEW 01: 医疗胃镜诊断 / Medical Endoscopy Scan (Mint-Cyan Diagnostic HUD)
// =============================================================================

private fun DrawScope.drawEndoscopyScanDynamicAndHud(
    rect: Rect,
    telemetry: AudioTelemetrySnapshot,
    liveEnergy: Float,
    reverbWet: Float,
    reverbTimeSec: Float,
    stereoWidth: Float,
    isPlaying: Boolean,
    phaseSec: Float,
    compact: Boolean,
    wavePath: Path,
    clipPathCircle: Path,
    textPaint: Paint,
) {
    val cx = rect.center.x
    val cy = rect.center.y
    val minDim = min(rect.width, rect.height)
    val hudRadius = minDim * if (compact) 0.38f else 0.39f

    // Dynamic peristaltic light wave ring pulsing inward through gastric lumen
    val peristalsisT = (phaseSec * 0.42f) % 1f
    val waveR = hudRadius * (1.55f - peristalsisT * 1.15f)
    val waveAlpha = sin(peristalsisT * PI.toFloat()).coerceIn(0f, 1f) * (0.09f + liveEnergy * 0.14f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, Color(0xFFFFB8B0).copy(alpha = waveAlpha), Color.Transparent),
            center = Offset(cx, cy),
            radius = (waveR * 1.18f).coerceAtLeast(1f),
        ),
        radius = waveR,
        center = Offset(cx, cy),
    )

    // Subtle dark optical scope edge vignette around left/right outside the circular mucosa
    drawRect(
        brush = Brush.radialGradient(
            0.0f to Color.Transparent,
            0.62f to Color.Transparent,
            0.90f to Color(0x9906080B),
            1.0f to Color(0xEE040609),
            center = Offset(cx, cy),
            radius = max(rect.width * 0.56f, rect.height * 0.72f),
        ),
        topLeft = rect.topLeft,
        size = rect.size,
    )

    // Clipped inner translucent diagnostic coordinate grid (Cartesian + subtle polar cross)
    clipPathCircle.reset()
    clipPathCircle.addOval(Rect(cx - hudRadius, cy - hudRadius, cx + hudRadius, cy + hudRadius))
    clipPath(clipPathCircle) {
        // Soft mint scanner interior wash
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    HudMint.copy(alpha = 0.04f + liveEnergy * 0.05f),
                    HudMint.copy(alpha = 0.10f),
                ),
                center = Offset(cx, cy),
                radius = hudRadius,
            ),
            radius = hudRadius,
            center = Offset(cx, cy),
        )

        val gridSteps = if (compact) 6 else 8
        val step = (hudRadius * 2f) / gridSteps
        val gridAlpha = 0.24f
        for (i in 1 until gridSteps) {
            val offset = -hudRadius + i * step
            val isAxis = i == gridSteps / 2
            val alpha = if (isAxis) 0.42f else gridAlpha
            val sw = if (isAxis) 0.9.dp.toPx() else 0.55.dp.toPx()
            drawLine(
                color = HudMint.copy(alpha = alpha),
                start = Offset(cx + offset, cy - hudRadius),
                end = Offset(cx + offset, cy + hudRadius),
                strokeWidth = sw,
            )
            drawLine(
                color = HudMint.copy(alpha = alpha),
                start = Offset(cx - hudRadius, cy + offset),
                end = Offset(cx + hudRadius, cy + offset),
                strokeWidth = sw,
            )
        }

        // Subtle sweeping ultrasonic scan arc
        val sweepAngleDeg = (phaseSec * 44f) % 360f
        rotate(degrees = sweepAngleDeg, pivot = Offset(cx, cy)) {
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.78f to Color.Transparent,
                    0.96f to HudMint.copy(alpha = 0.14f + liveEnergy * 0.14f),
                    1.0f to HudMintBright.copy(alpha = 0.36f),
                    center = Offset(cx, cy),
                ),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = true,
                topLeft = Offset(cx - hudRadius, cy - hudRadius),
                size = Size(hudRadius * 2f, hudRadius * 2f),
            )
        }
    }

    // Concentric double diagnostic rings + thick curved glowing brackets
    val ringPulse = 1f + liveEnergy * 0.03f * (0.5f + stereoWidth * 0.5f)
    val outerR = hudRadius * 1.07f * ringPulse
    drawCircle(
        color = HudMint.copy(alpha = 0.35f),
        radius = outerR,
        center = Offset(cx, cy),
        style = Stroke(width = 0.85.dp.toPx()),
    )
    drawCircle(
        color = HudMintBright.copy(alpha = 0.72f),
        radius = hudRadius,
        center = Offset(cx, cy),
        style = Stroke(width = 1.25.dp.toPx()),
    )

    // Left & right thick curved caliper arcs (signature feature of Version 01!)
    val arcR = hudRadius * 1.035f
    val arcStrokeGlow = Stroke(width = if (compact) 3.5.dp.toPx() else 5.dp.toPx(), cap = StrokeCap.Round)
    val arcStrokeCore = Stroke(width = if (compact) 1.6.dp.toPx() else 2.2.dp.toPx(), cap = StrokeCap.Round)
    for (startDeg in floatArrayOf(132f, -48f)) {
        drawArc(
            color = HudMint.copy(alpha = 0.36f),
            startAngle = startDeg,
            sweepAngle = 96f,
            useCenter = false,
            topLeft = Offset(cx - arcR, cy - arcR),
            size = Size(arcR * 2f, arcR * 2f),
            style = arcStrokeGlow,
        )
        drawArc(
            color = HudMintBright.copy(alpha = 0.92f),
            startAngle = startDeg,
            sweepAngle = 96f,
            useCenter = false,
            topLeft = Offset(cx - arcR, cy - arcR),
            size = Size(arcR * 2f, arcR * 2f),
            style = arcStrokeCore,
        )
    }

    // 4 cardinal alignment micro-triangles (N, S, E, W)
    val triSize = if (compact) 3.dp.toPx() else 4.2.dp.toPx()
    val triDist = outerR + triSize * 0.8f
    drawCardinalTriangle(Offset(cx, cy - triDist), triSize, 90f, HudMintBright, wavePath)
    drawCardinalTriangle(Offset(cx, cy + triDist), triSize, -90f, HudMintBright, wavePath)
    drawCardinalTriangle(Offset(cx - triDist, cy), triSize, 0f, HudMintBright, wavePath)
    drawCardinalTriangle(Offset(cx + triDist, cy), triSize, 180f, HudMintBright, wavePath)

    // Live Glowing Mint-Cyan Horizontal Acoustic Trace (piercing reticle center -> right margin!)
    val traceStartX = cx - hudRadius * 0.32f
    val traceEndX = rect.right - (if (compact) 8.dp.toPx() else 20.dp.toPx())
    val traceW = (traceEndX - traceStartX).coerceAtLeast(10f)
    val scopeL = telemetry.scopeL
    val scopeR = telemetry.scopeR
    val sampleCount = min(scopeL.size, scopeR.size)
    val points = if (compact) 48 else 72
    val maxAmp = rect.height * (if (compact) 0.27f else 0.29f) * (0.72f + reverbWet * 0.48f)

    wavePath.reset()
    for (i in 0 until points) {
        val u = i.toFloat() / (points - 1)
        val x = traceStartX + u * traceW
        // Envelope gently tucks in at extreme start/end and amplifies cleanly across reticle & right side
        val env = sin(u * PI.toFloat()).pow(0.42f)
        val sample = if (isPlaying && sampleCount >= 8) {
            val idxF = u * (sampleCount - 1)
            val i0 = idxF.toInt().coerceIn(0, sampleCount - 1)
            val i1 = (i0 + 1).coerceAtMost(sampleCount - 1)
            val frac = idxF - i0
            val m0 = (scopeL[i0] + scopeR[i0]) * 0.5f
            val m1 = (scopeL[i1] + scopeR[i1]) * 0.5f
            (m0 + (m1 - m0) * frac) * 1.45f
        } else {
            // Calm resting bio-peristalsis heartbeat ECG-like ripple
            val t = u * 9f - phaseSec * 2.4f
            (sin(t * 2.1f) * 0.22f + sin(t * 5.7f) * 0.14f) * exp(-((u - 0.52f) * 3.2f).pow(2))
        }
        val y = cy - (sample * env * maxAmp).coerceIn(-rect.height * 0.40f, rect.height * 0.40f)
        if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
    }

    // Horizontal baseline laser guide
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, HudMint.copy(alpha = 0.5f), HudMint.copy(alpha = 0.25f)),
            startX = traceStartX,
            endX = traceEndX,
        ),
        start = Offset(traceStartX, cy),
        end = Offset(traceEndX, cy),
        strokeWidth = 0.75.dp.toPx(),
    )
    // Outer mint bloom glow
    drawPath(
        path = wavePath,
        color = HudMint.copy(alpha = 0.34f),
        style = Stroke(width = if (compact) 4.dp.toPx() else 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    // Mid bright mint stroke
    drawPath(
        path = wavePath,
        color = HudMint.copy(alpha = 0.85f),
        style = Stroke(width = if (compact) 1.6.dp.toPx() else 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    // White-mint razor hot core
    drawPath(
        path = wavePath,
        color = Color(0xFFE6FFF7).copy(alpha = 0.92f),
        style = Stroke(width = 0.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Side Vertical Telemetry Bars & Medical Text Readouts
    val lvlL = AudioTelemetrySnapshot.normalizedMeterLevel(telemetry.peakL * 0.7f + telemetry.rmsL * 0.3f)
    val lvlR = AudioTelemetrySnapshot.normalizedMeterLevel(telemetry.peakR * 0.7f + telemetry.rmsR * 0.3f)
    if (!compact) {
        val barH = rect.height * 0.38f
        drawVerticalTelemetryGauge(
            x = rect.left + 11.dp.toPx(),
            topY = cy - barH * 0.5f,
            barW = 3.2.dp.toPx(),
            barH = barH,
            level = if (isPlaying) lvlL else 0.28f + 0.08f * sin(phaseSec * 1.4f),
            accent = HudMint,
            bright = HudMintBright,
            ticksRight = true,
        )
        drawVerticalTelemetryGauge(
            x = rect.right - 14.dp.toPx(),
            topY = cy - barH * 0.5f,
            barW = 2.6.dp.toPx(),
            barH = barH,
            level = if (isPlaying) lvlR else 0.24f + 0.08f * cos(phaseSec * 1.2f),
            accent = HudMint.copy(alpha = 0.85f),
            bright = HudMintBright,
            ticksRight = false,
        )

        val phVal = (1.5f - liveEnergy * 0.12f).coerceIn(1.2f, 1.8f)
        val presMmHg = (14f + liveEnergy * 18f + reverbWet * 6f).roundToInt()
        drawHudText(textPaint, "CAMERA 01", rect.left + 9.dp.toPx(), rect.top + 13.dp.toPx(), 8.5.sp.toPx(), Color(0xFFD6F5EC))
        drawHudText(
            textPaint,
            String.format(Locale.US, "pH %.1f", phVal),
            rect.left + 9.dp.toPx(),
            rect.top + 23.dp.toPx(),
            8.sp.toPx(),
            HudMint.copy(alpha = 0.88f),
        )
        drawHudText(
            textPaint,
            String.format(Locale.US, "pH %.1f", phVal),
            rect.left + 9.dp.toPx(),
            rect.bottom - 16.dp.toPx(),
            7.8.sp.toPx(),
            Color(0xFFAAD8CC),
        )
        drawHudText(
            textPaint,
            "PRES ${presMmHg}mmHg",
            rect.left + 9.dp.toPx(),
            rect.bottom - 6.dp.toPx(),
            7.8.sp.toPx(),
            HudMint.copy(alpha = 0.85f),
        )

        val rightTag = String.format(Locale.US, "RVB %.1fs", reverbTimeSec)
        drawHudTextRight(textPaint, rightTag, rect.right - 9.dp.toPx(), rect.top + 13.dp.toPx(), 8.sp.toPx(), Color(0xFFCFE8E1))
        val statusRight = if (isPlaying) "REC ●" else "STBY"
        drawHudTextRight(
            textPaint,
            statusRight,
            rect.right - 9.dp.toPx(),
            rect.bottom - 7.dp.toPx(),
            8.sp.toPx(),
            if (isPlaying) HudMintBright else Color(0xFF8EA8A0),
        )
    } else {
        drawHudText(textPaint, "CAM 01 · pH 1.5", rect.left + 6.dp.toPx(), rect.top + 11.dp.toPx(), 7.2.sp.toPx(), HudMintBright.copy(alpha = 0.9f))
        drawHudTextRight(textPaint, "SCAN", rect.right - 6.dp.toPx(), rect.bottom - 5.dp.toPx(), 6.8.sp.toPx(), HudMint.copy(alpha = 0.78f))
    }
}

// =============================================================================
// VIEW 02: 微创探针视角 / Probe View & Scan (Amber-Gold & Ice-Cyan HUD)
// =============================================================================

private fun DrawScope.drawProbeViewDynamicAndHud(
    rect: Rect,
    telemetry: AudioTelemetrySnapshot,
    bands: FloatArray,
    liveEnergy: Float,
    stereoTilt: Float,
    reverbTimeSec: Float,
    isPlaying: Boolean,
    phaseSec: Float,
    compact: Boolean,
    wavePath: Path,
    auxPath: Path,
    textPaint: Paint,
) {
    val cx = rect.left + rect.width * (if (compact) 0.48f else 0.49f)
    val cy = rect.center.y
    val minDim = min(rect.width, rect.height)

    // Subtle dark optical scope edge mask + faint starfield sensor dust on outer right field
    drawRect(
        brush = Brush.radialGradient(
            0.0f to Color.Transparent,
            0.48f to Color.Transparent,
            0.84f to Color(0xCC06070A),
            1.0f to Color(0xF5040508),
            center = Offset(cx, cy),
            radius = minDim * 0.96f,
        ),
        topLeft = rect.topLeft,
        size = rect.size,
    )

    // Volumetric glowing warm-white LED spotlight beam radiating from probe tip into cavity
    val tipJitterX = sin(phaseSec * 1.6f) * 1.5.dp.toPx() + stereoTilt * 2.5.dp.toPx()
    val tipJitterY = cos(phaseSec * 1.3f) * 1.2.dp.toPx() - liveEnergy * 1.5.dp.toPx()
    val tipPos = Offset(cx + tipJitterX, cy + tipJitterY)
    val beamR = minDim * (0.48f + liveEnergy * 0.12f)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFFFFF8F0).copy(alpha = 0.78f + liveEnergy * 0.14f),
            0.22f to Color(0xFFFFCBA8).copy(alpha = 0.42f + liveEnergy * 0.10f),
            0.55f to Color(0xFFD66A62).copy(alpha = 0.14f),
            1.0f to Color.Transparent,
            center = tipPos,
            radius = beamR,
        ),
        radius = beamR,
        center = tipPos,
        blendMode = BlendMode.Screen,
    )

    // 3D Minimally Invasive Optical Probe entering from mid-left toward center focal point
    drawOpticalEndoscopyProbe(
        rect = rect,
        tipPos = tipPos,
        liveEnergy = liveEnergy,
        compact = compact,
        shaftPath = auxPath,
    )

    // Center Amber-Gold Circular Radar Reticle around Probe Tip
    val reticleR = minDim * (if (compact) 0.34f else 0.35f)
    val sweepDeg = (phaseSec * 52f) % 360f
    rotate(degrees = sweepDeg, pivot = tipPos) {
        drawArc(
            brush = Brush.sweepGradient(
                0.0f to Color.Transparent,
                0.72f to Color.Transparent,
                0.95f to HudGold.copy(alpha = 0.34f + liveEnergy * 0.18f),
                1.0f to HudGoldBright.copy(alpha = 0.65f),
                center = tipPos,
            ),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = true,
            topLeft = Offset(tipPos.x - reticleR, tipPos.y - reticleR),
            size = Size(reticleR * 2f, reticleR * 2f),
        )
    }

    drawCircle(
        color = HudGold.copy(alpha = 0.30f),
        radius = reticleR * 1.07f,
        center = tipPos,
        style = Stroke(width = 0.75.dp.toPx()),
    )
    drawCircle(
        color = HudGoldBright.copy(alpha = 0.84f),
        radius = reticleR,
        center = tipPos,
        style = Stroke(width = 1.3.dp.toPx()),
    )
    drawCircle(
        color = HudGold.copy(alpha = 0.45f),
        radius = reticleR * 0.68f,
        center = tipPos,
        style = Stroke(width = 0.75.dp.toPx()),
    )
    // Perimeter degree calibration ticks on radar ring
    val tickCount = 24
    for (t in 0 until tickCount) {
        val ang = (t.toFloat() / tickCount) * 2f * PI.toFloat()
        val inner = reticleR * if (t % 6 == 0) 0.88f else 0.94f
        drawLine(
            color = HudGoldBright.copy(alpha = if (t % 6 == 0) 0.78f else 0.35f),
            start = Offset(tipPos.x + cos(ang) * inner, tipPos.y + sin(ang) * inner),
            end = Offset(tipPos.x + cos(ang) * reticleR, tipPos.y + sin(ang) * reticleR),
            strokeWidth = if (t % 6 == 0) 1.1.dp.toPx() else 0.6.dp.toPx(),
        )
    }

    // Dual-Layer High-Density Blue + Gold Acoustic Spectrum Ribbon extending from Probe Tip -> Right Edge!
    val ribStartX = tipPos.x + reticleR * 0.14f
    val ribEndX = rect.right - (if (compact) 5.dp.toPx() else 10.dp.toPx())
    val ribW = (ribEndX - ribStartX).coerceAtLeast(10f)
    val ribPoints = if (compact) 42 else 68
    val maxRibH = rect.height * (if (compact) 0.34f else 0.35f)
    val scopeL = telemetry.scopeL
    val scopeR = telemetry.scopeR
    val sampleN = min(scopeL.size, scopeR.size)

    // Layer A (Back): Cool Ice-Blue / Cyan harmonic envelope spikes
    drawSymmetricDualRibbon(
        startX = ribStartX,
        width = ribW,
        centerY = cy,
        maxHalfH = maxRibH,
        pointCount = ribPoints,
        path = wavePath,
        fillBrush = Brush.verticalGradient(
            colors = listOf(
                HudCyan.copy(alpha = 0.65f),
                HudBlue.copy(alpha = 0.28f),
                HudCyan.copy(alpha = 0.65f),
            ),
            startY = cy - maxRibH,
            endY = cy + maxRibH,
        ),
        strokeColor = HudCyanBright.copy(alpha = 0.86f),
        strokeWidthPx = 0.9.dp.toPx(),
        amplitudeAt = { u ->
            val bandIdx = (u * (bands.size - 1)).toInt().coerceIn(0, bands.lastIndex)
            val bVal = bands[bandIdx]
            val scopeVal = if (isPlaying && sampleN >= 8) {
                val si = (u * (sampleN - 1)).toInt().coerceIn(0, sampleN - 1)
                abs(scopeL[si] - scopeR[si]) * 0.7f + abs(scopeL[si] + scopeR[si]) * 0.45f
            } else {
                0.18f + 0.12f * abs(sin(u * 26f - phaseSec * 2.1f))
            }
            val spike = 0.52f + 0.48f * abs(sin(u * 42f + phaseSec * 3.8f))
            ((bVal * 0.65f + scopeVal * 0.55f) * spike * sin(u * PI.toFloat()).pow(0.28f)).coerceIn(0.04f, 1f)
        },
    )

    // Layer B (Front): Sharp Amber-Gold transient waveform spikes
    drawSymmetricDualRibbon(
        startX = ribStartX,
        width = ribW,
        centerY = cy,
        maxHalfH = maxRibH * 0.82f,
        pointCount = ribPoints,
        path = wavePath,
        fillBrush = Brush.verticalGradient(
            colors = listOf(
                HudGoldBright.copy(alpha = 0.85f),
                HudGold.copy(alpha = 0.35f),
                HudGoldBright.copy(alpha = 0.85f),
            ),
            startY = cy - maxRibH * 0.82f,
            endY = cy + maxRibH * 0.82f,
        ),
        strokeColor = Color(0xFFFFF4C2).copy(alpha = 0.92f),
        strokeWidthPx = 0.85.dp.toPx(),
        amplitudeAt = { u ->
            val bandIdx = ((1f - u) * (bands.size - 1)).toInt().coerceIn(0, bands.lastIndex)
            val bVal = bands[bandIdx]
            val scopeVal = if (isPlaying && sampleN >= 8) {
                val si = (u * (sampleN - 1)).toInt().coerceIn(0, sampleN - 1)
                abs(scopeL[si] + scopeR[si]) * 0.62f
            } else {
                0.14f + 0.14f * abs(cos(u * 34f + phaseSec * 2.6f))
            }
            val spike = 0.42f + 0.58f * abs(sin(u * 55f - phaseSec * 4.6f))
            ((bVal * 0.55f + scopeVal * 0.65f) * spike * sin(u * PI.toFloat()).pow(0.32f)).coerceIn(0.03f, 0.95f)
        },
    )

    // Center golden baseline laser
    drawLine(
        color = HudGoldBright.copy(alpha = 0.72f),
        start = Offset(ribStartX, cy),
        end = Offset(ribEndX, cy),
        strokeWidth = 0.8.dp.toPx(),
    )

    if (!compact) {
        // Left Telemetry Column: Top Mini Radar + Mid Vertical Gold Meter + Bottom Target Reticle
        val dialR = (rect.height * 0.125f).coerceIn(12.dp.toPx(), 20.dp.toPx())
        val leftColX = rect.left + dialR + 9.dp.toPx()
        drawMiniRadarDial(
            center = Offset(leftColX, rect.top + dialR + 8.dp.toPx()),
            radius = dialR,
            sweepDeg = (phaseSec * 70f) % 360f,
            accent = HudGold,
        )
        val meterTop = rect.top + dialR * 2f + 16.dp.toPx()
        val meterBottom = rect.bottom - dialR * 2f - 16.dp.toPx()
        if (meterBottom > meterTop + 14.dp.toPx()) {
            val lvl = AudioTelemetrySnapshot.normalizedMeterLevel(max(telemetry.peakL, telemetry.peakR))
            drawVerticalTelemetryGauge(
                x = rect.left + 11.dp.toPx(),
                topY = meterTop,
                barW = 3.2.dp.toPx(),
                barH = meterBottom - meterTop,
                level = if (isPlaying) lvl else 0.34f + 0.1f * sin(phaseSec * 1.5f),
                accent = HudGold,
                bright = HudGoldBright,
                ticksRight = true,
            )
        }
        drawMiniTargetDial(
            center = Offset(leftColX, rect.bottom - dialR - 8.dp.toPx()),
            radius = dialR,
            dotOffsetNorm = Offset(stereoTilt * 0.55f, (liveEnergy - 0.35f).coerceIn(-0.5f, 0.5f)),
            accent = HudGold,
        )

        // Top-Right Mini Dual-Tone Spectrogram Window
        val miniW = (rect.width * 0.17f).coerceIn(50.dp.toPx(), 78.dp.toPx())
        val miniH = (rect.height * 0.16f).coerceIn(18.dp.toPx(), 28.dp.toPx())
        val miniRect = Rect(rect.right - miniW - 8.dp.toPx(), rect.top + 7.dp.toPx(), rect.right - 8.dp.toPx(), rect.top + 7.dp.toPx() + miniH)
        drawRect(color = Color(0xAA080C12), topLeft = miniRect.topLeft, size = miniRect.size)
        drawRect(color = HudCyan.copy(alpha = 0.42f), topLeft = miniRect.topLeft, size = miniRect.size, style = Stroke(0.75.dp.toPx()))
        val miniCols = 14
        val colStep = (miniRect.width - 4.dp.toPx()) / miniCols
        for (c in 0 until miniCols) {
            val b = bands[(c * bands.size / miniCols).coerceIn(0, bands.lastIndex)]
            val bh = (miniRect.height - 4.dp.toPx()) * b.coerceIn(0.1f, 0.95f)
            val bx = miniRect.left + 2.dp.toPx() + c * colStep
            drawRect(
                color = if (c % 2 == 0) HudCyan.copy(alpha = 0.78f) else HudGoldBright.copy(alpha = 0.82f),
                topLeft = Offset(bx, miniRect.bottom - 2.dp.toPx() - bh),
                size = Size((colStep * 0.66f).coerceAtLeast(1.2.dp.toPx()), bh),
            )
        }

        // Bottom Scan Progress / Depth Bar
        val progW = rect.width * 0.42f
        val progH = 4.dp.toPx()
        val progLeft = cx - progW * 0.42f
        val progTop = rect.bottom - 10.dp.toPx()
        drawRoundRect(
            color = Color(0x661C222D),
            topLeft = Offset(progLeft, progTop),
            size = Size(progW, progH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        val scanFill = ((0.38f + (reverbTimeSec / 5f) * 0.35f + liveEnergy * 0.25f)
            .coerceIn(0.18f, 0.98f)) * progW
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(HudGoldDim, HudGold, HudGoldBright),
                startX = progLeft,
                endX = progLeft + scanFill,
            ),
            topLeft = Offset(progLeft, progTop),
            size = Size(scanFill, progH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        drawHudText(
            textPaint,
            "PROBE 02",
            progLeft + progW + 6.dp.toPx(),
            progTop + progH,
            7.2.sp.toPx(),
            HudGoldBright.copy(alpha = 0.85f),
        )
    } else {
        drawHudText(textPaint, "PROBE 02", rect.left + 6.dp.toPx(), rect.top + 11.dp.toPx(), 7.2.sp.toPx(), HudGoldBright.copy(alpha = 0.9f))
    }
}

private fun DrawScope.drawOpticalEndoscopyProbe(
    rect: Rect,
    tipPos: Offset,
    liveEnergy: Float,
    compact: Boolean,
    shaftPath: Path,
) {
    val startX = rect.left - 6.dp.toPx()
    val startY = rect.top + rect.height * 0.56f
    val dx = tipPos.x - startX
    val dy = tipPos.y - startY
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    val baseHalfW = rect.height * (if (compact) 0.088f else 0.085f)
    val tipHalfW = rect.height * (if (compact) 0.032f else 0.028f)

    // Tapered metallic shaft silhouette
    shaftPath.reset()
    shaftPath.moveTo(startX + nx * baseHalfW, startY + ny * baseHalfW)
    shaftPath.lineTo(tipPos.x + nx * tipHalfW, tipPos.y + ny * tipHalfW)
    shaftPath.lineTo(tipPos.x - nx * tipHalfW, tipPos.y - ny * tipHalfW)
    shaftPath.lineTo(startX - nx * baseHalfW, startY - ny * baseHalfW)
    shaftPath.close()

    // Soft cast shadow under the probe onto the lower mucosa
    drawLine(
        color = Color(0x88040203),
        start = Offset(startX - nx * baseHalfW * 0.9f, startY - ny * baseHalfW * 0.9f + 3.dp.toPx()),
        end = Offset(tipPos.x, tipPos.y + tipHalfW * 1.4f),
        strokeWidth = baseHalfW * 0.95f,
        cap = StrokeCap.Round,
    )

    // Cylindrical brushed dark titanium shading across the probe diameter
    val midX = (startX + tipPos.x) * 0.5f
    val midY = (startY + tipPos.y) * 0.5f
    val gradSpan = (baseHalfW + tipHalfW) * 0.55f
    drawPath(
        path = shaftPath,
        brush = Brush.linearGradient(
            0.00f to Color(0xFF141820),
            0.22f to Color(0xFF3E4756),
            0.34f to Color(0xFFD5DCE8), // crisp longitudinal metallic specular glint
            0.46f to Color(0xFF282E38),
            0.78f to Color(0xFF0A0D12),
            1.00f to Color(0xFF4F2224), // warm bounced mucosal light on lower rim
            start = Offset(midX + nx * gradSpan, midY + ny * gradSpan),
            end = Offset(midX - nx * gradSpan, midY - ny * gradSpan),
        ),
    )

    // Precision metallic collar band near tip
    val collarT = 0.87f
    val cX = startX + dx * collarT
    val cY = startY + dy * collarT
    val collarHalfW = baseHalfW + (tipHalfW - baseHalfW) * collarT
    drawLine(
        color = Color(0xFFBAC4D4).copy(alpha = 0.72f),
        start = Offset(cX + nx * collarHalfW, cY + ny * collarHalfW),
        end = Offset(cX - nx * collarHalfW, cY - ny * collarHalfW),
        strokeWidth = 1.6.dp.toPx(),
    )

    // Glowing optical fiber LED emitter tip
    drawCircle(
        color = Color(0xFF1E242E),
        radius = tipHalfW * 1.15f,
        center = tipPos,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFFFFF),
                Color(0xFFFFEAB5),
                HudGold.copy(alpha = 0.35f + liveEnergy * 0.35f),
                Color.Transparent,
            ),
            center = tipPos,
            radius = tipHalfW * 2.4f,
        ),
        radius = tipHalfW * 2.4f,
        center = tipPos,
    )
}

// =============================================================================
// VIEW 03: 胃液与蠕动监测 / Gastric Fluid & Motion Monitor (Golden Fluid + Dual HUD)
// =============================================================================

private fun DrawScope.drawGastricFluidDynamicAndHud(
    rect: Rect,
    telemetry: AudioTelemetrySnapshot,
    bands: FloatArray,
    liveEnergy: Float,
    stereoTilt: Float,
    reverbWet: Float,
    isPlaying: Boolean,
    phaseSec: Float,
    compact: Boolean,
    wavePath: Path,
    clipPathCircle: Path,
    textPaint: Paint,
) {
    val domeCx = rect.left + rect.width * (if (compact) 0.50f else 0.44f)
    val domeCy = rect.center.y
    val domeR = rect.height * (if (compact) 0.60f else 0.62f)

    // Clip animated sloshing golden gastric fluid, bubbles & droplets inside spherical endoscope lens!
    clipPathCircle.reset()
    clipPathCircle.addOval(Rect(domeCx - domeR, domeCy - domeR, domeCx + domeR, domeCy + domeR))

    clipPath(clipPathCircle) {
        val baseFluidY = domeCy + domeR * (0.04f - reverbWet * 0.08f)
        val tiltRad = stereoTilt * 0.16f + sin(phaseSec * 0.75f) * 0.045f
        val waveAmp = domeR * (0.055f + liveEnergy * 0.095f)

        // 1. Back translucent golden-amber fluid wave (depth layer)
        wavePath.reset()
        val fluidLeft = domeCx - domeR - 4f
        val fluidRight = domeCx + domeR + 4f
        val steps = 36
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = fluidLeft + u * (fluidRight - fluidLeft)
            val normX = (x - domeCx) / domeR
            val y = baseFluidY - domeR * 0.04f +
                normX * domeR * tiltRad * 0.65f +
                sin(normX * 4.2f - phaseSec * 1.9f + 1.1f) * waveAmp * 0.78f +
                cos(normX * 7.8f + phaseSec * 2.5f) * waveAmp * 0.25f
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
        wavePath.lineTo(fluidRight, domeCy + domeR + 4f)
        wavePath.lineTo(fluidLeft, domeCy + domeR + 4f)
        wavePath.close()
        drawPath(
            path = wavePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xB8C7851E),
                    Color(0xCC7B3B10),
                    Color(0xE8321107),
                ),
                startY = baseFluidY - waveAmp,
                endY = domeCy + domeR,
            ),
        )

        // 2. Front luminous golden-honey gastric fluid body + meniscus highlight curve
        wavePath.reset()
        val crestPoints = ArrayList<Offset>(steps + 1)
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = fluidLeft + u * (fluidRight - fluidLeft)
            val normX = (x - domeCx) / domeR
            val y = baseFluidY +
                normX * domeR * tiltRad +
                sin(normX * 3.6f + phaseSec * 2.25f) * waveAmp +
                sin(normX * 8.4f - phaseSec * 3.6f) * waveAmp * 0.30f
            crestPoints.add(Offset(x, y))
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
        wavePath.lineTo(fluidRight, domeCy + domeR + 4f)
        wavePath.lineTo(fluidLeft, domeCy + domeR + 4f)
        wavePath.close()

        drawPath(
            path = wavePath,
            brush = Brush.verticalGradient(
                0.00f to Color(0xD8E8B844),
                0.24f to Color(0xD4B87419),
                0.62f to Color(0xE6743211),
                1.00f to Color(0xF52A0D07),
                startY = baseFluidY - waveAmp,
                endY = domeCy + domeR,
            ),
        )

        // Subsurface sunlit golden caustic pool inside the fluid center
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x88FFE38F),
                    Color(0x44D99626),
                    Color.Transparent,
                ),
                center = Offset(domeCx - domeR * 0.15f, baseFluidY + domeR * 0.16f),
                radius = domeR * 0.62f,
            ),
            radius = domeR * 0.62f,
            center = Offset(domeCx - domeR * 0.15f, baseFluidY + domeR * 0.16f),
            blendMode = BlendMode.Screen,
        )

        // Glowing golden-cream meniscus foam crest line
        wavePath.reset()
        crestPoints.forEachIndexed { idx, pt ->
            if (idx == 0) wavePath.moveTo(pt.x, pt.y) else wavePath.lineTo(pt.x, pt.y)
        }
        drawPath(
            path = wavePath,
            color = Color(0xAAFFEBA6),
            style = Stroke(width = if (compact) 2.2.dp.toPx() else 3.2.dp.toPx(), cap = StrokeCap.Round),
        )
        drawPath(
            path = wavePath,
            color = Color(0xEEFFF8DC),
            style = Stroke(width = 0.9.dp.toPx(), cap = StrokeCap.Round),
        )

        // 3. Effervescent rising micro-bubbles inside the golden gastric fluid
        val bubbleCount = if (compact) 10 else 15
        for (b in 0 until bubbleCount) {
            val seed = b * 1.732f + 0.41f
            val bxNorm = sin(seed * 4.3f) * 0.72f + cos(phaseSec * 0.9f + seed) * 0.04f
            val riseFrac = ((phaseSec * (0.22f + (b % 4) * 0.06f + liveEnergy * 0.18f) + seed * 0.37f) % 1f)
            val bx = domeCx + bxNorm * domeR
            val by = (domeCy + domeR * 0.85f) - riseFrac * (domeR * 0.82f)
            if (by > baseFluidY - waveAmp * 0.4f) {
                val br = (1.1f + (b % 4) * 0.75f).dp.toPx() * (if (compact) 0.75f else 1.0f)
                drawCircle(
                    color = Color(0x55FFF0B8),
                    radius = br,
                    center = Offset(bx, by),
                    style = Stroke(width = 0.7.dp.toPx()),
                )
                drawCircle(
                    color = Color(0xCCFFFFFF),
                    radius = br * 0.32f,
                    center = Offset(bx - br * 0.32f, by - br * 0.32f),
                )
            }
        }

        // 4. Curved spherical glass dome upper highlight & glossy rim sheen
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color(0x99FFFDF9),
                0.28f to Color(0x44EAE2DC),
                0.62f to Color.Transparent,
                center = Offset(domeCx - domeR * 0.42f, domeCy - domeR * 0.56f),
                radius = domeR * 0.76f,
            ),
            radius = domeR * 0.76f,
            center = Offset(domeCx - domeR * 0.42f, domeCy - domeR * 0.56f),
        )

        // 5. Realistic 3D Glass Condensation Droplets perched on the inner endoscope lens!
        drawLensCondensationDroplets(
            domeCx = domeCx,
            domeCy = domeCy,
            domeR = domeR,
            compact = compact,
        )

        // Inner spherical glass rim shadow
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color.Transparent,
                0.78f to Color.Transparent,
                0.94f to Color(0x66060405),
                1.0f to Color(0xCC040507),
                center = Offset(domeCx, domeCy),
                radius = domeR,
            ),
            radius = domeR,
            center = Offset(domeCx, domeCy),
        )
    }

    // Crisp outer glass bezel ring on the dome
    drawCircle(
        color = Color(0x44FFFFFF),
        radius = domeR,
        center = Offset(domeCx, domeCy),
        style = Stroke(width = 0.9.dp.toPx()),
    )

    // --- MEDICAL HUD OVERLAY FOR VIEW 03 ---
    val minDim = min(rect.width, rect.height)
    val mainRingCenter = Offset(
        x = if (compact) domeCx else domeCx + domeR * 0.14f,
        y = domeCy + domeR * 0.02f,
    )
    val mainRingR = minDim * (if (compact) 0.27f else 0.25f)

    // Center Organic Audio-Deformed Golden Ripple Halo + Yellow Waveform
    val scopeL = telemetry.scopeL
    val scopeR = telemetry.scopeR
    val sampleN = min(scopeL.size, scopeR.size)
    val ringPts = 64
    wavePath.reset()
    for (i in 0..ringPts) {
        val idx = i % ringPts
        val theta = (idx.toFloat() / ringPts) * 2f * PI.toFloat()
        val s = if (isPlaying && sampleN >= 8) {
            val si = (idx * sampleN / ringPts).coerceIn(0, sampleN - 1)
            (scopeL[si] + scopeR[si]) * 0.5f
        } else {
            0.16f * sin(theta * 5f + phaseSec * 2.2f) + 0.08f * cos(theta * 3f - phaseSec * 1.4f)
        }
        val organicWarp = 1f + 0.09f * sin(theta * 4f + phaseSec * 1.8f) + s * (0.24f + liveEnergy * 0.15f)
        val r = mainRingR * organicWarp
        val px = mainRingCenter.x + cos(theta) * r
        val py = mainRingCenter.y + sin(theta) * r
        if (i == 0) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
    }
    wavePath.close()
    drawPath(
        path = wavePath,
        color = HudGold.copy(alpha = 0.28f),
        style = Stroke(width = if (compact) 4.dp.toPx() else 5.5.dp.toPx()),
    )
    drawPath(
        path = wavePath,
        color = HudGoldBright.copy(alpha = 0.88f),
        style = Stroke(width = 1.3.dp.toPx()),
    )
    // Thin inner concentric calibration circle + faint golden reticle ring
    drawCircle(
        color = HudGold.copy(alpha = 0.34f),
        radius = mainRingR * 1.24f,
        center = mainRingCenter,
        style = Stroke(width = 0.7.dp.toPx()),
    )
    // Bright golden horizontal waveform inside center ring
    drawHorizontalMiniWaveform(
        startX = mainRingCenter.x - mainRingR * 0.82f,
        width = mainRingR * 1.64f,
        centerY = mainRingCenter.y,
        maxAmp = mainRingR * 0.44f,
        telemetry = telemetry,
        isPlaying = isPlaying,
        phaseSec = phaseSec,
        phaseOffset = 0f,
        glowColor = HudGold,
        coreColor = Color(0xFFFFF6C9),
        path = wavePath,
    )

    if (!compact) {
        // Right Circular Dual-Ring AMPLITUDE Gauge (Cyan + Gold segmented ticks + live cyan waveform!)
        val ampR = (minDim * 0.23f).coerceAtLeast(24.dp.toPx())
        val ampCenter = Offset(rect.right - ampR - 22.dp.toPx(), domeCy + 2.dp.toPx())
        drawAmplitudeGaugeRing(
            center = ampCenter,
            radius = ampR,
            telemetry = telemetry,
            liveEnergy = liveEnergy,
            reverbWet = reverbWet,
            isPlaying = isPlaying,
            phaseSec = phaseSec,
            path = wavePath,
        )
        drawHudTextCentered(
            textPaint,
            "AMPLITUDE",
            ampCenter.x,
            ampCenter.y - ampR - 5.dp.toPx(),
            6.8.sp.toPx(),
            HudCyanBright.copy(alpha = 0.86f),
        )

        // Top-Right LIQUID MOTION golden horizontal strip
        val stripW = (rect.width * 0.22f).coerceIn(66.dp.toPx(), 106.dp.toPx())
        val stripLeft = rect.right - stripW - 10.dp.toPx()
        val stripY = rect.top + 19.dp.toPx()
        drawHudText(textPaint, "LIQUID MOTION", stripLeft, rect.top + 11.dp.toPx(), 6.8.sp.toPx(), Color(0xFFD5DCE6))
        drawHorizontalMiniWaveform(
            startX = stripLeft,
            width = stripW,
            centerY = stripY,
            maxAmp = 6.dp.toPx(),
            telemetry = telemetry,
            isPlaying = isPlaying,
            phaseSec = phaseSec,
            phaseOffset = 2.1f,
            glowColor = HudGold,
            coreColor = HudGoldBright,
            path = wavePath,
        )

        // Bottom-Right 16-Bar Cyan Frequency Spectrum Histogram
        val histW = (rect.width * 0.29f).coerceIn(82.dp.toPx(), 140.dp.toPx())
        val histH = (rect.height * 0.16f).coerceIn(18.dp.toPx(), 30.dp.toPx())
        val histLeft = rect.right - histW - 14.dp.toPx()
        val histBottom = rect.bottom - 7.dp.toPx()
        val barCount = 16
        val gap = 1.6.dp.toPx()
        val bw = ((histW - gap * (barCount - 1)) / barCount).coerceAtLeast(1.5.dp.toPx())
        drawLine(
            color = HudCyan.copy(alpha = 0.35f),
            start = Offset(histLeft, histBottom),
            end = Offset(histLeft + histW, histBottom),
            strokeWidth = 0.75.dp.toPx(),
        )
        for (i in 0 until barCount) {
            val bVal = bands[(i * bands.size / barCount).coerceIn(0, bands.lastIndex)]
            val bh = (histH * bVal.coerceIn(0.10f, 1.0f)).coerceAtLeast(2.dp.toPx())
            val bx = histLeft + i * (bw + gap)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(HudCyanBright, HudCyan, HudBlue.copy(alpha = 0.55f)),
                    startY = histBottom - bh,
                    endY = histBottom,
                ),
                topLeft = Offset(bx, histBottom - bh),
                size = Size(bw, bh),
            )
        }

        // Left Telemetry Column (Mini Radar + Vertical Amber Bar + Bottom Target Dial)
        val dialR = (rect.height * 0.125f).coerceIn(12.dp.toPx(), 20.dp.toPx())
        val leftColX = rect.left + dialR + 9.dp.toPx()
        drawMiniRadarDial(
            center = Offset(leftColX, rect.top + dialR + 8.dp.toPx()),
            radius = dialR,
            sweepDeg = (phaseSec * 58f + 120f) % 360f,
            accent = HudGold,
        )
        val meterTop = rect.top + dialR * 2f + 16.dp.toPx()
        val meterBottom = rect.bottom - dialR * 2f - 16.dp.toPx()
        if (meterBottom > meterTop + 14.dp.toPx()) {
            drawVerticalTelemetryGauge(
                x = rect.left + 11.dp.toPx(),
                topY = meterTop,
                barW = 3.2.dp.toPx(),
                barH = meterBottom - meterTop,
                level = if (isPlaying) AudioTelemetrySnapshot.normalizedMeterLevel(telemetry.rmsL) else 0.42f,
                accent = HudGold,
                bright = HudGoldBright,
                ticksRight = true,
            )
            // Far-right companion vertical gauge
            drawVerticalTelemetryGauge(
                x = rect.right - 9.dp.toPx(),
                topY = meterTop,
                barW = 2.4.dp.toPx(),
                barH = meterBottom - meterTop,
                level = if (isPlaying) AudioTelemetrySnapshot.normalizedMeterLevel(telemetry.rmsR) else 0.36f,
                accent = HudGold,
                bright = HudGoldBright,
                ticksRight = false,
            )
        }
        drawMiniTargetDial(
            center = Offset(leftColX, rect.bottom - dialR - 8.dp.toPx()),
            radius = dialR,
            dotOffsetNorm = Offset(stereoTilt * 0.5f, sin(phaseSec * 1.1f) * 0.25f),
            accent = HudGold,
        )
    } else {
        // Compact Tri-View Tile: show sleek mini cyan spectrum bars in bottom-right & tag
        val histW = rect.width * 0.36f
        val histH = rect.height * 0.17f
        val histLeft = rect.right - histW - 6.dp.toPx()
        val histBottom = rect.bottom - 5.dp.toPx()
        val barCount = 10
        val gap = 1.2.dp.toPx()
        val bw = ((histW - gap * (barCount - 1)) / barCount).coerceAtLeast(1.2.dp.toPx())
        for (i in 0 until barCount) {
            val bVal = bands[(i * bands.size / barCount).coerceIn(0, bands.lastIndex)]
            val bh = (histH * bVal.coerceIn(0.12f, 1.0f)).coerceAtLeast(1.5.dp.toPx())
            drawRect(
                color = HudCyan.copy(alpha = 0.85f),
                topLeft = Offset(histLeft + i * (bw + gap), histBottom - bh),
                size = Size(bw, bh),
            )
        }
        drawHudText(textPaint, "FLUID 03", rect.left + 6.dp.toPx(), rect.top + 11.dp.toPx(), 7.2.sp.toPx(), HudCyanBright.copy(alpha = 0.9f))
    }
}

private fun DrawScope.drawLensCondensationDroplets(
    domeCx: Float,
    domeCy: Float,
    domeR: Float,
    compact: Boolean,
) {
    // Normalized (dx, dy, radiusFrac) droplets artfully distributed around the upper glass lens
    val droplets = if (compact) {
        arrayOf(
            floatArrayOf(-0.46f, -0.44f, 0.068f),
            floatArrayOf(-0.24f, -0.58f, 0.044f),
            floatArrayOf(0.10f, -0.52f, 0.072f),
            floatArrayOf(0.36f, -0.42f, 0.048f),
            floatArrayOf(-0.62f, -0.14f, 0.052f),
            floatArrayOf(-0.32f, -0.26f, 0.036f),
            floatArrayOf(0.52f, -0.16f, 0.042f),
        )
    } else {
        arrayOf(
            floatArrayOf(-0.48f, -0.48f, 0.070f),
            floatArrayOf(-0.26f, -0.60f, 0.046f),
            floatArrayOf(-0.08f, -0.34f, 0.034f),
            floatArrayOf(0.12f, -0.50f, 0.076f),
            floatArrayOf(0.35f, -0.44f, 0.048f),
            floatArrayOf(0.50f, -0.28f, 0.038f),
            floatArrayOf(-0.64f, -0.16f, 0.056f),
            floatArrayOf(-0.56f, 0.06f, 0.036f),
            floatArrayOf(-0.34f, -0.24f, 0.042f),
            floatArrayOf(0.24f, -0.66f, 0.032f),
            floatArrayOf(-0.18f, -0.14f, 0.026f),
            floatArrayOf(0.58f, -0.08f, 0.044f),
        )
    }

    for (d in droplets) {
        val x = domeCx + d[0] * domeR
        val y = domeCy + d[1] * domeR
        val r = d[2] * domeR
        // 1. Soft refractive contact shadow underneath droplet
        drawCircle(
            color = Color(0x66160A06),
            radius = r * 1.12f,
            center = Offset(x + r * 0.16f, y + r * 0.22f),
        )
        // 2. Translucent spherical water dome body with dark refractive edge
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color(0x55FFF8F0),
                0.55f to Color(0x44A86D58),
                0.86f to Color(0xAA4A2418),
                1.0f to Color(0xCCFFE5B8),
                center = Offset(x - r * 0.22f, y - r * 0.22f),
                radius = r,
            ),
            radius = r,
            center = Offset(x, y),
        )
        // 3. Inverted bottom-right warm caustic crescent
        drawArc(
            color = Color(0xBBFFE9BE),
            startAngle = 15f,
            sweepAngle = 78f,
            useCenter = false,
            topLeft = Offset(x - r * 0.78f, y - r * 0.78f),
            size = Size(r * 1.56f, r * 1.56f),
            style = Stroke(width = (r * 0.20f).coerceAtLeast(0.8f), cap = StrokeCap.Round),
        )
        // 4. Crisp top-left white glass specular dot
        drawCircle(
            color = Color(0xEEFFFFFF),
            radius = (r * 0.26f).coerceAtLeast(0.9f),
            center = Offset(x - r * 0.34f, y - r * 0.34f),
        )
    }
}

private fun DrawScope.drawAmplitudeGaugeRing(
    center: Offset,
    radius: Float,
    telemetry: AudioTelemetrySnapshot,
    liveEnergy: Float,
    reverbWet: Float,
    isPlaying: Boolean,
    phaseSec: Float,
    path: Path,
) {
    // Dark recessed circular disc
    drawCircle(
        color = Color(0xAA070B10),
        radius = radius * 1.04f,
        center = center,
    )
    // Segmented cyan radial tick perimeter
    val ticks = 40
    val activeTicks = ((0.28f + liveEnergy * 0.55f + reverbWet * 0.18f).coerceIn(0.18f, 1f) * ticks).toInt()
    for (i in 0 until ticks) {
        val ang = -PI.toFloat() * 0.5f + (i.toFloat() / ticks) * 2f * PI.toFloat()
        val isLit = i < activeTicks
        val innerR = radius * 0.80f
        val outerR = radius * 0.96f
        drawLine(
            color = if (isLit) HudCyanBright.copy(alpha = 0.88f) else HudCyan.copy(alpha = 0.22f),
            start = Offset(center.x + cos(ang) * innerR, center.y + sin(ang) * innerR),
            end = Offset(center.x + cos(ang) * outerR, center.y + sin(ang) * outerR),
            strokeWidth = 1.3.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
    // Outer golden diagnostic accent arcs
    val outerArcR = radius * 1.06f
    val rot = (phaseSec * 22f) % 360f
    drawArc(
        color = HudGoldBright.copy(alpha = 0.78f),
        startAngle = rot,
        sweepAngle = 72f,
        useCenter = false,
        topLeft = Offset(center.x - outerArcR, center.y - outerArcR),
        size = Size(outerArcR * 2f, outerArcR * 2f),
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
    )
    drawArc(
        color = HudCyan.copy(alpha = 0.65f),
        startAngle = rot + 180f,
        sweepAngle = 88f,
        useCenter = false,
        topLeft = Offset(center.x - outerArcR, center.y - outerArcR),
        size = Size(outerArcR * 2f, outerArcR * 2f),
        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round),
    )
    // Inner glowing cyan live waveform
    drawHorizontalMiniWaveform(
        startX = center.x - radius * 0.68f,
        width = radius * 1.36f,
        centerY = center.y,
        maxAmp = radius * 0.38f,
        telemetry = telemetry,
        isPlaying = isPlaying,
        phaseSec = phaseSec,
        phaseOffset = 1.2f,
        glowColor = HudCyan,
        coreColor = HudCyanBright,
        path = path,
    )
}

// =============================================================================
// SHARED MEDICAL HUD DRAWING PRIMITIVES
// =============================================================================

private fun DrawScope.drawSymmetricDualRibbon(
    startX: Float,
    width: Float,
    centerY: Float,
    maxHalfH: Float,
    pointCount: Int,
    path: Path,
    fillBrush: Brush,
    strokeColor: Color,
    strokeWidthPx: Float,
    amplitudeAt: (Float) -> Float,
) {
    path.reset()
    val amps = FloatArray(pointCount)
    for (i in 0 until pointCount) {
        val u = i.toFloat() / (pointCount - 1)
        amps[i] = amplitudeAt(u) * maxHalfH
        val x = startX + u * width
        val y = centerY - amps[i]
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    for (i in pointCount - 1 downTo 0) {
        val u = i.toFloat() / (pointCount - 1)
        val x = startX + u * width
        val y = centerY + amps[i]
        path.lineTo(x, y)
    }
    path.close()
    drawPath(path = path, brush = fillBrush)
    drawPath(path = path, color = strokeColor, style = Stroke(width = strokeWidthPx, join = StrokeJoin.Round))
}

private fun DrawScope.drawHorizontalMiniWaveform(
    startX: Float,
    width: Float,
    centerY: Float,
    maxAmp: Float,
    telemetry: AudioTelemetrySnapshot,
    isPlaying: Boolean,
    phaseSec: Float,
    phaseOffset: Float,
    glowColor: Color,
    coreColor: Color,
    path: Path,
) {
    val scopeL = telemetry.scopeL
    val scopeR = telemetry.scopeR
    val sampleN = min(scopeL.size, scopeR.size)
    val pts = 40
    path.reset()
    for (i in 0 until pts) {
        val u = i.toFloat() / (pts - 1)
        val x = startX + u * width
        val env = sin(u * PI.toFloat()).pow(0.55f)
        val v = if (isPlaying && sampleN >= 8) {
            val si = (u * (sampleN - 1)).toInt().coerceIn(0, sampleN - 1)
            ((scopeL[si] + scopeR[si]) * 0.72f)
        } else {
            sin(u * 18f - phaseSec * 3.1f + phaseOffset) * 0.42f *
                cos(u * 6.5f + phaseSec * 1.4f)
        }
        val y = centerY - (v * env * maxAmp).coerceIn(-maxAmp, maxAmp)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = glowColor.copy(alpha = 0.42f),
        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = path,
        color = coreColor.copy(alpha = 0.94f),
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawMiniRadarDial(
    center: Offset,
    radius: Float,
    sweepDeg: Float,
    accent: Color,
) {
    drawCircle(color = Color(0x9907090D), radius = radius, center = center)
    drawCircle(color = accent.copy(alpha = 0.42f), radius = radius, center = center, style = Stroke(0.8.dp.toPx()))
    drawCircle(color = accent.copy(alpha = 0.22f), radius = radius * 0.56f, center = center, style = Stroke(0.6.dp.toPx()))
    drawLine(
        color = accent.copy(alpha = 0.22f),
        start = Offset(center.x - radius, center.y),
        end = Offset(center.x + radius, center.y),
        strokeWidth = 0.5.dp.toPx(),
    )
    drawLine(
        color = accent.copy(alpha = 0.22f),
        start = Offset(center.x, center.y - radius),
        end = Offset(center.x, center.y + radius),
        strokeWidth = 0.5.dp.toPx(),
    )
    rotate(degrees = sweepDeg, pivot = center) {
        drawArc(
            brush = Brush.sweepGradient(
                0.0f to Color.Transparent,
                0.70f to Color.Transparent,
                0.98f to accent.copy(alpha = 0.46f),
                1.0f to accent.copy(alpha = 0.85f),
                center = center,
            ),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
        )
    }
}

private fun DrawScope.drawMiniTargetDial(
    center: Offset,
    radius: Float,
    dotOffsetNorm: Offset,
    accent: Color,
) {
    drawCircle(color = Color(0x9907090D), radius = radius, center = center)
    drawCircle(color = accent.copy(alpha = 0.44f), radius = radius, center = center, style = Stroke(0.8.dp.toPx()))
    drawCircle(color = accent.copy(alpha = 0.26f), radius = radius * 0.60f, center = center, style = Stroke(0.6.dp.toPx()))
    drawLine(
        color = accent.copy(alpha = 0.30f),
        start = Offset(center.x - radius * 0.85f, center.y),
        end = Offset(center.x + radius * 0.85f, center.y),
        strokeWidth = 0.6.dp.toPx(),
    )
    drawLine(
        color = accent.copy(alpha = 0.30f),
        start = Offset(center.x, center.y - radius * 0.85f),
        end = Offset(center.x, center.y + radius * 0.85f),
        strokeWidth = 0.6.dp.toPx(),
    )
    val dotPos = Offset(
        center.x + dotOffsetNorm.x.coerceIn(-0.7f, 0.7f) * radius,
        center.y + dotOffsetNorm.y.coerceIn(-0.7f, 0.7f) * radius,
    )
    drawCircle(color = accent.copy(alpha = 0.92f), radius = 2.dp.toPx(), center = dotPos)
}

private fun DrawScope.drawVerticalTelemetryGauge(
    x: Float,
    topY: Float,
    barW: Float,
    barH: Float,
    level: Float,
    accent: Color,
    bright: Color,
    ticksRight: Boolean,
) {
    val clamped = level.coerceIn(0.04f, 1f)
    drawRoundRect(
        color = Color(0x77161B24),
        topLeft = Offset(x, topY),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
    )
    val fillH = barH * clamped
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(bright, accent, accent.copy(alpha = 0.42f)),
            startY = topY + barH - fillH,
            endY = topY + barH,
        ),
        topLeft = Offset(x, topY + barH - fillH),
        size = Size(barW, fillH),
        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
    )
    val tickX0 = if (ticksRight) x + barW + 2.dp.toPx() else x - 2.dp.toPx()
    val dir = if (ticksRight) 1f else -1f
    for (t in 0..6) {
        val ty = topY + (t / 6f) * barH
        val len = if (t % 3 == 0) 4.dp.toPx() else 2.2.dp.toPx()
        drawLine(
            color = accent.copy(alpha = if (t % 3 == 0) 0.62f else 0.30f),
            start = Offset(tickX0, ty),
            end = Offset(tickX0 + dir * len, ty),
            strokeWidth = 0.7.dp.toPx(),
        )
    }
}

private fun DrawScope.drawCardinalTriangle(
    tip: Offset,
    sizePx: Float,
    angleDeg: Float,
    color: Color,
    path: Path,
) {
    val rad = angleDeg * (PI.toFloat() / 180f)
    val cosA = cos(rad)
    val sinA = sin(rad)
    val bx = tip.x - cosA * sizePx
    val by = tip.y - sinA * sizePx
    val px = -sinA * (sizePx * 0.65f)
    val py = cosA * (sizePx * 0.65f)
    path.reset()
    path.moveTo(tip.x, tip.y)
    path.lineTo(bx + px, by + py)
    path.lineTo(bx - px, by - py)
    path.close()
    drawPath(path = path, color = color.copy(alpha = 0.88f))
}

private fun buildChamferedFramePath(path: Path, rect: Rect, bevel: Float) {
    val b = bevel.coerceAtMost(min(rect.width, rect.height) * 0.24f)
    path.reset()
    path.moveTo(rect.left + b, rect.top)
    path.lineTo(rect.right - b, rect.top)
    path.lineTo(rect.right, rect.top + b)
    path.lineTo(rect.right, rect.bottom - b)
    path.lineTo(rect.right - b, rect.bottom)
    path.lineTo(rect.left + b, rect.bottom)
    path.lineTo(rect.left, rect.bottom - b)
    path.lineTo(rect.left, rect.top + b)
    path.close()
}

private fun DrawScope.drawMedicalOpticsOverlay(rect: Rect, compact: Boolean) {
    // Ultra-subtle medical scanlines
    val lineStep = if (compact) 4.5.dp.toPx() else 4.dp.toPx()
    var y = rect.top
    while (y < rect.bottom) {
        drawLine(
            color = Color(0x0D000000),
            start = Offset(rect.left, y),
            end = Offset(rect.right, y),
            strokeWidth = 1f,
        )
        y += lineStep
    }
}

private fun DrawScope.drawMedicalHardwareBezel(
    outerW: Float,
    outerH: Float,
    innerRect: Rect,
    bevel: Float,
    accent: Color,
    framePath: Path,
    compact: Boolean,
) {
    // Recessed chamfered bezel outline
    buildChamferedFramePath(framePath, innerRect, bevel)
    drawPath(
        path = framePath,
        brush = Brush.verticalGradient(
            colors = listOf(
                ChassisBevel.copy(alpha = 0.92f),
                ChassisOuter,
                ChassisBevel.copy(alpha = 0.72f),
            ),
        ),
        style = Stroke(width = if (compact) 1.5.dp.toPx() else 2.0.dp.toPx()),
    )

    // Subtle colored top/bottom accent notch rails
    val railW = (innerRect.width * 0.22f).coerceAtLeast(18.dp.toPx())
    val midX = outerW * 0.5f
    drawLine(
        color = accent.copy(alpha = 0.55f),
        start = Offset(midX - railW * 0.5f, innerRect.top),
        end = Offset(midX + railW * 0.5f, innerRect.top),
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ChassisBevel.copy(alpha = 0.55f),
        start = Offset(midX - railW * 0.38f, innerRect.bottom),
        end = Offset(midX + railW * 0.38f, innerRect.bottom),
        strokeWidth = 1.1.dp.toPx(),
        cap = StrokeCap.Round,
    )

    // Subtle outer housing hairline
    drawRoundRect(
        color = ChassisInner,
        topLeft = Offset(0.5f, 0.5f),
        size = Size(outerW - 1f, outerH - 1f),
        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
        style = Stroke(width = 1.dp.toPx()),
    )
}

private fun DrawScope.drawHudText(
    paint: Paint,
    text: String,
    x: Float,
    y: Float,
    textSizePx: Float,
    color: Color,
) {
    paint.textSize = textSizePx
    paint.color = color.toArgb()
    paint.textAlign = Paint.Align.LEFT
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawText(text, x, y, paint)
    }
}

private fun DrawScope.drawHudTextRight(
    paint: Paint,
    text: String,
    rightX: Float,
    y: Float,
    textSizePx: Float,
    color: Color,
) {
    paint.textSize = textSizePx
    paint.color = color.toArgb()
    paint.textAlign = Paint.Align.RIGHT
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawText(text, rightX, y, paint)
    }
}

private fun DrawScope.drawHudTextCentered(
    paint: Paint,
    text: String,
    centerX: Float,
    y: Float,
    textSizePx: Float,
    color: Color,
) {
    paint.textSize = textSizePx
    paint.color = color.toArgb()
    paint.textAlign = Paint.Align.CENTER
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawText(text, centerX, y, paint)
    }
}

// =============================================================================
// ENGINE A: REAL-TIME GPU AGSL SHADERS (Android 13+ / API 33-35)
// =============================================================================

private class AgslShaderHolder(
    val shader: RuntimeShader,
    val paint: Paint,
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createAgslShaderHolder(camera: GastricCameraView): AgslShaderHolder {
    val src = when (camera) {
        GastricCameraView.ENDOSCOPY_SCAN -> AGSL_ENDOSCOPY_SCAN
        GastricCameraView.PROBE_VIEW -> AGSL_PROBE_CAVITY
        GastricCameraView.GASTRIC_FLUID -> AGSL_GASTRIC_CHAMBER
    }
    val shader = RuntimeShader(src)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = shader
    }
    return AgslShaderHolder(shader, paint)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawAgslBackdrop(
    holder: AgslShaderHolder,
    phaseSec: Float,
    energy: Float,
    tilt: Float,
    wet: Float,
    room: Float,
    compact: Boolean,
): Boolean {
    return runCatching {
        holder.shader.setFloatUniform("uRes", size.width, size.height)
        holder.shader.setFloatUniform("uTime", phaseSec)
        holder.shader.setFloatUniform("uEnergy", energy)
        holder.shader.setFloatUniform("uTilt", tilt)
        holder.shader.setFloatUniform("uWet", wet)
        holder.shader.setFloatUniform("uRoom", room)
        holder.shader.setFloatUniform("uCompact", if (compact) 1.0f else 0.0f)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, holder.paint)
        }
        true
    }.getOrDefault(false)
}

private const val AGSL_NOISE_HELPERS = """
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
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p = p * 2.02 + float2(13.7, 27.3);
        a *= 0.5;
    }
    return v;
}
float polarFbm(float cA, float sA, float z, float freqAng, float freqZ, float seed) {
    float2 p1 = float2(cA * freqAng + seed + z * freqZ * 0.45, sA * freqAng + seed * 1.7 - z * freqZ * 0.35);
    float2 p2 = float2(cA * freqAng * 1.3 - z * freqZ * 0.6 + seed * 2.3, sA * freqAng * 1.3 + z * freqZ * 0.7 + seed * 0.9);
    return 0.55 * fbm(p1) + 0.45 * fbm(p2);
}
"""

private const val AGSL_ENDOSCOPY_SCAN = """
uniform float2 uRes;
uniform float uTime;
uniform float uEnergy;
uniform float uTilt;
uniform float uWet;
uniform float uRoom;
uniform float uCompact;
""" + AGSL_NOISE_HELPERS + """
float mucosaHeight(float2 p, float t, float e) {
    float2 w = float2(
        fbm(p * 2.1 + float2(3.2, 1.7)) - 0.5,
        fbm(p * 2.1 + float2(8.4, 6.1)) - 0.5
    ) * 0.22;
    float2 q = p + w;
    float r = max(length(q), 0.001);
    float cA = q.x / r;
    float sA = q.y / r;
    float logZ = -log(r + 0.085);
    float ringWarp = (polarFbm(cA, sA, logZ, 2.2, 1.1, 2.4) - 0.5) * 2.1;
    float ringPhase = logZ * (11.6 + uRoom * 1.4) - t * (1.35 + e * 0.85) + ringWarp;
    float rings = pow(clamp(0.5 + 0.5 * sin(ringPhase), 0.0, 1.0), 0.58);
    float lobes = fbm(q * 4.4 + float2(5.1, 2.8));
    float microFold = fbm(q * 9.5 + float2(-1.3, 4.2));
    float outerW = smoothstep(0.25, 0.95, r);
    return rings * (0.64 - 0.14 * outerW) + lobes * (0.28 + 0.20 * outerW) + microFold * 0.08;
}
half4 main(float2 fragCoord) {
    float2 uv = (fragCoord - 0.5 * uRes) / max(uRes.y, 1.0);
    float breathe = 1.0 - 0.028 * sin(uTime * 1.4) - uEnergy * 0.045;
    float2 p = float2(uv.x * 1.48, uv.y * 1.62) * breathe + float2(uTilt * 0.035, 0.0);
    float r = length(p);

    float eps = 0.016;
    float hC = mucosaHeight(p, uTime, uEnergy);
    float hX = mucosaHeight(p + float2(eps, 0.0), uTime, uEnergy);
    float hY = mucosaHeight(p + float2(0.0, eps), uTime, uEnergy);
    float2 grad = float2(hX - hC, hY - hC) / eps;

    float3 n = normalize(float3(-grad.x * 0.16 - p.x * 0.28, -grad.y * 0.16 - p.y * 0.28, 0.85));
    float3 l = normalize(float3(-p.x * 0.35 - 0.18, -p.y * 0.35 - 0.22, 1.0));
    float3 hVec = normalize(l + float3(0.0, 0.0, 1.0));

    float diff = clamp(dot(n, l), 0.0, 1.0);
    float ndh = max(dot(n, hVec), 0.0);
    float specSharp = pow(ndh, 52.0) * (0.72 + uWet * 0.25) * smoothstep(0.45, 0.82, hC);
    float specMoist = pow(ndh, 14.0) * 0.16;

    float depthLight = 0.16 + 0.88 * smoothstep(0.04, 0.72, r);
    float3 darkVal = float3(0.22, 0.06, 0.07);
    float3 midWall = float3(0.64, 0.26, 0.25);
    float3 ridgePink = float3(0.84, 0.48, 0.45);

    float3 baseCol = mix(darkVal, midWall, smoothstep(0.16, 0.62, hC));
    baseCol = mix(baseCol, ridgePink, smoothstep(0.62, 0.96, hC));
    float mottle = fbm(p * 6.5 + float2(1.1, 7.3));
    baseCol.r *= (0.90 + 0.18 * mottle);
    baseCol.g *= (0.86 + 0.20 * mottle);

    float ao = 0.42 + 0.58 * smoothstep(0.15, 0.75, hC);
    float3 col = baseCol * (0.30 + 0.78 * diff) * depthLight * ao;
    float specMask = smoothstep(0.14, 0.58, r);
    col += float3(1.0, 0.92, 0.90) * (specSharp + specMoist) * specMask;

    float scopeMask = 1.0 - smoothstep(0.96, 1.16, length(float2(p.x * 0.82, p.y * 0.98)));
    col = mix(float3(0.024, 0.030, 0.042), col, scopeMask);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val AGSL_PROBE_CAVITY = """
uniform float2 uRes;
uniform float uTime;
uniform float uEnergy;
uniform float uTilt;
uniform float uWet;
uniform float uRoom;
uniform float uCompact;
""" + AGSL_NOISE_HELPERS + """
float cavityHeight(float2 p, float t) {
    float2 w = float2(
        fbm(p * 2.4 + float2(4.1, 2.3)) - 0.5,
        fbm(p * 2.4 + float2(9.2, 5.7)) - 0.5
    ) * 0.16;
    float2 q = p + w;
    float r = max(length(q), 0.001);
    float cA = q.x / r;
    float sA = q.y / r;
    float logZ = -log(r + 0.08);
    float rings = sin(logZ * 9.0 - t * 1.1 + polarFbm(cA, sA, logZ, 2.4, 1.0, 3.7) * 2.2) * 0.5 + 0.5;
    float bumps = fbm(q * 6.2 + float2(1.7, 8.3));
    return rings * 0.42 + bumps * 0.44 + vnoise(q * 16.0) * 0.14;
}
half4 main(float2 fragCoord) {
    float2 uv = (fragCoord - float2(uRes.x * 0.48, uRes.y * 0.5)) / max(uRes.y, 1.0);
    float2 p = float2(uv.x * 1.62, uv.y * 1.72);
    float r = length(p);

    float eps = 0.018;
    float hC = cavityHeight(p, uTime);
    float hX = cavityHeight(p + float2(eps, 0.0), uTime);
    float hY = cavityHeight(p + float2(0.0, eps), uTime);
    float2 grad = float2(hX - hC, hY - hC) / eps;

    float3 n = normalize(float3(-grad.x * 0.22 - p.x * 0.32, -grad.y * 0.22 - p.y * 0.32, 0.80));
    float3 l = normalize(float3(-p.x * 0.52, -p.y * 0.52, 0.92));
    float3 hVec = normalize(l + float3(0.0, 0.0, 1.0));

    float diff = clamp(dot(n, l), 0.0, 1.0);
    float glint = pow(max(dot(n, hVec), 0.0), 58.0) * (1.25 + uEnergy * 0.35) * smoothstep(0.45, 0.80, hC);

    float spot = exp(-r * (2.45 - uEnergy * 0.32));
    float3 wallDark = float3(0.14, 0.035, 0.045);
    float3 wallMid = float3(0.56, 0.17, 0.18);
    float3 wallHot = float3(0.98, 0.78, 0.72);

    float3 col = mix(wallDark, wallMid, smoothstep(0.18, 0.86, hC) * (0.30 + 0.70 * diff));
    col = mix(col, wallHot, clamp(spot * 1.15, 0.0, 1.0));
    col += float3(1.0, 0.94, 0.90) * glint * (0.32 + 0.68 * smoothstep(1.0, 0.16, r));

    float aperture = 1.0 - smoothstep(0.92, 1.15, length(float2(p.x * 0.86, p.y * 0.98)));
    float dust = step(0.993, hash21(floor(fragCoord * 0.65))) * 0.24;
    float3 bg = float3(0.02, 0.025, 0.034) + float3(dust);
    col = mix(bg, col, aperture);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val AGSL_GASTRIC_CHAMBER = """
uniform float2 uRes;
uniform float uTime;
uniform float uEnergy;
uniform float uTilt;
uniform float uWet;
uniform float uRoom;
uniform float uCompact;
""" + AGSL_NOISE_HELPERS + """
half4 main(float2 fragCoord) {
    float cx = mix(0.44, 0.50, uCompact);
    float radScale = mix(0.62, 0.60, uCompact);
    float2 d = (fragCoord - float2(uRes.x * cx, uRes.y * 0.50)) / max(uRes.y * radScale, 1.0);
    float r = length(d);

    float3 bg = float3(0.024, 0.030, 0.042);
    if (r > 1.03) {
        return half4(bg, 1.0);
    }

    float2 wallUv = d * 1.65 + float2(sin(uTime * 0.35) * 0.05, cos(uTime * 0.28) * 0.04);
    float fold1 = fbm(wallUv * 2.1 + float2(1.4, 2.7));
    float fold2 = fbm(wallUv * 3.9 + float2(5.2 - uTime * 0.06, -2.1));
    float3 darkPink = float3(0.32, 0.11, 0.14);
    float3 softPink = float3(0.82, 0.48, 0.50);
    float3 paleGlass = float3(0.96, 0.93, 0.91);

    float3 col = mix(darkPink, softPink, smoothstep(0.20, 0.80, fold1 * 0.68 + fold2 * 0.32));

    float glassSpec = exp(-length(float2((d.x + 0.36) * 0.95, (d.y + 0.56) * 1.15)) * 2.05);
    float rimShine = smoothstep(0.76, 0.95, r) * smoothstep(0.25, -0.75, d.y) * 0.45;
    col = mix(col, paleGlass, clamp(glassSpec * 0.88 + rimShine, 0.0, 0.90));
    col *= (1.0 - smoothstep(0.72, 1.02, r) * 0.60);

    float mask = 1.0 - smoothstep(0.97, 1.02, r);
    col = mix(bg, col, mask);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

// =============================================================================
// ENGINE B: PROCEDURAL NORMAL-MAPPED BIOLOGICAL TEXTURE CACHE (API 26-32 & PREVIEW)
// =============================================================================

private class EndoscopyTextureBundle(
    val endoscopyScan: ImageBitmap,
    val probeCavity: ImageBitmap,
    val gastricChamber: ImageBitmap,
)

private object EndoscopyTextureCache {
    @Volatile
    private var cached: EndoscopyTextureBundle? = null

    fun peek(): EndoscopyTextureBundle? = cached

    fun getOrCreateSync(): EndoscopyTextureBundle {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val bundle = EndoscopyTextureBundle(
                endoscopyScan = generateEndoscopyScanTexture(256, 144),
                probeCavity = generateProbeCavityTexture(256, 144),
                gastricChamber = generateGastricChamberTexture(224, 224),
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

    private fun fbm(x0: Float, y0: Float): Float {
        var x = x0
        var y = y0
        var v = 0f
        var amp = 0.5f
        for (i in 0 until 4) {
            v += amp * vnoise(x, y)
            x = x * 2.02f + 13.7f
            y = y * 2.02f + 27.3f
            amp *= 0.5f
        }
        return v
    }

    private fun polarFbm(cA: Float, sA: Float, z: Float, freqAng: Float, freqZ: Float, seed: Float): Float {
        val x1 = cA * freqAng + seed + z * freqZ * 0.45f
        val y1 = sA * freqAng + seed * 1.7f - z * freqZ * 0.35f
        val x2 = cA * freqAng * 1.3f - z * freqZ * 0.6f + seed * 2.3f
        val y2 = sA * freqAng * 1.3f + z * freqZ * 0.7f + seed * 0.9f
        return 0.55f * fbm(x1, y1) + 0.45f * fbm(x2, y2)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun packRgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun mucosaHeight(px: Float, py: Float): Float {
        val wX = (fbm(px * 2.1f + 3.2f, py * 2.1f + 1.7f) - 0.5f) * 0.22f
        val wY = (fbm(px * 2.1f + 8.4f, py * 2.1f + 6.1f) - 0.5f) * 0.22f
        val qx = px + wX
        val qy = py + wY
        val r = hypot(qx, qy).coerceAtLeast(0.001f)
        val cA = qx / r
        val sA = qy / r
        val logZ = -ln(r + 0.085f)
        val ringWarp = (polarFbm(cA, sA, logZ, 2.2f, 1.1f, 2.4f) - 0.5f) * 2.1f
        val rings = (0.5f + 0.5f * sin(logZ * 12.0f + ringWarp)).coerceIn(0f, 1f).pow(0.58f)
        val lobes = fbm(qx * 4.4f + 5.1f, qy * 4.4f + 2.8f)
        val microFold = fbm(qx * 9.5f - 1.3f, qy * 9.5f + 4.2f)
        val outerW = smoothstep(0.25f, 0.95f, r)
        return rings * (0.64f - 0.14f * outerW) + lobes * (0.28f + 0.20f * outerW) + microFold * 0.08f
    }

    private fun generateEndoscopyScanTexture(w: Int, h: Int): ImageBitmap {
        val pixels = IntArray(w * h)
        val invH = 1f / h.toFloat()
        val eps = 0.016f
        for (y in 0 until h) {
            val py = ((y - h * 0.5f) * invH) * 1.62f
            val row = y * w
            for (x in 0 until w) {
                val px = ((x - w * 0.5f) * invH) * 1.48f
                val r = hypot(px, py)
                val hC = mucosaHeight(px, py)
                val gx = (mucosaHeight(px + eps, py) - hC) / eps
                val gy = (mucosaHeight(px, py + eps) - hC) / eps

                var nx = -gx * 0.16f - px * 0.28f
                var ny = -gy * 0.16f - py * 0.28f
                var nz = 0.85f
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
                nx /= nLen; ny /= nLen; nz /= nLen

                var lx = -px * 0.35f - 0.18f
                var ly = -py * 0.35f - 0.22f
                var lz = 1.0f
                val lLen = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-4f)
                lx /= lLen; ly /= lLen; lz /= lLen

                var hx = lx
                var hy = ly
                var hz = lz + 1.0f
                val hLen = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-4f)
                hx /= hLen; hy /= hLen; hz /= hLen

                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val ndh = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                val specSharp = ndh.pow(52f) * 0.72f * smoothstep(0.45f, 0.82f, hC)
                val specMoist = ndh.pow(14f) * 0.16f
                val depthLight = 0.16f + 0.88f * smoothstep(0.04f, 0.72f, r)

                val tMid = smoothstep(0.16f, 0.62f, hC)
                val tRidge = smoothstep(0.62f, 0.96f, hC)
                var cr = 0.22f + (0.64f - 0.22f) * tMid
                var cg = 0.06f + (0.26f - 0.06f) * tMid
                var cb = 0.07f + (0.25f - 0.07f) * tMid
                cr += (0.84f - cr) * tRidge
                cg += (0.48f - cg) * tRidge
                cb += (0.45f - cb) * tRidge

                val mottle = fbm(px * 6.5f + 1.1f, py * 6.5f + 7.3f)
                cr *= (0.90f + 0.18f * mottle)
                cg *= (0.86f + 0.20f * mottle)

                val ao = 0.42f + 0.58f * smoothstep(0.15f, 0.75f, hC)
                val lit = (0.30f + 0.78f * diff) * depthLight * ao
                val specMask = smoothstep(0.14f, 0.58f, r)
                cr = cr * lit + (specSharp + specMoist) * specMask
                cg = cg * lit + (specSharp * 0.92f + specMoist * 0.88f) * specMask
                cb = cb * lit + (specSharp * 0.90f + specMoist * 0.86f) * specMask

                val scopeMask = 1f - smoothstep(0.96f, 1.16f, hypot(px * 0.82f, py * 0.98f))
                cr = 0.024f + (cr - 0.024f) * scopeMask
                cg = 0.030f + (cg - 0.030f) * scopeMask
                cb = 0.042f + (cb - 0.042f) * scopeMask
                pixels[row + x] = packRgb(cr, cg, cb)
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }

    private fun cavityHeight(px: Float, py: Float): Float {
        val wX = (fbm(px * 2.4f + 4.1f, py * 2.4f + 2.3f) - 0.5f) * 0.16f
        val wY = (fbm(px * 2.4f + 9.2f, py * 2.4f + 5.7f) - 0.5f) * 0.16f
        val qx = px + wX
        val qy = py + wY
        val r = hypot(qx, qy).coerceAtLeast(0.001f)
        val cA = qx / r
        val sA = qy / r
        val logZ = -ln(r + 0.08f)
        val rings = sin(logZ * 9.0f + polarFbm(cA, sA, logZ, 2.4f, 1.0f, 3.7f) * 2.2f) * 0.5f + 0.5f
        val bumps = fbm(qx * 6.2f + 1.7f, qy * 6.2f + 8.3f)
        return rings * 0.42f + bumps * 0.44f + vnoise(qx * 16f, qy * 16f) * 0.14f
    }

    private fun generateProbeCavityTexture(w: Int, h: Int): ImageBitmap {
        val pixels = IntArray(w * h)
        val invH = 1f / h.toFloat()
        val eps = 0.018f
        for (y in 0 until h) {
            val py = ((y - h * 0.5f) * invH) * 1.72f
            val row = y * w
            for (x in 0 until w) {
                val px = ((x - w * 0.48f) * invH) * 1.62f
                val r = hypot(px, py)
                val hC = cavityHeight(px, py)
                val gx = (cavityHeight(px + eps, py) - hC) / eps
                val gy = (cavityHeight(px, py + eps) - hC) / eps

                var nx = -gx * 0.22f - px * 0.32f
                var ny = -gy * 0.22f - py * 0.32f
                var nz = 0.80f
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
                nx /= nLen; ny /= nLen; nz /= nLen

                var lx = -px * 0.52f
                var ly = -py * 0.52f
                var lz = 0.92f
                val lLen = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-4f)
                lx /= lLen; ly /= lLen; lz /= lLen

                var hx = lx
                var hy = ly
                var hz = lz + 1.0f
                val hLen = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-4f)
                hx /= hLen; hy /= hLen; hz /= hLen

                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val ndh = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                val glint = ndh.pow(58f) * 1.25f * smoothstep(0.45f, 0.80f, hC)
                val spot = exp(-r * 2.45f).coerceIn(0f, 1f)

                val tWall = smoothstep(0.18f, 0.86f, hC) * (0.30f + 0.70f * diff)
                var cr = 0.14f + (0.56f - 0.14f) * tWall
                var cg = 0.035f + (0.17f - 0.035f) * tWall
                var cb = 0.045f + (0.18f - 0.045f) * tWall

                val spotT = (spot * 1.15f).coerceIn(0f, 1f)
                cr += (0.98f - cr) * spotT
                cg += (0.78f - cg) * spotT
                cb += (0.72f - cb) * spotT

                val glintMask = 0.32f + 0.68f * smoothstep(1.0f, 0.16f, r)
                cr += glint * glintMask
                cg += glint * 0.94f * glintMask
                cb += glint * 0.90f * glintMask

                val aperture = 1f - smoothstep(0.92f, 1.15f, hypot(px * 0.86f, py * 0.98f))
                val dust = if (hash21(x, y) > 0.993f) 0.24f else 0f
                val bgR = 0.02f + dust
                val bgG = 0.025f + dust
                val bgB = 0.034f + dust
                pixels[row + x] = packRgb(
                    bgR + (cr - bgR) * aperture,
                    bgG + (cg - bgG) * aperture,
                    bgB + (cb - bgB) * aperture,
                )
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }

    private fun generateGastricChamberTexture(w: Int, h: Int): ImageBitmap {
        val pixels = IntArray(w * h)
        val invR = 2f / min(w, h).toFloat()
        for (y in 0 until h) {
            val dy = (y - h * 0.5f) * invR
            val row = y * w
            for (x in 0 until w) {
                val dx = (x - w * 0.5f) * invR
                val r = hypot(dx, dy)
                if (r > 1.02f) {
                    pixels[row + x] = packRgb(0.024f, 0.030f, 0.042f)
                    continue
                }
                val fold1 = fbm(dx * 3.4f + 1.4f, dy * 3.4f + 2.7f)
                val fold2 = fbm(dx * 6.5f + 5.2f, dy * 6.5f - 2.1f)
                val t = smoothstep(0.20f, 0.80f, fold1 * 0.68f + fold2 * 0.32f)
                var cr = 0.32f + (0.82f - 0.32f) * t
                var cg = 0.11f + (0.48f - 0.11f) * t
                var cb = 0.14f + (0.50f - 0.14f) * t

                val glassSpec = exp(-hypot((dx + 0.36f) * 0.95f, (dy + 0.56f) * 1.15f) * 2.05f)
                val rimShine = smoothstep(0.76f, 0.95f, r) * smoothstep(0.25f, -0.75f, dy) * 0.45f
                val sT = (glassSpec * 0.88f + rimShine).coerceIn(0f, 0.90f)
                cr += (0.96f - cr) * sT
                cg += (0.93f - cg) * sT
                cb += (0.91f - cb) * sT

                val rimShade = 1f - smoothstep(0.72f, 1.02f, r) * 0.60f
                cr *= rimShade; cg *= rimShade; cb *= rimShade
                val mask = 1f - smoothstep(0.97f, 1.02f, r)
                pixels[row + x] = packRgb(
                    0.024f + (cr - 0.024f) * mask,
                    0.030f + (cg - 0.030f) * mask,
                    0.042f + (cb - 0.042f) * mask,
                )
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }
}

private fun DrawScope.drawProceduralBackdropFallback(
    camera: GastricCameraView,
    textures: EndoscopyTextureBundle?,
    phaseSec: Float,
    energy: Float,
    reverbWet: Float,
    compact: Boolean,
) {
    if (textures == null) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF44181C), ChassisDark),
            ),
        )
        return
    }
    when (camera) {
        GastricCameraView.ENDOSCOPY_SCAN -> {
            val scale = 1.03f + 0.025f * sin(phaseSec * 1.35f) + energy * 0.04f
            val dw = (size.width * scale).roundToInt().coerceAtLeast(1)
            val dh = (size.height * scale).roundToInt().coerceAtLeast(1)
            val ox = ((size.width - dw) * 0.5f).roundToInt()
            val oy = ((size.height - dh) * 0.5f).roundToInt()
            drawImage(
                image = textures.endoscopyScan,
                dstOffset = IntOffset(ox, oy),
                dstSize = IntSize(dw, dh),
                filterQuality = FilterQuality.Medium,
            )
        }

        GastricCameraView.PROBE_VIEW -> {
            val scale = 1.02f + energy * 0.03f
            val dw = (size.width * scale).roundToInt().coerceAtLeast(1)
            val dh = (size.height * scale).roundToInt().coerceAtLeast(1)
            val ox = ((size.width - dw) * 0.5f).roundToInt()
            val oy = ((size.height - dh) * 0.5f).roundToInt()
            drawImage(
                image = textures.probeCavity,
                dstOffset = IntOffset(ox, oy),
                dstSize = IntSize(dw, dh),
                filterQuality = FilterQuality.Medium,
            )
        }

        GastricCameraView.GASTRIC_FLUID -> {
            val domeCx = size.width * (if (compact) 0.50f else 0.44f)
            val domeCy = size.height * 0.50f
            val domeR = size.height * (if (compact) 0.60f else 0.62f)
            val dia = (domeR * 2f).roundToInt().coerceAtLeast(1)
            val ox = (domeCx - domeR).roundToInt()
            val oy = (domeCy - domeR).roundToInt()
            drawImage(
                image = textures.gastricChamber,
                dstOffset = IntOffset(ox, oy),
                dstSize = IntSize(dia, dia),
                alpha = (0.94f + reverbWet * 0.06f).coerceIn(0f, 1f),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

// =============================================================================
// COMPOSE PREVIEWS (All 3 Views + Tri-View Portrait & Landscape)
// =============================================================================

private fun samplePreviewTelemetry(): AudioTelemetrySnapshot {
    val n = 64
    val sL = List(n) { i ->
        val t = i.toFloat() / n
        (sin(t * 2f * PI.toFloat() * 3f) * 0.55f +
            sin(t * 2f * PI.toFloat() * 11f) * 0.28f +
            cos(t * 2f * PI.toFloat() * 19f) * 0.16f).coerceIn(-0.95f, 0.95f)
    }
    val sR = List(n) { i ->
        val t = i.toFloat() / n
        (sin(t * 2f * PI.toFloat() * 3f + 0.5f) * 0.52f +
            cos(t * 2f * PI.toFloat() * 9f) * 0.30f).coerceIn(-0.95f, 0.95f)
    }
    return AudioTelemetrySnapshot(
        peakL = 0.72f,
        peakR = 0.65f,
        rmsL = 0.44f,
        rmsR = 0.39f,
        peakHoldL = 0.78f,
        peakHoldR = 0.71f,
        activeVoices = 4,
        stereoCorrelation = 0.62f,
        scopeL = sL,
        scopeR = sR,
    )
}

@Preview(name = "Tri-View Portrait", widthDp = 390, heightDp = 280, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricTriViewPortrait() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = samplePreviewTelemetry(),
            reverbWet = 0.55f,
            reverbTimeSec = 1.6f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.TRI_VIEW,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "Tri-View Landscape", widthDp = 520, heightDp = 165, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricTriViewLandscape() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = samplePreviewTelemetry(),
            reverbWet = 0.55f,
            reverbTimeSec = 1.6f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.TRI_VIEW,
            onSelectViewMode = {},
            isLandscape = true,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "View 01 - Medical Endoscopy Scan", widthDp = 390, heightDp = 235, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricView01() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = samplePreviewTelemetry(),
            reverbWet = 0.55f,
            reverbTimeSec = 1.6f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.ENDOSCOPY_SCAN,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "View 02 - Probe View & Scan", widthDp = 390, heightDp = 235, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricView02() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = samplePreviewTelemetry(),
            reverbWet = 0.55f,
            reverbTimeSec = 1.6f,
            stereoWidth = 0.85f,
            isPlaying = true,
            reducedMotion = false,
            viewMode = EndoscopyVisualizerMode.PROBE_VIEW,
            onSelectViewMode = {},
            isLandscape = false,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Preview(name = "View 03 - Gastric Fluid & Motion", widthDp = 390, heightDp = 235, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun PreviewGastricView03() {
    DissolveTheme(oledPureBlack = false) {
        GastricEndoscopyVisualizer(
            telemetry = samplePreviewTelemetry(),
            reverbWet = 0.55f,
            reverbTimeSec = 1.6f,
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
