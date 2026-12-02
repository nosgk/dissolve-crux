package com.dissolvecrux.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Bespoke Obsidian & Champagne Gold pro-audio studio token system.
 * Supports both Matte Console Obsidian and True Pitch-Black OLED night mode.
 */
@Immutable
data class StudioColorPalette(
    val isOledBlack: Boolean,
    val bgCanvas: Color,
    val surfaceRack: Color,
    val surfaceRackHeader: Color,
    val surfaceCard: Color,
    val surfaceCardSelected: Color,
    val surfaceElevated: Color,
    val goldPrimary: Color,
    val goldBright: Color,
    val goldDim: Color,
    val goldGlow: Color,
    val goldContainer: Color,
    val onGold: Color,
    val cyanSpatial: Color,
    val cyanIce: Color,
    val cyanGlow: Color,
    val coralRight: Color,
    val coralMuted: Color,
    val meterLow: Color,
    val meterMid: Color,
    val meterPeak: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderHairline: Color,
    val borderSubtle: Color,
    val bevelHighlight: Color,
    val waveformIdle: Color,
    val waveformActive: Color,
    val scrimStrong: Color,
)

val ConsoleObsidianPalette = StudioColorPalette(
    isOledBlack = false,
    bgCanvas = Color(0xFF0B0D10),
    surfaceRack = Color(0xFF13161C),
    surfaceRackHeader = Color(0xFF181C24),
    surfaceCard = Color(0xFF1B1F27),
    surfaceCardSelected = Color(0xFF252118),
    surfaceElevated = Color(0xFF222732),
    goldPrimary = Color(0xFFE5C068),
    goldBright = Color(0xFFF6DFA0),
    goldDim = Color(0xFF8C7338),
    goldGlow = Color(0x42E5C068),
    goldContainer = Color(0xFF362E1B),
    onGold = Color(0xFF1A1405),
    cyanSpatial = Color(0xFF38D9A9),
    cyanIce = Color(0xFF56CFE1),
    cyanGlow = Color(0x3638D9A9),
    coralRight = Color(0xFFF07167),
    coralMuted = Color(0xFF3B1F20),
    meterLow = Color(0xFF2ECC71),
    meterMid = Color(0xFFE5C068),
    meterPeak = Color(0xFFF07167),
    textPrimary = Color(0xFFEDF0F5),
    textSecondary = Color(0xFF9EA7B8),
    textMuted = Color(0xFF6F788A),
    borderHairline = Color(0xFF2A303D),
    borderSubtle = Color(0xFF202530),
    bevelHighlight = Color(0x14FFFFFF),
    waveformIdle = Color(0xFF7B8494),
    waveformActive = Color(0xFFC8D0DE),
    scrimStrong = Color(0xCC06080B),
)

val OledPitchBlackPalette = StudioColorPalette(
    isOledBlack = true,
    bgCanvas = Color(0xFF000000),
    surfaceRack = Color(0xFF080A0E),
    surfaceRackHeader = Color(0xFF0D1016),
    surfaceCard = Color(0xFF10131A),
    surfaceCardSelected = Color(0xFF1B170E),
    surfaceElevated = Color(0xFF171B24),
    goldPrimary = Color(0xFFDAB55E),
    goldBright = Color(0xFFEED38C),
    goldDim = Color(0xFF7A632E),
    goldGlow = Color(0x36DAB55E),
    goldContainer = Color(0xFF2B2414),
    onGold = Color(0xFF161104),
    cyanSpatial = Color(0xFF30C498),
    cyanIce = Color(0xFF48BFE3),
    cyanGlow = Color(0x2B30C498),
    coralRight = Color(0xFFE26056),
    coralMuted = Color(0xFF2E1617),
    meterLow = Color(0xFF27B865),
    meterMid = Color(0xFFDAB55E),
    meterPeak = Color(0xFFE26056),
    textPrimary = Color(0xFFE3E7EE),
    textSecondary = Color(0xFF929BA9),
    textMuted = Color(0xFF646D7D),
    borderHairline = Color(0xFF1F2430),
    borderSubtle = Color(0xFF161A23),
    bevelHighlight = Color(0x0FFFFFFF),
    waveformIdle = Color(0xFF6B7382),
    waveformActive = Color(0xFFB5BECC),
    scrimStrong = Color(0xDE000000),
)

val LocalStudioColors = staticCompositionLocalOf { ConsoleObsidianPalette }

object StudioTheme {
    val colors: StudioColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioColors.current
}

/**
 * Enables tabular numerals so live dB, Hz, ms, percentage, and timer digits never jitter horizontally.
 */
fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Hardware rack module surface with brushed dark metallic gradient, 1dp hairline border,
 * and subtle top-edge specular bevel line.
 */
@Composable
fun Modifier.studioRackPanel(
    cornerRadius: Dp = 12.dp,
    accentBorder: Color? = null,
): Modifier {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val borderCol = accentBorder ?: palette.borderHairline
    return this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(palette.surfaceRackHeader, palette.surfaceRack),
            ),
            shape = shape,
        )
        .border(1.dp, borderCol, shape)
        .drawBehind {
            val strokePx = 1.dp.toPx()
            drawLine(
                color = palette.bevelHighlight,
                start = Offset(cornerRadius.toPx(), strokePx),
                end = Offset(size.width - cornerRadius.toPx(), strokePx),
                strokeWidth = strokePx,
            )
        }
}

/**
 * Waveform source pad surface with champagne-gold outer glow when selected into the Source Editor.
 */
@Composable
fun Modifier.studioPadSurface(
    selected: Boolean,
    audible: Boolean,
    cornerRadius: Dp = 10.dp,
): Modifier {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val bg = when {
        selected -> palette.surfaceCardSelected
        audible -> palette.surfaceCard
        else -> palette.surfaceRack
    }
    val borderCol = when {
        selected -> palette.goldPrimary
        audible -> palette.borderHairline
        else -> palette.borderSubtle
    }
    val borderWidth = if (selected) 1.5.dp else 1.dp

    return this
        .drawBehind {
            if (selected) {
                val rPx = (cornerRadius + 2.dp).toPx()
                drawRoundRect(
                    color = palette.goldGlow,
                    topLeft = Offset(-2.dp.toPx(), -2.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(
                        size.width + 4.dp.toPx(),
                        size.height + 4.dp.toPx(),
                    ),
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = 3.dp.toPx()),
                )
            }
        }
        .clip(shape)
        .background(bg, shape)
        .border(borderWidth, borderCol, shape)
}
