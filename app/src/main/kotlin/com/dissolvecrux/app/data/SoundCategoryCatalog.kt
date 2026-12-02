package com.dissolvecrux.app.data

import java.util.Locale

/**
 * Human-friendly acoustic texture taxonomy for organizing built-in and custom Sound Source Folders ("音源文件夹").
 */
enum class StudioSoundCategory {
    ACTIVE_SCENE,
    ALL,
    BODY_RHYTHM,
    STOMACH_GURGLE,
    THROAT_SWALLOW,
    WATER_LIQUID,
    SQUISH_TEXTURE,
    GAS_RELEASE,
    CUSTOM_FOLDERS,
    FAVORITES,
}

object SoundCategoryCatalog {

    val assignablesForFolder: List<StudioSoundCategory> = listOf(
        StudioSoundCategory.BODY_RHYTHM,
        StudioSoundCategory.STOMACH_GURGLE,
        StudioSoundCategory.THROAT_SWALLOW,
        StudioSoundCategory.WATER_LIQUID,
        StudioSoundCategory.SQUISH_TEXTURE,
        StudioSoundCategory.GAS_RELEASE,
        StudioSoundCategory.CUSTOM_FOLDERS,
    )

    fun primaryCategoryOf(set: SoundSetDefinition): StudioSoundCategory {
        // Respect explicit user category override if present
        val customCat = set.customCategoryId?.let { code ->
            StudioSoundCategory.entries.firstOrNull { it.name == code }
        }
        if (customCat != null && customCat != StudioSoundCategory.ACTIVE_SCENE && customCat != StudioSoundCategory.ALL) {
            return customCat
        }
        if (set.isUserCreated) {
            return StudioSoundCategory.CUSTOM_FOLDERS
        }

        val idLower = set.id.lowercase(Locale.US)
        return when {
            idLower == "heartbeat" ||
                idLower == "breathing" ||
                idLower == "purring" ||
                idLower == "rumble" ||
                idLower.contains("movement") -> StudioSoundCategory.BODY_RHYTHM

            idLower.contains("gurgle") ||
                idLower == "guts" ||
                idLower.contains("stomach") ||
                idLower.contains("growl") -> StudioSoundCategory.STOMACH_GURGLE

            idLower.contains("swallow") ||
                idLower.contains("gulp") ||
                idLower.contains("slurp") -> StudioSoundCategory.THROAT_SWALLOW

            idLower == "burbling" ||
                idLower.contains("water") ||
                idLower.contains("liquid") -> StudioSoundCategory.WATER_LIQUID

            idLower.contains("squish") ||
                idLower.contains("pumpkin") ||
                idLower.contains("squelch") ||
                idLower.contains("squeeze") -> StudioSoundCategory.SQUISH_TEXTURE

            idLower.contains("burp") ||
                idLower.contains("belch") -> StudioSoundCategory.GAS_RELEASE

            else -> StudioSoundCategory.CUSTOM_FOLDERS
        }
    }

    fun matchesCategory(
        set: SoundSetDefinition,
        category: StudioSoundCategory,
        favorites: Set<String>,
    ): Boolean {
        return when (category) {
            StudioSoundCategory.ACTIVE_SCENE -> true
            StudioSoundCategory.ALL -> true
            StudioSoundCategory.FAVORITES -> set.id in favorites
            StudioSoundCategory.CUSTOM_FOLDERS -> set.isUserCreated
            else -> primaryCategoryOf(set) == category
        }
    }

    fun countInCategory(
        pack: SoundPack,
        category: StudioSoundCategory,
        favorites: Set<String>,
    ): Int = pack.soundSets.count { matchesCategory(it, category, favorites) }

    /**
     * Compact studio corner badge identifying folder playback & origin style.
     */
    fun cornerBadgeTag(set: SoundSetDefinition?, isIntervalFallback: Boolean = true): String {
        if (set == null) return if (isIntervalFallback) "RND" else "LOOP"
        return when {
            set.isUserCreated -> "DIR"
            set.sourceType == SoundSourceType.LOOPING -> "LOOP"
            set.id.startsWith("VSP_") -> "VSP"
            else -> "RND"
        }
    }

