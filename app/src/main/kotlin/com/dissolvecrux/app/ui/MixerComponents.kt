package com.dissolvecrux.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dissolvecrux.app.R
import com.dissolvecrux.app.audio.FilterNodeState
import com.dissolvecrux.app.audio.ParamMapping
import com.dissolvecrux.app.audio.SourceTrackState
import com.dissolvecrux.app.audio.withActive
import com.dissolvecrux.app.data.SoundSetDefinition
import kotlin.math.roundToInt

/**
 * Ergonomic single-value slider with large touch target and tap-to-edit precision input dialog.
 */
@Composable
fun PrecisionSingleSlider(
    label: String,
    formattedValue: String,
    domainValue: Float,
    domainMin: Float,
    domainMax: Float,
    toSliderSpace: (Float) -> Float,
    fromSliderSpace: (Float) -> Float,
    displayMultiplier: Float = 1f,
    onValueChanged: (Float) -> Unit,
) {
    var showEditDialog by remember { mutableStateOf(false) }

    val sliderMin = remember(domainMin, domainMax) { toSliderSpace(domainMin) }
    val sliderMax = remember(domainMin, domainMax) { toSliderSpace(domainMax) }
    val sliderVal = toSliderSpace(domainValue.coerceIn(domainMin, domainMax))

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable { showEditDialog = true }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Slider(
            value = sliderVal.coerceIn(sliderMin, sliderMax),
            onValueChange = { raw ->
                val domain = fromSliderSpace(raw).coerceIn(domainMin, domainMax)
                onValueChanged(domain)
            },
            valueRange = sliderMin..sliderMax,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        )
    }

    if (showEditDialog) {
        SingleNumberEditDialog(
            label = label,
            initialDisplayValue = domainValue * displayMultiplier,
            minDisplay = domainMin * displayMultiplier,
            maxDisplay = domainMax * displayMultiplier,
            onDismiss = { showEditDialog = false },
            onConfirm = { entered ->
                val domain = (entered / displayMultiplier).coerceIn(domainMin, domainMax)
                onValueChanged(domain)
                showEditDialog = false
            },
        )
    }
}

/**
 * Ergonomic range slider (dual-thumb) with tap-to-edit min/max numeric dialog.
 */
@Composable
fun PrecisionRangeSlider(
    label: String,
    formattedRange: String,
    domainLow: Float,
    domainHigh: Float,
    domainMin: Float,
    domainMax: Float,
    toSliderSpace: (Float) -> Float,
    fromSliderSpace: (Float) -> Float,
    displayMultiplier: Float = 1f,
    onRangeChanged: (Float, Float) -> Unit,
) {
    var showEditDialog by remember { mutableStateOf(false) }

    val sliderMin = remember(domainMin, domainMax) { toSliderSpace(domainMin) }
    val sliderMax = remember(domainMin, domainMax) { toSliderSpace(domainMax) }
    val sLow = toSliderSpace(domainLow.coerceIn(domainMin, domainMax))
    val sHigh = toSliderSpace(domainHigh.coerceIn(domainLow.coerceIn(domainMin, domainMax), domainMax))

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable { showEditDialog = true }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = formattedRange,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        RangeSlider(
            value = sLow.coerceIn(sliderMin, sliderMax)..sHigh.coerceIn(sLow, sliderMax),
            onValueChange = { range ->
                val lo = fromSliderSpace(range.start).coerceIn(domainMin, domainMax)
                val hi = fromSliderSpace(range.endInclusive).coerceIn(lo, domainMax)
                onRangeChanged(lo, hi)
            },
            valueRange = sliderMin..sliderMax,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        )
    }

    if (showEditDialog) {
        RangeNumberEditDialog(
            label = label,
            initialLow = domainLow * displayMultiplier,
            initialHigh = domainHigh * displayMultiplier,
            minDisplay = domainMin * displayMultiplier,
            maxDisplay = domainMax * displayMultiplier,
            onDismiss = { showEditDialog = false },
            onConfirm = { loDisp, hiDisp ->
                val dLo = (loDisp / displayMultiplier).coerceIn(domainMin, domainMax)
                val dHi = (hiDisp / displayMultiplier).coerceIn(dLo, domainMax)
                onRangeChanged(dLo, dHi)
                showEditDialog = false
            },
        )
    }
}

