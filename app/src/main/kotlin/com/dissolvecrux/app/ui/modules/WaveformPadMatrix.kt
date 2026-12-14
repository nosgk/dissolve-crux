package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.EffectiveMuteMap
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.ui.LocalAppContext
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.components.WaveformSilhouetteCanvas
import com.dissolvecrux.app.ui.displaySoundscapeTitle
import com.dissolvecrux.app.ui.isChineseLocale
import com.dissolvecrux.app.ui.studioPadSurface
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr

/**
 * Row 3 Waveform Pad Matrix ("混响空间音源块矩阵"):
 * - Displays "已启用素材 xx/xx" on every mounted source pad
 * - Human-friendly acoustic folder category filter bar
 * - Long-press multi-select batch operations (Enable / Pause / Remove / Favorite / Batch Mount)
 */
@Composable
fun WaveformPadMatrix(
    soundscape: SoundscapeState,
    soundscapeIndex: Int,
    effectiveMutes: EffectiveMuteMap,
    soundPack: SoundPack,
    soundSetById: Map<String, SoundSetDefinition>,
    selectedCategory: StudioSoundCategory,
    favoriteSoundSetIds: Set<String>,
    envelopeRevision: Int,
    columns: Int,
    randomAlgorithm: RandomAlgorithmMode = RandomAlgorithmMode.REDUCE_REPEAT,
    lightweightMode: Boolean = false,
    onSelectCategory: (StudioSoundCategory) -> Unit,
    onOpenLayerDrawer: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onToggleTrackActive: (SourceTrackState) -> Unit,
    onOpenTrackMaterials: (SourceTrackState) -> Unit,
    onBatchSetTracksActive: (Set<String>, Boolean) -> Unit,
    onBatchRemoveTracks: (Set<String>) -> Unit,
    onBatchSetFavorites: (Set<String>, Boolean) -> Unit,
    onBatchMountSoundSets: (List<SoundSetDefinition>) -> Unit,
    onMountSoundSet: (SoundSetDefinition) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenFullLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalAppContext.current
    val isZh = context.isChineseLocale()
    val palette = StudioTheme.colors
    val haptics = LocalHapticFeedback.current

    var batchTrackIds by remember(soundscape.id, selectedCategory) { mutableStateOf<Set<String>>(emptySet()) }
    var batchFolderIds by remember(selectedCategory) { mutableStateOf<Set<String>>(emptySet()) }
    val inTrackBatchMode = selectedCategory == StudioSoundCategory.ACTIVE_SCENE && batchTrackIds.isNotEmpty()
    val inFolderBatchMode = selectedCategory != StudioSoundCategory.ACTIVE_SCENE && batchFolderIds.isNotEmpty()

    // Prune stale selected track IDs if tracks are removed
    LaunchedEffect(soundscape.sources) {
        if (batchTrackIds.isNotEmpty()) {
            val valid = soundscape.sources.map { it.id }.toSet()
            batchTrackIds = batchTrackIds.intersect(valid)
        }
    }

    val selectedTrackId = soundscape.resolvedSelectedSource()?.id
    val layerDisplayName = displaySoundscapeTitle(
        rawName = soundscape.name,
        isChinese = isZh,
        fallbackName = tr(R.string.soundscape_prefix, soundscapeIndex + 1),
    )

    val filteredLibrarySets = remember(soundPack, selectedCategory, favoriteSoundSetIds) {
        if (selectedCategory == StudioSoundCategory.ACTIVE_SCENE) {
            emptyList()
        } else {
            soundPack.soundSets.filter {
                SoundCategoryCatalog.matchesCategory(it, selectedCategory, favoriteSoundSetIds)
            }
        }
    }

    val visibleSetIds = remember(soundscape.sources, filteredLibrarySets) {
        if (selectedCategory == StudioSoundCategory.ACTIVE_SCENE) {
            soundscape.sources.mapNotNull { soundSetById[it.soundSetId] }.distinctBy { it.id }
        } else {
            filteredLibrarySets.take(16)
        }
    }
    LaunchedEffect(visibleSetIds, lightweightMode) {
        if (lightweightMode) return@LaunchedEffect
        visibleSetIds.forEach { set ->
            WaveformEnvelopeCache.ensureEnvelopeLoaded(context, set)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .studioRackPanel(cornerRadius = 12.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Batch Operations Bar (appears when user long-presses any source pad)
        if (inTrackBatchMode) {
            val selectedTracks = soundscape.sources.filter { it.id in batchTrackIds }
            val selectedSetIds = selectedTracks.map { it.soundSetId }.toSet()
            val allFav = selectedSetIds.isNotEmpty() && selectedSetIds.all { it in favoriteSoundSetIds }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(palette.goldContainer.copy(alpha = 0.85f))
                    .border(1.dp, palette.goldPrimary, RoundedCornerShape(9.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(R.string.batch_selected_count, batchTrackIds.size),
                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BatchActionPill(
                        icon = Icons.Rounded.DoneAll,
                        label = tr(
                            if (batchTrackIds.size == soundscape.sources.size) R.string.batch_deselect_all else R.string.batch_select_all,
                        ),
                        tint = palette.goldBright,
                        onClick = {
                            batchTrackIds = if (batchTrackIds.size == soundscape.sources.size) {
                                emptySet()
                            } else {
                                soundscape.sources.map { it.id }.toSet()
                            }
                        },
                    )
                    BatchActionPill(
                        icon = Icons.Rounded.PlayArrow,
                        label = tr(R.string.batch_enable),
                        tint = palette.cyanSpatial,
                        onClick = {
                            onBatchSetTracksActive(batchTrackIds, true)
                            batchTrackIds = emptySet()
                        },
                    )
                    BatchActionPill(
                        icon = Icons.Rounded.Pause,
                        label = tr(R.string.batch_pause),
                        tint = palette.goldPrimary,
                        onClick = {
                            onBatchSetTracksActive(batchTrackIds, false)
                            batchTrackIds = emptySet()
                        },
                    )
                    BatchActionPill(
                        icon = if (allFav) Icons.Rounded.StarOutline else Icons.Rounded.Star,
                        label = tr(if (allFav) R.string.batch_unfavorite else R.string.batch_favorite),
                        tint = palette.goldBright,
                        onClick = {
                            onBatchSetFavorites(selectedSetIds, !allFav)
                            batchTrackIds = emptySet()
                        },
                    )
                    BatchActionPill(
                        icon = Icons.Rounded.DeleteOutline,
                        label = tr(R.string.batch_remove),
                        tint = palette.coralRight,
                        onClick = {
                            onBatchRemoveTracks(batchTrackIds)
                            batchTrackIds = emptySet()
                        },
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.surfaceCard)
                        .clickable { batchTrackIds = emptySet() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr(R.string.batch_exit),
                        tint = palette.textPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else if (inFolderBatchMode) {
            val allFav = batchFolderIds.all { it in favoriteSoundSetIds }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(palette.goldContainer.copy(alpha = 0.85f))
                    .border(1.dp, palette.goldPrimary, RoundedCornerShape(9.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(R.string.batch_selected_count, batchFolderIds.size),
                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BatchActionPill(
                        icon = Icons.Rounded.DoneAll,
                        label = tr(
                            if (batchFolderIds.size == filteredLibrarySets.size) R.string.batch_deselect_all else R.string.batch_select_all,
                        ),
                        tint = palette.goldBright,
                        onClick = {
                            batchFolderIds = if (batchFolderIds.size == filteredLibrarySets.size) {
                                emptySet()
                            } else {
                                filteredLibrarySets.map { it.id }.toSet()
                            }
                        },
                    )
                    BatchActionPill(
                        icon = Icons.Rounded.Add,
                        label = tr(R.string.batch_mount),
                        tint = palette.cyanSpatial,
                        onClick = {
                            val sets = filteredLibrarySets.filter { it.id in batchFolderIds }
                            onBatchMountSoundSets(sets)
                            batchFolderIds = emptySet()
                        },
                    )
                    BatchActionPill(
                        icon = if (allFav) Icons.Rounded.StarOutline else Icons.Rounded.Star,
                        label = tr(if (allFav) R.string.batch_unfavorite else R.string.batch_favorite),
                        tint = palette.goldBright,
                        onClick = {
                            onBatchSetFavorites(batchFolderIds, !allFav)
                            batchFolderIds = emptySet()
                        },
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.surfaceCard)
                        .clickable { batchFolderIds = emptySet() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr(R.string.batch_exit),
                        tint = palette.textPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Category & Layer Filter Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.goldPrimary.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenLayerDrawer)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tr(R.string.matrix_source_origin),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Text(
                    text = layerDisplayName,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val categoryPills = listOf(
                StudioSoundCategory.ACTIVE_SCENE to tr(R.string.cat_active_tracks, soundscape.sources.size),
                StudioSoundCategory.BODY_RHYTHM to tr(
                    R.string.cat_body_rhythm,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.BODY_RHYTHM, favoriteSoundSetIds),
                ),
                StudioSoundCategory.STOMACH_GURGLE to tr(
                    R.string.cat_stomach_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.STOMACH_GURGLE, favoriteSoundSetIds),
                ),
                StudioSoundCategory.THROAT_SWALLOW to tr(
                    R.string.cat_throat_swallow,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.THROAT_SWALLOW, favoriteSoundSetIds),
                ),
                StudioSoundCategory.WATER_LIQUID to tr(
                    R.string.cat_water_liquid,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.WATER_LIQUID, favoriteSoundSetIds),
                ),
                StudioSoundCategory.SQUISH_TEXTURE to tr(
                    R.string.cat_squish_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.SQUISH_TEXTURE, favoriteSoundSetIds),
                ),
                StudioSoundCategory.GAS_RELEASE to tr(
                    R.string.cat_burp_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.GAS_RELEASE, favoriteSoundSetIds),
                ),
                StudioSoundCategory.CUSTOM_FOLDERS to tr(
                    R.string.cat_custom_folders,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.CUSTOM_FOLDERS, favoriteSoundSetIds),
                ),
                StudioSoundCategory.FAVORITES to tr(R.string.cat_favorites, favoriteSoundSetIds.size),
            )

            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                items(categoryPills, key = { it.first.name }) { (cat, label) ->
                    val isSelected = cat == selectedCategory
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) palette.goldContainer else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (isSelected) palette.goldPrimary else palette.borderSubtle,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable { onSelectCategory(cat) }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) palette.goldBright else palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceCard)
                    .border(1.dp, palette.borderHairline, RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenFullLibrary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FilterList,
                    contentDescription = tr(R.string.tab_sound_library),
                    tint = palette.goldPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Pad Grid Content
        val safeCols = columns.coerceIn(2, 4)
        if (selectedCategory == StudioSoundCategory.ACTIVE_SCENE) {
            val mounted = soundscape.sources
            val totalCells = mounted.size + 1
            val rowCount = (totalCells + safeCols - 1) / safeCols
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0 until rowCount) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (c in 0 until safeCols) {
                            val idx = r * safeCols + c
                            when {
                                idx < mounted.size -> {
                                    val track = mounted[idx]
                                    key(track.id) {
                                        val setDef = soundSetById[track.soundSetId]
                                        val effMuted = effectiveMutes.sourceMuted[track.id] == true
                                        val isBatchChecked = track.id in batchTrackIds
                                        val isStarred = track.soundSetId in favoriteSoundSetIds
                                        MountedSourcePadCard(
                                            track = track,
                                            soundSet = setDef,
                                            selected = track.id == selectedTrackId,
                                            effectivelyMuted = effMuted,
                                            isFavorite = isStarred,
                                            inBatchMode = inTrackBatchMode,
                                            batchChecked = isBatchChecked,
                                            envelopeRevision = envelopeRevision,
                                            lightweightMode = lightweightMode,
                                            onSelect = {
                                                if (inTrackBatchMode) {
                                                    batchTrackIds = if (isBatchChecked) {
                                                        batchTrackIds - track.id
                                                    } else {
                                                        batchTrackIds + track.id
                                                    }
                                                } else {
                                                    onSelectTrack(track.id)
                                                }
                                            },
                                            onLongPress = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                batchTrackIds = batchTrackIds + track.id
                                            },
                                            onToggleActive = { onToggleTrackActive(track) },
                                            onOpenMaterials = { onOpenTrackMaterials(track) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                idx == mounted.size -> {
                                    AddSourcePadTile(
                                        onClick = onOpenFullLibrary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                else -> {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (filteredLibrarySets.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr(R.string.materials_empty_match),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
            } else {
                val rows = filteredLibrarySets.chunked(safeCols)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { rowSets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowSets.forEach { setDef ->
                                key(setDef.id) {
                                    val isChecked = setDef.id in batchFolderIds
                                    LibraryQuickMountPadCard(
                                        soundSet = setDef,
                                        isFavorite = setDef.id in favoriteSoundSetIds,
                                        mountedCount = soundscape.sources.count { it.soundSetId == setDef.id },
                                        inBatchMode = inFolderBatchMode,
                                        batchChecked = isChecked,
                                        envelopeRevision = envelopeRevision,
                                        lightweightMode = lightweightMode,
                                        onMount = {
                                            if (inFolderBatchMode) {
                                                batchFolderIds = if (isChecked) {
                                                    batchFolderIds - setDef.id
                                                } else {
                                                    batchFolderIds + setDef.id
                                                }
                                            } else {
                                                onMountSoundSet(setDef)
                                            }
                                        },
                                        onLongPress = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            batchFolderIds = batchFolderIds + setDef.id
                                        },
                                        onAudition = {
                                            SoundscapeRandomizer.pickAuditionClip(
                                                setDef.id,
                                                setDef.clips,
                                                randomAlgorithm,
                                            )?.let(onPreviewClip)
                                        },
                                        onToggleFavorite = { onToggleFavorite(setDef.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            if (rowSets.size < safeCols) {
                                repeat(safeCols - rowSets.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val palette = StudioTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(palette.surfaceCard)
            .border(0.75.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MountedSourcePadCard(
    track: SourceTrackState,
    soundSet: SoundSetDefinition?,
    selected: Boolean,
    effectivelyMuted: Boolean,
    isFavorite: Boolean,
    inBatchMode: Boolean,
    batchChecked: Boolean,
    envelopeRevision: Int,
    lightweightMode: Boolean,
    onSelect: () -> Unit,
    onLongPress: () -> Unit,
    onToggleActive: () -> Unit,
    onOpenMaterials: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val audible = track.active && !effectivelyMuted
    val baseTag = if (track.isInterval) "RND" else "LOOP"
    val badgeTag = if (track.materialOverlayEnabled) {
        val (ovLo, ovHi) = track.normalizedOverlayRange()
        if (ovLo == ovHi) "$baseTag ×$ovLo" else "$baseTag ×$ovLo-$ovHi"
    } else {
        baseTag
    }
    val title = SoundCategoryCatalog.compactDisplayName(soundSet, track.name, isZh)
    val envelopeBars = remember(track.soundSetId, track.isInterval, envelopeRevision, lightweightMode) {
        if (lightweightMode) emptyList() else WaveformEnvelopeCache.getEnvelope(track.soundSetId, isLooping = !track.isInterval)
    }
    val totalClips = soundSet?.clips?.size ?: 0
    val activeCount = remember(track.selectedClipKeys, track.isInterval, soundSet) {
        track.resolveActiveClipKeys(soundSet).size.coerceAtMost(totalClips)
    }

    Box(
        modifier = modifier
            .heightIn(min = 90.dp)
            .studioPadSurface(selected = selected || batchChecked, audible = audible, cornerRadius = 10.dp)
            .then(
                if (batchChecked) Modifier.border(1.5.dp, palette.cyanSpatial, RoundedCornerShape(10.dp))
                else Modifier,
            )
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onLongPress,
            )
            .alpha(if (audible || selected || batchChecked) 1f else 0.64f),
    ) {
        // Top-Start Corner Ribbon (RND / LOOP)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(topStart = 10.dp, bottomEnd = 7.dp))
                .background(if (selected) palette.goldPrimary else palette.goldContainer)
                .padding(horizontal = 6.dp, vertical = 1.5.dp),
        ) {
            Text(
                text = badgeTag,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (selected) palette.onGold else palette.goldBright,
            )
        }

        // Top-End Batch Checkbox or Active Materials Pill ("已启用素材 xx/xx")
        if (inBatchMode) {
            Icon(
                imageVector = if (batchChecked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (batchChecked) palette.cyanSpatial else palette.textMuted,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 6.dp)
                    .size(16.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 5.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.bgCanvas.copy(alpha = 0.85f))
                    .border(0.75.dp, palette.goldPrimary.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                    .clickable(onClick = onOpenMaterials)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = tr(R.string.pad_active_materials, activeCount, totalClips),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldBright,
                    maxLines = 1,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 21.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Left Pulse Emblem + Quick Active / Materials Mini Buttons
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                    contentDescription = null,
                    tint = when {
                        selected -> palette.goldBright
                        audible -> palette.textSecondary
                        else -> palette.textMuted
                    },
                    modifier = Modifier.size(20.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (track.active) palette.goldContainer else palette.bgCanvas)
                            .clickable(onClick = onToggleActive),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (track.active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = tr(if (track.active) R.string.action_pause else R.string.action_play),
                            tint = if (track.active) palette.goldBright else palette.textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.bgCanvas)
                            .clickable(onClick = onOpenMaterials),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = tr(R.string.materials_title, title),
                            tint = palette.goldPrimary.copy(alpha = 0.88f),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            // Right Title + Star + Status LED + Waveform Silhouette
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) palette.goldBright else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = palette.goldBright,
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .size(11.dp),
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    track.soloed -> palette.goldBright
                                    track.muted || effectivelyMuted -> palette.coralRight
                                    audible -> palette.cyanSpatial
                                    else -> palette.textMuted
                                },
                            ),
                    )
                }

                if (!lightweightMode) {
                    WaveformSilhouetteCanvas(
                        bars = envelopeBars,
                        selected = selected,
                        audible = audible,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                    )
                } else {
                    Text(
                        text = "${(track.volume * 100f).toInt()}% · ${
                            if (track.isInterval) "${ParamMapping.formatIntervalSeconds(track.intervalMinSec)}-${ParamMapping.formatIntervalSeconds(track.intervalMaxSec)}"
                            else ParamMapping.formatPitchPercent(track.pitch)
                        }",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryQuickMountPadCard(
    soundSet: SoundSetDefinition,
    isFavorite: Boolean,
    mountedCount: Int,
    inBatchMode: Boolean,
    batchChecked: Boolean,
    envelopeRevision: Int,
    lightweightMode: Boolean,
    onMount: () -> Unit,
    onLongPress: () -> Unit,
    onAudition: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val badgeTag = SoundCategoryCatalog.cornerBadgeTag(soundSet)
    val title = SoundCategoryCatalog.compactDisplayName(soundSet, soundSet.id, isZh)
    val envelopeBars = remember(soundSet.id, envelopeRevision, lightweightMode) {
        if (lightweightMode) emptyList()
        else WaveformEnvelopeCache.getEnvelope(soundSet.id, isLooping = soundSet.sourceType == SoundSourceType.LOOPING)
    }

    Box(
        modifier = modifier
            .heightIn(min = 84.dp)
            .studioPadSurface(selected = mountedCount > 0 || batchChecked, audible = true, cornerRadius = 10.dp)
            .then(
                if (batchChecked) Modifier.border(1.5.dp, palette.cyanSpatial, RoundedCornerShape(10.dp))
                else Modifier,
            )
            .combinedClickable(
                onClick = onMount,
                onLongClick = onLongPress,
            ),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(topStart = 10.dp, bottomEnd = 7.dp))
                .background(palette.goldContainer)
                .padding(horizontal = 6.dp, vertical = 1.5.dp),
        ) {
            Text(
                text = if (mountedCount > 0) "$badgeTag ×$mountedCount" else badgeTag,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                color = palette.goldBright,
            )
        }

        if (inBatchMode) {
            Icon(
                imageVector = if (batchChecked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (batchChecked) palette.cyanSpatial else palette.textMuted,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 6.dp)
                    .size(16.dp),
            )
        } else {
            Text(
                text = tr(R.string.folder_materials_count, soundSet.clips.size),
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 8.5.sp,
                color = palette.textSecondary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 6.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 19.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.goldContainer)
                        .clickable(onClick = onMount),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = tr(R.string.pad_mount_to_layer),
                        tint = palette.goldBright,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.bgCanvas)
                            .clickable(onClick = onAudition),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = tr(R.string.materials_audition_play),
                            tint = palette.cyanSpatial,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.bgCanvas)
                            .clickable(onClick = onToggleFavorite),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = tr(R.string.favorite_toggle_desc),
                            tint = if (isFavorite) palette.goldBright else palette.textMuted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!lightweightMode) {
                    WaveformSilhouetteCanvas(
                        bars = envelopeBars,
                        selected = mountedCount > 0,
                        audible = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                    )
                } else {
                    Text(
                        text = tr(R.string.folder_materials_count, soundSet.clips.size),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 10.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddSourcePadTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .heightIn(min = 90.dp)
            .clip(shape)
            .background(palette.surfaceRack)
            .border(1.dp, palette.borderHairline, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = palette.goldPrimary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = tr(R.string.action_add_sound),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.goldPrimary,
            )
        }
    }
}
