package com.dissolvecrux.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.SoundSetDefinition
import java.util.Locale

val LocalAppContext = staticCompositionLocalOf<Context> {
    error("LocalAppContext was not provided")
}

@Composable
fun tr(@StringRes id: Int, vararg args: Any): String {
    val ctx = LocalAppContext.current
    return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
}

private val ObsidianStudioM3Colors: ColorScheme = darkColorScheme(
    primary = ConsoleObsidianPalette.goldPrimary,
    onPrimary = ConsoleObsidianPalette.onGold,
    primaryContainer = ConsoleObsidianPalette.goldContainer,
    onPrimaryContainer = ConsoleObsidianPalette.goldBright,
    secondary = ConsoleObsidianPalette.cyanSpatial,
    onSecondary = Color(0xFF042219),
    secondaryContainer = Color(0xFF123229),
    onSecondaryContainer = ConsoleObsidianPalette.cyanSpatial,
    tertiary = ConsoleObsidianPalette.cyanIce,
    background = ConsoleObsidianPalette.bgCanvas,
    surface = ConsoleObsidianPalette.surfaceRack,
    surfaceVariant = ConsoleObsidianPalette.surfaceCard,
    surfaceContainerHigh = ConsoleObsidianPalette.surfaceElevated,
    onBackground = ConsoleObsidianPalette.textPrimary,
    onSurface = ConsoleObsidianPalette.textPrimary,
    onSurfaceVariant = ConsoleObsidianPalette.textSecondary,
    outline = ConsoleObsidianPalette.borderHairline,
    outlineVariant = ConsoleObsidianPalette.borderSubtle,
    error = ConsoleObsidianPalette.coralRight,
)

private val OledStudioM3Colors: ColorScheme = darkColorScheme(
    primary = OledPitchBlackPalette.goldPrimary,
    onPrimary = OledPitchBlackPalette.onGold,
    primaryContainer = OledPitchBlackPalette.goldContainer,
    onPrimaryContainer = OledPitchBlackPalette.goldBright,
    secondary = OledPitchBlackPalette.cyanSpatial,
    onSecondary = Color(0xFF031B14),
    secondaryContainer = Color(0xFF0D261F),
    onSecondaryContainer = OledPitchBlackPalette.cyanSpatial,
    tertiary = OledPitchBlackPalette.cyanIce,
    background = OledPitchBlackPalette.bgCanvas,
    surface = OledPitchBlackPalette.surfaceRack,
    surfaceVariant = OledPitchBlackPalette.surfaceCard,
    surfaceContainerHigh = OledPitchBlackPalette.surfaceElevated,
    onBackground = OledPitchBlackPalette.textPrimary,
    onSurface = OledPitchBlackPalette.textPrimary,
    onSurfaceVariant = OledPitchBlackPalette.textSecondary,
    outline = OledPitchBlackPalette.borderHairline,
    outlineVariant = OledPitchBlackPalette.borderSubtle,
    error = OledPitchBlackPalette.coralRight,
)

@Composable
fun DissolveTheme(
    oledPureBlack: Boolean,
    content: @Composable () -> Unit,
) {
    val studioPalette = if (oledPureBlack) OledPitchBlackPalette else ConsoleObsidianPalette
    val colorScheme = if (oledPureBlack) OledStudioM3Colors else ObsidianStudioM3Colors
    CompositionLocalProvider(LocalStudioColors provides studioPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

fun createLocalizedContext(baseContext: Context, language: AppLanguage): Context {
    val targetLocale = when (language) {
        AppLanguage.SYSTEM -> return baseContext
        AppLanguage.ZH -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.EN -> Locale.ENGLISH
    }
    val config = Configuration(baseContext.resources.configuration)
    config.setLocale(targetLocale)
    return baseContext.createConfigurationContext(config)
}

fun Context.isChineseLocale(): Boolean {
    val locale = resources.configuration.locales[0] ?: Locale.getDefault()
    return locale.language.startsWith("zh", ignoreCase = true)
}

fun SoundSetDefinition.displayTitle(isChinese: Boolean): String =
    if (isChinese) "$nameZh · $nameEn" else nameEn

private val layerNameEnMap = mapOf(
    "主腔体混响层" to "Main Reverb Chamber",
    "呼吸低通声场层" to "Breathing Lowpass",
    "心跳空间延迟层" to "Heartbeat Delay",
    "轻柔呼吸" to "Gentle Breathing",
    "低频水声共鸣" to "Deep Water Resonance",
)

private val layerNameZhMap = layerNameEnMap.entries.associate { (zh, en) -> en to zh }

fun displaySoundscapeTitle(rawName: String, isChinese: Boolean, fallbackName: String): String {
    if (rawName.isBlank()) return fallbackName
    return if (isChinese) {
        layerNameZhMap[rawName] ?: rawName
    } else {
        layerNameEnMap[rawName] ?: rawName
    }
}

fun formatDurationCompact(totalSec: Double, isChinese: Boolean): String {
    val secInt = totalSec.coerceAtLeast(0.0).toInt()
    return when {
        totalSec < 60.0 -> String.format(Locale.US, "%.1fs", totalSec)
        secInt < 3600 -> {
            val m = secInt / 60
            val s = secInt % 60
            if (isChinese) "${m}分${s}秒" else String.format(Locale.US, "%dm %02ds", m, s)
        }
        else -> {
            val h = secInt / 3600
            val m = (secInt % 3600) / 60
            if (isChinese) "${h}小时${m}分" else String.format(Locale.US, "%dh %02dm", h, m)
        }
    }
}
