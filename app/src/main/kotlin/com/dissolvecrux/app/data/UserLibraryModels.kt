package com.dissolvecrux.app.data

import kotlinx.serialization.Serializable

/**
 * User-created sound source folder ("音源文件夹") containing linked material keys ("素材").
 */
@Serializable
data class UserSoundFolder(
    val id: String,
    val name: String,
    val categoryId: String = StudioSoundCategory.CUSTOM_FOLDERS.name,
    val sourceType: SoundSourceType = SoundSourceType.INTERVAL,
    val linkedClipKeys: List<String> = emptyList(),
)

/**
 * Persisted overlay over the bundled SoundPack enabling:
 * - Unlimited custom sound source folders
 * - Renaming any folder (built-in or custom)
 * - Linking / unlinking materials inside any folder
 * - Renaming any material (built-in or imported)
 * - Importing local audio files from device storage as new materials
 */
@Serializable
data class UserLibraryState(
    val customFolders: List<UserSoundFolder> = emptyList(),
    val folderNameOverrides: Map<String, String> = emptyMap(),
    val folderCategoryOverrides: Map<String, String> = emptyMap(),
    val folderLinkedClipOverrides: Map<String, List<String>> = emptyMap(),
    val materialNameOverrides: Map<String, String> = emptyMap(),
    val customMaterials: List<AudioClipSpec> = emptyList(),
)

/**
 * Merges the immutable bundled SoundPack with user folders, renames, linked materials,
 * and imported local audio materials into a unified effective SoundPack.
 */
object SoundLibraryMerger {

    fun buildMaterialPool(
        bundledPack: SoundPack,
        userLibrary: UserLibraryState,
    ): Map<String, AudioClipSpec> {
        val map = LinkedHashMap<String, AudioClipSpec>(bundledPack.totalClipCount + userLibrary.customMaterials.size)
        for (set in bundledPack.soundSets) {
            for (clip in set.clips) {
                val renamed = userLibrary.materialNameOverrides[clip.key]?.trim().orEmpty()
                val effectiveClip = if (renamed.isNotEmpty()) {
                    clip.copy(titleZh = renamed, titleEn = renamed)
                } else {
                    clip
                }
                map[clip.key] = effectiveClip
            }
        }
        for (custom in userLibrary.customMaterials) {
            val renamed = userLibrary.materialNameOverrides[custom.key]?.trim().orEmpty()
            val effectiveClip = if (renamed.isNotEmpty()) {
                custom.copy(titleZh = renamed, titleEn = renamed)
            } else {
                custom
            }
            map[custom.key] = effectiveClip
        }
        return map
    }

    fun merge(
        bundledPack: SoundPack,
        userLibrary: UserLibraryState,
    ): SoundPack {
        val materialPool = buildMaterialPool(bundledPack, userLibrary)

        val resolvedBuiltIns = bundledPack.soundSets.map { set ->
            val nameOverride = userLibrary.folderNameOverrides[set.id]?.trim().orEmpty()
            val catOverride = userLibrary.folderCategoryOverrides[set.id]
            val linkedKeys = userLibrary.folderLinkedClipOverrides[set.id]
            val resolvedClips = if (linkedKeys != null) {
                linkedKeys.mapNotNull { materialPool[it] }.distinctBy { it.key }
            } else {
                set.clips.map { materialPool[it.key] ?: it }
            }

            val defaultCuratedZh = SoundCategoryCatalog.curatedBuiltInNameZh(set.id, set.nameZh)
            set.copy(
                nameZh = nameOverride.ifEmpty { defaultCuratedZh },
                nameEn = nameOverride.ifEmpty { set.nameEn },
                customCategoryId = catOverride,
                clips = resolvedClips,
                isUserCreated = false,
            )
        }

        val resolvedCustomFolders = userLibrary.customFolders.map { folder ->
            val nameOverride = userLibrary.folderNameOverrides[folder.id]?.trim().orEmpty()
            val finalName = nameOverride.ifEmpty { folder.name }
            val resolvedClips = folder.linkedClipKeys
                .mapNotNull { materialPool[it] }
                .distinctBy { it.key }

            SoundSetDefinition(
                id = folder.id,
                nameZh = finalName,
                nameEn = finalName,
                sourceType = folder.sourceType,
                defaults = SoundSetDefaults(
                    volume = 0.85f,
                    pitch = 1.0f,
                    intervalMinSec = 3.5f,
                    intervalMaxSec = 7.5f,
                    pitchMin = 0.9f,
                    pitchMax = 1.1f,
                    panMin = -0.55f,
                    panMax = 0.55f,
                ),
                clips = resolvedClips,
                isUserCreated = true,
                customCategoryId = userLibrary.folderCategoryOverrides[folder.id] ?: folder.categoryId,
            )
        }

        return bundledPack.copy(
            soundSets = resolvedCustomFolders + resolvedBuiltIns,
        )
    }
}
