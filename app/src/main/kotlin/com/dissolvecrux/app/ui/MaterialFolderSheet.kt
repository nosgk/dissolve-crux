package com.dissolvecrux.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.StudioSoundCategory
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Unified Sound Source Folder & Linked Materials Manager ("音源文件夹与素材管理"):
 * - When [track] is non-null: enables multi-select toggling of active materials ("已启用素材 xx/xx") for that track!
 * - Always allows: renaming the folder, changing folder category, renaming any material,
 *   linking existing materials from the global material pool, importing local audio files,
 *   unlinking materials from the folder, and auditioning any material!
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialFolderBottomSheet(
    soundSet: SoundSetDefinition,
    track: SourceTrackState?,
    allMaterialsPool: List<AudioClipSpec>,
    onSelectedKeysChanged: ((List<String>) -> Unit)?,
    onUpdateTrackOverlay: ((Boolean, Int, Int) -> Unit)? = null,
    onRenameFolder: (String, String) -> Unit,
    onChangeFolderCategory: (String, StudioSoundCategory) -> Unit,
    onRenameMaterial: (String, String) -> Unit,
    onLinkMaterialsToFolder: (String, List<String>) -> Unit,
    onUnlinkMaterialFromFolder: (String, String) -> Unit,
    onImportLocalAudioToFolder: (String) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onStopPreview: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    var query by remember(soundSet.id, track?.id) { mutableStateOf("") }
    var selectedTag by remember(soundSet.id, track?.id) { mutableStateOf<String?>(null) }
    var previewingKey by remember(soundSet.id, track?.id) { mutableStateOf<String?>(null) }

    var showRenameFolderDialog by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var renamingMaterial by remember { mutableStateOf<AudioClipSpec?>(null) }
    var showLinkPicker by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
    }

    LaunchedEffect(previewingKey) {
        if (previewingKey != null) {
            delay(280.milliseconds)
            while (NativeAudioBridge.nativeIsPreviewActive()) {
                delay(200.milliseconds)
            }
            previewingKey = null
        }
    }

    val groupTags = remember(soundSet.clips) {
        soundSet.clips.map { it.groupTag }.filter { it.isNotBlank() }.distinct()
    }
    val activeKeys = remember(track?.selectedClipKeys, track?.isInterval, soundSet.clips) {
        track?.resolveActiveClipKeys(soundSet)?.toSet().orEmpty()
    }
    val filteredClips = remember(soundSet.clips, query, selectedTag, isZh) {
        val needle = query.trim().lowercase(Locale.US)
        soundSet.clips.filter { clip ->
            val tagOk = selectedTag == null || clip.groupTag == selectedTag
            if (!tagOk) return@filter false
            if (needle.isEmpty()) return@filter true
            clip.displayTitle(isZh).lowercase(Locale.US).contains(needle) ||
                clip.titleEn.lowercase(Locale.US).contains(needle) ||
                clip.groupTag.lowercase(Locale.US).contains(needle)
        }
    }

    val folderTitle = SoundCategoryCatalog.compactDisplayName(soundSet, soundSet.id, isZh)
    val currentCategory = SoundCategoryCatalog.primaryCategoryOf(soundSet)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Folder Header + Rename + Category Badge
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
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = palette.goldBright,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folderTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (track != null) {
                                tr(R.string.materials_selected_summary, activeKeys.size, soundSet.clips.size)
                            } else {
                                tr(R.string.folder_contents_summary, soundSet.clips.size, SoundCategoryCatalog.categoryShortLabel(currentCategory, isZh))
                            },
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = palette.cyanSpatial,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.borderHairline, RoundedCornerShape(6.dp))
                            .clickable { showCategoryDialog = true }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = SoundCategoryCatalog.categoryShortLabel(currentCategory, isZh),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = palette.goldPrimary,
                        )
                    }
                    IconButton(onClick = { showRenameFolderDialog = true }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = tr(R.string.folder_rename_action),
                            tint = palette.goldBright,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Track Material Overlay Settings (default: single random material; optional stacked overlay range)
            if (track != null && onUpdateTrackOverlay != null) {
                val (ovLo, ovHi) = track.normalizedOverlayRange()
                val maxLimit = SourceTrackState.MAX_MATERIAL_OVERLAY_COUNT
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceCard)
                        .border(0.75.dp, palette.borderHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr(R.string.material_play_overlay),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (track.materialOverlayEnabled) palette.goldBright else palette.textPrimary,
                            )
                            Text(
                                text = tr(
                                    if (track.materialOverlayEnabled) R.string.material_overlay_desc
                                    else R.string.material_overlay_single_hint,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                            )
                        }
                        Switch(
                            checked = track.materialOverlayEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateTrackOverlay(enabled, ovLo, ovHi)
                            },
                        )
                    }
                    if (track.materialOverlayEnabled) {
                        PrecisionRangeSlider(
                            label = tr(R.string.material_overlay_count_label),
                            formattedRange = tr(R.string.material_overlay_range_fmt, ovLo, ovHi),
                            domainLow = ovLo.toFloat(),
                            domainHigh = ovHi.toFloat(),
                            domainMin = 1f,
                            domainMax = maxLimit.toFloat(),
                            toSliderSpace = { it },
                            fromSliderSpace = { it },
                            onRangeChanged = { loF, hiF ->
                                val iLo = loF.roundToInt().coerceIn(1, maxLimit)
                                val iHi = hiF.roundToInt().coerceIn(iLo, maxLimit)
                                onUpdateTrackOverlay(true, iLo, iHi)
                            },
                        )
                    }
                }
            }

            // Folder Action Buttons: Link Existing Materials + Import Local Audio
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(onClick = { showLinkPicker = true }) {
                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.folder_link_materials))
                }
                OutlinedButton(onClick = { onImportLocalAudioToFolder(soundSet.id) }) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr(R.string.folder_import_audio))
                }
                if (track != null && onSelectedKeysChanged != null && soundSet.clips.size > 1) {
                    OutlinedButton(
                        onClick = {
                            val merged = (activeKeys + filteredClips.map { it.key }).distinct()
                            if (merged.isNotEmpty()) onSelectedKeysChanged(merged)
                        },
                        enabled = filteredClips.isNotEmpty(),
                    ) {
                        Text(tr(R.string.materials_select_all))
                    }
                    OutlinedButton(
                        onClick = {
                            val first = filteredClips.firstOrNull() ?: soundSet.clips.firstOrNull()
                            if (first != null) onSelectedKeysChanged(listOf(first.key))
                        },
                        enabled = filteredClips.isNotEmpty(),
                    ) {
                        Text(tr(R.string.materials_keep_one))
                    }
                }
            }

            // Search Materials inside Folder
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(tr(R.string.materials_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                },
            )

            if (groupTags.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedTag == null,
                            onClick = { selectedTag = null },
                            label = { Text(tr(R.string.materials_group_all)) },
                        )
                    }
                    items(groupTags) { tag ->
                        FilterChip(
                            selected = selectedTag == tag,
                            onClick = { selectedTag = if (selectedTag == tag) null else tag },
                            label = { Text(tag) },
                        )
                    }
                }
            }

            // Material List
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 380.dp),
            ) {
                if (filteredClips.isEmpty()) {
                    item {
                        Text(
                            text = tr(R.string.materials_empty_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                } else {
                    items(filteredClips, key = { it.key }) { clip ->
                        val checked = clip.key in activeKeys
                        val isPreviewing = previewingKey == clip.key
                        val durStr = formatDurationCompact(clip.durationSec, isZh)
                        val subline = buildString {
                            if (clip.isUserImported) {
                                append(tr(R.string.material_tag_local))
                                append(" · ")
                            } else if (clip.groupTag.isNotBlank()) {
                                append(clip.groupTag)
                                append(" · ")
                            }
                            append(durStr)
                        }

                        fun toggleTrackMaterial() {
                            if (track == null || onSelectedKeysChanged == null) return
                            val next = if (checked) {
                                if (activeKeys.size <= 1) return
                                activeKeys.filterNot { it == clip.key }
                            } else {
                                (activeKeys + clip.key).toList()
                            }
                            onSelectedKeysChanged(next)
                        }

                        ListItem(
                            leadingContent = if (track != null && onSelectedKeysChanged != null) {
                                {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { toggleTrackMaterial() },
                                    )
                                }
                            } else {
                                null
                            },
                            headlineContent = {
                                Text(
                                    text = clip.displayTitle(isZh),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = subline,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { renamingMaterial = clip },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = tr(R.string.material_rename_action),
                                            tint = palette.textSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    if (soundSet.isUserCreated || soundSet.clips.size > 1) {
                                        IconButton(
                                            onClick = { onUnlinkMaterialFromFolder(soundSet.id, clip.key) },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.LinkOff,
                                                contentDescription = tr(R.string.folder_unlink_material),
                                                tint = palette.coralRight.copy(alpha = 0.85f),
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (isPreviewing) {
                                                previewingKey = null
                                                onStopPreview()
                                            } else {
                                                previewingKey = clip.key
                                                onPreviewClip(clip)
                                            }
                                        },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = tr(
                                                if (isPreviewing) R.string.materials_audition_stop else R.string.materials_audition_play,
                                            ),
                                            tint = if (isPreviewing) palette.coralRight else palette.cyanSpatial,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (track != null && onSelectedKeysChanged != null) {
                                        toggleTrackMaterial()
                                    } else {
                                        if (isPreviewing) {
                                            previewingKey = null
                                            onStopPreview()
                                        } else {
                                            previewingKey = clip.key
                                            onPreviewClip(clip)
                                        }
                                    }
                                },
                        )
                        HorizontalDivider()
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showRenameFolderDialog) {
        var edited by remember(folderTitle) { mutableStateOf(folderTitle) }
        AlertDialog(
            onDismissRequest = { showRenameFolderDialog = false },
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
                        if (edited.isNotBlank()) onRenameFolder(soundSet.id, edited)
                        showRenameFolderDialog = false
                    },
                ) {
                    Text(tr(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameFolderDialog = false }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text(tr(R.string.folder_choose_category)) },
            text = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SoundCategoryCatalog.assignablesForFolder.forEach { cat ->
                        FilterChip(
                            selected = cat == currentCategory,
                            onClick = {
                                onChangeFolderCategory(soundSet.id, cat)
                                showCategoryDialog = false
                            },
                            label = { Text(SoundCategoryCatalog.categoryShortLabel(cat, isZh)) },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCategoryDialog = false }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }

    renamingMaterial?.let { mat ->
        var edited by remember(mat.key) { mutableStateOf(mat.displayTitle(isZh)) }
        AlertDialog(
            onDismissRequest = { renamingMaterial = null },
            title = { Text(tr(R.string.material_rename_action)) },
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
                        if (edited.isNotBlank()) onRenameMaterial(mat.key, edited)
                        renamingMaterial = null
                    },
                ) {
                    Text(tr(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingMaterial = null }) {
                    Text(tr(R.string.action_cancel))
                }
            },
        )
    }

    if (showLinkPicker) {
        LinkMaterialsPickerDialog(
            folderTitle = folderTitle,
            existingKeys = soundSet.clips.map { it.key }.toSet(),
            allMaterials = allMaterialsPool,
            onPreviewClip = onPreviewClip,
            onConfirmLink = { chosenKeys ->
                onLinkMaterialsToFolder(soundSet.id, chosenKeys)
                showLinkPicker = false
            },
            onDismiss = { showLinkPicker = false },
        )
    }
}

/**
 * Global Material Linker Dialog allowing the user to search across all 1,485+ built-in & imported materials
 * and link any combination into any sound source folder without duplicating files.
 */
@Composable
fun LinkMaterialsPickerDialog(
    folderTitle: String,
    existingKeys: Set<String>,
    allMaterials: List<AudioClipSpec>,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onConfirmLink: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    var query by remember { mutableStateOf("") }
    var pickedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filtered = remember(allMaterials, existingKeys, query, isZh) {
        val needle = query.trim().lowercase(Locale.US)
        allMaterials.asSequence()
            .filter { it.key !in existingKeys }
            .filter { clip ->
                if (needle.isEmpty()) true
                else {
                    clip.displayTitle(isZh).lowercase(Locale.US).contains(needle) ||
                        clip.titleEn.lowercase(Locale.US).contains(needle) ||
                        clip.key.lowercase(Locale.US).contains(needle) ||
                        clip.groupTag.lowercase(Locale.US).contains(needle)
                }
            }
            .take(150)
            .toList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = tr(R.string.folder_link_dialog_title, folderTitle),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr(R.string.materials_search_hint)) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = tr(R.string.folder_link_selected_hint, pickedKeys.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTheme.colors.cyanSpatial,
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                ) {
                    items(filtered, key = { it.key }) { clip ->
                        val selected = clip.key in pickedKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pickedKeys = if (selected) pickedKeys - clip.key else pickedKeys + clip.key
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = {
                                    pickedKeys = if (selected) pickedKeys - clip.key else pickedKeys + clip.key
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = clip.displayTitle(isZh),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${clip.groupTag} · ${formatDurationCompact(clip.durationSec, isZh)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTheme.colors.textSecondary,
                                    maxLines = 1,
                                )
                            }
                            IconButton(
                                onClick = { onPreviewClip(clip) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = tr(R.string.materials_audition_play),
                                    tint = StudioTheme.colors.cyanSpatial,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmLink(pickedKeys.toList()) },
                enabled = pickedKeys.isNotEmpty(),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr(R.string.folder_link_confirm, pickedKeys.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.action_cancel))
            }
        },
    )
}

/**
 * Dialog to create a new unlimited Sound Source Folder ("新建音源文件夹").
 */
@Composable
fun CreateSoundFolderDialog(
    onCreate: (String, StudioSoundCategory, SoundSourceType) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(StudioSoundCategory.CUSTOM_FOLDERS) }
    var sourceType by remember { mutableStateOf(SoundSourceType.INTERVAL) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, tint = StudioTheme.colors.goldBright) },
        title = { Text(tr(R.string.folder_create_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr(R.string.folder_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = tr(R.string.folder_default_mode_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTheme.colors.goldPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = sourceType == SoundSourceType.INTERVAL,
                        onClick = { sourceType = SoundSourceType.INTERVAL },
                        label = { Text(tr(R.string.sounds_filter_interval)) },
                    )
                    FilterChip(
                        selected = sourceType == SoundSourceType.LOOPING,
                        onClick = { sourceType = SoundSourceType.LOOPING },
                        label = { Text(tr(R.string.sounds_filter_looping)) },
                    )
                }
                Text(
                    text = tr(R.string.folder_choose_category),
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTheme.colors.goldPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SoundCategoryCatalog.assignablesForFolder.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(SoundCategoryCatalog.categoryShortLabel(cat, isZh)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) {
                        onCreate(clean, category, sourceType)
                    }
                },
                enabled = name.isNotBlank(),
            ) {
                Text(tr(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.action_cancel))
            }
        },
    )
}
