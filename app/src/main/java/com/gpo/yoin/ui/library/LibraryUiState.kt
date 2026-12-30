package com.gpo.yoin.ui.library

import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.SearchPageBest
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.FastScrollSection

/**
 * Library's page. It is always there — header, search, chips, the Inbox — whatever its lists are doing (YOI-234):
 * they load, and fail ([Content.listsFailure]), under it.
 */
sealed interface LibraryUiState {
    data class Content(
        /** The chip that is on, or [LibraryTab.All] when none is. */
        val selectedTab: LibraryTab,
        /**
         * Per-tab payloads. `null` = not loaded yet (the tab shows a loading
         * indicator); empty = loaded and genuinely empty (the tab shows its
         * empty state). Same semantics as the long-standing
         * `favorites: Starred?` — without the distinction a freshly selected
         * tab flashed a factually-wrong "No X found" while its fetch ran.
         */
        val artists: List<Artist>?,
        val albums: List<Album>?,
        val songs: List<Track>?,
        val playlists: List<Playlist>?,
        val favorites: Starred?,
        val searchQuery: String,
        val searchResults: SearchResults?,
        val isSearching: Boolean,
        /**
         * Human-readable failure for the most recent search attempt; `null`
         * while idle, in flight, or after a success. Distinguishes "the
         * search failed" from "the search genuinely matched nothing".
         */
        val searchError: UiText? = null,
        /** Non-null after a music link in [searchQuery] is replaced with readable keywords. */
        val searchLinkRewrite: SearchLinkRewrite? = null,
        val searchScope: LibrarySearchScope = LibrarySearchScope.CurrentLibrary,
        val canSearchSpotifyCatalog: Boolean = false,
        val canSearchAppleMusicCatalog: Boolean = false,
        val searchFocusRequestId: Long = 0L,
        val searchHideKeyboardRequestId: Long = 0L,
        val searchPinnedBest: SearchPageBest? = null,
        val searchPinnedRelevantKeys: Set<String> = emptySet(),
        /** HTTP(S) URL of an unresolved shared/clipboard music link that opened Search empty. */
        val searchUnresolvedUrl: String? = null,
        /**
         * The result type the search surface lists. Back to All whenever the
         * search is cleared or reopened, and normalised against
         * [availableSearchFilters] on every scope or capability change.
         */
        val searchFilter: LibrarySearchFilter = LibrarySearchFilter.All,
        /**
         * A type's next page of results being read, or failed ([searchMoreFor]); a type not here
         * has more exactly when [searchResults] says so ([SearchResults.more]).
         */
        val searchPaging: Map<SearchResultType, LibrarySongsMore> = emptyMap(),
        /**
         * What the query met in the listener's own notes and memories, every account's (#178): local, so
         * it lands before the service answers. Empty for a blank query.
         */
        val searchMemories: MemorySearchMatches = MemorySearchMatches.Empty,
        /** The query [searchMemories] answer; [searchQuery] runs ahead of it while typing. */
        val searchMemoriesQuery: String = searchQuery,
        /** The query [searchResults] answer: they stay on show until [searchQuery]'s own answer. */
        val searchResultsQuery: String = searchQuery,
        /**
         * [searchResultsQuery]'s notes and memories, once [searchMemories] are the next query's: they stay beside
         * its rows. Null: [searchMemories] are still those.
         */
        val searchResultsMemories: MemorySearchMatches? = null,
        /** The memories kept on [searchResults]' albums in the account in use, by album id. */
        val searchMemoryAttachments: Map<MediaId, MemoryAttachment> = emptyMap(),
        /** The account in use when the search ran: whose notes join their songs' tiles. */
        val searchProfileId: String? = null,
        /**
         * Another account picked on the search surface's avatar (YOI-146): searched through a borrowed source, the
         * app still on the account in use until search is left ([LibrarySearchAccount]). Null: the account in use.
         */
        val searchAccount: LibrarySearchAccount? = null,
        /** Type chips for the active provider and [searchScope] ([searchFiltersFor]). */
        val availableSearchFilters: List<LibrarySearchFilter> = LibrarySearchFilter.entries,
        /**
         * The chips the active source supports ([LibraryTab.All] is never
         * one: it is no chip at all). When the provider lacks
         * [com.gpo.yoin.data.source.Capability.PLAYLISTS_READ] the Playlists
         * chip is dropped from the row entirely rather than showing an empty
         * state. A `selectedTab` that gets filtered out is normalised to
         * [LibraryTab.All] by the ViewModel.
         */
        val availableTabs: List<LibraryTab> = LibraryTab.Chips,
        /**
         * The All view: artists, albums, playlists and Blends mixed, in its sort's
         * order — never songs. Whatever has loaded so far: `null` while none
         * of its lists has, empty only once each has loaded or failed.
         */
        val allItems: List<LibraryItem>? = null,
        /** The Playlists view: [playlists] with the Blends among them, in its sort's order. Null: [playlists] alone. */
        val playlistItems: List<LibraryItem>? = playlists?.map(LibraryItem::PlaylistItem),
        /** The listener's Blends in their own view's order; null while Labs' Blend is off, or before they're read. */
        val blends: List<BlendSummary>? = null,
        /** Each view's current order ([LibrarySortStore], per profile). */
        val sorts: Map<LibraryTab, LibrarySort> = emptyMap(),
        /**
         * The orders each view can offer here ([librarySortOptions]); a view
         * with fewer than two has no sort row.
         */
        val sortOptions: Map<LibraryTab, List<LibrarySort>> = emptyMap(),
        /**
         * The fast scroller's sections over All, Artists and Albums as their
         * sorts listed them ([LibraryScrollIndexer]); a view without any
         * shows the handle alone. Read with its list: both come from one
         * sort pass.
         */
        val scrollSections: Map<LibraryTab, List<FastScrollSection>> = emptyMap(),
        /**
         * What is pinned (YOI-162): the lists above already have it first, and its cells wear the mark
         * ([LibraryPinnedLine]). Read with its lists, as [scrollSections].
         */
        val pins: LibraryPins = LibraryPins.None,
        /**
         * Playlists' By You sub-chip. [playlists] stays the whole list; the
         * view lists [shownPlaylists].
         */
        val playlistsByYou: PlaylistsByYou = PlaylistsByYou(),
        /**
         * Gates the "+" FAB in the Playlists tab. Follows
         * [com.gpo.yoin.data.source.Capability.PLAYLISTS_WRITE].
         */
        val canCreatePlaylists: Boolean = true,
        /**
         * Songs is a random sample with a Random mix header and a reshuffle.
         * No shipped service lists Songs that way any more (Subsonic lists its
         * newest albums' songs), so it is off unless the view model says so.
         */
        val canReshuffleSongs: Boolean = false,
        /** What follows [songs]' last row: more of them, or nothing. */
        val songsMore: LibrarySongsMore = LibrarySongsMore.None,
        val canAddToLibrary: Boolean = false,
        /** Visible inside full-screen search, above the shell's snackbar layer. */
        val libraryActionFeedback: Map<MediaId, LibraryActionFeedback> = emptyMap(),
        /**
         * A pull on the view is being answered ([LibraryViewModel.pullRefresh]):
         * the pull indicator stays down. The lists stay on screen meanwhile.
         */
        val isRefreshing: Boolean = false,
        /** The account this library is; another one's starts at the top, its own sub-views unpicked. */
        val accountId: String? = null,
        /**
         * The account in use has its source and its lists can be read. Until then the page offers only what needs no
         * account, and what is typed or picked on it waits.
         */
        val accountReady: Boolean = true,
        /** Moves on each time the lists are read from nothing: the view on screen asks for its own again. */
        val listsLoad: Long = 0L,
        /** None of the account's lists could be read: said in All, in their place. */
        val listsFailure: LibraryListsFailure? = null,
    ) : LibraryUiState
}

