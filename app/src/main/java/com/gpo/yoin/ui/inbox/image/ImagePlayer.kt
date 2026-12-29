package com.gpo.yoin.ui.inbox.image

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.inbox.InboxNowPlaying
import com.gpo.yoin.ui.inbox.InboxPlayback
import com.gpo.yoin.ui.inbox.inboxNowPlaying
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** The player, as a picture's page uses it: its songs are one list, started from here and put right while it plays. */
internal interface ImagePlayer {
    val now: Flow<InboxNowPlaying?> get() = flowOf(null)

    /** What the player has was started as this picture's list. */
    fun hasList(): Boolean = false

    fun positionMs(): Long = 0L

    /** This picture's list, [tracks] of [profileId]'s account (put in use first), from [start], [positionMs] into it. */
    suspend fun playList(profileId: String, tracks: List<Track>, start: Int, positionMs: Long = 0L, paused: Boolean = false): Boolean

    /** One song to hear whether it is the right one; not the list. */
    suspend fun hear(profileId: String, track: Track): Boolean

    /** [track] in [old]'s place in the list, if that is what the player has. */
    fun replace(old: MediaId, track: Track): Boolean = false

    fun togglePause()
}

/** The app's player; the list is known by the picture it came from. */
internal class AppImagePlayer(private val container: AppContainer, entryId: String) : ImagePlayer {
    private val origin = "picture:$entryId"
    private val player = container.playbackManager

    override val now: Flow<InboxNowPlaying?> = inboxNowPlaying(player.playbackState)

    override fun hasList(): Boolean = player.playsFrom(origin)

    override fun positionMs(): Long = player.playbackState.value.position

    override suspend fun playList(profileId: String, tracks: List<Track>, start: Int, positionMs: Long, paused: Boolean): Boolean =
        InboxPlayback.playTracks(container, profileId, tracks, start, origin, positionMs, paused)

    override suspend fun hear(profileId: String, track: Track): Boolean = InboxPlayback.playTracks(container, profileId, listOf(track), 0)

    override fun replace(old: MediaId, track: Track): Boolean {
        val source = container.profileManager.activeSource.value ?: return false
        return player.replaceInQueue(origin, old, track, source)
    }

    override fun togglePause() = InboxPlayback.togglePause(container)
}
