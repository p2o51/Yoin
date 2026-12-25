package com.gpo.yoin.ui.library

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The grid ↔ list morph leaves a title that is seen alone, and a filter's leaving cells are gone before they are read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-mdpi")
class LibraryMorphFrameWorkTest {

    @get:Rule
    val rule = createComposeRule()

    private val longTitle = "A title much longer than the cell it stands in, in the grid and in the list"

    @Test
    fun should_layTheTitleOutOnceMore_when_theCellGoesFromCardToRow() {
        var progress by mutableFloatStateOf(0f)
        var list by mutableStateOf(false)
        var layouts = 0
        var width = 0
        val metrics = LibraryMorphMetrics().apply { listRowPx = ROW }
        rule.setContent {
            Box(Modifier.width(if (list) ROW.dp else GRID.dp)) {
                LibraryMorphCell(
                    progress = { progress },
                    list = list,
                    metrics = metrics,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                    artwork = { Box(Modifier) },
                    title = {
                        Text(
                            text = longTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = {
                                layouts++
                                width = it.size.width
                            },
                        )
                    },
                )
            }
        }
        rule.waitForIdle()
        assertEquals(GRID, width)
        layouts = 0

        // The tap itself may hand the title over once; the frames after it may not.
        rule.runOnIdle { list = true }
        rule.waitForIdle()
        layouts = 0
        for (p in listOf(0.1f, 0.2f, 0.29f)) {
            rule.runOnIdle { progress = p }
            rule.waitForIdle()
            assertEquals("grid's width at $p", GRID, width)
        }
        assertEquals("still the grid's text", 0, layouts)
        for (p in listOf(0.45f, 0.55f, 0.71f, 0.9f, 1.05f, 1f)) {
            rule.runOnIdle { progress = p }
            rule.waitForIdle()
            if (p > TitleSwap) assertEquals("list's width at $p", ROW - 56 - 12, width)
        }
        assertEquals(1, layouts)
    }

    @Test
    fun should_keepTheScrollingTitleUntilItIsHidden_when_theLayoutIsSwitched() {
        show(LibraryTab.Artists, artists = listOf(artist(longTitle)))
        assertTrue(scrolls())

        layout = LibraryLayout.List
        val toList = morphFrames()
        assertTrue("on the first frame", toList.first().second)
        assertTrue("$toList", toList.none { (p, scrolls) -> scrolls != p < TitleSwap })
        assertEquals(1f, toList.last().first, 0.01f)
        assertTrue(!scrolls())

        layout = LibraryLayout.Grid
        val toGrid = morphFrames()
        assertTrue("on the first frame", !toGrid.first().second)
        assertTrue("$toGrid", toGrid.none { (p, scrolls) -> scrolls != p < TitleSwap })
        assertTrue(scrolls())
    }

    @Test
    fun should_haveLeavingCellsGoneAlmostAtOnce_when_theFilterChanges() {
        layout = LibraryLayout.List
        show(LibraryTab.All, artists = List(8) { artist("Artist $it") }, albums = List(3) { album("Album $it") })
        val before = lowerHalf()
        tab = LibraryTab.Albums
        val frames = List(40) {
            frame()
            if (it == 6) lowerHalf() else null
        }
        val after = lowerHalf()
        fun off(shot: IntArray): Float = shot.indices.sumOf { abs((shot[it] and 0xFF) - (after[it] and 0xFF)) }.toFloat()
        val left = off(frames[6]!!) / off(before)
        assertTrue("the artists showed under the albums", off(before) > 0f)
        assertTrue("$left of them left after seven frames", left < 0.1f)
    }

    /** Each frame's place in the morph (the title's way to the row's text line) and whether the title scrolls. */
    private fun morphFrames(): List<Pair<Float, Boolean>> = List(70) {
        frame()
        val cell = rule.onNode(hasText(longTitle) and hasClickAction()).getUnclippedBoundsInRoot()
        val title = rule.onNodeWithText(longTitle, useUnmergedTree = true).getUnclippedBoundsInRoot()
        (title.left - cell.left) / (LibraryListThumb + 12.dp) to scrolls()
    }

    private fun scrolls(): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(longTitle, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first().layoutInput.overflow == TextOverflow.Clip
    }

    private fun lowerHalf(): IntArray {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        // Under the three albums, which stay.
        val top = 320
        return IntArray(bitmap.width * (bitmap.height - top)).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, top, bitmap.width, bitmap.height - top)
        }
    }

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun artist(name: String) = Artist(MediaId.subsonic(name), name, albumCount = 2, coverArt = null)

    private fun album(name: String) = Album(
        id = MediaId.subsonic(name),
        name = name,
        artist = "Someone",
        artistId = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        year = null,
        genre = null,
    )

    private var tab by mutableStateOf(LibraryTab.All)
    private var layout by mutableStateOf(LibraryLayout.Grid)

    private fun show(view: LibraryTab, artists: List<Artist> = emptyList(), albums: List<Album> = emptyList()) {
        tab = view
        val grid = LazyGridState()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                LibraryCollection(
                    state = LibraryUiState.Content(
                        selectedTab = tab,
                        artists = artists,
                        albums = albums,
                        songs = emptyList(),
                        playlists = emptyList(),
                        allItems = albums.map(LibraryItem::AlbumItem) + artists.map(LibraryItem::ArtistItem),
                        favorites = null,
                        searchQuery = "",
                        searchResults = null,
                        isSearching = false,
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
        repeat(60) { frame() }
    }

    private companion object {
        const val GRID = 116
        const val ROW = 380
    }
}
