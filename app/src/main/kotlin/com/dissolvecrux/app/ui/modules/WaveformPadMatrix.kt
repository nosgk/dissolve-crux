package com.dissolvecrux.app.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.EffectiveMuteMap
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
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
 * Row 3 Waveform Pad Matrix ("波形来源" + Category Filter Bar + Multi-Column Glowing Pad Grid).
 * Supports both managing mounted tracks in the active soundscape and quick-mounting from acoustic categories.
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
    onSelectCategory: (StudioSoundCategory) -> Unit,
    onOpenLayerDrawer: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onToggleTrackActive: (SourceTrackState) -> Unit,
    onOpenTrackVariants: (SourceTrackState) -> Unit,
    onMountSoundSet: (SoundSetDefinition) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenFullLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalAppContext.current
    val isZh = context.isChineseLocale()
    val palette = StudioTheme.colors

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

    // Lazily warm up real Ogg waveform silhouettes for currently visible tracks/library sets
    val visibleSetIds = remember(soundscape.sources, filteredLibrarySets) {
        if (selectedCategory == StudioSoundCategory.ACTIVE_SCENE) {
            soundscape.sources.mapNotNull { soundSetById[it.soundSetId] }.distinctBy { it.id }
        } else {
            filteredLibrarySets.take(16)
        }
    }
    LaunchedEffect(visibleSetIds) {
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
        // Category & Layer Filter Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Leftmost Layer Selector Pill ("声景层 ▸")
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

            // Scrollable Acoustic Category Pills
            val categoryPills = listOf(
                StudioSoundCategory.ACTIVE_SCENE to tr(R.string.cat_active_tracks, soundscape.sources.size),
                StudioSoundCategory.CORE_ORIGINAL to tr(
                    R.string.cat_core_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.CORE_ORIGINAL, favoriteSoundSetIds),
                ),
                StudioSoundCategory.STOMACH_GURGLE to tr(
                    R.string.cat_stomach_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.STOMACH_GURGLE, favoriteSoundSetIds),
                ),
                StudioSoundCategory.LIQUID_SWALLOW to tr(
                    R.string.cat_liquid_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.LIQUID_SWALLOW, favoriteSoundSetIds),
                ),
                StudioSoundCategory.SQUISH_FLESH to tr(
                    R.string.cat_squish_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.SQUISH_FLESH, favoriteSoundSetIds),
                ),
                StudioSoundCategory.BURP_RELEASE to tr(
                    R.string.cat_burp_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.BURP_RELEASE, favoriteSoundSetIds),
                ),
                StudioSoundCategory.PULSE_LOOP to tr(
                    R.string.cat_loop_sets,
                    SoundCategoryCatalog.countInCategory(soundPack, StudioSoundCategory.PULSE_LOOP, favoriteSoundSetIds),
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

            // Right Filter / Full Library Button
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
            // Build rows including a trailing "+ Add Sound" pad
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
                                        MountedSourcePadCard(
                                            track = track,
                                            soundSet = setDef,
                                            selected = track.id == selectedTrackId,
                                            effectivelyMuted = effMuted,
                                            envelopeRevision = envelopeRevision,
                                            onSelect = { onSelectTrack(track.id) },
                                            onToggleActive = { onToggleTrackActive(track) },
                                            onOpenVariants = { onOpenTrackVariants(track) },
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
                        text = tr(R.string.variants_empty_match),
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
                                    LibraryQuickMountPadCard(
                                        soundSet = setDef,
                                        isFavorite = setDef.id in favoriteSoundSetIds,
                                        mountedCount = soundscape.sources.count { it.soundSetId == setDef.id },
                                        envelopeRevision = envelopeRevision,
                                        onMount = { onMountSoundSet(setDef) },
                                        onAudition = {
                                            setDef.clips.firstOrNull()?.let(onPreviewClip)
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
private fun MountedSourcePadCard(
    track: SourceTrackState,
    soundSet: SoundSetDefinition?,
    selected: Boolean,
    effectivelyMuted: Boolean,
    envelopeRevision: Int,
    onSelect: () -> Unit,
    onToggleActive: () -> Unit,
    onOpenVariants: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val audible = track.active && !effectivelyMuted
    val badgeTag = SoundCategoryCatalog.cornerBadgeTag(soundSet, isIntervalFallback = track.isInterval)
    val title = SoundCategoryCatalog.compactDisplayName(soundSet, track.name, isZh)
    val envelopeBars = remember(track.soundSetId, track.isInterval, envelopeRevision) {
        WaveformEnvelopeCache.getEnvelope(track.soundSetId, isLooping = !track.isInterval)
    }

    Box(
        modifier = modifier
            .heightIn(min = 78.dp)
            .studioPadSurface(selected = selected, audible = audible, cornerRadius = 10.dp)
            .clickable(onClick = onSelect)
            .alpha(if (audible || selected) 1f else 0.62f),
    ) {
        // Corner ribbon badge (RND / LOOP / VSP)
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Left Pulse Emblem + Quick Active/Variant Mini Buttons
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
                    modifier = Modifier.size(22.dp),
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
                            .clickable(onClick = onOpenVariants),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = tr(R.string.variants_title, title),
                            tint = palette.goldPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            // Right Title + Status LED + Waveform Silhouette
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
                    Spacer(Modifier.width(4.dp))
                    // Status LED indicator (Cyan = audible, Gold = solo, Coral = muted, Gray = off)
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

                WaveformSilhouetteCanvas(
                    bars = envelopeBars,
                    selected = selected,
                    audible = audible,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryQuickMountPadCard(
    soundSet: SoundSetDefinition,
    isFavorite: Boolean,
    mountedCount: Int,
    envelopeRevision: Int,
    onMount: () -> Unit,
    onAudition: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val badgeTag = SoundCategoryCatalog.cornerBadgeTag(soundSet)
    val title = SoundCategoryCatalog.compactDisplayName(soundSet, soundSet.id, isZh)
    val envelopeBars = remember(soundSet.id, envelopeRevision) {
        WaveformEnvelopeCache.getEnvelope(soundSet.id, isLooping = soundSet.sourceType == SoundSourceType.LOOPING)
    }

    Box(
        modifier = modifier
            .heightIn(min = 78.dp)
            .studioPadSurface(selected = mountedCount > 0, audible = true, cornerRadius = 10.dp)
            .clickable(onClick = onMount),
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 7.dp),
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
                            contentDescription = tr(R.string.variants_audition_play),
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
                WaveformSilhouetteCanvas(
                    bars = envelopeBars,
                    selected = mountedCount > 0,
                    audible = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                )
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
            .heightIn(min = 78.dp)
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
