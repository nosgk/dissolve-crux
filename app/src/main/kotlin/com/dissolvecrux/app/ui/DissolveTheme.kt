package com.dissolvecrux.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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

private val SoftNightColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFD7B4F3),
    secondary = Color(0xFF5EEAD4),
    tertiary = Color(0xFFFBBF24),
    background = Color(0xFF0B0D12),
    surface = Color(0xFF141720),
    surfaceVariant = Color(0xFF1D2230),
    onPrimary = Color(0xFF1D102A),
    onSecondary = Color(0xFF07231E),
    onBackground = Color(0xFFE5E7EB),
    onSurface = Color(0xFFE5E7EB),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF2D3548),
    error = Color(0xFFF87171),
)

private val OledBlackColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFC49EE6),
    secondary = Color(0xFF4FD1BE),
    tertiary = Color(0xFFE5AD21),
    background = Color(0xFF000000),
    surface = Color(0xFF090B10),
    surfaceVariant = Color(0xFF111520),
    onPrimary = Color(0xFF180D24),
    onSecondary = Color(0xFF051C18),
    onBackground = Color(0xFFD1D5DB),
    onSurface = Color(0xFFD1D5DB),
    onSurfaceVariant = Color(0xFF8B93A3),
    outline = Color(0xFF232938),
    error = Color(0xFFEF4444),
)

@Composable
fun DissolveTheme(
    oledPureBlack: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (oledPureBlack) OledBlackColors else SoftNightColors,
        content = content,
    )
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
