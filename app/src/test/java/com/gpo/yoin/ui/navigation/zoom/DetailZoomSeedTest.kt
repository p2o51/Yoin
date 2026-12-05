package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.ArtistAlbum
import com.gpo.yoin.ui.detail.ArtistDetailScreen
import com.gpo.yoin.ui.detail.ArtistDetailUiState
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistSong
import com.gpo.yoin.ui.detail.seededFor
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A page zooming out of its card while its data loads is drawn by its REAL layout from the card's seed
 * (DetailZoomSeeding). Device QA 2026-12-05: (1) the Loading state composed no hero, so the zoom carried an
 * empty rectangle; (2) a stand-in placed by breakpoints sat higher and smaller than the real hero, so the
 * page landed and then slid into place. On every page, phone and tablet: the seeded page shows the card's
 * title and lays its real hero out, and the data arriving leaves the hero exactly where it was.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailZoomSeedTest {

    @get:Rule
    val rule = createComposeRule()

    private val seed = DetailZoomSeed(coverModel = null, title = "Short n' Sweet", subtitle = "Sabrina Carpenter")

    private val albumContent = AlbumDetailUiState.Content(
        albumId = "subsonic:al-1",
        albumName = "Short n' Sweet",
        artistName = "Sabrina Carpenter",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2024,
        songCount = 2,
        totalDuration = 6 * 60,
        songs = listOf(
            AlbumSong("1", "Taste", "Sabrina Carpenter", 1, 157, false),
            AlbumSong("2", "Please Please Please", "Sabrina Carpenter", 2, 186, false),
        ),
    )

    private val artistContent = ArtistDetailUiState.Content(
        artistId = "subsonic:ar-1",
        artistName = "Short n' Sweet",
        heroCoverArtUrl = null,
        albums = listOf(ArtistAlbum("1", "Short n' Sweet", null, 2024, 12, ReleaseType.Album)),
    )

    private val playlistContent = PlaylistDetailUiState.Content(
        playlistId = "subsonic:pl-1",
        playlistName = "Short n' Sweet",
        owner = "Sabrina Carpenter",
        comment = null,
        isPublic = false,
        songCount = 1,
        totalDuration = 157,
        coverArtUrl = null,
        songs = listOf(PlaylistSong(id = "1", title = "Taste", artist = "Sabrina Carpenter", album = "Short n' Sweet", duration = 157, coverArtUrl = null, rowKey = "1")),
    )

    /** Shows [page] Loading under a zoom, then with its data; returns the hero's window rect before and after. */
    private fun heroBeforeAndAfterTheData(
        widthDp: Int,
        heightDp: Int,
        page: @Composable (loaded: Boolean) -> Unit,
    ): Pair<Rect, Rect> {
        var loaded by mutableStateOf(false)
        val hero = DetailZoomHero(seed)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    CompositionLocalProvider(
                        LocalDetailZoomHero provides hero,
                        LocalDetailHostMode provides DetailHostMode.Nav3,
                    ) { page(loaded) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        // Seeded: the card's title is on the page and its real hero is laid out.
        assertTrue("the seeded page shows the card's title", rule.onAllNodesWithText(seed.title!!, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val before = hero.windowRect()
        loaded = true
        rule.mainClock.advanceTimeBy(1_000)
        val after = hero.windowRect()
        rule.mainClock.autoAdvance = true
        return before to after
    }

    private fun DetailZoomHero.windowRect(): Rect {
        val coordinates = requireNotNull(coordinates) { "no hero laid out" }
        assertTrue(coordinates.isAttached)
        val rect = requireNotNull(localRect)
        return Rect(coordinates.localToWindow(rect.topLeft), coordinates.localToWindow(rect.bottomRight))
    }

    private fun assertSame(rects: Pair<Rect, Rect>) {
        val (before, after) = rects
        assertTrue("a real hero, not a stub", before.width > 50f)
        assertEquals("left", before.left, after.left, 1f)
        assertEquals("top", before.top, after.top, 1f)
        assertEquals("width", before.width, after.width, 1f)
        assertEquals("height", before.height, after.height, 1f)
    }

    private val album: @Composable (Boolean) -> Unit = { loaded ->
        AlbumDetailScreen(
            uiState = (if (loaded) albumContent else AlbumDetailUiState.Loading).seededFor("subsonic:al-1"),
            onBackClick = {},
            onSongClick = {},
            onToggleStar = {},
            onRetry = {},
        )
    }

    private val artist: @Composable (Boolean) -> Unit = { loaded ->
        ArtistDetailScreen(
            uiState = (if (loaded) artistContent else ArtistDetailUiState.Loading).seededFor("subsonic:ar-1"),
            onBackClick = {},
            onAlbumClick = {},
            onRetry = {},
        )
    }

    private val playlist: @Composable (Boolean) -> Unit = { loaded ->
        PlaylistDetailScreen(
            uiState = (if (loaded) playlistContent else PlaylistDetailUiState.Loading).seededFor("subsonic:pl-1"),
            onBackClick = {},
            onPlayAllClick = {},
            onSongClick = {},
            onRetry = {},
        )
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_keepTheAlbumHeroInPlace_when_theDataArrivesOnATablet() = assertSame(heroBeforeAndAfterTheData(800, 1280, album))

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_keepTheAlbumHeroInPlace_when_theDataArrivesOnAPhone() = assertSame(heroBeforeAndAfterTheData(393, 852, album))

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_keepTheArtistPortraitInPlace_when_theDataArrivesOnATablet() = assertSame(heroBeforeAndAfterTheData(800, 1280, artist))

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_keepTheArtistPortraitInPlace_when_theDataArrivesOnAPhone() = assertSame(heroBeforeAndAfterTheData(393, 852, artist))

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_keepThePlaylistCoverInPlace_when_theDataArrivesOnATablet() = assertSame(heroBeforeAndAfterTheData(800, 1280, playlist))

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_keepThePlaylistCoverInPlace_when_theDataArrivesOnAPhone() = assertSame(heroBeforeAndAfterTheData(393, 852, playlist))

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_stayQuiet_when_aSeededArtistHasNoReleasesYet() {
        heroBeforeAndAfterTheData(393, 852) { _ -> artist(false) }
        rule.onNodeWithText("No releases", useUnmergedTree = true).assertDoesNotExist()
    }
}
