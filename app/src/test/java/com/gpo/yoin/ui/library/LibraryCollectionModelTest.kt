package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.component.FastScrollSection
import com.gpo.yoin.ui.component.ReleaseKindFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Library's collection: each chip a filter over one set of cells, keyed alike across views. */
class LibraryCollectionModelTest {

    private val artist = Artist(MediaId.spotify("a"), "Artist", albumCount = 2, coverArt = null)
    private val album = album("b", ReleaseType.Album)
    private val single = album("c", ReleaseType.Single)
    private val mine = Playlist(MediaId.spotify("p1"), "Mine", "me", null, null, null, ownedByMe = true)
    private val theirs = Playlist(MediaId.spotify("p2"), "Theirs", "them", null, null, null, ownedByMe = false)
    private val song = Track(
        id = MediaId.spotify("s"), title = "Song", artist = "Artist", artistId = null, album = "Album",
        albumId = null, coverArt = null, durationSec = 200, trackNumber = null, year = null, genre = null, userRating = null,
    )

    private fun state(tab: LibraryTab, songsMore: LibrarySongsMore = LibrarySongsMore.None) = LibraryUiState.Content(
        selectedTab = tab,
        artists = listOf(artist),
        albums = listOf(album, single),
        songs = listOf(song),
        playlists = listOf(mine, theirs),
        favorites = Starred(artists = listOf(artist), albums = emptyList(), tracks = listOf(song)),
        searchQuery = "",
        searchResults = null,
        isSearching = false,
        allItems = listOf(LibraryItem.ArtistItem(artist), LibraryItem.AlbumItem(album), LibraryItem.PlaylistItem(mine)),
        songsMore = songsMore,
        scrollSections = mapOf(LibraryTab.Albums to listOf(FastScrollSection("A", 0))),
        playlistsByYou = PlaylistsByYou(available = true, selected = true),
    )

    private fun keys(tab: LibraryTab, kind: ReleaseKindFilter = ReleaseKindFilter.All): List<Any> {
        val state = state(tab)
        val filters = ReleaseKindFilter.offeredFor(state.albums.orEmpty().map { it.releaseType })
        return libraryCollection(state, filters, kind).cells.map { it.key }
    }

    @Test
    fun should_keyEachThingAlike_when_itShowsInTwoViews() {
        val all = keys(LibraryTab.All)
        assertTrue("artist:${artist.id}" in all && "artist:${artist.id}" in keys(LibraryTab.Artists))
        assertTrue("album:${album.id}" in all && "album:${album.id}" in keys(LibraryTab.Albums))
        assertTrue("playlist:${mine.id}" in all && "playlist:${mine.id}" in keys(LibraryTab.Playlists))
        assertTrue("song:${song.id}" in keys(LibraryTab.Songs) && "song:${song.id}" in keys(LibraryTab.Favorites))
    }

    @Test
    fun should_openEveryViewWithTheSameHead_when_switching() {
        LibraryTab.entries.forEach { tab -> assertEquals(LibraryCell.Head.key, keys(tab).first()) }
    }

    @Test
    fun should_listOnlyTheirOwn_when_playlistsAreNarrowedToByYou() {
        assertEquals(listOf(LibraryCell.Head.key, "playlist:${mine.id}"), keys(LibraryTab.Playlists))
    }

    @Test
    fun should_narrowToTheKindPicked_when_albumsMixKinds() {
        val state = state(LibraryTab.Albums)
        val filters = ReleaseKindFilter.offeredFor(state.albums.orEmpty().map { it.releaseType })
        val whole = libraryCollection(state, filters, ReleaseKindFilter.All)
        // The kinds are the chip row's split pill (YOI-92): the grid opens on its head alone.
        assertEquals(LibraryCell.Head, whole.cells.first())
        assertEquals(1, whole.leadingItems)
        assertEquals(1, whole.sections.size)

        val singles = filters.first { it != ReleaseKindFilter.All && it.accepts(ReleaseType.Single) }
        val narrowed = libraryCollection(state, filters, singles)
        assertEquals(listOf("album:${single.id}"), narrowed.cells.drop(1).map { it.key })
        // A narrowed shelf has no letter sections of its own.
        assertTrue(narrowed.sections.isEmpty())
    }

