package com.dissolvecrux.app.service

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

data class SessionPresetEntry(
    val id: String,
    val title: String,
)

private object ImmediateVoidFuture : ListenableFuture<Unit> {
    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
    override fun isCancelled(): Boolean = false
    override fun isDone(): Boolean = true
    override fun get(): Unit = Unit
    override fun get(timeout: Long, unit: TimeUnit): Unit = Unit
    override fun addListener(listener: Runnable, executor: Executor) {
        executor.execute(listener)
    }
}

/**
 * Media3 SimpleBasePlayer bridging system lock-screen / notification controls
 * directly to the C++ Oboe procedural audio engine.
 */
@OptIn(UnstableApi::class)
class AsmrSessionPlayer(
    looper: Looper,
    initialArtistLabel: String,
    private val onPlayWhenReadyRequested: (Boolean) -> Unit,
    private val onPresetIndexRequested: (Int) -> Unit,
    private val onStopRequested: () -> Unit,
) : SimpleBasePlayer(looper) {

    private var artistLabel: String = initialArtistLabel
    private var presets: List<SessionPresetEntry> = listOf(
        SessionPresetEntry("default", "Dissolve"),
    )
    private var currentPresetIndex: Int = 0
    private var playing: Boolean = false
    private var playbackState: @Player.State Int = Player.STATE_READY

    private val supportedCommands: Player.Commands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_PREPARE,
            Player.COMMAND_STOP,
            Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_TIMELINE,
        )
        .build()

    fun syncState(
        presets: List<SessionPresetEntry>,
        activeIndex: Int,
        isPlaying: Boolean,
        artistLabel: String = this.artistLabel,
    ) {
        this.artistLabel = artistLabel
        if (presets.isNotEmpty()) {
            this.presets = presets
            this.currentPresetIndex = activeIndex.coerceIn(0, presets.lastIndex)
        }
        this.playing = isPlaying
        this.playbackState = Player.STATE_READY
        invalidateState()
    }

    override fun getState(): State {
        val playlist = presets.map { entry ->
            val metadata = MediaMetadata.Builder()
                .setTitle(entry.title)
                .setArtist(artistLabel)
                .build()
            MediaItemData.Builder(entry.id)
                .setMediaItem(
                    MediaItem.Builder()
                        .setMediaId(entry.id)
                        .setMediaMetadata(metadata)
                        .build(),
                )
                .setMediaMetadata(metadata)
                .setIsSeekable(false)
                .setDurationUs(C.TIME_UNSET)
                .build()
        }

        return State.Builder()
            .setAvailableCommands(supportedCommands)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(currentPresetIndex.coerceIn(0, playlist.lastIndex))
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setContentPositionMs(0L)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        onPlayWhenReadyRequested(playWhenReady)
        return ImmediateVoidFuture
    }

    override fun handlePrepare(): ListenableFuture<*> {
        playbackState = Player.STATE_READY
        invalidateState()
        return ImmediateVoidFuture
    }

    override fun handleStop(): ListenableFuture<*> {
        onStopRequested()
        return ImmediateVoidFuture
    }

    override fun handleRelease(): ListenableFuture<*> = ImmediateVoidFuture

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: @Player.Command Int,
    ): ListenableFuture<*> {
        if (presets.isEmpty()) return ImmediateVoidFuture
        val nextIdx = when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> (currentPresetIndex + 1) % presets.size

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> (currentPresetIndex - 1 + presets.size) % presets.size

            Player.COMMAND_SEEK_TO_MEDIA_ITEM -> mediaItemIndex.coerceIn(0, presets.lastIndex)
            else -> currentPresetIndex
        }
        onPresetIndexRequested(nextIdx)
        return ImmediateVoidFuture
    }
}
