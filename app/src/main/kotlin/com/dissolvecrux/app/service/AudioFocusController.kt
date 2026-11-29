package com.dissolvecrux.app.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Manages system AudioFocus lifecycle: pause on calls/alarms, duck on navigation prompts,
 * and restore gracefully once transient interruption ends.
 */
class AudioFocusController(
    context: Context,
    private val onPauseRequested: () -> Unit,
    private val onResumeRequested: () -> Unit,
    private val onDuckMultiplierChanged: (Float) -> Unit,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var pausedByTransientLoss = false

    @Volatile
    private var hasFocus = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByTransientLoss = false
                hasFocus = false
                onDuckMultiplierChanged(1.0f)
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pausedByTransientLoss = true
                onDuckMultiplierChanged(1.0f)
                onPauseRequested()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                onDuckMultiplierChanged(0.25f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                onDuckMultiplierChanged(1.0f)
                if (pausedByTransientLoss) {
                    pausedByTransientLoss = false
                    onResumeRequested()
                }
            }
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setWillPauseWhenDucked(false)
        .setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener(focusListener)
        .build()

    fun requestFocus(): Boolean {
        if (hasFocus) return true
        val res = audioManager.requestAudioFocus(focusRequest)
        hasFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        if (hasFocus) {
            onDuckMultiplierChanged(1.0f)
        }
        return hasFocus
    }

    fun abandonFocus() {
        pausedByTransientLoss = false
        hasFocus = false
        onDuckMultiplierChanged(1.0f)
        audioManager.abandonAudioFocusRequest(focusRequest)
    }
}