    @Test
    fun should_showLoadingThenEmpty_when_theViewsListIsMissingOrEmpty() {
        val loading = libraryCollection(state(LibraryTab.Artists).copy(artists = null), emptyList(), ReleaseKindFilter.All)
        assertEquals(LibraryCell.Status(LibraryTab.Artists, loading = true), loading.cells.last())
        val empty = libraryCollection(state(LibraryTab.Artists).copy(artists = emptyList()), emptyList(), ReleaseKindFilter.All)
        assertEquals(LibraryCell.Status(LibraryTab.Artists, loading = false), empty.cells.last())
    }

    @Test
    fun should_groupFavoritesUnderTitles_when_favoritesIsOn() {
        val cells = libraryCollection(state(LibraryTab.Favorites), emptyList(), ReleaseKindFilter.All).cells
        assertEquals(
            listOf(
                LibraryCell.Head,
                LibraryCell.Section(LibraryFavoritesSection.Artists),
                LibraryCell.ArtistCell(artist),
                LibraryCell.Section(LibraryFavoritesSection.Songs),
                LibraryCell.SongCell(song, 0, favorite = true),
            ),
            cells,
        )
    }

    @Test
    fun should_putThePinnedFirstInTheirGroup_when_favoritesIsOn() {
        val other = album("d", ReleaseType.Album)
        val state = state(LibraryTab.Favorites).copy(
            favorites = Starred(artists = listOf(artist), albums = listOf(album, single, other), tracks = listOf(song)),
            pins = LibraryPins(listOf("album:${other.id}")),
        )
        val pinnedFirst = listOf(other, album, single).map(LibraryCell::AlbumCell)
        val cells = libraryCollection(state, emptyList(), ReleaseKindFilter.All).cells
        assertEquals(pinnedFirst, cells.filterIsInstance<LibraryCell.AlbumCell>())
        assertEquals(LibraryCell.Section(LibraryFavoritesSection.Albums), cells[cells.indexOf(pinnedFirst.first()) - 1])
        val albumsAlone = libraryCollection(state, emptyList(), ReleaseKindFilter.All, LibraryFavoritesSection.Albums).cells
        assertEquals(pinnedFirst, albumsAlone.drop(1))
    }

    @Test
    fun should_listOnlyTheGroupPicked_when_favoritesIsNarrowed() {
        val state = state(LibraryTab.Favorites)
        assertEquals(listOf(LibraryFavoritesSection.Artists, LibraryFavoritesSection.Songs), favoritesSectionsOffered(state.favorites))
        val cells = libraryCollection(state, emptyList(), ReleaseKindFilter.All, LibraryFavoritesSection.Songs).cells
        assertEquals(listOf(LibraryCell.Head, LibraryCell.SongCell(song, 0, favorite = true)), cells)
        // A group the favorites no longer hold reads as all of them.
        val gone = libraryCollection(state, emptyList(), ReleaseKindFilter.All, LibraryFavoritesSection.Albums).cells
        assertEquals(libraryCollection(state, emptyList(), ReleaseKindFilter.All).cells, gone)
    }

    @Test
    fun should_offerNoGroups_when_favoritesHoldOneKind() {
        assertTrue(favoritesSectionsOffered(Starred(tracks = listOf(song))).isEmpty())
        assertTrue(favoritesSectionsOffered(null).isEmpty())
    }

    @Test
    fun should_offerTheInboxsKindsInOrder_when_itHoldsTwoOrMore() {
        assertEquals(
            listOf(com.gpo.yoin.data.inbox.InboxKind.Song, com.gpo.yoin.data.inbox.InboxKind.Playlist),
            inboxKindsOffered(setOf(com.gpo.yoin.data.inbox.InboxKind.Playlist, com.gpo.yoin.data.inbox.InboxKind.Song)),
        )
        assertTrue(inboxKindsOffered(setOf(com.gpo.yoin.data.inbox.InboxKind.Album)).isEmpty())
    }

    @Test
    fun should_endSongsWithItsFoot_when_morePagesFollow() {
        val cells = libraryCollection(state(LibraryTab.Songs, LibrarySongsMore.Available), emptyList(), ReleaseKindFilter.All).cells
        assertEquals(LibraryCell.Foot(LibrarySongsMore.Available), cells.last())
    }

    private fun album(id: String, type: ReleaseType) = Album(
        id = MediaId.spotify(id), name = "Album $id", artist = "Artist", artistId = null, coverArt = null, songCount = null,
        durationSec = null, year = null, genre = null, releaseType = type,
    )
}
