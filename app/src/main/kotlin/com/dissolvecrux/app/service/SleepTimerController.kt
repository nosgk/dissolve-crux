package com.dissolvecrux.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

data class SleepTimerState(
    val active: Boolean = false,
    val totalDurationMs: Long = 0L,
    val remainingMs: Long = 0L,
    val fadeGain: Float = 1.0f,
    val isFadingOut: Boolean = false,
)

/**
 * Sleep countdown controller with smooth cosine fade-out over the final 30 seconds.
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val tickIntervalMs: Long = 250L,
    private val fadeWindowMs: Long = 30_000L,
    private val onGainUpdated: (Float) -> Unit,
    private val onExpired: () -> Unit,
) {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var timerJob: Job? = null

    fun startMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancel()
            return
        }
        startDurationMs(minutes * 60_000L)
    }

    fun startDurationMs(durationMs: Long) {
        timerJob?.cancel()
        if (durationMs <= 0L) {
            cancel()
            return
        }

        val effectiveFadeMs = min(fadeWindowMs, durationMs)
        _state.value = SleepTimerState(
            active = true,
            totalDurationMs = durationMs,
            remainingMs = durationMs,
            fadeGain = 1.0f,
            isFadingOut = durationMs <= effectiveFadeMs,
        )
        onGainUpdated(1.0f)

        timerJob = scope.launch {
            var remaining = durationMs
            while (remaining > 0L) {
                val step = min(tickIntervalMs, remaining)
                delay(step.milliseconds)
                remaining -= step

                val gain = computeFadeGain(remaining, effectiveFadeMs)
                val fading = remaining in 1L..effectiveFadeMs
                _state.value = SleepTimerState(
                    active = remaining > 0L,
                    totalDurationMs = durationMs,
                    remainingMs = remaining,
                    fadeGain = gain,
                    isFadingOut = fading,
                )
                onGainUpdated(gain)
            }
            _state.value = SleepTimerState(active = false, totalDurationMs = 0L, remainingMs = 0L, fadeGain = 0.0f)
            onExpired()
        }
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        _state.value = SleepTimerState()
        onGainUpdated(1.0f)
    }

    companion object {
        fun computeFadeGain(remainingMs: Long, effectiveFadeMs: Long): Float {
            if (remainingMs <= 0L) return 0.0f
            if (effectiveFadeMs <= 0L || remainingMs >= effectiveFadeMs) return 1.0f
            val progress = (remainingMs.toDouble() / effectiveFadeMs.toDouble()).coerceIn(0.0, 1.0)
            // Equal-power / raised-cosine taper feels smoother to human hearing when falling asleep.
            return (0.5 * (1.0 - cos(PI * progress))).toFloat()
        }
    }
}
