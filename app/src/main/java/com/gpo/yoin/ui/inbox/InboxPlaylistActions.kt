package com.gpo.yoin.ui.inbox

import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistSaved
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.UiText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared playback & save-as-playlist actions for auto-matched Inbox playlists (used from both the
 * expanded Inbox row and the Inbox playlist detail page).
 */
internal object InboxPlaylistActions {
    private const val SWITCH_WAIT_MS = 4_000L

    /**
     * Plays the matched tracks of Inbox playlist [entryId] on [profileId] in playlist order,
     * starting at [startTrackId] (or index 0 when null). Switches to [profileId] first if another
     * account is active, without creating any playlist on the service.
     */
    suspend fun play(
        container: AppContainer,
        entryId: String,
        profileId: String,
        startTrackId: MediaId? = null,
    ): Boolean {
        val repository = container.inboxCoordinator.repository
        val entry = repository.entry(entryId) ?: return false
        val playlist = repository.playlist(entryId) ?: return false
        val match = repository.playlistMatch(entryId, profileId) ?: return false
        val tracks = match.playableTracks
        if (tracks.isEmpty()) return false

        val startIndex = startTrackId?.let { target ->
            tracks.indexOfFirst { it.id == target }.takeIf { it >= 0 }
        } ?: 0

        val profileManager = container.profileManager
        if (profileManager.activeProfileId.value != profileId) {
            profileManager.switchTo(profileId)
        }
        val source = withTimeoutOrNull(SWITCH_WAIT_MS) {
            profileManager.activeSource.first { it != null && profileManager.activeProfileId.value == profileId }
        } ?: run {
            // The switch didn't go through: these songs aren't the account's still in use.
            container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_playlist_play_failed)))
            return false
        }

        container.playbackManager.play(
            tracks = tracks,
            startIndex = startIndex,
            source = source,
            activityContext = ActivityContext.Playlist(
                playlistId = "${InboxPlaylist.PROVIDER}:$entryId",
                playlistName = entry.title,
                owner = playlist.owner,
                coverArtId = entry.artworkUrl,
            ),
        )
        return true
    }

    /**
     * Creates a same-named playlist on [profileId] holding all currently matched/picked tracks of
     * Inbox playlist [entryId], posting an [AppNotice] with the outcome. Not for a page's own scope: left while the
     * service works, the page would take the outcome with it.
     */
    suspend fun saveAsPlaylist(
        container: AppContainer,
        entryId: String,
        profileId: String,
    ) {
        val saved = container.inboxCoordinator.savePlaylist(entryId, profileId).getOrElse {
            container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_playlist_save_failed)))
            return
        }
        val profile = container.profileManager.profiles.first().firstOrNull { it.id == profileId }
        container.appNotices.post(savedNotice(saved, profile?.let { it.displayName.ifBlank { it.provider } }.orEmpty()))
    }

    /** What was made, where, and with how many songs; none in it is not saved. */
    fun savedNotice(saved: InboxPlaylistSaved, account: String): AppNotice = AppNotice(
        if (saved.added == 0) {
            UiText.Res(R.string.inbox_playlist_save_failed)
        } else {
            UiText.Res(R.string.inbox_playlist_saved, listOf(account, saved.title, saved.added))
        },
    )
}
