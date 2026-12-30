package com.gpo.yoin.ui.library

import androidx.compose.runtime.Immutable
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.component.FastScrollSection
import com.gpo.yoin.ui.component.ReleaseKindFilter

/**
 * One cell of Library's collection: the one grid every view shows, a chip
 * being a filter over it (owner 2026-12-02: 选 Playlists 就是 All 里类型等于
 * Playlist 的). An artist, an album, a playlist or a song keeps its key from
 * view to view — the same keys All has always used ([LibraryItem.key]) — so a
 * filter switch moves the cells two views share instead of swapping pages.
 * [Wide] cells take a whole line: the head row, Albums' kind tabs, Songs'
 * Random mix, Favorites' section titles, a view's loading or empty state and
 * Songs' foot.
 */
@Immutable
internal sealed interface LibraryCell {
    val key: Any
    val contentType: Any

    sealed interface Wide : LibraryCell

    /** The order and the grid / list switch ([LibraryCollectionHead]): every view's first line. */
    data object Head : Wide {
        override val key: Any = "library-sort-row"
        override val contentType: Any = key
    }

    data class Section(val section: LibraryFavoritesSection) : Wide {
        override val key: Any get() = "library-section-${section.name}"
        override val contentType: Any get() = "library-section"
    }

    /** The view's list hasn't come yet ([loading]), couldn't be read ([failure]), or came empty. */
    data class Status(
        val tab: LibraryTab,
        val loading: Boolean,
        val failure: LibraryListsFailure? = null,
    ) : Wide {
        // One key for every view's: a filter switch cross-fades the message in place.
        override val key: Any get() = "library-status-" + when {
            failure != null -> "failed"
            loading -> "loading"
            else -> "empty"
        }
        override val contentType: Any get() = "library-status"
    }

    /** Songs' foot while more can follow ([LibrarySongsMore]). */
    data class Foot(val more: LibrarySongsMore) : Wide {
        override val key: Any get() = "library-songs-foot"
        override val contentType: Any get() = "library-songs-foot"
    }

    data class ArtistCell(val artist: Artist) : LibraryCell {
        override val key: String get() = "artist:${artist.id}"
        override val contentType: Any get() = "artist"
    }

    data class AlbumCell(val album: Album) : LibraryCell {
        override val key: String get() = "album:${album.id}"
        override val contentType: Any get() = "album"
    }

    data class PlaylistCell(val playlist: Playlist) : LibraryCell {
        override val key: String get() = "playlist:${playlist.id}"
        override val contentType: Any get() = "playlist"
    }

    data class BlendCell(val blend: BlendSummary) : LibraryCell {
        override val key: String get() = LibraryPinKey.blend(blend.id)
        override val contentType: Any get() = "blend"
    }

    /**
     * A song, at [index] in the list it plays on from: Songs' rows, or
     * Favorites' songs ([favorite]).
     */
    data class SongCell(val track: Track, val index: Int, val favorite: Boolean) : LibraryCell {
        override val key: Any get() = "song:${track.id}"
        override val contentType: Any get() = "song"
    }
}

/** Favorites' groups, each under its title. */
internal enum class LibraryFavoritesSection { Artists, Albums, Songs }

/**
 * What the collection lists for the view on: its [cells] in order, how many
 * [LibraryCell.Wide] lines come before the first item ([leadingItems], what
 * the fast scroller counts past) and the fast scroller's [sections].
 */
@Immutable
internal data class LibraryCollectionModel(
    val cells: List<LibraryCell>,
    val leadingItems: Int,
    val itemCount: Int,
    val sections: List<FastScrollSection>,
)

/**
 * The cells [state]'s view lists, over the same lists the views always had:
 * All its mixed items, Playlists under By You ([shownPlaylists]), Albums
 * narrowed to [kindFilter] (one of [kindFilters], Albums' split pill), Songs
 * with its foot, Favorites in its three groups or only [favoritesSection] (one
 * of [favoritesSectionsOffered], Favorites' split pill). Every view opens on
 * its head line (the order, grid / list); the sub-views are in the chip row.
 */
