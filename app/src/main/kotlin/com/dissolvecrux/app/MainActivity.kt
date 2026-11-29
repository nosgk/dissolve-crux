package com.dissolvecrux.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dissolvecrux.app.service.PlaybackService
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SleepTimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

private val NightColorScheme = darkColorScheme(
    primary = Color(0xFFD7B4F3),
    secondary = Color(0xFF5EEAD4),
    background = Color(0xFF0B0D12),
    surface = Color(0xFF141720),
    surfaceVariant = Color(0xFF1D2230),
    onPrimary = Color(0xFF1D102A),
    onBackground = Color(0xFFE5E7EB),
    onSurface = Color(0xFFE5E7EB),
    onSurfaceVariant = Color(0xFF9CA3AF),
)

class MainActivity : ComponentActivity() {
    private val serviceFlow = MutableStateFlow<PlaybackService?>(null)
    private var isBound = false

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.LocalBinder
            serviceFlow.value = binder?.getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceFlow.value = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        val intent = Intent(this, PlaybackService::class.java)
        startService(intent)

        setContent {
            val boundService by serviceFlow.collectAsState()
            val playbackState by (boundService?.runtimeState ?: MutableStateFlow(PlaybackServiceState()))
                .collectAsState()
            val sleepState by (boundService?.sleepTimerState ?: MutableStateFlow(SleepTimerState()))
                .collectAsState()

            MaterialTheme(colorScheme = NightColorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Milestone3PlaybackScreen(
                        serviceConnected = boundService != null,
                        state = playbackState,
                        sleepState = sleepState,
                        onTogglePlay = { boundService?.togglePlayPause() },
                        onSelectPreset = { idx -> boundService?.selectPreset(idx) },
                        onMasterVolumeChange = { vol -> boundService?.setMasterVolume(vol) },
                        onSetSleepTimer = { min ->
                            if (min <= 0) boundService?.cancelSleepTimer()
                            else boundService?.startSleepTimerMinutes(min)
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, PlaybackService::class.java)
        isBound = bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
        serviceFlow.value = null
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Milestone3PlaybackScreen(
    serviceConnected: Boolean,
    state: PlaybackServiceState,
    sleepState: SleepTimerState,
    onTogglePlay: () -> Unit,
    onSelectPreset: (Int) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.subtitle_offline_engine),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary,
            )

            // Main Transport & Preset Switch Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (!serviceConnected || !state.ready) {
                        Text(
                            text = stringResource(R.string.service_connecting),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val activePreset = state.presets.getOrNull(state.activePresetIndex)
                        Text(
                            text = activePreset?.name ?: "",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    if (state.presets.isNotEmpty()) {
                                        val prev = (state.activePresetIndex - 1 + state.presets.size) % state.presets.size
                                        onSelectPreset(prev)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = stringResource(R.string.action_prev_preset),
                                )
                            }

                            Button(
                                onClick = onTogglePlay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isPlaying) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                ),
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                )
                                Spacer(modifier = Modifier.widthIn(min = 8.dp))
                                Text(
                                    text = stringResource(
                                        if (state.isPlaying) R.string.action_pause else R.string.action_play,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (state.presets.isNotEmpty()) {
                                        val next = (state.activePresetIndex + 1) % state.presets.size
                                        onSelectPreset(next)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = stringResource(R.string.action_next_preset),
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.presets.forEachIndexed { idx, preset ->
                                FilterChip(
                                    selected = idx == state.activePresetIndex,
                                    onClick = { onSelectPreset(idx) },
                                    label = { Text(preset.name) },
                                )
                            }
                        }

                        Text(
                            text = stringResource(
                                R.string.master_volume_label,
                                (state.scene.masterVolume * 100f).roundToInt(),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Slider(
                            value = state.scene.masterVolume.coerceIn(0f, 1f),
                            onValueChange = onMasterVolumeChange,
                            valueRange = 0f..1f,
                        )
                    }
                }
            }

            // Sleep Timer Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.sleep_timer_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (sleepState.active) {
                            val totalSec = (sleepState.remainingMs / 1000L).coerceAtLeast(0L)
                            val mins = (totalSec / 60L).toInt()
                            val secs = (totalSec % 60L).toInt()
                            Text(
                                text = stringResource(R.string.sleep_timer_remaining, mins, secs),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }

                    if (sleepState.isFadingOut) {
                        Text(
                            text = stringResource(R.string.sleep_timer_fading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = { onSetSleepTimer(0) }) {
                            Text(stringResource(R.string.sleep_timer_off))
                        }
                        listOf(15, 30, 45, 60).forEach { mins ->
                            FilterChip(
                                selected = sleepState.active && sleepState.totalDurationMs == mins * 60_000L,
                                onClick = { onSetSleepTimer(mins) },
                                label = { Text(stringResource(R.string.sleep_timer_minutes, mins)) },
                            )
                        }
                    }
                }
            }

            // Status & Next Milestone Info Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.nativeBanner.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.native_engine_label, state.nativeBanner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (state.soundSetCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.soundpack_summary,
                                state.soundSetCount,
                                state.totalClipCount,
                                state.scene.soundscapes.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = stringResource(R.string.offline_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.milestone_next_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
