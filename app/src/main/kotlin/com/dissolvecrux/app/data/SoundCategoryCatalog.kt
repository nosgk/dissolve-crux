package com.dissolvecrux.app.data

import java.util.Locale

/**
 * Acoustic texture taxonomy for organizing the 35 built-in SoundSets in the Studio Matrix & Library.
 */
enum class StudioSoundCategory {
    ACTIVE_SCENE,
    ALL,
    CORE_ORIGINAL,
    STOMACH_GURGLE,
    LIQUID_SWALLOW,
    SQUISH_FLESH,
    BURP_RELEASE,
    PULSE_LOOP,
    FAVORITES,
}

object SoundCategoryCatalog {

    fun matchesCategory(
        set: SoundSetDefinition,
        category: StudioSoundCategory,
        favorites: Set<String>,
    ): Boolean {
        val idLower = set.id.lowercase(Locale.US)
        return when (category) {
            StudioSoundCategory.ACTIVE_SCENE -> true
            StudioSoundCategory.ALL -> true
            StudioSoundCategory.FAVORITES -> set.id in favorites
            StudioSoundCategory.CORE_ORIGINAL -> !set.id.startsWith("VSP_")
            StudioSoundCategory.PULSE_LOOP -> set.sourceType == SoundSourceType.LOOPING
            StudioSoundCategory.STOMACH_GURGLE ->
                idLower.contains("gurgle") ||
                    idLower.contains("guts") ||
                    idLower.contains("stomach") ||
                    idLower.contains("growl") ||
                    idLower.contains("burbling") ||
                    idLower.contains("rumble")
            StudioSoundCategory.LIQUID_SWALLOW ->
                idLower.contains("swallow") ||
                    idLower.contains("gulp") ||
                    idLower.contains("slurp") ||
                    idLower.contains("water") ||
                    idLower.contains("liquid")
            StudioSoundCategory.SQUISH_FLESH ->
                idLower.contains("squish") ||
                    idLower.contains("pumpkin") ||
                    idLower.contains("squelch") ||
                    idLower.contains("squeeze") ||
                    idLower.contains("movement")
            StudioSoundCategory.BURP_RELEASE ->
                idLower.contains("burp") || idLower.contains("belch")
        }
    }

    fun countInCategory(
        pack: SoundPack,
        category: StudioSoundCategory,
        favorites: Set<String>,
    ): Int = pack.soundSets.count { matchesCategory(it, category, favorites) }

    /**
     * Compact studio corner badge replacing generic placeholder tags with authentic engine metadata.
     */
    fun cornerBadgeTag(set: SoundSetDefinition?, isIntervalFallback: Boolean = true): String {
        if (set == null) return if (isIntervalFallback) "RND" else "LOOP"
        return when {
            set.sourceType == SoundSourceType.LOOPING -> "LOOP"
            set.id.startsWith("VSP_") -> "VSP"
            else -> "RND"
        }
    }

    fun compactDisplayName(set: SoundSetDefinition?, fallback: String, isChinese: Boolean): String {
        if (set == null) return fallback
        return if (isChinese) set.nameZh else set.nameEn
    }

    fun secondarySubtitle(set: SoundSetDefinition?, isChinese: Boolean): String {
        if (set == null) return ""
        return if (isChinese) set.nameEn else "${set.clips.size} clips"
    }
}