internal fun libraryCollection(
    state: LibraryUiState.Content,
    kindFilters: List<ReleaseKindFilter>,
    kindFilter: ReleaseKindFilter,
    favoritesSection: LibraryFavoritesSection? = null,
): LibraryCollectionModel {
    val tab = state.selectedTab
    val cells = ArrayList<LibraryCell>()
    cells += LibraryCell.Head
    val activeKind = kindFilter.takeIf { it in kindFilters } ?: ReleaseKindFilter.All
    val activeSection = favoritesSection?.takeIf { it in favoritesSectionsOffered(state.favorites) }
    val leading = cells.size
    val items: List<LibraryCell>? = when (tab) {
        LibraryTab.All -> state.allItems?.map(LibraryItem::cell)
        LibraryTab.Playlists -> state.playlistItems?.let { shownPlaylistItems(it, state.playlistsByYou) }?.map(LibraryItem::cell)
            ?: shownPlaylists(state.playlists, state.playlistsByYou)?.map(LibraryCell::PlaylistCell)
        LibraryTab.Blends -> state.blends?.map(LibraryCell::BlendCell)
        LibraryTab.Artists -> state.artists?.map(LibraryCell::ArtistCell)
        LibraryTab.Albums -> state.albums
            ?.let { albums -> if (activeKind == ReleaseKindFilter.All) albums else albums.filter { activeKind.accepts(it.releaseType) } }
            ?.map(LibraryCell::AlbumCell)
        LibraryTab.Songs -> state.songs?.mapIndexed { index, track -> LibraryCell.SongCell(track, index, favorite = false) }
        LibraryTab.Favorites -> state.favorites?.let { starred ->
            // The one view the sort pass doesn't order: its pinned ones come first in their own group.
            val favoriteArtists = state.pins.first(starred.artists.map(LibraryCell::ArtistCell)) { it.key }
            val favoriteAlbums = state.pins.first(starred.albums.map(LibraryCell::AlbumCell)) { it.key }
            buildList {
                if (activeSection != null) {
                    // One group picked: its items alone, no heading over them.
                    when (activeSection) {
                        LibraryFavoritesSection.Artists -> addAll(favoriteArtists)
                        LibraryFavoritesSection.Albums -> addAll(favoriteAlbums)
                        LibraryFavoritesSection.Songs -> starred.tracks.forEachIndexed { index, track ->
                            add(LibraryCell.SongCell(track, index, favorite = true))
                        }
                    }
                    return@buildList
                }
                if (starred.artists.isNotEmpty()) {
                    add(LibraryCell.Section(LibraryFavoritesSection.Artists))
                    addAll(favoriteArtists)
                }
                if (starred.albums.isNotEmpty()) {
                    add(LibraryCell.Section(LibraryFavoritesSection.Albums))
                    addAll(favoriteAlbums)
                }
                if (starred.tracks.isNotEmpty()) {
                    add(LibraryCell.Section(LibraryFavoritesSection.Songs))
                    starred.tracks.forEachIndexed { index, track -> add(LibraryCell.SongCell(track, index, favorite = true)) }
                }
            }
        }
    }
    when {
        items == null && tab == LibraryTab.All && state.listsFailure != null ->
            cells += LibraryCell.Status(tab, loading = false, failure = state.listsFailure)
        items == null -> cells += LibraryCell.Status(tab, loading = true)
        items.isEmpty() -> cells += LibraryCell.Status(tab, loading = false)
        else -> cells += items
    }
    if (tab == LibraryTab.Songs && items != null && state.songsMore != LibrarySongsMore.None) {
        cells += LibraryCell.Foot(state.songsMore)
    }
    val sections = when {
        tab == LibraryTab.Albums && activeKind != ReleaseKindFilter.All -> emptyList()
        else -> state.scrollSections[tab].orEmpty()
    }
    return LibraryCollectionModel(
        cells = cells,
        leadingItems = leading,
        itemCount = items?.size ?: 0,
        sections = sections,
    )
}

private fun LibraryItem.cell(): LibraryCell = when (this) {
    is LibraryItem.ArtistItem -> LibraryCell.ArtistCell(artist)
    is LibraryItem.AlbumItem -> LibraryCell.AlbumCell(album)
    is LibraryItem.PlaylistItem -> LibraryCell.PlaylistCell(playlist)
    is LibraryItem.BlendItem -> LibraryCell.BlendCell(blend)
}

/** Favorites' groups its split pill offers: those it holds, while it holds two or more (else none). */
internal fun favoritesSectionsOffered(starred: Starred?): List<LibraryFavoritesSection> {
    if (starred == null) return emptyList()
    val held = buildList {
        if (starred.artists.isNotEmpty()) add(LibraryFavoritesSection.Artists)
        if (starred.albums.isNotEmpty()) add(LibraryFavoritesSection.Albums)
        if (starred.tracks.isNotEmpty()) add(LibraryFavoritesSection.Songs)
    }
    return if (held.size >= 2) held else emptyList()
}
