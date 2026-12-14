package com.dissolvecrux.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.AsmrAudioGenerator
import com.dissolvecrux.app.audio.AudioDecodeCache
import com.dissolvecrux.app.audio.AudioGenerationStatus
import com.dissolvecrux.app.audio.GeneratedAudioFormat
import com.dissolvecrux.app.audio.MixerSceneState
import com.dissolvecrux.app.service.SavedPreset
import kotlin.math.roundToInt

private const val LIVE_WORKSPACE_OPTION_ID = "__live_workspace__"

private val QUICK_DURATION_OPTIONS_SEC = listOf(
    30,
    60,
    180,
    300,
    600,
    900,
    1800,
)

/**
 * Offline ASMR Audio Generator Sheet ("生成 ASMR 音频"):
 * Lets the user select any preset (or the live modified mixer workspace), specify an exact
 * duration via quick chips or custom minutes/seconds input, choose M4A (AAC) or lossless WAV,
 * track faster-than-real-time C++ DSP render progress, and share/save the output audio file.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenerateAudioBottomSheet(
    presets: List<SavedPreset>,
    activePresetIndex: Int,
    currentLiveScene: MixerSceneState,
    hasUnsavedChanges: Boolean,
    initialPresetId: String?,
    status: AudioGenerationStatus,
    onStartGenerate: (
        presetName: String,
        targetScene: MixerSceneState,
        durationSec: Int,
        format: GeneratedAudioFormat,
        customFileName: String?,
    ) -> Unit,
    onCancelGenerate: () -> Unit,
    onResetStatus: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalAppContext.current
    val isChinese = context.isChineseLocale()
    val palette = StudioTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val defaultSelectedId = remember(initialPresetId, activePresetIndex, hasUnsavedChanges, presets) {
        when {
            initialPresetId != null && presets.any { it.id == initialPresetId } -> initialPresetId
            hasUnsavedChanges -> LIVE_WORKSPACE_OPTION_ID
            else -> presets.getOrNull(activePresetIndex)?.id ?: presets.firstOrNull()?.id ?: LIVE_WORKSPACE_OPTION_ID
        }
    }

    var selectedOptionId by remember(defaultSelectedId) { mutableStateOf(defaultSelectedId) }
    var minutesText by remember { mutableStateOf("3") }
    var secondsText by remember { mutableStateOf("0") }
    var format by remember { mutableStateOf(GeneratedAudioFormat.M4A) }
    var customFileName by remember { mutableStateOf("") }

    val parsedMinutes = minutesText.toIntOrNull()?.coerceIn(0, 120) ?: 0
    val parsedSeconds = secondsText.toIntOrNull()?.coerceIn(0, 59) ?: 0
    val totalDurationSec = (parsedMinutes * 60 + parsedSeconds)
        .coerceIn(0, AsmrAudioGenerator.MAX_DURATION_SEC)
    val durationValid = totalDurationSec in AsmrAudioGenerator.MIN_DURATION_SEC..AsmrAudioGenerator.MAX_DURATION_SEC

    val activePreset = presets.getOrNull(activePresetIndex)
    val liveWorkspaceLabel = tr(R.string.generate_audio_live_workspace)
    val selectedPresetName: String
    val selectedScene: MixerSceneState
    if (selectedOptionId == LIVE_WORKSPACE_OPTION_ID) {
        selectedPresetName = activePreset?.name?.let { "$it ($liveWorkspaceLabel)" } ?: liveWorkspaceLabel
        selectedScene = currentLiveScene
    } else {
        val chosen = presets.firstOrNull { it.id == selectedOptionId } ?: activePreset
        selectedPresetName = chosen?.name ?: liveWorkspaceLabel
        selectedScene = chosen?.scene ?: currentLiveScene
    }

    val estimatedBytes = remember(totalDurationSec, format) {
        val sec = totalDurationSec.coerceAtLeast(1).toLong()
        when (format) {
            GeneratedAudioFormat.M4A -> sec * 24_000L // ~192 kbps
            GeneratedAudioFormat.WAV -> sec * AsmrAudioGenerator.SAMPLE_RATE_HZ.toLong() * 4L + 44L
        }
    }

    val isBusy = status is AudioGenerationStatus.Preparing ||
        status is AudioGenerationStatus.Rendering ||
        status is AudioGenerationStatus.Saving

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = palette.goldContainer,
        selectedLabelColor = palette.goldBright,
        selectedLeadingIconColor = palette.goldBright,
    )

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) {
                onResetStatus()
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = palette.surfaceRack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = palette.goldBright,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = tr(R.string.generate_audio_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.goldBright,
                        )
                        Text(
                            text = tr(R.string.generate_audio_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                        )
                    }
                }
                if (!isBusy) {
                    IconButton(onClick = {
                        onResetStatus()
                        onDismiss()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr(R.string.action_close),
                            tint = palette.textSecondary,
                        )
                    }
                }
            }

            // Progress / Result Status Card when active
            when (status) {
                is AudioGenerationStatus.Preparing -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.goldPrimary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr(R.string.generate_audio_status_preparing, status.presetName, status.clipCount),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.goldBright,
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = palette.goldPrimary,
                        )
                        OutlinedButton(
                            onClick = onCancelGenerate,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr(R.string.action_cancel), color = palette.coralRight)
                        }
                    }
                }

                is AudioGenerationStatus.Rendering -> {
                    val pct = (status.progress * 100f).roundToInt().coerceIn(0, 100)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.cyanSpatial.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr(R.string.generate_audio_status_rendering, status.presetName),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.titleSmall.tabularNums(),
                                fontWeight = FontWeight.Bold,
                                color = palette.cyanSpatial,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { status.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = palette.cyanSpatial,
                        )
                        Text(
                            text = tr(
                                R.string.generate_audio_status_time_fmt,
                                formatDurationCompact(status.renderedSec.toDouble(), isChinese),
                                formatDurationCompact(status.totalSec.toDouble(), isChinese),
                            ),
                            style = MaterialTheme.typography.labelSmall.tabularNums(),
                            color = palette.textSecondary,
                        )
                        OutlinedButton(
                            onClick = onCancelGenerate,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr(R.string.action_cancel), color = palette.coralRight)
                        }
                    }
                }

                is AudioGenerationStatus.Saving -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.goldPrimary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr(R.string.generate_audio_status_saving),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.goldBright,
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = palette.goldPrimary,
                        )
                    }
                }

                is AudioGenerationStatus.Completed -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.cyanSpatial, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = palette.cyanSpatial,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = tr(R.string.generate_audio_completed_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.cyanSpatial,
                            )
                        }
                        Text(
                            text = status.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = tr(
                                R.string.generate_audio_completed_meta,
                                formatDurationCompact(status.durationSec.toDouble(), isChinese),
                                AudioDecodeCache.formatBytes(status.sizeBytes),
                                status.displayPath,
                            ),
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            color = palette.textSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (status.contentUriString.startsWith("content://")) {
                                Button(
                                    onClick = {
                                        runCatching {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = status.format.mimeType
                                                putExtra(Intent.EXTRA_STREAM, Uri.parse(status.contentUriString))
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(
                                                    shareIntent,
                                                    context.getString(R.string.generate_audio_share_btn),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.goldPrimary,
                                        contentColor = palette.onGold,
                                    ),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr(R.string.generate_audio_share_btn), fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = onResetStatus,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(tr(R.string.generate_audio_again_btn))
                            }
                        }
                    }
                }

                is AudioGenerationStatus.Failed -> {
                    val errorMsg = if (status.message == "NO_ACTIVE_SOURCES") {
                        tr(R.string.generate_audio_error_no_sources)
                    } else {
                        tr(R.string.generate_audio_error_generic, status.message)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.coralRight, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = palette.coralRight,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.coralRight,
                            )
                        }
                        OutlinedButton(
                            onClick = onResetStatus,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr(R.string.generate_audio_again_btn))
                        }
                    }
                }

                AudioGenerationStatus.Idle -> Unit
            }

            if (!isBusy) {
                HorizontalDivider(color = palette.borderHairline)

                // 1. Preset Selection
                Text(
                    text = tr(R.string.generate_audio_select_preset),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hasUnsavedChanges) {
                        FilterChip(
                            selected = selectedOptionId == LIVE_WORKSPACE_OPTION_ID,
                            onClick = { selectedOptionId = LIVE_WORKSPACE_OPTION_ID },
                            label = {
                                Text(
                                    text = liveWorkspaceLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = chipColors,
                        )
                    }
                    presets.forEach { preset ->
                        FilterChip(
                            selected = selectedOptionId == preset.id,
                            onClick = { selectedOptionId = preset.id },
                            label = {
                                Text(
                                    text = preset.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = chipColors,
                        )
                    }
                }

                // 2. Duration Picker (Quick Chips + Custom Minutes/Seconds)
                Text(
                    text = tr(R.string.generate_audio_duration_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QUICK_DURATION_OPTIONS_SEC.forEach { sec ->
                        val label = if (sec < 60) {
                            tr(R.string.generate_audio_sec_short, sec)
                        } else {
                            tr(R.string.generate_audio_min_short, sec / 60)
                        }
                        FilterChip(
                            selected = totalDurationSec == sec,
                            onClick = {
                                minutesText = (sec / 60).toString()
                                secondsText = (sec % 60).toString()
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall.tabularNums()) },
                            colors = chipColors,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(3)
                            minutesText = clean
                        },
                        label = { Text(tr(R.string.generate_audio_custom_min)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(2)
                            secondsText = clean
                        },
                        label = { Text(tr(R.string.generate_audio_custom_sec)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }

                if (!durationValid) {
                    Text(
                        text = tr(R.string.generate_audio_duration_bounds_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.coralRight,
                    )
                }

                // 3. Output Format Selector
                Text(
                    text = tr(R.string.generate_audio_format_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.goldPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GeneratedAudioFormat.entries.forEach { fmt ->
                        val selected = format == fmt
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.goldContainer else palette.surfaceCard)
                                .border(
                                    1.dp,
                                    if (selected) palette.goldPrimary else palette.borderSubtle,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { format = fmt }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tr(
                                        if (fmt == GeneratedAudioFormat.M4A) {
                                            R.string.generate_audio_format_m4a
                                        } else {
                                            R.string.generate_audio_format_wav
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) palette.goldBright else palette.textPrimary,
                                )
                                Text(
                                    text = tr(
                                        if (fmt == GeneratedAudioFormat.M4A) {
                                            R.string.generate_audio_format_m4a_desc
                                        } else {
                                            R.string.generate_audio_format_wav_desc
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                    }
                }

                // 4. Optional Custom Filename
                OutlinedTextField(
                    value = customFileName,
                    onValueChange = { customFileName = it },
                    label = { Text(tr(R.string.generate_audio_filename_hint)) },
                    placeholder = {
                        Text(
                            text = AsmrAudioGenerator.sanitizeOutputFileName(
                                "Dissolve_${selectedPresetName}",
                                format,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Summary & Start Generation CTA
                Text(
                    text = tr(
                        R.string.generate_audio_estimate_summary,
                        selectedPresetName,
                        formatDurationCompact(totalDurationSec.toDouble(), isChinese),
                        AudioDecodeCache.formatBytes(estimatedBytes),
                    ),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    color = palette.textSecondary,
                )

                Button(
                    onClick = {
                        onStartGenerate(
                            selectedPresetName,
                            selectedScene,
                            totalDurationSec,
                            format,
                            customFileName.trim().takeIf { it.isNotEmpty() },
                        )
                    },
                    enabled = durationValid,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.goldPrimary,
                        contentColor = palette.onGold,
                    ),
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(R.string.generate_audio_start_btn),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}
