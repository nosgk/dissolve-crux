package com.dissolvecrux.app.ui.tabs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AudioDecodeCache
import com.dissolvecrux.app.audio.EffectiveMuteMap
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.RandomAlgorithmMode
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.SoundscapeRandomizer
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.ui.LocalAppContext
import com.dissolvecrux.app.ui.StudioTheme
import com.dissolvecrux.app.ui.UnboundedDbEditDialog
import com.dissolvecrux.app.ui.components.StudioTickFader
import com.dissolvecrux.app.ui.components.WaveformSilhouetteCanvas
import com.dissolvecrux.app.ui.displaySoundscapeTitle
import com.dissolvecrux.app.ui.formatDurationCompact
import com.dissolvecrux.app.ui.isChineseLocale
import com.dissolvecrux.app.ui.studioPadSurface
import com.dissolvecrux.app.ui.studioRackPanel
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Full-screen Sound Folder & Materials Library Workspace ("音源文件夹库"):
 * - Unlimited custom folder creation, renaming, category organization, and local audio import
 * - Long-press multi-select batch operations (Mount, Favorite, Delete custom folders)
 * - Opening any folder manages its linked materials, renames materials, links existing materials, or imports files
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SoundLibraryWorkspace(
    soundPack: SoundPack,
    activeSoundscape: SoundscapeState?,
    favoriteSoundSetIds: Set<String>,
    envelopeRevision: Int,
    columns: Int,
    randomAlgorithm: RandomAlgorithmMode = RandomAlgorithmMode.REDUCE_REPEAT,
    lightweightMode: Boolean = false,
    onMountSoundSet: (SoundSetDefinition) -> Unit,
    onBatchMountSoundSets: (List<SoundSetDefinition>) -> Unit,
    onOpenFolderMaterials: (SoundSetDefinition) -> Unit,
    onCreateNewFolder: () -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteCustomFolder: (String) -> Unit,
    onImportLocalAudio: () -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onStopPreview: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onBatchSetFavorites: (Set<String>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalAppContext.current
    val isZh = context.isChineseLocale()
    val palette = StudioTheme.colors
    val haptics = LocalHapticFeedback.current

    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(StudioSoundCategory.ALL) }
    var previewingSetId by remember { mutableStateOf<String?>(null) }
    var renamingFolder by remember { mutableStateOf<SoundSetDefinition?>(null) }
    var batchSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val inBatchMode = batchSelectedIds.isNotEmpty()

    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
    }

    LaunchedEffect(previewingSetId) {
        if (previewingSetId != null) {
            delay(280.milliseconds)
            while (NativeAudioBridge.nativeIsPreviewActive()) {
                delay(200.milliseconds)
            }
            previewingSetId = null
        }
    }

    val filteredSets = remember(soundPack, query, category, favoriteSoundSetIds, isZh) {
        val needle = query.trim().lowercase(Locale.US)
        soundPack.soundSets.filter { set ->
            if (!SoundCategoryCatalog.matchesCategory(set, category, favoriteSoundSetIds)) {
                return@filter false
            }
            if (needle.isEmpty()) return@filter true
            set.id.lowercase(Locale.US).contains(needle) ||
                set.nameZh.lowercase(Locale.US).contains(needle) ||
                set.nameEn.lowercase(Locale.US).contains(needle) ||
                set.clips.any {
                    it.displayTitle(isZh).lowercase(Locale.US).contains(needle) ||
                        it.titleEn.lowercase(Locale.US).contains(needle)
                }
        }
    }

    LaunchedEffect(filteredSets, lightweightMode) {
        if (lightweightMode) return@LaunchedEffect
        filteredSets.take(24).forEach { set ->
            WaveformEnvelopeCache.ensureEnvelopeLoaded(context, set)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Batch Bar if active
        if (inBatchMode) {
            val allFav = batchSelectedIds.all { it in favoriteSoundSetIds }
            val customDeletable = filteredSets.filter { it.id in batchSelectedIds && it.isUserCreated }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.goldContainer)
                    .border(1.dp, palette.goldPrimary, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(R.string.batch_selected_count, batchSelectedIds.size),
                    style = MaterialTheme.typography.labelLarge.tabularNums(),
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            batchSelectedIds = if (batchSelectedIds.size == filteredSets.size) {
                                emptySet()
                            } else {
                                filteredSets.map { it.id }.toSet()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(if (batchSelectedIds.size == filteredSets.size) R.string.batch_deselect_all else R.string.batch_select_all), fontSize = 11.sp)
                    }
                    FilledTonalButton(
                        onClick = {
                            onBatchMountSoundSets(filteredSets.filter { it.id in batchSelectedIds })
                            batchSelectedIds = emptySet()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.batch_mount), fontSize = 11.sp)
                    }
                    FilledTonalButton(
                        onClick = {
                            onBatchSetFavorites(batchSelectedIds, !allFav)
                            batchSelectedIds = emptySet()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(if (allFav) Icons.Rounded.StarOutline else Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(if (allFav) R.string.batch_unfavorite else R.string.batch_favorite), fontSize = 11.sp)
                    }
                    if (customDeletable.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                customDeletable.forEach { onDeleteCustomFolder(it.id) }
                                batchSelectedIds = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = palette.coralRight, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr(R.string.action_delete), fontSize = 11.sp, color = palette.coralRight)
                        }
                    }
                }
                IconButton(onClick = { batchSelectedIds = emptySet() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = tr(R.string.batch_exit), tint = palette.textPrimary)
                }
            }
        }

        // Search, Folder Creation & Category Control Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onCreateNewFolder,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.goldPrimary,
                        contentColor = palette.onGold,
                    ),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.folder_create_title), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onImportLocalAudio,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.folder_import_audio), fontSize = 12.sp)
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(tr(R.string.sounds_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.goldPrimary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                },
            )

            val chips = listOf(
                StudioSoundCategory.ALL to tr(R.string.cat_all_sets, soundPack.soundSets.size),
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                items(chips, key = { it.first.name }) { (cat, label) ->
                    val selected = cat == category
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) palette.goldContainer else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (selected) palette.goldPrimary else palette.borderSubtle,
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { category = cat }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) palette.goldBright else palette.textSecondary,
                        )
                    }
                }
            }
        }

        // Responsive Grid of Sound Source Folder Cards
        val safeCols = columns.coerceIn(1, 3)
        if (filteredSets.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .studioRackPanel(cornerRadius = 12.dp)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr(R.string.materials_empty_match),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                )
            }
        } else {
            filteredSets.chunked(safeCols).forEach { rowSets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowSets.forEach { set ->
                        key(set.id) {
                            val mountedCount = activeSoundscape?.sources?.count { it.soundSetId == set.id } ?: 0
                            val isFav = set.id in favoriteSoundSetIds
                            val isChecked = set.id in batchSelectedIds
                            val isPreviewing = previewingSetId == set.id
                            val durLabel = formatDurationCompact(set.totalDurationSec, isZh)
                            val meta = SoundCategoryCatalog.secondarySubtitle(set, isZh) + " · $durLabel"
                            val envBars = remember(set.id, envelopeRevision) {
                                WaveformEnvelopeCache.getEnvelope(
                                    set.id,
                                    isLooping = set.sourceType == SoundSourceType.LOOPING,
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .studioPadSurface(selected = mountedCount > 0 || isChecked, audible = true, cornerRadius = 12.dp)
                                    .then(
                                        if (isChecked) Modifier.border(1.5.dp, palette.cyanSpatial, RoundedCornerShape(12.dp))
                                        else Modifier,
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (inBatchMode) {
                                                batchSelectedIds = if (isChecked) {
                                                    batchSelectedIds - set.id
                                                } else {
                                                    batchSelectedIds + set.id
                                                }
                                            } else {
                                                onOpenFolderMaterials(set)
                                            }
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            batchSelectedIds = batchSelectedIds + set.id
                                        },
                                    )
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (inBatchMode) {
                                            Icon(
                                                imageVector = if (isChecked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                                contentDescription = null,
                                                tint = if (isChecked) palette.cyanSpatial else palette.textMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderOpen,
                                                contentDescription = null,
                                                tint = if (set.isUserCreated) palette.cyanSpatial else palette.goldPrimary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = SoundCategoryCatalog.compactDisplayName(set, set.id, isZh),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (mountedCount > 0) palette.goldBright else palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                                color = palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        IconButton(
                                            onClick = { renamingFolder = set },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = tr(R.string.folder_rename_action),
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (isPreviewing) {
                                                    previewingSetId = null
                                                    onStopPreview()
                                                } else {
                                                    SoundscapeRandomizer.pickAuditionClip(set.id, set.clips, randomAlgorithm)?.let { clip ->
                                                        previewingSetId = set.id
                                                        onPreviewClip(clip)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                contentDescription = tr(
                                                    if (isPreviewing) R.string.materials_audition_stop else R.string.materials_audition_play,
                                                ),
                                                tint = if (isPreviewing) palette.coralRight else palette.cyanSpatial,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onToggleFavorite(set.id) },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = tr(R.string.favorite_toggle_desc),
                                                tint = if (isFav) palette.goldBright else palette.textMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        if (set.isUserCreated) {
                                            IconButton(
                                                onClick = { onDeleteCustomFolder(set.id) },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Delete,
                                                    contentDescription = tr(R.string.action_delete),
                                                    tint = palette.coralRight,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!lightweightMode) {
                                    WaveformSilhouetteCanvas(
                                        bars = envBars,
                                        selected = isPreviewing || mountedCount > 0,
                                        audible = true,
                                        highlightGold = isPreviewing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(28.dp),
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(palette.surfaceCard)
                                            .border(0.75.dp, palette.borderHairline, RoundedCornerShape(7.dp))
                                            .clickable { onOpenFolderMaterials(set) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            tint = palette.cyanSpatial,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = tr(R.string.folder_manage_materials, set.clips.size),
                                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                                            fontSize = 10.sp,
                                            color = palette.textPrimary,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(palette.goldContainer)
                                            .border(0.75.dp, palette.goldPrimary, RoundedCornerShape(7.dp))
                                            .clickable { onMountSoundSet(set) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            tint = palette.goldBright,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = if (mountedCount > 0) {
                                                "${tr(R.string.pad_mount_to_layer)} (×$mountedCount)"
                                            } else {
                                                tr(R.string.pad_mount_to_layer)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.goldBright,
                                        )
                                    }
                                }
                            }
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
        Spacer(Modifier.height(12.dp))
    }

    renamingFolder?.let { target ->
        val curName = SoundCategoryCatalog.compactDisplayName(target, target.id, isZh)
        var edited by remember(target.id) { mutableStateOf(curName) }
        AlertDialog(
            onDismissRequest = { renamingFolder = null },
            title = { Text(tr(R.string.folder_rename_action)) },
            text = {
                OutlinedTextField(
                    value = edited,
                    onValueChange = { edited = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (edited.isNotBlank()) onRenameFolder(target.id, edited)
                        renamingFolder = null
                    },
                ) {
                    Text(tr(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingFolder = null }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * Full-screen Presets & Patchbay Import/Export Workspace ("预设") + Customizable Randomizer CTA.
 */
@Composable
fun PresetsWorkspace(
    presets: List<SavedPreset>,
    activeIndex: Int,
    currentScene: MixerSceneState,
    hasUnsavedChanges: Boolean = false,
    isLandscape: Boolean,
    onSelectPreset: (Int) -> Unit,
    onSaveNew: (String) -> Unit,
    onOverwriteActive: () -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportText: (String, (Result<SavedPreset>) -> Unit) -> Unit,
    onOpenRandomizer: () -> Unit,
    onOpenGenerateAudio: (presetId: String?) -> Unit = {},
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalAppContext.current
    val palette = StudioTheme.colors
    var newName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var renamingTarget by remember { mutableStateOf<SavedPreset?>(null) }

    val activePreset = presets.getOrNull(activeIndex)
    val copiedMsg = tr(R.string.copied_to_clipboard)
    val importFailMsg = tr(R.string.presets_import_failed)

    val listSection: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(R.string.presets_sheet_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = { onOpenGenerateAudio(activePreset?.id) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = palette.goldBright, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.generate_audio_entry_btn), fontSize = 11.sp, color = palette.goldBright)
                    }
                    FilledTonalButton(
                        onClick = onOpenRandomizer,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.cyanSpatial, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr(R.string.randomizer_open_short), fontSize = 11.sp, color = palette.cyanSpatial)
                    }
                }
            }

            presets.forEachIndexed { idx, preset ->
                val isSelected = idx == activeIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .studioPadSurface(selected = isSelected, audible = true, cornerRadius = 10.dp)
                        .clickable { onSelectPreset(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) palette.goldBright else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isSelected && hasUnsavedChanges) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.goldPrimary.copy(alpha = 0.22f))
                                        .border(0.75.dp, palette.goldPrimary, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = tr(R.string.preset_unsaved_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.goldBright,
                                    )
                                }
                            }
                        }
                        val totalTracks = preset.scene.soundscapes.sumOf { it.sources.size }
                        val tagLabel = tr(if (preset.isBuiltIn) R.string.presets_builtin_tag else R.string.presets_custom_tag)
                        Text(
                            text = tr(
                                R.string.preset_meta_summary,
                                tagLabel,
                                preset.scene.soundscapes.size,
                                totalTracks,
                            ),
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = palette.textSecondary,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onOpenGenerateAudio(preset.id) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Rounded.AudioFile,
                                contentDescription = tr(R.string.generate_audio_title),
                                tint = palette.cyanSpatial,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (!preset.isBuiltIn) {
                            IconButton(onClick = { renamingTarget = preset }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = tr(R.string.action_rename),
                                    tint = palette.goldPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = { onDeletePreset(preset.id) }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = tr(R.string.action_delete),
                                    tint = palette.coralRight,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val ioSection: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(tr(R.string.presets_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onSaveNew(newName)
                            newName = ""
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.goldPrimary,
                        contentColor = palette.onGold,
                    ),
                ) {
                    Text(tr(R.string.presets_save_new), fontWeight = FontWeight.Bold)
                }
            }

            if (activePreset != null && !activePreset.isBuiltIn) {
                OutlinedButton(
                    onClick = onOverwriteActive,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr(R.string.presets_update_current))
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = {
                    val jsonOut = PresetShareCodec.exportJson(activePreset?.name ?: "Dissolve", currentScene)
                    copyToClipboard(context, jsonOut)
                    onShowMessage(copiedMsg)
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.presets_export_json))
                }
                OutlinedButton(onClick = {
                    val urlOut = PresetShareCodec.exportWebLink(currentScene)
                    copyToClipboard(context, urlOut)
                    onShowMessage(copiedMsg)
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.presets_export_link))
                }
            }

            HorizontalDivider(color = palette.borderHairline)

            Text(
                text = tr(R.string.presets_import_title),
                style = MaterialTheme.typography.labelLarge,
                color = palette.goldPrimary,
            )
            OutlinedTextField(
                value = importText,
                onValueChange = { importText = it },
                placeholder = { Text(tr(R.string.presets_import_hint)) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onImportText(importText) { result ->
                        result.onSuccess { imported ->
                            importText = ""
                            onShowMessage(context.getString(R.string.presets_import_success, imported.name))
                        }.onFailure {
                            onShowMessage(importFailMsg)
                        }
                    }
                },
                enabled = importText.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp),
            ) {
                Text(tr(R.string.action_import), fontWeight = FontWeight.SemiBold)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                listSection(Modifier.weight(1.05f))
                ioSection(Modifier.weight(1f))
            }
        } else {
            listSection(Modifier.fillMaxWidth())
            ioSection(Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
    }

    renamingTarget?.let { target ->
        var edited by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text(tr(R.string.action_rename)) },
            text = {
                OutlinedTextField(
                    value = edited,
                    onValueChange = { edited = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenamePreset(target.id, edited)
                    renamingTarget = null
                }) {
                    Text(tr(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * Full-screen Settings & Native Oboe Engine Diagnostics Workspace ("设置").
 */
@Composable
fun SettingsWorkspace(
    state: PlaybackServiceState,
    soundPack: SoundPack,
    activeVoicesLive: Int,
    onToggleOledBlack: (Boolean) -> Unit,
    onToggleLightweightMode: (Boolean) -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectOrientationMode: (StudioOrientationMode) -> Unit,
    onSelectRandomAlgorithm: (RandomAlgorithmMode) -> Unit,
    onToggleNativePitch: (Boolean) -> Unit = {},
    onRefreshDecodeCacheStats: () -> Unit,
    onStartDecodePrecache: () -> Unit,
    onCancelDecodePrecache: () -> Unit,
    onClearDecodeCache: () -> Unit,
    onSetStereoBalance: (Boolean, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    var showClearCacheConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshDecodeCacheStats()
    }

    val sizeText = remember(soundPack.totalAudioBytes) {
        String.format(Locale.US, "%.2f MiB", soundPack.totalAudioBytes / (1024.0 * 1024.0))
    }
    val sampleRate = remember { NativeAudioBridge.nativeGetStreamSampleRate() }
    val xRuns = remember { NativeAudioBridge.nativeGetXRunCount() }
    val uniqueTotalClips = remember(soundPack) {
        soundPack.soundSets.asSequence().flatMap { it.clips.asSequence() }.map { it.key }.distinct().count()
    }
    val cacheBytesText = remember(state.decodeCacheStats.totalBytes) {
        AudioDecodeCache.formatBytes(state.decodeCacheStats.totalBytes)
    }
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = palette.goldContainer,
        selectedLabelColor = palette.goldBright,
        selectedLeadingIconColor = palette.goldBright,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Appearance & Orientation Rack
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = tr(R.string.settings_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.goldBright,
            )

            // Power-Saving Lightweight Mode Toggle
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (state.lightweightMode) palette.goldContainer.copy(alpha = 0.45f) else palette.surfaceCard)
                    .border(
                        1.dp,
                        if (state.lightweightMode) palette.goldPrimary else palette.borderSubtle,
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (state.lightweightMode) palette.goldBright else palette.cyanSpatial,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tr(R.string.settings_lightweight_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.lightweightMode) palette.goldBright else palette.textPrimary,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tr(R.string.settings_lightweight_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    Switch(
                        checked = state.lightweightMode,
                        onCheckedChange = onToggleLightweightMode,
                    )
                }
                Text(
                    text = tr(
                        if (state.lightweightMode) R.string.settings_lightweight_on_status
                        else R.string.settings_lightweight_off_status,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.lightweightMode) palette.cyanSpatial else palette.textMuted,
                )
            }

            HorizontalDivider(color = palette.borderHairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr(R.string.settings_oled_black), style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Text(
                        text = tr(R.string.settings_oled_black_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
                Switch(
                    checked = state.oledPureBlack,
                    onCheckedChange = onToggleOledBlack,
                )
            }

            HorizontalDivider(color = palette.borderHairline)

            Text(
                text = tr(R.string.settings_orientation_title),
                style = MaterialTheme.typography.labelLarge,
                color = palette.goldPrimary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.orientationMode == StudioOrientationMode.AUTO,
                    onClick = { onSelectOrientationMode(StudioOrientationMode.AUTO) },
                    label = { Text(tr(R.string.orient_auto)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = state.orientationMode == StudioOrientationMode.LANDSCAPE_CONSOLE,
                    onClick = { onSelectOrientationMode(StudioOrientationMode.LANDSCAPE_CONSOLE) },
                    label = { Text(tr(R.string.orient_landscape)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = state.orientationMode == StudioOrientationMode.PORTRAIT_DECK,
                    onClick = { onSelectOrientationMode(StudioOrientationMode.PORTRAIT_DECK) },
                    label = { Text(tr(R.string.orient_portrait)) },
                    colors = chipColors,
                )
            }

            HorizontalDivider(color = palette.borderHairline)

            Text(
                text = tr(R.string.settings_language),
                style = MaterialTheme.typography.labelLarge,
                color = palette.goldPrimary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.language == AppLanguage.SYSTEM,
                    onClick = { onSelectLanguage(AppLanguage.SYSTEM) },
                    label = { Text(tr(R.string.lang_system)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = state.language == AppLanguage.ZH,
                    onClick = { onSelectLanguage(AppLanguage.ZH) },
                    label = { Text(tr(R.string.lang_zh)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = state.language == AppLanguage.EN,
                    onClick = { onSelectLanguage(AppLanguage.EN) },
                    label = { Text(tr(R.string.lang_en)) },
                    colors = chipColors,
                )
            }
        }

        // Native Pitch Toggle Rack ("原生音调" — bypasses all source pitch shifts / fake pitch shift)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = if (state.nativePitchEnabled) palette.cyanSpatial else palette.goldBright,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr(R.string.settings_native_pitch_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.goldBright,
                        )
                    }
                    Text(
                        text = tr(R.string.settings_native_pitch_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
                Switch(
                    checked = state.nativePitchEnabled,
                    onCheckedChange = onToggleNativePitch,
                )
            }
            Text(
                text = tr(
                    if (state.nativePitchEnabled) {
                        R.string.settings_native_pitch_on_status
                    } else {
                        R.string.settings_native_pitch_off_status
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (state.nativePitchEnabled) palette.cyanSpatial else palette.textMuted,
            )
        }

        // True-Random Algorithm Rack ("减少重复播放" vs "标准随机")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Casino,
                    contentDescription = null,
                    tint = palette.goldBright,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = tr(R.string.settings_random_algo_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldBright,
                )
            }
            Text(
                text = tr(R.string.settings_random_algo_desc),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.randomAlgorithm == RandomAlgorithmMode.REDUCE_REPEAT,
                    onClick = { onSelectRandomAlgorithm(RandomAlgorithmMode.REDUCE_REPEAT) },
                    label = { Text(tr(R.string.random_algo_reduce_repeat)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = state.randomAlgorithm == RandomAlgorithmMode.STANDARD,
                    onClick = { onSelectRandomAlgorithm(RandomAlgorithmMode.STANDARD) },
                    label = { Text(tr(R.string.random_algo_standard)) },
                    colors = chipColors,
                )
            }
            Text(
                text = tr(
                    if (state.randomAlgorithm == RandomAlgorithmMode.REDUCE_REPEAT) {
                        R.string.random_algo_reduce_repeat_desc
                    } else {
                        R.string.random_algo_standard_desc
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = palette.cyanSpatial,
            )
        }

        // Audio Decode Cache & Pre-Cache Rack
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = palette.goldBright,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = tr(R.string.settings_decode_cache_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldBright,
                )
            }
            Text(
                text = tr(R.string.settings_decode_cache_desc),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            Text(
                text = if (state.decodeCacheStats.totalBytes > 0L) {
                    tr(
                        R.string.settings_decode_cache_usage,
                        cacheBytesText,
                        state.decodeCacheStats.cachedFileCount,
                        uniqueTotalClips,
                    )
                } else {
                    tr(R.string.settings_decode_cache_empty)
                },
                style = MaterialTheme.typography.labelMedium.tabularNums(),
                fontWeight = FontWeight.SemiBold,
                color = palette.cyanSpatial,
            )

            val precacheProg = state.precacheProgress
            if (precacheProg != null && precacheProg.second > 0) {
                val frac = (precacheProg.first.toFloat() / precacheProg.second.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.goldBright,
                    trackColor = palette.bgCanvas,
                )
                Text(
                    text = tr(R.string.settings_decode_precache_progress, precacheProg.first, precacheProg.second),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    color = palette.goldPrimary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (precacheProg != null) {
                    OutlinedButton(
                        onClick = onCancelDecodePrecache,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr(R.string.settings_decode_precache_cancel), maxLines = 1)
                    }
                } else {
                    Button(
                        onClick = onStartDecodePrecache,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.goldPrimary,
                            contentColor = palette.onGold,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = tr(R.string.settings_decode_precache_btn),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showClearCacheConfirm = true },
                    enabled = precacheProg == null && state.decodeCacheStats.totalBytes > 0L,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        tint = if (precacheProg == null && state.decodeCacheStats.totalBytes > 0L) {
                            palette.coralRight
                        } else {
                            palette.textMuted
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = tr(R.string.settings_decode_cache_clear_btn),
                        color = if (precacheProg == null && state.decodeCacheStats.totalBytes > 0L) {
                            palette.coralRight
                        } else {
                            palette.textMuted
                        },
                        maxLines = 1,
                    )
                }
            }
        }

        // Unbounded L/R Ear Output Gain Trim Rack
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.settings_pillow_balance_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.goldBright,
                    )
                    Text(
                        text = tr(R.string.settings_pillow_balance_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
                IconButton(onClick = { onSetStereoBalance(state.stereoBalanceLocked, 0f, 0f) }) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = tr(R.string.channel_trim_reset), tint = palette.goldPrimary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChip(
                    selected = state.stereoBalanceLocked,
                    onClick = {
                        val nextLock = !state.stereoBalanceLocked
                        val avg = if (nextLock) (state.leftTrimDb + state.rightTrimDb) * 0.5f else state.leftTrimDb
                        onSetStereoBalance(nextLock, avg, if (nextLock) avg else state.rightTrimDb)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (state.stereoBalanceLocked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = {
                        Text(tr(if (state.stereoBalanceLocked) R.string.stereo_lock_on else R.string.stereo_lock_off))
                    },
                )

                Text(
                    text = "L ${ParamMapping.formatSignedDb(state.leftTrimDb)}  |  R ${ParamMapping.formatSignedDb(state.rightTrimDb)}",
                    style = MaterialTheme.typography.labelMedium.tabularNums(),
                    color = palette.cyanSpatial,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChannelTrimMiniRow(
                    badge = "L",
                    channelLabel = tr(R.string.channel_left_header),
                    dbValue = state.leftTrimDb,
                    onStep = { delta ->
                        val nextL = state.leftTrimDb + delta
                        onSetStereoBalance(
                            state.stereoBalanceLocked,
                            nextL,
                            if (state.stereoBalanceLocked) nextL else state.rightTrimDb,
                        )
                    },
                    onSetExact = { nextL ->
                        onSetStereoBalance(
                            state.stereoBalanceLocked,
                            nextL,
                            if (state.stereoBalanceLocked) nextL else state.rightTrimDb,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                ChannelTrimMiniRow(
                    badge = "R",
                    channelLabel = tr(R.string.channel_right_header),
                    dbValue = state.rightTrimDb,
                    onStep = { delta ->
                        val nextR = state.rightTrimDb + delta
                        onSetStereoBalance(
                            state.stereoBalanceLocked,
                            if (state.stereoBalanceLocked) nextR else state.leftTrimDb,
                            nextR,
                        )
                    },
                    onSetExact = { nextR ->
                        onSetStereoBalance(
                            state.stereoBalanceLocked,
                            if (state.stereoBalanceLocked) nextR else state.leftTrimDb,
                            nextR,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Offline SoundPack & Native Oboe Engine Diagnostics Rack
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = tr(R.string.settings_soundpack_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.goldPrimary,
            )
            Text(
                text = tr(
                    R.string.settings_soundpack_info,
                    if (isZh) soundPack.packNameZh else soundPack.packNameEn,
                    soundPack.version,
                    soundPack.soundSets.size,
                    soundPack.totalClipCount,
                    sizeText,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            Text(
                text = tr(
                    R.string.settings_engine_stats,
                    state.nativeBanner.ifEmpty { "Oboe" },
                    sampleRate,
                    activeVoicesLive,
                    xRuns,
                ),
                style = MaterialTheme.typography.labelMedium.tabularNums(),
                color = palette.cyanSpatial,
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = { Text(tr(R.string.settings_decode_cache_clear_title)) },
            text = { Text(tr(R.string.settings_decode_cache_clear_confirm, cacheBytesText)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheConfirm = false
                        onClearDecodeCache()
                    },
                ) {
                    Text(tr(R.string.settings_decode_cache_clear_btn), color = palette.coralRight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ChannelTrimMiniRow(
    badge: String,
    channelLabel: String,
    dbValue: Float,
    onStep: (Float) -> Unit,
    onSetExact: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
    var showEditDialog by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = badge,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
            color = if (badge == "L") palette.cyanSpatial else palette.coralRight,
            modifier = Modifier.padding(start = 4.dp),
        )
        IconButton(onClick = { onStep(-1f) }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Remove, contentDescription = tr(R.string.channel_trim_dec), tint = palette.goldPrimary)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.bgCanvas)
                .border(0.75.dp, palette.borderHairline, RoundedCornerShape(6.dp))
                .clickable { showEditDialog = true }
                .padding(horizontal = 6.dp, vertical = 3.dp),
        ) {
            Text(
                text = ParamMapping.formatSignedDb(dbValue),
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.SemiBold,
                color = palette.goldBright,
            )
        }
        IconButton(onClick = { onStep(+1f) }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = tr(R.string.channel_trim_inc), tint = palette.goldPrimary)
        }
    }

    if (showEditDialog) {
        UnboundedDbEditDialog(
            channelLabel = channelLabel,
            initialDb = dbValue,
            onDismiss = { showEditDialog = false },
            onConfirm = {
                onSetExact(it)
                showEditDialog = false
            },
        )
    }
}

/**
 * Soundscape Layer Mixer & Single/Multi-Layer Bus Drawer ("声景层管理").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundscapeLayersBottomSheet(
    scene: MixerSceneState,
    effectiveMutes: EffectiveMuteMap,
    onSelectSoundscape: (String) -> Unit,
    onToggleMultiLayer: (Boolean) -> Unit,
    onAddSoundscape: () -> Unit,
    onOpenRandomizer: () -> Unit,
    onUpdateSoundscape: (SoundscapeState) -> Unit,
    onRenameSoundscape: (SoundscapeState) -> Unit,
    onDeleteSoundscape: (SoundscapeState) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val selectedIdx = scene.resolvedSelectedIndex()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(R.string.dock_layers_drawer),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.goldBright,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onOpenRandomizer()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.cyanSpatial, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.randomizer_open_short), fontSize = 11.sp, color = palette.cyanSpatial)
                    }
                    Button(
                        onClick = onAddSoundscape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.goldContainer,
                            contentColor = palette.goldBright,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.action_add_soundscape), fontSize = 11.sp)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !scene.multiLayerMixEnabled,
                    onClick = { onToggleMultiLayer(false) },
                    label = { Text(tr(R.string.mix_mode_single)) },
                )
                FilterChip(
                    selected = scene.multiLayerMixEnabled,
                    onClick = { onToggleMultiLayer(true) },
                    label = { Text(tr(R.string.mix_mode_multi)) },
                )
            }

            scene.soundscapes.forEachIndexed { idx, sc ->
                val isSelected = idx == selectedIdx
                val scMuted = effectiveMutes.soundscapeMuted[sc.id] == true
                val audibleCount = sc.sources.count { it.active && effectiveMutes.sourceMuted[it.id] != true }
                val label = displaySoundscapeTitle(
                    rawName = sc.name,
                    isChinese = isZh,
                    fallbackName = tr(R.string.soundscape_prefix, idx + 1),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .studioPadSurface(selected = isSelected, audible = !scMuted, cornerRadius = 10.dp)
                        .clickable { onSelectSoundscape(sc.id) }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (!scMuted && audibleCount > 0) palette.cyanSpatial else palette.textMuted),
                            )
                            Text(
                                text = "$label ($audibleCount/${sc.sources.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) palette.goldBright else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (scene.multiLayerMixEnabled) {
                                Switch(
                                    checked = sc.active,
                                    onCheckedChange = { onUpdateSoundscape(sc.copy(active = it)) },
                                )
                            }
                            FilterChip(
                                selected = sc.muted,
                                onClick = {
                                    val nextM = !sc.muted
                                    onUpdateSoundscape(sc.copy(muted = nextM, soloed = if (nextM) false else sc.soloed))
                                },
                                label = { Text("M") },
                            )
                            if (scene.multiLayerMixEnabled) {
                                FilterChip(
                                    selected = sc.soloed,
                                    onClick = {
                                        val nextS = !sc.soloed
                                        onUpdateSoundscape(
                                            sc.copy(
                                                soloed = nextS,
                                                muted = if (nextS) false else sc.muted,
                                                active = if (nextS) true else sc.active,
                                            ),
                                        )
                                    },
                                    label = { Text("S") },
                                )
                            }
                            IconButton(onClick = { onRenameSoundscape(sc) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = tr(R.string.action_rename), tint = palette.goldPrimary, modifier = Modifier.size(16.dp))
                            }
                            if (scene.soundscapes.size > 1) {
                                IconButton(onClick = { onDeleteSoundscape(sc) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.Delete, contentDescription = tr(R.string.action_delete), tint = palette.coralRight, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    StudioTickFader(
                        label = tr(R.string.source_fader_layer),
                        value = sc.volume.coerceIn(0f, 1f),
                        formattedValue = ParamMapping.formatPercent(sc.volume),
                        valueRange = 0f..1f,
                        compactInline = true,
                        showTicks = false,
                        accentColor = if (scMuted) palette.coralRight else palette.cyanSpatial,
                        onValueChange = { onUpdateSoundscape(sc.copy(volume = it)) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("dissolve_preset", text))
}
