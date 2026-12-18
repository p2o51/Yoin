package com.gpo.yoin.player.blend

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.player.PlayMode

/**
 * Single logical Media3 player exposed to [BlendPlaybackService]'s [androidx.media3.session.MediaSession].
 * Every notification, lock-screen, and Bluetooth transport command routes back into
 * [BlendPlaybackCoordinator].
 */
@UnstableApi
internal class BlendMirrorPlayer(
    private val onCommand: (BlendTransportCommand) -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    var entries: List<BlendQueueEntry> = emptyList()
    var index: Int = -1
    var playMode: PlayMode = PlayMode.RepeatAll
    var backend: Player? = null
    var transitioning: Boolean = false
    var wantsPlay: Boolean = false
    var completed: Boolean = false
    var failureMessage: String? = null
    var resolvedItems: Map<String, MediaItem> = emptyMap()

    fun publish() = invalidateState()

    override fun getState(): State {
        val delegate = backend
        val active = entries.getOrNull(index)
        val sameItem = active != null && active.track.id.toString() == delegate?.currentMediaItem?.mediaId
        val playlist = entries.mapIndexed { itemIndex, entry ->
            val mediaItem = resolvedItems[entry.entryId] ?: fallbackMediaItem(entry)
            val fallbackDurationMs = (entry.track.durationSec ?: 0) * 1_000L
            val durationMs = if (itemIndex == index && sameItem) {
                delegate?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: fallbackDurationMs
            } else {
                fallbackDurationMs
            }
            MediaItemData.Builder(entry.entryId)
                .setMediaItem(mediaItem)
                .setDurationUs(durationMs.takeIf { it > 0L }?.times(1_000L) ?: C.TIME_UNSET)
                .setIsSeekable(true)
                .build()
        }
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_RELEASE,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_SET_SHUFFLE_MODE,
        )
        if (entries.isNotEmpty()) {
            commands.addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_PREPARE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            )
        }
        return State.Builder()
            .setAvailableCommands(commands.build())
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(if (entries.isEmpty() || index !in entries.indices) C.INDEX_UNSET else index)
            .setPlaybackState(
                when {
                    failureMessage != null -> Player.STATE_IDLE
                    entries.isEmpty() -> Player.STATE_IDLE
                    transitioning -> Player.STATE_BUFFERING
                    completed -> Player.STATE_ENDED
                    else -> delegate?.playbackState ?: Player.STATE_IDLE
                },
            )
            .setPlayWhenReady(
                wantsPlay && (transitioning || delegate?.playWhenReady == true),
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            .setPlayerError(
                failureMessage?.let {
                    PlaybackException(it, null, PlaybackException.ERROR_CODE_UNSPECIFIED)
                },
            )
            .setRepeatMode(playMode.repeatMode)
            .setShuffleModeEnabled(playMode.shuffle)
            .setContentPositionMs {
                if (sameItem && !transitioning) delegate?.currentPosition?.coerceAtLeast(0L) ?: 0L else 0L
            }
            .setContentBufferedPositionMs {
                if (sameItem && !transitioning) delegate?.bufferedPosition?.coerceAtLeast(0L) ?: 0L else 0L
            }
            .build()
    }

    override fun getPlaceholderState(suggestedState: State): State = getState()

    override fun handlePrepare(): ListenableFuture<*> {
        onCommand(BlendTransportCommand.Play)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        onCommand(if (playWhenReady) BlendTransportCommand.Play else BlendTransportCommand.Pause)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onCommand(BlendTransportCommand.Stop)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val command = when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> BlendTransportCommand.Next
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> BlendTransportCommand.Previous
            else -> BlendTransportCommand.Seek(
                index = mediaItemIndex,
                positionMs = positionMs.takeUnless { it == C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L,
            )
        }
        onCommand(command)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        onCommand(BlendTransportCommand.SetRepeatMode(repeatMode))
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        onCommand(BlendTransportCommand.SetShuffleMode(shuffleModeEnabled))
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private fun fallbackMediaItem(entry: BlendQueueEntry): MediaItem = MediaItem.Builder()
        .setMediaId(entry.track.id.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(entry.track.title)
                .setArtist(entry.track.artist)
                .setAlbumTitle(entry.track.album)
                .build(),
        )
        .build()
}