@Composable
internal fun SingleNumberEditDialog(
    label: String,
    initialDisplayValue: Float,
    minDisplay: Float,
    maxDisplay: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    var text by remember {
        mutableStateOf(String.format(java.util.Locale.US, "%.2f", initialDisplayValue).trimEnd('0').trimEnd('.'))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.edit_value_title, label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(
                        R.string.edit_value_range,
                        formatPlain(minDisplay),
                        formatPlain(maxDisplay),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                text.toFloatOrNull()?.let { onConfirm(it.coerceIn(minDisplay, maxDisplay)) }
            }) {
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

@Composable
internal fun RangeNumberEditDialog(
    label: String,
    initialLow: Float,
    initialHigh: Float,
    minDisplay: Float,
    maxDisplay: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float, Float) -> Unit,
) {
    var lowText by remember { mutableStateOf(formatPlain(initialLow)) }
    var highText by remember { mutableStateOf(formatPlain(initialHigh)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.edit_value_title, label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(
                        R.string.edit_value_range,
                        formatPlain(minDisplay),
                        formatPlain(maxDisplay),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lowText,
                        onValueChange = { lowText = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = highText,
                        onValueChange = { highText = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lo = lowText.toFloatOrNull()
                val hi = highText.toFloatOrNull()
                if (lo != null && hi != null) {
                    val cLo = lo.coerceIn(minDisplay, maxDisplay)
                    val cHi = hi.coerceIn(cLo, maxDisplay)
                    onConfirm(cLo, cHi)
                }
            }) {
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

private fun formatPlain(v: Float): String {
    val s = String.format(java.util.Locale.US, "%.2f", v)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/**
 * Unbounded numeric input dialog for L/R output gain in dB — accepts any finite positive or negative number.
 */
@Composable
fun UnboundedDbEditDialog(
    channelLabel: String,
    initialDb: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    var text by remember(initialDb) { mutableStateOf(formatPlain(initialDb)) }
    val parsed = text.trim().toFloatOrNull()?.takeIf { it.isFinite() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.edit_db_unbounded_title, channelLabel)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(R.string.edit_db_unbounded_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw ->
                        text = raw.filter { it.isDigit() || it == '-' || it == '+' || it == '.' }
                    },
                    singleLine = true,
                    suffix = { Text("dB") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(-36f, -12f, -6f, 0f, 6f, 12f, 24f).forEach { preset ->
                        AssistChip(
                            onClick = { text = formatPlain(preset) },
                            label = { Text(ParamMapping.formatSignedDb(preset)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (parsed != null) onConfirm(parsed) },
                enabled = parsed != null,
            ) {
                Text(tr(R.string.action_confirm))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onConfirm(0f) }) {
                    Text(tr(R.string.channel_trim_reset))
                }
                TextButton(onClick = onDismiss) {
                    Text(tr(R.string.action_cancel))
                }
            }
        },
    )
}

@Composable
fun SourceTrackCard(
    track: SourceTrackState,
    soundSet: SoundSetDefinition?,
    effectivelyMuted: Boolean,
    onUpdate: (SourceTrackState) -> Unit,
    onOpenVariants: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
) {
    val isZh = LocalAppContext.current.isChineseLocale()
    val title = soundSet?.displayTitle(isZh) ?: track.name
    val totalClips = soundSet?.clips?.size ?: 1
    val activeClipKeys = remember(track.selectedClipKeys, track.isInterval, soundSet) {
        track.resolveActiveClipKeys(soundSet)
    }
    val activeLoopTitle = remember(activeClipKeys, soundSet, isZh) {
        val key = activeClipKeys.firstOrNull()
        val spec = soundSet?.clips?.firstOrNull { it.key == key }
        spec?.displayTitle(isZh) ?: ""
    }
    val baseBadge = if (track.isInterval) {
        tr(R.string.badge_interval, activeClipKeys.size.coerceAtLeast(1))
    } else if (activeLoopTitle.isNotBlank() && totalClips > 1) {
        tr(R.string.variants_loop_current, activeLoopTitle)
    } else {
        tr(R.string.badge_loop)
    }
    val statusSuffix = when {
        !track.active -> " · ${tr(R.string.track_status_off)}"
        track.muted -> " · ${tr(R.string.track_status_muted)}"
        effectivelyMuted -> " · ${tr(R.string.track_status_solo_blocked)}"
        else -> ""
    }
    val badgeText = baseBadge + statusSuffix

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (track.active && !effectivelyMuted) 1.0f else 0.72f),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (track.soloed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (track.muted || (track.active && effectivelyMuted)) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Switch(
                    checked = track.active,
                    onCheckedChange = { onUpdate(track.copy(active = it)) },
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = track.muted,
                    onClick = {
                        val nextMuted = !track.muted
                        onUpdate(
                            track.copy(
                                muted = nextMuted,
                                soloed = if (nextMuted) false else track.soloed,
                            ),
                        )
                    },
                    label = { Text(tr(R.string.mute_short)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.25f),
                        selectedLabelColor = MaterialTheme.colorScheme.error,
                    ),
                )
                FilterChip(
                    selected = track.soloed,
                    onClick = {
                        val nextSolo = !track.soloed
                        onUpdate(
                            track.copy(
                                soloed = nextSolo,
                                muted = if (nextSolo) false else track.muted,
                                active = if (nextSolo) true else track.active,
                            ),
                        )
                    },
                    label = { Text(tr(R.string.solo_short)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                        selectedLabelColor = MaterialTheme.colorScheme.secondary,
                    ),
                )
                if (soundSet != null && soundSet.clips.isNotEmpty()) {
                    AssistChip(
                        onClick = onOpenVariants,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = tr(
                                    R.string.variants_button,
                                    activeClipKeys.size.coerceAtLeast(1),
                                    totalClips,
                                ),
                            )
                        },
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                FilledTonalIconButton(
                    onClick = onReset,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = tr(R.string.action_reset),
                        modifier = Modifier.size(18.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr(R.string.action_delete),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            PrecisionSingleSlider(
                label = tr(R.string.param_volume),
                formattedValue = ParamMapping.formatPercent(track.volume),
                domainValue = track.volume,
                domainMin = 0f,
                domainMax = 1f,
                toSliderSpace = { it },
                fromSliderSpace = { it },
                displayMultiplier = 100f,
                onValueChanged = { onUpdate(track.copy(volume = it)) },
            )

            if (track.isInterval) {
                PrecisionRangeSlider(
                    label = tr(R.string.param_interval),
                    formattedRange = "${ParamMapping.formatIntervalSeconds(track.intervalMinSec)} - ${
                        ParamMapping.formatIntervalSeconds(track.intervalMaxSec)
                    }",
                    domainLow = track.intervalMinSec,
                    domainHigh = track.intervalMaxSec,
                    domainMin = 0.25f,
                    domainMax = 300f,
                    toSliderSpace = { ParamMapping.log2Map(it, 0.25f, 300f) },
                    fromSliderSpace = { ParamMapping.log2Unmap(it, 0.25f, 300f) },
                    displayMultiplier = 1f,
                    onRangeChanged = { lo, hi ->
                        onUpdate(track.copy(intervalMinSec = lo, intervalMaxSec = hi))
                    },
                )

                PrecisionRangeSlider(
                    label = tr(R.string.param_pitch),
                    formattedRange = "${ParamMapping.formatPitchPercent(track.pitchMin)} - ${
                        ParamMapping.formatPitchPercent(track.pitchMax)
                    }",
                    domainLow = track.pitchMin,
                    domainHigh = track.pitchMax,
                    domainMin = 0.25f,
                    domainMax = 4f,
                    toSliderSpace = { ParamMapping.log4Map(it) },
                    fromSliderSpace = { ParamMapping.log4Unmap(it) },
                    displayMultiplier = 100f,
                    onRangeChanged = { lo, hi ->
                        onUpdate(track.copy(pitchMin = lo, pitchMax = hi))
                    },
                )

                PrecisionRangeSlider(
                    label = tr(R.string.param_pan),
                    formattedRange = "${ParamMapping.formatPan(track.panMin)} - ${ParamMapping.formatPan(track.panMax)}",
                    domainLow = track.panMin,
                    domainHigh = track.panMax,
                    domainMin = -1f,
                    domainMax = 1f,
                    toSliderSpace = { it },
                    fromSliderSpace = { it },
                    displayMultiplier = 100f,
                    onRangeChanged = { lo, hi ->
                        onUpdate(track.copy(panMin = lo, panMax = hi))
                    },
                )
            } else {
                PrecisionSingleSlider(
                    label = tr(R.string.param_pitch),
                    formattedValue = ParamMapping.formatPitchPercent(track.pitch),
                    domainValue = track.pitch,
                    domainMin = 0.25f,
                    domainMax = 4f,
                    toSliderSpace = { ParamMapping.log4Map(it) },
                    fromSliderSpace = { ParamMapping.log4Unmap(it) },
                    displayMultiplier = 100f,
                    onValueChanged = { onUpdate(track.copy(pitch = it)) },
                )
            }
        }
    }
}

@Composable
fun FilterNodeCard(
    filter: FilterNodeState,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUpdate: (FilterNodeState) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = filterDisplayName(filter)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (filter.active) 1.0f else 0.7f),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = filter.active,
                    onCheckedChange = { checked ->
                        onUpdate(filter.withActive(checked))
                    },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = tr(R.string.action_move_up))
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = tr(R.string.action_move_down))
                }
                IconButton(onClick = onReset, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = tr(R.string.action_reset))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = tr(R.string.action_delete))
                }
            }

            when (filter) {
                is FilterNodeState.Lowpass -> {
                    PrecisionSingleSlider(
                        label = tr(R.string.param_cutoff),
                        formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                        domainValue = filter.cutoffHz,
                        domainMin = 10f,
                        domainMax = 10000f,
                        toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                        onValueChanged = { onUpdate(filter.copy(cutoffHz = it)) },
                    )
                }

                is FilterNodeState.Highpass -> {
                    PrecisionSingleSlider(
                        label = tr(R.string.param_cutoff),
                        formattedValue = ParamMapping.formatCutoffHz(filter.cutoffHz),
                        domainValue = filter.cutoffHz,
                        domainMin = 10f,
                        domainMax = 10000f,
                        toSliderSpace = { ParamMapping.log2Map(it, 10f, 10000f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 10f, 10000f) },
                        onValueChanged = { onUpdate(filter.copy(cutoffHz = it)) },
                    )
                }

                is FilterNodeState.StereoWidth -> {
                    PrecisionSingleSlider(
                        label = tr(R.string.param_width),
                        formattedValue = ParamMapping.formatPercent(filter.width),
                        domainValue = filter.width,
                        domainMin = 0f,
                        domainMax = 1f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onValueChanged = { onUpdate(filter.copy(width = it)) },
                    )
                }

                is FilterNodeState.Delay -> {
                    PrecisionSingleSlider(
                        label = tr(R.string.param_left_delay),
                        formattedValue = ParamMapping.formatDelayMs(filter.leftDelayMs),
                        domainValue = filter.leftDelayMs,
                        domainMin = 1f,
                        domainMax = 1000f,
                        toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                        onValueChanged = { onUpdate(filter.copy(leftDelayMs = it)) },
                    )
                    PrecisionSingleSlider(
                        label = tr(R.string.param_right_delay),
                        formattedValue = ParamMapping.formatDelayMs(filter.rightDelayMs),
                        domainValue = filter.rightDelayMs,
                        domainMin = 1f,
                        domainMax = 1000f,
                        toSliderSpace = { ParamMapping.log2Map(it, 1f, 1000f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 1f, 1000f) },
                        onValueChanged = { onUpdate(filter.copy(rightDelayMs = it)) },
                    )
                }

                is FilterNodeState.Reverb -> {
                    PrecisionSingleSlider(
                        label = tr(R.string.param_reverb_time),
                        formattedValue = ParamMapping.formatReverbSeconds(filter.timeSec),
                        domainValue = filter.timeSec,
                        domainMin = 0.1f,
                        domainMax = 5f,
                        toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                        onValueChanged = { onUpdate(filter.copy(timeSec = it)) },
                    )
                    PrecisionSingleSlider(
                        label = tr(R.string.param_decay_rate),
                        formattedValue = ParamMapping.formatDecayRate(filter.decayRate),
                        domainValue = filter.decayRate,
                        domainMin = 0.1f,
                        domainMax = 5f,
                        toSliderSpace = { ParamMapping.log2Map(it, 0.1f, 5f) },
                        fromSliderSpace = { ParamMapping.log2Unmap(it, 0.1f, 5f) },
                        onValueChanged = { onUpdate(filter.copy(decayRate = it)) },
                    )
                    PrecisionSingleSlider(
                        label = tr(R.string.param_dry_mix),
                        formattedValue = "${(filter.dryMix * 100f).roundToInt()}%",
                        domainValue = filter.dryMix,
                        domainMin = 0f,
                        domainMax = 1f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onValueChanged = { onUpdate(filter.copy(dryMix = it)) },
                    )
                    PrecisionSingleSlider(
                        label = tr(R.string.param_wet_mix),
                        formattedValue = "${(filter.wetMix * 100f).roundToInt()}%",
                        domainValue = filter.wetMix,
                        domainMin = 0f,
                        domainMax = 1f,
                        toSliderSpace = { it },
                        fromSliderSpace = { it },
                        displayMultiplier = 100f,
                        onValueChanged = { onUpdate(filter.copy(wetMix = it)) },
                    )
                }

                else -> Unit
            }
        }
    }
}

