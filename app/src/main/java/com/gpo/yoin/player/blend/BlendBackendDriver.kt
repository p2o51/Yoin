package com.gpo.yoin.player.blend

import androidx.media3.common.MediaItem
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.player.PlayMode

/** Resolved playable entry with provider-scoped MediaItem and pre-resolved cover URL. */
internal data class BlendResolvedEntry(
    val entry: BlendQueueEntry,
    val mediaItem: MediaItem,
    val coverUrl: String?,
)

/** Live telemetry reported by the active Blend audio backend (ExoPlayer or Apple MusicKit). */
internal data class BlendBackendStatus(
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isEnded: Boolean = false,
    val isBuffering: Boolean = false,
    val errorMessage: String? = null,
    val audioSessionId: Int = 0,
)

/** External MediaSession transport commands forwarded from notification / lock screen / Bluetooth. */
internal sealed interface BlendTransportCommand {
    data object Play : BlendTransportCommand
    data object Pause : BlendTransportCommand
    data object Stop : BlendTransportCommand
    data object Next : BlendTransportCommand
    data object Previous : BlendTransportCommand
    data class Seek(val index: Int, val positionMs: Long) : BlendTransportCommand
    data class SetRepeatMode(val repeatMode: Int) : BlendTransportCommand
    data class SetShuffleMode(val shuffle: Boolean) : BlendTransportCommand
}

/**
 * Abstraction over the underlying multi-source playback runtime (real [BlendPlaybackService] in
 * production, fake driver in unit tests).
 */
internal interface BlendBackendDriver {
    suspend fun ensureConnected()

    /**
     * Resolves a playable [MediaItem] + cover URL for [entry] using its owning `profileId` via
     * `ProfileManager.withSourceFor` WITHOUT mutating `activeProfileId`. Returns null if the
     * profile is missing, unsupported, or cannot build a playback handle.
     */
    suspend fun resolveEntry(entry: BlendQueueEntry): BlendResolvedEntry?

    suspend fun startEntry(
        resolved: BlendResolvedEntry,
        play: Boolean,
        positionMs: Long,
        isTicketCurrent: () -> Boolean,
    )

    suspend fun pause()

    suspend fun resume(isTicketCurrent: () -> Boolean)

    suspend fun seekTo(positionMs: Long)

    suspend fun stopAndQuiesce(reason: String)

    suspend fun releaseSession()

    fun syncMirror(
        entries: List<BlendQueueEntry>,
        currentIndex: Int,
        playMode: PlayMode,
        wantsPlay: Boolean,
        transitioning: Boolean,
        completed: Boolean,
        failureMessage: String?,
        resolvedMediaItems: Map<String, MediaItem>,
    )

    fun currentStatus(): BlendBackendStatus

    fun setCallbacks(
        onBackendChanged: () -> Unit,
        onExternalCommand: (BlendTransportCommand) -> Unit,
    )
}