/** Why Library has nothing to list, and what Copy diagnostics copies. */
data class LibraryListsFailure(val message: UiText, val diagnostics: String? = null)

/** Library's page before anything of [accountId]'s is known but that it is in use. */
internal fun libraryBeforeLists(accountId: String?, listsLoad: Long = 0L) = LibraryUiState.Content(
    selectedTab = LibraryTab.All,
    artists = null,
    albums = null,
    songs = null,
    playlists = null,
    favorites = null,
    searchQuery = "",
    searchResults = null,
    isSearching = false,
    availableTabs = emptyList(),
    canCreatePlaylists = false,
    accountId = accountId,
    accountReady = false,
    listsLoad = listsLoad,
)

/** This page with what [last] listed, in the view it was left in where that is one of the lists. */
internal fun LibraryUiState.Content.withListsOf(last: LibraryUiState.Content): LibraryUiState.Content = copy(
    selectedTab = when (last.selectedTab) {
        LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Playlists, LibraryTab.Blends -> last.selectedTab
        LibraryTab.All, LibraryTab.Songs, LibraryTab.Favorites -> LibraryTab.All
    },
    artists = last.artists,
    albums = last.albums,
    playlists = last.playlists,
    playlistItems = last.playlistItems,
    blends = last.blends,
    allItems = last.allItems,
    scrollSections = last.scrollSections,
    pins = last.pins,
    playlistsByYou = last.playlistsByYou.copy(selected = false),
    availableTabs = last.availableTabs,
    sorts = last.sorts,
    sortOptions = last.sortOptions,
)