@Composable
fun filterDisplayName(filter: FilterNodeState): String = when (filter) {
    is FilterNodeState.Lowpass -> tr(R.string.filter_lowpass_name)
    is FilterNodeState.Highpass -> tr(R.string.filter_highpass_name)
    is FilterNodeState.StereoWidth -> tr(R.string.filter_width_name)
    is FilterNodeState.Delay -> tr(R.string.filter_delay_name)
    is FilterNodeState.Reverb -> tr(R.string.filter_reverb_name)
    is FilterNodeState.BinauralOrbit -> tr(R.string.fx_binaural_orbit_name)
    is FilterNodeState.ProximityPull -> tr(R.string.fx_proximity_pull_name)
    is FilterNodeState.OrganicDrift -> tr(R.string.fx_organic_drift_name)
    is FilterNodeState.DopplerSweep -> tr(R.string.fx_doppler_sweep_name)
    is FilterNodeState.Occlusion -> tr(R.string.fx_occlusion_name)
    is FilterNodeState.BoneConduction -> tr(R.string.fx_bone_conduction_name)
    is FilterNodeState.MicroSpaceReverb -> tr(R.string.fx_micro_space_name)
    is FilterNodeState.ParallelIntimateComp -> tr(R.string.fx_parallel_comp_name)
    is FilterNodeState.SilkyDeEsser -> tr(R.string.fx_silky_deesser_name)
    is FilterNodeState.TactileSubBass -> tr(R.string.fx_tactile_sub_name)
    is FilterNodeState.PingPongEcho -> tr(R.string.fx_pingpong_echo_name)
    is FilterNodeState.GranularMelt -> tr(R.string.fx_granular_melt_name)
    is FilterNodeState.BreathingModulator -> tr(R.string.fx_breathing_mod_name)
    is FilterNodeState.BinauralBeats -> tr(R.string.fx_binaural_beats_name)
    is FilterNodeState.Whisperizer -> tr(R.string.fx_whisperizer_name)
}

