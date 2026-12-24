package com.gpo.yoin.ui.tips

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.detail.AlbumArtistLink
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.ArtistAlbum
import com.gpo.yoin.ui.detail.ArtistDetailUiState
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailStatusStrip

/*
 * The real album and artist pages (AlbumDetailScreen / ArtistDetailScreen) on the demo phone. They are
 * composed as the shell's detail column composes them (DetailHostMode.Pane: no bar of their own, no window
 * back replica, mounted at once), and any back handler inside registers with a dispatcher of the phone's own,
 * so the tip page's back stays the tip page's. The phone draws the page's bar itself where the scene needs it.
 */

/**
 * [content] as a detail column of the phone: Pane hosting, and a back dispatcher nobody presses. [statusStrip] is the
 * status bar's room an album page keeps above its header ([DemoStatusStrip]): the tip page has taken the window's own.
 */
@Composable
internal fun DemoDetailHost(statusStrip: Dp? = null, content: @Composable () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val owner = remember(lifecycle) {
        object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle: Lifecycle = lifecycle
        }
    }
    CompositionLocalProvider(
        LocalDetailHostMode provides DetailHostMode.Pane,
        LocalDetailStatusStrip provides statusStrip,
        LocalOnBackPressedDispatcherOwner provides owner,
        content = content,
    )
}

/** A phone's status bar, as room above a page's header on the demo phone. */
internal val DemoStatusStrip = 24.dp

/** The artist id the demo's album pages link their artist name to. */
internal fun demoArtistId(album: DemoAlbum): String = "${MediaId.PROVIDER_SUBSONIC}:tip-artist-${album.artist}"

/** Album [index] of [DemoAlbums] as its page has it: [tracks] songs, the artist name a link, a review. */
internal fun demoAlbumPageContent(
    index: Int,
    cover: String,
    tracks: Int = 6,
    review: String = "",
    notedSongs: Set<Int> = emptySet(),
): AlbumDetailUiState.Content {
    val album = DemoAlbums[index]
    val songs = List(tracks) { i ->
        AlbumSong(
            id = "${MediaId.PROVIDER_SUBSONIC}:tip-al$index-t$i",
            title = DemoTrackTitles[(index * 3 + i) % DemoTrackTitles.size],
            artist = album.artist,
            trackNumber = i + 1,
            duration = 186 + i * 23,
            isStarred = i == 1,
        )
    }
    return AlbumDetailUiState.Content(
        albumId = "${MediaId.PROVIDER_SUBSONIC}:tip-al$index",
        albumName = album.name,
        artistName = album.artist,
        artistId = demoArtistId(album),
        artistLinks = listOf(AlbumArtistLink(album.artist, demoArtistId(album))),
        coverArtId = null,
        coverArtUrl = cover,
        year = 2024,
        songCount = songs.size,
        totalDuration = songs.sumOf { it.duration ?: 0 },
        songs = songs,
        userReview = review,
        averageTrackRating = if (notedSongs.isEmpty()) null else 8.4f,
        ratedTrackCount = notedSongs.size,
        ratedSongIds = notedSongs.map { songs[it].id }.toSet(),
    )
}

/** [album]'s artist page: every demo album of theirs, newest first, the first cover standing in for a portrait. */
internal fun demoArtistPageContent(album: DemoAlbum, covers: List<String>): ArtistDetailUiState.Content {
    val theirs = DemoAlbums.withIndex().filter { it.value.artist == album.artist }
    return ArtistDetailUiState.Content(
        artistId = demoArtistId(album),
        artistName = album.artist,
        heroCoverArtUrl = null,
        albums = theirs.mapIndexed { order, (i, a) ->
            ArtistAlbum(
                id = "${MediaId.PROVIDER_SUBSONIC}:tip-al$i",
                name = a.name,
                coverArtUrl = covers[i],
                year = 2024 - order,
                songCount = 9 + order,
            )
        },
        fallbackHeroCoverArtUrl = covers[DemoAlbums.indexOf(album)],
    )
}