/** Whether Library lists [target] now: what it shows can be pinned, whatever its service would say. */
internal fun LibraryUiState.Content.lists(target: LibraryEntityMenuTarget): Boolean = when (target) {
    is LibraryEntityMenuTarget.AlbumTarget -> albums.orEmpty().any { it.id == target.album.id }
    is LibraryEntityMenuTarget.ArtistTarget -> artists.orEmpty().any { it.id == target.artist.id }
    is LibraryEntityMenuTarget.PlaylistTarget -> playlists.orEmpty().any { it.id == target.playlist.id }
    is LibraryEntityMenuTarget.BlendTarget -> blends.orEmpty().any { it.id == target.blend.id }
}

/**
 * Library's views, in chip order (Spotify's Your Library). [All] is the
 * resting view, with no chip on.
 */
enum class LibraryTab {
    All,
    Playlists,
    Artists,
    Albums,
    Songs,
    Favorites,

    /** The listener's Blends (Labs): its chip stands apart from [Chips], on every service ([LibraryBlendChip]). */
    Blends;

    companion object {
        /** Every view whose chip follows the service. */
        val Chips: List<LibraryTab> = entries - All - Blends
    }
}

/**
 * Songs read a page at a time
 * ([com.gpo.yoin.data.source.ServiceFeatures.songsFromNewestAlbums]):
 * whether more follow the rows on hand, as the list's foot shows it.
 */
enum class LibrarySongsMore {
    /** The list is whole: nothing at its foot. */
    None,

    /** More to read once the list nears its end: a loading indicator at the foot. */
    Available,

    /** The next page is being read: a loading indicator. */
    Loading,

    /** The last read failed: a retry button reads it again. */
    Failed
}

enum class LibrarySearchScope { CurrentLibrary, SpotifyGlobal, AppleMusicGlobal }

/**
 * An account other than the one in use that search looks in (YOI-146, owner: switching from search waits until the
 * search is over, so what plays isn't stopped): its id, its service and what that service can do.
 */
data class LibrarySearchAccount(
    val id: String,
    val providerId: String,
    val capabilities: Set<Capability>,
)

/** One-shot navigation when a pasted music link resolves directly to a detail page. */
sealed interface LibrarySearchNavigation {
    data class OpenAlbum(val id: MediaId, val focusTrackId: MediaId? = null) : LibrarySearchNavigation
    data class OpenArtist(val id: MediaId) : LibrarySearchNavigation
    data class OpenPlaylist(val id: MediaId) : LibrarySearchNavigation
}

/** Captures a music URL in Library Search morphing into its resolved keyword query. */
data class SearchLinkRewrite(
    val id: Long,
    val fromQuery: String,
    val toQuery: String,
)

data class LibraryActionFeedback(val message: String, val isError: Boolean = false)

internal fun visibleLibraryTabs(capabilities: Set<Capability>, providerId: String?): List<LibraryTab> {
    val features = ServiceFeatureCatalog.forProvider(providerId)
    val listsSongs = Capability.LIBRARY_SONGS in capabilities || features.songsFromNewestAlbums ||
        Capability.RANDOM_SONGS in capabilities
    return LibraryTab.Chips.filter { tab ->
        when (tab) {
            LibraryTab.Playlists -> Capability.PLAYLISTS_READ in capabilities
            LibraryTab.Favorites -> Capability.FAVORITES in capabilities && !features.favoritesAreLibrary
            LibraryTab.Songs -> listsSongs
            else -> true
        }
    }
}

internal fun canReshuffleLibrarySongs(capabilities: Set<Capability>, providerId: String?): Boolean =
    Capability.RANDOM_SONGS in capabilities && Capability.LIBRARY_SONGS !in capabilities &&
        !ServiceFeatureCatalog.forProvider(providerId).songsFromNewestAlbums

internal fun LibraryTab.loadFailureRes(): Int = when (this) {
    LibraryTab.All -> R.string.library_error_load_library
    LibraryTab.Artists -> R.string.library_error_load_tab_artists
    LibraryTab.Albums -> R.string.library_error_load_tab_albums
    LibraryTab.Songs -> R.string.library_error_load_tab_songs
    LibraryTab.Playlists -> R.string.library_error_load_tab_playlists
    LibraryTab.Favorites -> R.string.library_error_load_tab_favorites
    // Read from this device: nothing to fail.
    LibraryTab.Blends -> R.string.library_error_load_library
}

internal fun LibraryTab.loadFailure(): UiText = UiText.Res(loadFailureRes())