@Composable
fun filterShortSlotName(filter: FilterNodeState): String = when (filter) {
    is FilterNodeState.Reverb -> tr(R.string.filter_slot_reverb)
    is FilterNodeState.Lowpass -> tr(R.string.filter_slot_lowpass)
    is FilterNodeState.Highpass -> tr(R.string.filter_slot_highpass)
    is FilterNodeState.StereoWidth -> tr(R.string.filter_slot_width)
    is FilterNodeState.Delay -> tr(R.string.filter_slot_delay)
    is FilterNodeState.BinauralOrbit -> tr(R.string.fx_slot_binaural_orbit)
    is FilterNodeState.ProximityPull -> tr(R.string.fx_slot_proximity_pull)
    is FilterNodeState.OrganicDrift -> tr(R.string.fx_slot_organic_drift)
    is FilterNodeState.DopplerSweep -> tr(R.string.fx_slot_doppler_sweep)
    is FilterNodeState.Occlusion -> tr(R.string.fx_slot_occlusion)
    is FilterNodeState.BoneConduction -> tr(R.string.fx_slot_bone_conduction)
    is FilterNodeState.MicroSpaceReverb -> tr(R.string.fx_slot_micro_space)
    is FilterNodeState.ParallelIntimateComp -> tr(R.string.fx_slot_parallel_comp)
    is FilterNodeState.SilkyDeEsser -> tr(R.string.fx_slot_silky_deesser)
    is FilterNodeState.TactileSubBass -> tr(R.string.fx_slot_tactile_sub)
    is FilterNodeState.PingPongEcho -> tr(R.string.fx_slot_pingpong_echo)
    is FilterNodeState.GranularMelt -> tr(R.string.fx_slot_granular_melt)
    is FilterNodeState.BreathingModulator -> tr(R.string.fx_slot_breathing_mod)
    is FilterNodeState.BinauralBeats -> tr(R.string.fx_slot_binaural_beats)
    is FilterNodeState.Whisperizer -> tr(R.string.fx_slot_whisperizer)
}
