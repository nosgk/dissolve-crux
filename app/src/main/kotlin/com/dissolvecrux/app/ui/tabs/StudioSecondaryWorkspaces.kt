package com.dissolvecrux.app.ui.tabs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.EffectiveMuteMap
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SoundscapeState
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.data.WaveformEnvelopeCache
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.ui.LocalAppContext
import com.dissolvecrux.app.ui.StudioTheme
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
 * Full-screen Sound Library workspace ("音源库"):
 * Search, acoustic category browsing, live waveform envelopes, audition preview, favorites, and 1-tap mounting.
 */
@Composable
fun SoundLibraryWorkspace(
    soundPack: SoundPack,
    activeSoundscape: SoundscapeState?,
    favoriteSoundSetIds: Set<String>,
    envelopeRevision: Int,
    columns: Int,
    onMountSoundSet: (SoundSetDefinition) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onStopPreview: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalAppContext.current
    val isZh = context.isChineseLocale()
    val palette = StudioTheme.colors

    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(StudioSoundCategory.ALL) }
    var previewingSetId by remember { mutableStateOf<String?>(null) }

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

    val filteredSets = remember(soundPack, query, category, favoriteSoundSetIds) {
        val needle = query.trim().lowercase(Locale.US)
        soundPack.soundSets.filter { set ->
            if (!SoundCategoryCatalog.matchesCategory(set, category, favoriteSoundSetIds)) {
                return@filter false
            }
            if (needle.isEmpty()) return@filter true
            set.id.lowercase(Locale.US).contains(needle) ||
                set.nameZh.lowercase(Locale.US).contains(needle) ||
                set.nameEn.lowercase(Locale.US).contains(needle)
        }
    }

    LaunchedEffect(filteredSets) {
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
        // Search & Category Control Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .studioRackPanel(cornerRadius = 12.dp)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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

        // Responsive Grid of SoundSet Cards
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
                    text = tr(R.string.variants_empty_match),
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
                            val isPreviewing = previewingSetId == set.id
                            val durLabel = formatDurationCompact(set.totalDurationSec, isZh)
                            val meta = if (set.sourceType == SoundSourceType.INTERVAL) {
                                tr(R.string.sounds_meta_interval, set.clips.size, durLabel)
                            } else {
                                tr(R.string.sounds_meta_loop, set.clips.size, durLabel)
                            }
                            val envBars = remember(set.id, envelopeRevision) {
                                WaveformEnvelopeCache.getEnvelope(
                                    set.id,
                                    isLooping = set.sourceType == SoundSourceType.LOOPING,
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .studioPadSurface(selected = mountedCount > 0, audible = true, cornerRadius = 12.dp)
                                    .clickable { onMountSoundSet(set) }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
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
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(
                                            onClick = {
                                                if (isPreviewing) {
                                                    previewingSetId = null
                                                    onStopPreview()
                                                } else {
                                                    set.clips.firstOrNull()?.let { clip ->
                                                        previewingSetId = set.id
                                                        onPreviewClip(clip)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                contentDescription = tr(
                                                    if (isPreviewing) R.string.variants_audition_stop else R.string.variants_audition_play,
                                                ),
                                                tint = if (isPreviewing) palette.coralRight else palette.cyanSpatial,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onToggleFavorite(set.id) },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = tr(R.string.favorite_toggle_desc),
                                                tint = if (isFav) palette.goldBright else palette.textMuted,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                }

                                WaveformSilhouetteCanvas(
                                    bars = envBars,
                                    selected = isPreviewing || mountedCount > 0,
                                    audible = true,
                                    highlightGold = isPreviewing,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(30.dp),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = SoundCategoryCatalog.cornerBadgeTag(set),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.goldPrimary,
                                    )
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
}

/**
 * Full-screen Presets & Patchbay Import/Export Workspace ("预设").
 */
@Composable
fun PresetsWorkspace(
    presets: List<SavedPreset>,
    activeIndex: Int,
    currentScene: MixerSceneState,
    isLandscape: Boolean,
    onSelectPreset: (Int) -> Unit,
    onSaveNew: (String) -> Unit,
    onOverwriteActive: () -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportText: (String, (Result<SavedPreset>) -> Unit) -> Unit,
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
            Text(
                text = tr(R.string.presets_sheet_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.goldBright,
            )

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
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) palette.goldBright else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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
                    if (!preset.isBuiltIn) {
                        Row {
                            IconButton(onClick = { renamingTarget = preset }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = tr(R.string.action_rename),
                                    tint = palette.goldPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = { onDeletePreset(preset.id) }, modifier = Modifier.size(38.dp)) {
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
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectOrientationMode: (StudioOrientationMode) -> Unit,
    onSetStereoBalance: (Boolean, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val palette = StudioTheme.colors
    val sizeText = remember(soundPack.totalAudioBytes) {
        String.format(Locale.US, "%.2f MiB", soundPack.totalAudioBytes / (1024.0 * 1024.0))
    }
    val sampleRate = remember { NativeAudioBridge.nativeGetStreamSampleRate() }
    val xRuns = remember { NativeAudioBridge.nativeGetXRunCount() }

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
            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = palette.goldContainer,
                selectedLabelColor = palette.goldBright,
                selectedLeadingIconColor = palette.goldBright,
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

        // Pillow-Mode L/R Ear Balance Trim Rack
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
                    dbValue = state.leftTrimDb,
                    onStep = { delta ->
                        val nextL = (state.leftTrimDb + delta).coerceIn(-24f, 6f)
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
                    dbValue = state.rightTrimDb,
                    onStep = { delta ->
                        val nextR = (state.rightTrimDb + delta).coerceIn(-24f, 6f)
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
}

@Composable
private fun ChannelTrimMiniRow(
    badge: String,
    dbValue: Float,
    onStep: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = StudioTheme.colors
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
        Text(
            text = ParamMapping.formatSignedDb(dbValue),
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            color = palette.textPrimary,
        )
        IconButton(onClick = { onStep(+1f) }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = tr(R.string.channel_trim_inc), tint = palette.goldPrimary)
        }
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
                Button(
                    onClick = onAddSoundscape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.goldContainer,
                        contentColor = palette.goldBright,
                    ),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.action_add_soundscape))
                }
            }

            // Mix Mode Selector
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