    /**
     * Clean, human-friendly built-in folder titles (when not renamed by the user).
     */
    private val curatedBuiltInTitlesZh: Map<String, String> = mapOf(
        "Heartbeat" to "温热心跳·低频脉动",
        "Breathing" to "近耳呼吸·轻柔气音",
        "Purring" to "猫系呼噜·胸腔微震",
        "Rumble" to "深沉腔体·暖低频底床",
        "VSP_VRChat_Movement_Loop" to "贴身轻缓律动·环绕底床",
        "Gurgles" to "经典咕噜·清润肠鸣",
        "Guts" to "深层蠕动·温厚肠音",
        "VSP_Stomach_2020_SM57" to "腹鸣·SM57 醇厚近场",
        "VSP_Stomach_2020_NT5" to "腹鸣·NT5 细腻高频",
        "VSP_Stomach_2020_X2" to "腹鸣·X2 隔音清透",
        "VSP_Stomach_2024_X2" to "腹鸣·X2 温闷质感",
        "VSP_Stomach_2024_E100S_Early" to "腹鸣·E100S 轻柔收录",
        "VSP_Stomach_2024_E100S_Mid" to "腹鸣·E100S 饱满中段",
        "VSP_Stomach_2024_E100S_Late" to "腹鸣·E100S 精选细腻",
        "VSP_VRChat_Growls_Loop" to "持续腹鸣·低沉音墙",
        "Swallows" to "经典轻缓吞咽",
        "VSP_Gulps_2020" to "贴喉近场吞咽",
        "VSP_Gulps_2024" to "湿润清脆吞咽",
        "VSP_Slurps" to "轻柔吸吮与吸管水声",
        "Burbling" to "气泡翻涌·持续水底",
        "VSP_Water_Slosh_2020" to "近距水瓶轻晃",
        "VSP_Water_Slosh_2024" to "涌动水波晃荡",
        "VSP_Liquid_Cheeks" to "口腔液态微泡搅动",
        "VSP_Liquid_Tub" to "深水盆荡漾与拍水",
        "Squishes" to "湿滑点触·轻揉挤压",
        "Squishing" to "持续湿滑揉压底床",
        "VSP_Pumpkin_Squelch_2020" to "粘稠揉压与微溅",
        "VSP_Pumpkin_Passives_Loop" to "持续粘稠细响底床",
        "VSP_Pumpkin2_Squeezes" to "深层粘稠挤压质感",
        "VSP_Pumpkin2_Passive_Loop" to "长时柔和粘稠底噪",
        "Burps" to "经典轻缓饱嗝",
        "VSP_Burps_X2_ISO" to "隔音棚醇厚饱嗝",
        "VSP_Burps_R0DE_SM57" to "近场清晰饱嗝",
        "VSP_Burps_2024_VRChat" to "自然放松饱嗝精选",
        "VSP_Burps_Rapax_2026" to "细腻短促排气精选",
    )

    fun compactDisplayName(set: SoundSetDefinition?, fallback: String, isChinese: Boolean): String {
        if (set == null) return fallback
        if (set.isUserCreated) return if (isChinese) set.nameZh else set.nameEn
        return if (isChinese) set.nameZh else set.nameEn
    }

    fun curatedBuiltInNameZh(setId: String, rawZh: String): String =
        curatedBuiltInTitlesZh[setId] ?: rawZh

    fun secondarySubtitle(set: SoundSetDefinition?, isChinese: Boolean): String {
        if (set == null) return ""
        val cat = primaryCategoryOf(set)
        val catLabel = categoryShortLabel(cat, isChinese)
        return if (isChinese) {
            "$catLabel · ${set.clips.size} 素材"
        } else {
            "$catLabel · ${set.clips.size} materials"
        }
    }

    fun categoryShortLabel(category: StudioSoundCategory, isChinese: Boolean): String = when (category) {
        StudioSoundCategory.ACTIVE_SCENE -> if (isChinese) "当前挂载" else "Mounted"
        StudioSoundCategory.ALL -> if (isChinese) "全部音源" else "All"
        StudioSoundCategory.BODY_RHYTHM -> if (isChinese) "心跳呼吸" else "Body Rhythm"
        StudioSoundCategory.STOMACH_GURGLE -> if (isChinese) "腹鸣肠涌" else "Stomach"
        StudioSoundCategory.THROAT_SWALLOW -> if (isChinese) "喉间吞咽" else "Swallows"
        StudioSoundCategory.WATER_LIQUID -> if (isChinese) "液态水声" else "Liquid"
        StudioSoundCategory.SQUISH_TEXTURE -> if (isChinese) "湿滑揉压" else "Viscous"
        StudioSoundCategory.GAS_RELEASE -> if (isChinese) "饱嗝排气" else "Release"
        StudioSoundCategory.CUSTOM_FOLDERS -> if (isChinese) "自定义文件夹" else "Custom"
        StudioSoundCategory.FAVORITES -> if (isChinese) "我的收藏" else "Favorites"
    }
}
