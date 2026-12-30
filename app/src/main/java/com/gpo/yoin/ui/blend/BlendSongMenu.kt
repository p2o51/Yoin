@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.detail.TrackMenuHost

/**
 * The long-press sheet of a Blend's song, for one song of one account: everything a playlist's song has for the
 * account in use, and for a song of another only what needs no account in use ([TrackMenuHost.otherAccount]).
 */
@Composable
internal fun rememberBlendSongMenu(
    container: AppContainer,
    covers: BlendCoverResolver,
    onMessage: (String) -> Unit,
    onAddToPlaylist: (List<MediaId>) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
): (track: Track, profileId: String?) -> TrackMenuHost {
    val message by rememberUpdatedState(onMessage)
    val addToPlaylist by rememberUpdatedState(onAddToPlaylist)
    val goToAlbum by rememberUpdatedState(onGoToAlbum)
    val goToArtist by rememberUpdatedState(onGoToArtist)
    return remember(container, covers) {
        { track, profileId ->
            val other = profileId != container.profileManager.activeProfileId.value
            // The sheet asks the account in use for covers: another account's comes as the page has it.
            val shown = if (other) track.copy(coverArt = covers.peek(profileId, track.coverArt)?.let(CoverRef::Url)) else track
            TrackMenuHost(
                container = container,
                trackFor = { id -> shown.takeIf { it.id.toString() == id } },
                onMessage = { message(it) },
                onAddToPlaylist = { addToPlaylist(it) },
                onGoToAlbum = { goToAlbum(it) },
                onGoToArtist = { goToArtist(it) },
                otherAccount = other,
                // The Inbox keeps a song under the account in use, so another account's has no row for it.
                inInbox = other,
            )
        }
    }
}
