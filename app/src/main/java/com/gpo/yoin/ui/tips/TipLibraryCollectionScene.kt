package com.gpo.yoin.ui.tips

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.release.ReleaseType
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryItem
import com.gpo.yoin.ui.library.LibraryLayout
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.library.LocalLibraryKindFilter
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.settings.ProfileCard
import kotlinx.coroutines.delay

/**
 * Library, redone (#436): one collection, the chips filtering it. The real LibraryContent over the demo
 * library (playlists, artists as round photos, albums of every release kind, songs), acted out in five steps:
 *
 * 1. All at rest: every kind in one grid of shaped covers.
 * 2. Albums: a chip is a filter, the ✕ unfolds in front of the row, the cells glide.
 * 3. Albums' release kinds, inside its chip: Singles & EPs.
 * 4. The grid / list switch at the end of the sort row: each cover morphs into its row.
 * 5. ✕ back to All, still a list (one layout for the whole Library); the switch brings the grid back.
 */
@Composable
internal fun LibraryCollectionDemo(playing: Boolean) {
    val gridState = rememberLazyGridState()
    val chipRow = rememberScrollState()
    var step by remember { mutableIntStateOf(0) }
    var tab by remember { mutableStateOf(LibraryTab.All) }
    var layout by remember { mutableStateOf(LibraryLayout.Grid) }
    val kindFilter = remember { mutableStateOf(ReleaseKindFilter.All) }
    val library = rememberDemoCollection()
    val state = remember(library, tab) { library.copy(selectedTab = tab) }
    DemoSteps(step = step, lines = LibraryCollectionSteps) {
        DemoPhone(playing = playing, script = {
            step = 0
            tab = LibraryTab.All
            layout = LibraryLayout.Grid
            kindFilter.value = ReleaseKindFilter.All
            gridState.scrollToItem(0)
            chipRow.animateScrollTo(0, tween(300))
            delay(1_500)
            // 2. A chip is a filter over the one collection.
            step = 1
            moveTo("libraryChip-Albums", fx = 0.4f)
            delay(250)
            tap { tab = LibraryTab.Albums }
            delay(1_500)
            // 3. Albums' release kinds.
            step = 2
            moveTo("libraryTabPart-Albums-2", fx = 0.35f)
            delay(250)
            tap { kindFilter.value = ReleaseKindFilter.SinglesAndEps }
            delay(1_700)
            // 4. Grid ↔ list, at the sort row's end.
            step = 3
            moveTo("libraryLayoutToggle")
            delay(250)
            tap { layout = LibraryLayout.List }
            delay(2_000)
            // 5. Back to everything, the list kept; then the grid again.
            step = 4
            moveTo("libraryClearChip")
            delay(250)
            tap { tab = LibraryTab.All }
            delay(1_600)
            moveTo("libraryLayoutToggle")
            delay(250)
            tap { layout = LibraryLayout.Grid }
            lift()
            delay(1_800)
        }) {
            CompositionLocalProvider(LocalLibraryKindFilter provides kindFilter, LocalDemoChipRow provides chipRow) {
                LibraryContent(
                    uiState = state,
                    onTabSelected = { tab = it },
                    onSearchQueryChanged = {},
                    onClearSearch = {},
                    onNavigateToSettings = {},
                    onArtistClick = {},
                    onAlbumClick = {},
                    onPlaylistClick = {},
                    onSongClick = {},
                    onRetry = {},
                    coverArtUrlBuilder = null,
                    headerAction = { HomeAccountButton(card = DemoLibraryAccount, onClick = {}, modifier = it) },
                    inbox = DemoInboxSlot,
                    allGridState = gridState,
                    libraryLayout = layout,
                    onLibraryLayoutChange = { layout = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            YoinButtonGroup(
                selectedSection = YoinSection.LIBRARY,
                currentTrackId = null,
                currentTrackTitle = null,
                currentTrackArtist = null,
                currentTrackCoverArtUrl = null,
                isPlaybackReady = false,
                connectionErrorMessage = null,
                onHomeClick = {},
                onNowPlayingClick = {},
                onLibraryClick = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** The chip row's scroll on a demo phone, for a script that puts it back. Null, always so in the app: the row's own. */
internal val LocalDemoChipRow = staticCompositionLocalOf<ScrollState?> { null }

/** The account the demo library is in: the header's avatar, and the owner of its playlists. */
internal val DemoLibraryAccount: ProfileCard = DemoAccounts.first { it.provider == ProviderKind.SPOTIFY }

/** Library's first chip, at rest (the Inbox has a tip of its own). */
internal val DemoInboxSlot = LibraryInboxSlot(
    chip = LibraryInboxChip(selected = false, full = false, onSelectedChange = {}, onFullClick = {}),
    content = {},
)

/** The five steps' captions. */
internal val LibraryCollectionSteps = listOf(
    R.string.tip_library_collection_step_1,
    R.string.tip_library_collection_step_2,
    R.string.tip_library_collection_step_3,
    R.string.tip_library_collection_step_4,
    R.string.tip_library_collection_step_5,
)

/**
 * The demo library as Library's collection lists it: three playlists, the artists (their first album's cover
 * standing in for a portrait), the albums with their release kinds, a page of songs, and All mixing the first
 * three in Recents order. [account]'s: its own playlists, and its service's chips (no Favorites on Spotify, whose
 * favourites are its library).
 */
@Composable
internal fun rememberDemoCollection(account: ProfileCard = DemoLibraryAccount): LibraryUiState.Content {
    val covers = demoCoverUrls()
    val baseAlbums = demoLibraryAlbums()
    return remember(covers, baseAlbums, account) {
        val albums = baseAlbums.mapIndexed { i, album ->
            album.copy(
                name = DemoOtherAlbumNames.getOrNull(i - DemoAlbums.size) ?: album.name,
                releaseType = DemoReleaseKinds[i % DemoReleaseKinds.size],
            )
        }
        val artists = DemoLibraryArtists.map { artist ->
            val first = DemoAlbums.indexOfFirst { it.artist == artist.name }
            artist.copy(coverArt = CoverRef.Url(covers[first]))
        }
        val playlists = DemoPlaylists.mapIndexed { i, (name, cover) ->
            Playlist(
                id = MediaId.subsonic("tip-playlist-$i"),
                name = name,
                owner = account.displayName,
                coverArt = CoverRef.Url(covers[cover]),
                songCount = 18 + i * 7,
                durationSec = 3_600 + i * 900,
                ownedByMe = true,
            )
        }
        val songs: List<Track> = List(8) { i -> demoTrack(i, DemoAlbums[i % DemoAlbums.size], covers[i % DemoAlbums.size]) }
        LibraryUiState.Content(
            selectedTab = LibraryTab.All,
            artists = artists,
            albums = albums,
            songs = songs,
            playlists = playlists,
            favorites = null,
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            availableTabs = LibraryTab.Chips.filter { it != LibraryTab.Favorites || account.provider == ProviderKind.SUBSONIC },
            allItems = demoAllItems(playlists, artists, albums),
            sorts = DemoSortedViews.associateWith { LibrarySort.Recents },
            sortOptions = DemoSortedViews.associateWith { listOf(LibrarySort.Recents, LibrarySort.Alphabetical) },
        )
    }
}

/** All in Recents order: a playlist, then albums and artists between the next ones. */
private fun demoAllItems(playlists: List<Playlist>, artists: List<Artist>, albums: List<Album>): List<LibraryItem> = buildList {
    val queue = ArrayDeque<LibraryItem>()
    albums.take(8).forEachIndexed { i, album ->
        queue += LibraryItem.AlbumItem(album)
        if (i % 2 == 1) artists.getOrNull(i / 2)?.let { queue += LibraryItem.ArtistItem(it) }
    }
    playlists.forEachIndexed { i, playlist ->
        add(LibraryItem.PlaylistItem(playlist))
        repeat(if (i == playlists.lastIndex) queue.size else 3) { queue.removeFirstOrNull()?.let(::add) }
    }
}

private val DemoReleaseKinds = listOf(
    ReleaseType.Album,
    ReleaseType.EP,
    ReleaseType.Single,
    ReleaseType.Compilation,
    ReleaseType.Album,
    ReleaseType.EP,
)

/** The names of the albums past [DemoAlbums] (demoLibraryAlbums lists those again, last first), so none is there twice. */
private val DemoOtherAlbumNames = listOf(
    "Open Windows", // i18n-allow: demo album name
    "Late Sun", // i18n-allow: demo album name
    "Moth Season", // i18n-allow: demo album name
    "Shorelines", // i18n-allow: demo album name
    "Small Fires", // i18n-allow: demo album name
    "Last Boat Home", // i18n-allow: demo album name
)

/** The demo's playlists: a name and the [DemoAlbums] cover it shows. */
private val DemoPlaylists = listOf(
    "Late Night Drive" to 3, // i18n-allow: demo playlist name
    "Sunday Slow" to 4, // i18n-allow: demo playlist name
    "Rain on the Window" to 5, // i18n-allow: demo playlist name
)

private val DemoSortedViews = listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums)

