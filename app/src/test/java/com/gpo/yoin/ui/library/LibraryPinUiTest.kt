package com.gpo.yoin.ui.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pins on Library's page (YOI-162): the mark, the menu's row, and the page staying put as an item leaves its place. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w412dp-h915dp")
class LibraryPinUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val names = (10 until 70).map { "Artist $it" }
    private val artists = names.map { Artist(MediaId.subsonic(it), it, albumCount = null, coverArt = null) }
    private val playlists = names.map { Playlist(MediaId.subsonic(it), it, "me", null, null, null) }
    private var pins by mutableStateOf(LibraryPins.None)
    private var layout by mutableStateOf(LibraryLayout.Grid)
    private val grid = LazyGridState()

    @Test
    fun should_wearTheMarkFirstOfAll_when_pinned() {
        show(LibraryTab.Playlists)
        assertFalse("Pinned" in descriptions("Artist 12"))

        for (shown in LibraryLayout.entries) {
            layout = shown
            pins = LibraryPins(listOf("playlist:subsonic:Artist 12"))
            rule.waitForIdle()
            assertTrue("$shown", "Pinned" in descriptions("Artist 12"))
            assertFalse("$shown", "Pinned" in descriptions("Artist 10"))
            assertEquals("playlist:subsonic:Artist 12", grid.layoutInfo.visibleItemsInfo[1].key)
        }

        pins = LibraryPins.None
        rule.waitForIdle()
        assertFalse("Pinned" in descriptions("Artist 12"))
        assertEquals("playlist:subsonic:Artist 10", grid.layoutInfo.visibleItemsInfo[1].key)
    }

    @Test
    fun should_nameTheKindBehindThePin_when_theArtistHasNoLine() {
        show(LibraryTab.Artists)
        rule.onNode(hasText("Artist") and hasClickAction()).assertDoesNotExist()
        pins = LibraryPins(listOf("artist:subsonic:Artist 11"))
        rule.waitForIdle()
        assertTrue("Artist" in cell("Artist 11").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
    }

    @Test
    fun should_centreTheNameOverItsLine_when_anArtistIsPinnedInTheGrid() {
        pins = LibraryPins(listOf("artist:subsonic:Artist 11"))
        show(LibraryTab.Artists)
        val card = cell("Artist 11").fetchSemanticsNode().boundsInRoot
        val name = rule.onNodeWithText("Artist 11", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("name ${name.width} in ${card.width}", name.width < card.width)
        assertEquals(card.center.x, name.center.x, 1f)
    }

    @Test
    fun should_stayWhereItIs_when_theFirstItemShownIsPinnedOrUnpinned() {
        layout = LibraryLayout.List
        show(LibraryTab.Artists)
        rule.runOnIdle { runBlocking { grid.scrollToItem(21) } }
        assertEquals("artist:subsonic:Artist 30", firstShown())

        pins = LibraryPins(listOf("artist:subsonic:Artist 30"))
        rule.waitForIdle()
        // It went to the top; the page didn't follow.
        assertEquals(21, grid.firstVisibleItemIndex)
        assertEquals("artist:subsonic:Artist 29", firstShown())

        rule.runOnIdle { runBlocking { grid.scrollToItem(1) } }
        assertEquals("artist:subsonic:Artist 30", firstShown())
        pins = LibraryPins.None
        rule.waitForIdle()
        assertEquals(1, grid.firstVisibleItemIndex)
        assertEquals("artist:subsonic:Artist 10", firstShown())
    }

    @Test
    fun should_sayWhatItDoesAndDoItAfterTheMenu_when_theRowIsTapped() {
        val store = LibraryPinStore.InMemory()
        val pin = libraryPinRow(store, "p", "album:1", "Pin to top", "Unpin")
        assertEquals("Pin to top", pin.row.label)
        assertTrue(pin.row.afterClose)
        pin.row.onClick()
        assertEquals(listOf("album:1"), store.pins("p").keys)

        val unpin = libraryPinRow(store, "p", "album:1", "Pin to top", "Unpin")
        assertEquals("Unpin", unpin.row.label)
        assertTrue(unpin.pinned)
        unpin.row.onClick()
        assertEquals(emptyList<String>(), store.pins("p").keys)
        assertEquals("Pin to top", libraryPinRow(store, "p", "album:1", "Pin to top", "Unpin").row.label)
    }

    /** The item the list holds its place by; one still in the top padding comes before it in visibleItemsInfo. */
    private fun firstShown(): Any? =
        grid.layoutInfo.visibleItemsInfo.first { it.index == grid.firstVisibleItemIndex }.key

    private fun cell(name: String): SemanticsNodeInteraction = rule.onNode(hasText(name) and hasClickAction())

    private fun descriptions(name: String): List<String> =
        cell(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun show(tab: LibraryTab) {
        rule.setContent {
            YoinTheme {
                LibraryCollection(
                    state = LibraryUiState.Content(
                        selectedTab = tab,
                        artists = pins.first(artists) { LibraryItem.ArtistItem(it).key },
                        albums = emptyList(),
                        songs = emptyList(),
                        playlists = pins.first(playlists) { LibraryItem.PlaylistItem(it).key },
                        favorites = null,
                        searchQuery = "",
                        searchResults = null,
                        isSearching = false,
                        pins = pins,
                    ),
                    layout = layout,
                    onLayoutChange = {},
                    gridState = grid,
                    scrollerEndOverhang = 0.dp,
                    activeSongId = null,
                    isPlaying = false,
                    notedSongIds = emptySet(),
                    onSortSelected = { _, _ -> },
                    onArtistClick = {},
                    onAlbumClick = {},
                    onPlaylistClick = {},
                    onSongsListClick = { _, _, _ -> },
                    onFavoriteSongClick = { _, _, _ -> },
                    onSongLongClick = null,
                    onReshuffleSongs = {},
                    onLoadMoreSongs = {},
                    onCreatePlaylist = null,
                    coverArtUrlBuilder = null,
                )
            }
        }
        rule.waitForIdle()
    }
}
