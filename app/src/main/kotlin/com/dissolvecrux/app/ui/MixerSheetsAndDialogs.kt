package com.dissolvecrux.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.FilterDimension
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.AudioClipSpec
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.SoundCategoryCatalog
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.data.StudioSoundCategory
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.service.SleepTimerState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSoundBottomSheet(
    soundPack: SoundPack,
    onSelectSoundSet: (SoundSetDefinition) -> Unit,
    onCreateNewFolder: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(StudioSoundCategory.ALL) }

    val filteredSets = remember(soundPack, query, selectedCategory, isZh) {
        val needle = query.trim().lowercase(Locale.US)
        soundPack.soundSets.filter { set ->
            if (!SoundCategoryCatalog.matchesCategory(set, selectedCategory, emptySet())) return@filter false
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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(R.string.action_add_sound),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (onCreateNewFolder != null) {
                    TextButton(onClick = onCreateNewFolder) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.folder_create_short))
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(tr(R.string.sounds_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                },
            )

            val filterChips = listOf(
                StudioSoundCategory.ALL,
                StudioSoundCategory.BODY_RHYTHM,
                StudioSoundCategory.STOMACH_GURGLE,
                StudioSoundCategory.THROAT_SWALLOW,
                StudioSoundCategory.WATER_LIQUID,
                StudioSoundCategory.SQUISH_TEXTURE,
                StudioSoundCategory.GAS_RELEASE,
                StudioSoundCategory.CUSTOM_FOLDERS,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filterChips) { cat ->
                    val cnt = SoundCategoryCatalog.countInCategory(soundPack, cat, emptySet())
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text("${SoundCategoryCatalog.categoryShortLabel(cat, isZh)} ($cnt)") },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 420.dp),
            ) {
                if (filteredSets.isEmpty()) {
                    item {
                        Text(
                            text = tr(R.string.materials_empty_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                } else {
                    items(filteredSets, key = { it.id }) { set ->
                        val durLabel = formatDurationCompact(set.totalDurationSec, isZh)
                        val meta = if (set.sourceType == SoundSourceType.INTERVAL) {
                            tr(R.string.sounds_meta_interval, set.clips.size, durLabel)
                        } else {
                            tr(R.string.sounds_meta_loop, set.clips.size, durLabel)
                        }
                        ListItem(
                            headlineContent = { Text(SoundCategoryCatalog.compactDisplayName(set, set.id, isZh)) },
                            supportingContent = { Text(meta) },
                            trailingContent = {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSoundSet(set) },
                        )
                        HorizontalDivider()
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VariantSelectorBottomSheet(
    track: SourceTrackState,
    soundSet: SoundSetDefinition,
    onSelectedKeysChanged: (List<String>) -> Unit,
    onPreviewClip: (AudioClipSpec) -> Unit,
    onStopPreview: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    var query by remember(track.id) { mutableStateOf("") }
    var selectedTag by remember(track.id) { mutableStateOf<String?>(null) }
    var previewingKey by remember(track.id) { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            onStopPreview()
        }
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

    val groupTags = remember(soundSet) {
        soundSet.clips.map { it.groupTag }.filter { it.isNotBlank() }.distinct()
    }
    val activeKeys = remember(track.selectedClipKeys, track.isInterval, soundSet) {
        track.resolveActiveClipKeys(soundSet).toSet()
    }
    val filteredClips = remember(soundSet, query, selectedTag, isZh) {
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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr(R.string.variants_title, soundSet.displayTitle(isZh)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = if (track.isInterval) {
                    tr(R.string.variants_selected_summary_interval, activeKeys.size, soundSet.clips.size)
                } else {
                    tr(R.string.variants_selected_summary_loop, soundSet.clips.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(tr(R.string.variants_search_hint)) },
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
                            label = { Text(tr(R.string.variants_group_all)) },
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

            if (track.isInterval && soundSet.clips.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val merged = (activeKeys + filteredClips.map { it.key }).distinct()
                            if (merged.isNotEmpty()) onSelectedKeysChanged(merged)
                        },
                        enabled = filteredClips.isNotEmpty(),
                    ) {
                        Text(tr(R.string.variants_select_all))
                    }
                    OutlinedButton(
                        onClick = {
                            val first = filteredClips.firstOrNull() ?: soundSet.clips.firstOrNull()
                            if (first != null) onSelectedKeysChanged(listOf(first.key))
                        },
                        enabled = filteredClips.isNotEmpty(),
                    ) {
                        Text(tr(R.string.variants_keep_one))
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 400.dp),
            ) {
                if (filteredClips.isEmpty()) {
                    item {
                        Text(
                            text = tr(R.string.variants_empty_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                } else {
                    items(filteredClips, key = { it.key }) { clip ->
                        val checked = clip.key in activeKeys
                        val isPreviewing = previewingKey == clip.key
                        val durStr = formatDurationCompact(clip.durationSec, isZh)
                        val subline = buildString {
                            if (clip.groupTag.isNotBlank()) {
                                append(clip.groupTag)
                                append(" · ")
                            }
                            append(durStr)
                        }

                        fun toggleSelection() {
                            if (track.isInterval) {
                                val next = if (checked) {
                                    if (activeKeys.size <= 1) return
                                    activeKeys.filterNot { it == clip.key }
                                } else {
                                    (activeKeys + clip.key).toList()
                                }
                                onSelectedKeysChanged(next)
                            } else {
                                onSelectedKeysChanged(listOf(clip.key))
                            }
                        }

                        ListItem(
                            leadingContent = {
                                if (track.isInterval) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { toggleSelection() },
                                    )
                                } else {
                                    RadioButton(
                                        selected = checked,
                                        onClick = { toggleSelection() },
                                    )
                                }
                            },
                            headlineContent = {
                                Text(
                                    text = clip.displayTitle(isZh),
                                    style = MaterialTheme.typography.bodyLarge,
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
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = tr(
                                            if (isPreviewing) R.string.variants_audition_stop else R.string.variants_audition_play,
                                        ),
                                        tint = if (isPreviewing) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { toggleSelection() },
                        )
                        HorizontalDivider()
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private data class FilterCatalogEntry(
    val dimension: FilterDimension,
    val title: String,
    val desc: String,
    val factory: () -> FilterNodeState,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFilterBottomSheet(
    onSelectFilter: (FilterNodeState) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedDim by remember { mutableStateOf<FilterDimension?>(null) }

    val options = listOf(
        // Dimension I: Spatial & Motion Trajectories
        FilterCatalogEntry(
            FilterDimension.SPATIAL_MOTION,
            tr(R.string.fx_binaural_orbit_name),
            tr(R.string.fx_binaural_orbit_desc),
        ) { FilterNodeState.BinauralOrbit() },
        FilterCatalogEntry(
            FilterDimension.SPATIAL_MOTION,
            tr(R.string.fx_proximity_pull_name),
            tr(R.string.fx_proximity_pull_desc),
        ) { FilterNodeState.ProximityPull() },
        FilterCatalogEntry(
            FilterDimension.SPATIAL_MOTION,
            tr(R.string.fx_organic_drift_name),
            tr(R.string.fx_organic_drift_desc),
        ) { FilterNodeState.OrganicDrift() },
        FilterCatalogEntry(
            FilterDimension.SPATIAL_MOTION,
            tr(R.string.fx_doppler_sweep_name),
            tr(R.string.fx_doppler_sweep_desc),
        ) { FilterNodeState.DopplerSweep() },

        // Dimension II: Acoustic Occlusion & Physical Cavities
        FilterCatalogEntry(
            FilterDimension.OCCLUSION_CAVITY,
            tr(R.string.fx_occlusion_name),
            tr(R.string.fx_occlusion_desc),
        ) { FilterNodeState.Occlusion() },
        FilterCatalogEntry(
            FilterDimension.OCCLUSION_CAVITY,
            tr(R.string.fx_bone_conduction_name),
            tr(R.string.fx_bone_conduction_desc),
        ) { FilterNodeState.BoneConduction() },
        FilterCatalogEntry(
            FilterDimension.OCCLUSION_CAVITY,
            tr(R.string.fx_micro_space_name),
            tr(R.string.fx_micro_space_desc),
        ) { FilterNodeState.MicroSpaceReverb() },

        // Dimension III: Micro-Texture & Tactile Sensation
        FilterCatalogEntry(
            FilterDimension.MICRO_TEXTURE,
            tr(R.string.fx_parallel_comp_name),
            tr(R.string.fx_parallel_comp_desc),
        ) { FilterNodeState.ParallelIntimateComp() },
        FilterCatalogEntry(
            FilterDimension.MICRO_TEXTURE,
            tr(R.string.fx_silky_deesser_name),
            tr(R.string.fx_silky_deesser_desc),
        ) { FilterNodeState.SilkyDeEsser() },
        FilterCatalogEntry(
            FilterDimension.MICRO_TEXTURE,
            tr(R.string.fx_tactile_sub_name),
            tr(R.string.fx_tactile_sub_desc),
        ) { FilterNodeState.TactileSubBass() },

        // Dimension IV: Time, Layering & Hypnotic Rhythm
        FilterCatalogEntry(
            FilterDimension.HYPNOTIC_RHYTHM,
            tr(R.string.fx_pingpong_echo_name),
            tr(R.string.fx_pingpong_echo_desc),
        ) { FilterNodeState.PingPongEcho() },
        FilterCatalogEntry(
            FilterDimension.HYPNOTIC_RHYTHM,
            tr(R.string.fx_granular_melt_name),
            tr(R.string.fx_granular_melt_desc),
        ) { FilterNodeState.GranularMelt() },
        FilterCatalogEntry(
            FilterDimension.HYPNOTIC_RHYTHM,
            tr(R.string.fx_breathing_mod_name),
            tr(R.string.fx_breathing_mod_desc),
        ) { FilterNodeState.BreathingModulator() },
        FilterCatalogEntry(
            FilterDimension.HYPNOTIC_RHYTHM,
            tr(R.string.fx_binaural_beats_name),
            tr(R.string.fx_binaural_beats_desc),
        ) { FilterNodeState.BinauralBeats() },
        FilterCatalogEntry(
            FilterDimension.HYPNOTIC_RHYTHM,
            tr(R.string.fx_whisperizer_name),
            tr(R.string.fx_whisperizer_desc),
        ) { FilterNodeState.Whisperizer() },

        // Classic Studio Filters
        FilterCatalogEntry(
            FilterDimension.CLASSIC_STUDIO,
            tr(R.string.filter_reverb_name),
            tr(R.string.filter_reverb_desc),
        ) { FilterNodeState.Reverb() },
        FilterCatalogEntry(
            FilterDimension.CLASSIC_STUDIO,
            tr(R.string.filter_lowpass_name),
            tr(R.string.filter_lowpass_desc),
        ) { FilterNodeState.Lowpass() },
        FilterCatalogEntry(
            FilterDimension.CLASSIC_STUDIO,
            tr(R.string.filter_highpass_name),
            tr(R.string.filter_highpass_desc),
        ) { FilterNodeState.Highpass() },
        FilterCatalogEntry(
            FilterDimension.CLASSIC_STUDIO,
            tr(R.string.filter_width_name),
            tr(R.string.filter_width_desc),
        ) { FilterNodeState.StereoWidth() },
        FilterCatalogEntry(
            FilterDimension.CLASSIC_STUDIO,
            tr(R.string.filter_delay_name),
            tr(R.string.filter_delay_desc),
        ) { FilterNodeState.Delay() },
    )

    val visibleOptions = if (selectedDim == null) options else options.filter { it.dimension == selectedDim }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr(R.string.action_add_filter),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            val dimChips = listOf(
                null to tr(R.string.fx_dim_all, options.size),
                FilterDimension.SPATIAL_MOTION to tr(R.string.fx_dim_spatial),
                FilterDimension.OCCLUSION_CAVITY to tr(R.string.fx_dim_occlusion),
                FilterDimension.MICRO_TEXTURE to tr(R.string.fx_dim_texture),
                FilterDimension.HYPNOTIC_RHYTHM to tr(R.string.fx_dim_rhythm),
                FilterDimension.CLASSIC_STUDIO to tr(R.string.fx_dim_classic),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(dimChips) { (dim, label) ->
                    FilterChip(
                        selected = selectedDim == dim,
                        onClick = { selectedDim = dim },
                        label = { Text(label) },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 440.dp),
            ) {
                items(visibleOptions, key = { it.title }) { entry ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = entry.title,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        supportingContent = { Text(entry.desc) },
                        trailingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectFilter(entry.factory()) },
                    )
                    HorizontalDivider()
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    sleepState: SleepTimerState,
    customMinutes: Int,
    onSelectMinutes: (Int, Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var customInput by remember(customMinutes) { mutableStateOf(customMinutes.toString()) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(R.string.sleep_timer_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (sleepState.active) {
                    val secTotal = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                    Text(
                        text = tr(
                            R.string.sleep_timer_remaining,
                            (secTotal / 60L).toInt(),
                            (secTotal % 60L).toInt(),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            Text(
                text = tr(R.string.sleep_timer_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { onCancel(); onDismiss() }) {
                    Text(tr(R.string.sleep_timer_off))
                }
                listOf(15, 30, 45, 60).forEach { mins ->
                    FilterChip(
                        selected = sleepState.active && sleepState.totalDurationMs == mins * 60_000L,
                        onClick = {
                            onSelectMinutes(mins, false)
                            onDismiss()
                        },
                        label = { Text(tr(R.string.sleep_timer_minutes, mins)) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = customInput,
                    onValueChange = { customInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text(tr(R.string.sleep_timer_custom_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val parsed = customInput.toIntOrNull()?.coerceIn(1, 480)
                        if (parsed != null) {
                            onSelectMinutes(parsed, true)
                            onDismiss()
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(tr(R.string.action_confirm))
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetManagerBottomSheet(
    presets: List<SavedPreset>,
    activeIndex: Int,
    currentScene: MixerSceneState,
    onSelectPreset: (Int) -> Unit,
    onSaveNew: (String) -> Unit,
    onOverwriteActive: () -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportText: (String, (Result<SavedPreset>) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalAppContext.current
    var newName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var renamingTarget by remember { mutableStateOf<SavedPreset?>(null) }

    val activePreset = presets.getOrNull(activeIndex)
    val copiedMsg = tr(R.string.copied_to_clipboard)
    val importFailMsg = tr(R.string.presets_import_failed)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = tr(R.string.presets_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            presets.forEachIndexed { idx, preset ->
                val isSelected = idx == activeIndex
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectPreset(idx)
                            onDismiss()
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                            Text(
                                text = tr(
                                    if (preset.isBuiltIn) R.string.presets_builtin_tag else R.string.presets_custom_tag,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!preset.isBuiltIn) {
                            IconButton(onClick = { renamingTarget = preset }) {
                                Icon(Icons.Rounded.Edit, contentDescription = tr(R.string.action_rename))
                            }
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = tr(R.string.action_delete))
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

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
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(tr(R.string.presets_save_new))
                }
            }

            if (activePreset != null && !activePreset.isBuiltIn) {
                OutlinedButton(
                    onClick = {
                        onOverwriteActive()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr(R.string.presets_update_current))
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = {
                    val jsonOut = PresetShareCodec.exportJson(activePreset?.name ?: "Dissolve", currentScene)
                    copyTextToClipboard(context, jsonOut)
                    onShowMessage(copiedMsg)
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.presets_export_json))
                }
                FilledTonalButton(onClick = {
                    val urlOut = PresetShareCodec.exportWebLink(currentScene)
                    copyTextToClipboard(context, urlOut)
                    onShowMessage(copiedMsg)
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.presets_export_link))
                }
            }

            Text(
                text = tr(R.string.presets_import_title),
                style = MaterialTheme.typography.titleSmall,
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
                            onDismiss()
                        }.onFailure {
                            onShowMessage(importFailMsg)
                        }
                    }
                },
                enabled = importText.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.action_import))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    state: PlaybackServiceState,
    soundPack: SoundPack,
    onToggleOledBlack: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val sizeText = remember(soundPack.totalAudioBytes) {
        String.format(Locale.US, "%.2f MiB", soundPack.totalAudioBytes / (1024.0 * 1024.0))
    }
    val sampleRate = remember { NativeAudioBridge.nativeGetStreamSampleRate() }
    val activeVoices = remember { NativeAudioBridge.nativeGetActiveVoiceCount() }
    val xRuns = remember { NativeAudioBridge.nativeGetXRunCount() }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioTheme.colors.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = tr(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr(R.string.settings_oled_black), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = tr(R.string.settings_oled_black_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.oledPureBlack,
                    onCheckedChange = onToggleOledBlack,
                )
            }

            HorizontalDivider()

            Text(tr(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.language == AppLanguage.SYSTEM,
                    onClick = { onSelectLanguage(AppLanguage.SYSTEM) },
                    label = { Text(tr(R.string.lang_system)) },
                )
                FilterChip(
                    selected = state.language == AppLanguage.ZH,
                    onClick = { onSelectLanguage(AppLanguage.ZH) },
                    label = { Text(tr(R.string.lang_zh)) },
                )
                FilterChip(
                    selected = state.language == AppLanguage.EN,
                    onClick = { onSelectLanguage(AppLanguage.EN) },
                    label = { Text(tr(R.string.lang_en)) },
                )
            }

            HorizontalDivider()

            Text(tr(R.string.settings_soundpack_title), style = MaterialTheme.typography.titleSmall)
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = tr(
                    R.string.settings_engine_stats,
                    state.nativeBanner.ifEmpty { "Oboe" },
                    sampleRate,
                    activeVoices,
                    xRuns,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * Bedtime touch lock & ultra-dim pure black screen overlay requiring 1.2s hold to unlock.
 */
@Composable
fun TouchLockOverlay(
    dimMode: Boolean,
    presetName: String,
    isPlaying: Boolean,
    sleepState: SleepTimerState,
    onTogglePlay: () -> Unit,
    onUnlock: () -> Unit,
) {
    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(holding) {
        if (!holding) {
            progress = 0f
            return@LaunchedEffect
        }
        val start = SystemClock.uptimeMillis()
        while (holding) {
            val elapsed = SystemClock.uptimeMillis() - start
            progress = (elapsed / 1200f).coerceIn(0f, 1f)
            if (progress >= 1f) {
                onUnlock()
                break
            }
            delay(16.milliseconds)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (dimMode) Color.Black else StudioTheme.colors.scrimStrong)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = if (dimMode) Alignment.Center else Alignment.BottomCenter,
    ) {
        val palette = StudioTheme.colors
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (dimMode) {
                Text(
                    text = presetName,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.goldDim,
                )
                if (sleepState.active) {
                    val secTotal = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                    Text(
                        text = tr(
                            R.string.sleep_timer_remaining,
                            (secTotal / 60L).toInt(),
                            (secTotal % 60L).toInt(),
                        ),
                        style = MaterialTheme.typography.headlineMedium.tabularNums(),
                        color = palette.cyanSpatial.copy(alpha = 0.58f),
                    )
                }
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = tr(if (isPlaying) R.string.action_pause else R.string.action_play),
                        tint = palette.goldDim,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Text(
                    text = tr(R.string.dim_mode_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceRack.copy(alpha = if (dimMode) 0.55f else 0.96f),
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                holding = true
                                tryAwaitRelease()
                                holding = false
                            },
                        )
                    },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = palette.goldPrimary,
                        )
                        Text(
                            text = if (dimMode) {
                                tr(R.string.touch_lock_hold_to_unlock)
                            } else {
                                "${tr(R.string.touch_lock_active_title)} · ${
                                    tr(R.string.touch_lock_hold_to_unlock)
                                }"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        color = palette.goldPrimary,
                        trackColor = palette.borderHairline,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("dissolve_preset", text))
}
