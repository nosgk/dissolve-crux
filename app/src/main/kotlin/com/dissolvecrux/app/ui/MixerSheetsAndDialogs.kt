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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.audio.NativeAudioBridge
import com.dissolvecrux.app.data.AppLanguage
import com.dissolvecrux.app.data.PresetShareCodec
import com.dissolvecrux.app.data.SoundPack
import com.dissolvecrux.app.data.SoundSetDefinition
import com.dissolvecrux.app.data.SoundSourceType
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SavedPreset
import com.dissolvecrux.app.service.SleepTimerState
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSoundBottomSheet(
    soundPack: SoundPack,
    onSelectSoundSet: (SoundSetDefinition) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalContext.current.isChineseLocale()
    val intervalSets = remember(soundPack) {
        soundPack.soundSets.filter { it.sourceType == SoundSourceType.INTERVAL }
    }
    val loopingSets = remember(soundPack) {
        soundPack.soundSets.filter { it.sourceType == SoundSourceType.LOOPING }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.action_add_sound),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            intervalSets.forEach { set ->
                ListItem(
                    headlineContent = { Text(set.displayTitle(isZh)) },
                    supportingContent = { Text(stringResource(R.string.badge_interval, set.clips.size)) },
                    trailingContent = {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSoundSet(set) },
                )
            }
            HorizontalDivider()
            loopingSets.forEach { set ->
                ListItem(
                    headlineContent = { Text(set.displayTitle(isZh)) },
                    supportingContent = { Text(stringResource(R.string.badge_loop)) },
                    trailingContent = {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSoundSet(set) },
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFilterBottomSheet(
    onSelectFilter: (FilterNodeState) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        Triple(
            stringResource(R.string.filter_lowpass_name),
            stringResource(R.string.filter_lowpass_desc),
        ) { FilterNodeState.Lowpass() },
        Triple(
            stringResource(R.string.filter_highpass_name),
            stringResource(R.string.filter_highpass_desc),
        ) { FilterNodeState.Highpass() },
        Triple(
            stringResource(R.string.filter_width_name),
            stringResource(R.string.filter_width_desc),
        ) { FilterNodeState.StereoWidth() },
        Triple(
            stringResource(R.string.filter_delay_name),
            stringResource(R.string.filter_delay_desc),
        ) { FilterNodeState.Delay() },
        Triple(
            stringResource(R.string.filter_reverb_name),
            stringResource(R.string.filter_reverb_desc),
        ) { FilterNodeState.Reverb() },
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.action_add_filter),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            options.forEach { (title, desc, factory) ->
                ListItem(
                    headlineContent = { Text(title) },
                    supportingContent = { Text(desc) },
                    trailingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectFilter(factory()) },
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerBottomSheet(
    sleepState: SleepTimerState,
    customMinutes: Int,
    onSelectMinutes: (Int, Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var customInput by remember(customMinutes) { mutableStateOf(customMinutes.toString()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.sleep_timer_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (sleepState.active) {
                    val secTotal = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                    Text(
                        text = stringResource(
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
                text = stringResource(R.string.sleep_timer_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { onCancel(); onDismiss() }) {
                    Text(stringResource(R.string.sleep_timer_off))
                }
                listOf(15, 30, 45, 60).forEach { mins ->
                    FilterChip(
                        selected = sleepState.active && sleepState.totalDurationMs == mins * 60_000L,
                        onClick = {
                            onSelectMinutes(mins, false)
                            onDismiss()
                        },
                        label = { Text(stringResource(R.string.sleep_timer_minutes, mins)) },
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
                    label = { Text(stringResource(R.string.sleep_timer_custom_label)) },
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
                    Text(stringResource(R.string.action_confirm))
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val context = LocalContext.current
    var newName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var renamingTarget by remember { mutableStateOf<SavedPreset?>(null) }

    val activePreset = presets.getOrNull(activeIndex)
    val copiedMsg = stringResource(R.string.copied_to_clipboard)
    val importFailMsg = stringResource(R.string.presets_import_failed)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.presets_sheet_title),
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
                                text = stringResource(
                                    if (preset.isBuiltIn) R.string.presets_builtin_tag else R.string.presets_custom_tag,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!preset.isBuiltIn) {
                            IconButton(onClick = { renamingTarget = preset }) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.action_rename))
                            }
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete))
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
                    label = { Text(stringResource(R.string.presets_name_hint)) },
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
                    Text(stringResource(R.string.presets_save_new))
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
                    Text(stringResource(R.string.presets_update_current))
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
                    Text(stringResource(R.string.presets_export_json))
                }
                FilledTonalButton(onClick = {
                    val urlOut = PresetShareCodec.exportWebLink(currentScene)
                    copyTextToClipboard(context, urlOut)
                    onShowMessage(copiedMsg)
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.presets_export_link))
                }
            }

            Text(
                text = stringResource(R.string.presets_import_title),
                style = MaterialTheme.typography.titleSmall,
            )
            OutlinedTextField(
                value = importText,
                onValueChange = { importText = it },
                placeholder = { Text(stringResource(R.string.presets_import_hint)) },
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
                Text(stringResource(R.string.action_import))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    renamingTarget?.let { target ->
        var edited by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text(stringResource(R.string.action_rename)) },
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
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsBottomSheet(
    state: PlaybackServiceState,
    soundPack: SoundPack,
    onToggleOledBlack: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val isZh = LocalContext.current.isChineseLocale()
    val sizeText = remember(soundPack.totalAudioBytes) {
        String.format(Locale.US, "%.2f MiB", soundPack.totalAudioBytes / (1024.0 * 1024.0))
    }
    val sampleRate = remember { NativeAudioBridge.nativeGetStreamSampleRate() }
    val activeVoices = remember { NativeAudioBridge.nativeGetActiveVoiceCount() }
    val xRuns = remember { NativeAudioBridge.nativeGetXRunCount() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_oled_black), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.settings_oled_black_desc),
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

            Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.language == AppLanguage.SYSTEM,
                    onClick = { onSelectLanguage(AppLanguage.SYSTEM) },
                    label = { Text(stringResource(R.string.lang_system)) },
                )
                FilterChip(
                    selected = state.language == AppLanguage.ZH,
                    onClick = { onSelectLanguage(AppLanguage.ZH) },
                    label = { Text(stringResource(R.string.lang_zh)) },
                )
                FilterChip(
                    selected = state.language == AppLanguage.EN,
                    onClick = { onSelectLanguage(AppLanguage.EN) },
                    label = { Text(stringResource(R.string.lang_en)) },
                )
            }

            HorizontalDivider()

            Text(stringResource(R.string.settings_soundpack_title), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(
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
                text = stringResource(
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
            delay(16L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (dimMode) Color.Black else Color.Black.copy(alpha = 0.58f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = if (dimMode) Alignment.Center else Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (dimMode) {
                Text(
                    text = presetName,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color(0xFF7B6B8D),
                )
                if (sleepState.active) {
                    val secTotal = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                    Text(
                        text = stringResource(
                            R.string.sleep_timer_remaining,
                            (secTotal / 60L).toInt(),
                            (secTotal % 60L).toInt(),
                        ),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color(0xFF458077),
                    )
                }
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color(0xFF7B6B8D),
                        modifier = Modifier.size(40.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.dim_mode_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF555B66),
                )
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = if (dimMode) 0.45f else 0.95f),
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
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (dimMode) {
                                stringResource(R.string.touch_lock_hold_to_unlock)
                            } else {
                                "${stringResource(R.string.touch_lock_active_title)} · ${
                                    stringResource(R.string.touch_lock_hold_to_unlock)
                                }"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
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
