package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.ArtistAlbum
import com.gpo.yoin.ui.detail.DETAIL_ZOOM_SEED_COVER_TAG
import com.gpo.yoin.ui.detail.ArtistDetailScreen
import com.gpo.yoin.ui.detail.ArtistDetailUiState
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Device QA 2026-12-05 (Pixel Tablet, first open of an album from Jump Back In): while a page is still
 * Loading the zooming container was an empty rectangle. Each of the three real pages, Loading under a
 * zoom, must show the card's cover (the zoom's anchor) and title from its first composition.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailZoomSeedTest {

    @get:Rule
    val rule = createComposeRule()

    private val seed = DetailZoomSeed(coverModel = null, title = "Short n' Sweet", subtitle = "Sabrina Carpenter")

    private fun show(widthDp: Int, heightDp: Int, page: @Composable () -> Unit): DetailZoomHero {
        val hero = DetailZoomHero(seed)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    CompositionLocalProvider(
                        LocalDetailZoomHero provides hero,
                        LocalDetailHostMode provides DetailHostMode.Nav3,
                    ) { page() }
                }
            }
        }
        rule.waitForIdle()
        return hero
    }

    private fun assertSeeded(hero: DetailZoomHero, titleShown: Boolean = true) {
        rule.onNodeWithTag(DETAIL_ZOOM_SEED_COVER_TAG, useUnmergedTree = true).assertExists()
        if (titleShown) rule.onNodeWithText(seed.title!!, useUnmergedTree = true).assertExists()
        assertNotNull("the stand-in cover anchors the zoom", hero.seedCoordinates)
        assertTrue(hero.seedCoordinates!!.isAttached)
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_showTheCardsCoverAndTitle_when_anAlbumLoadsOnATablet() {
        val hero = show(800, 1280) {
            AlbumDetailScreen(uiState = AlbumDetailUiState.Loading, onBackClick = {}, onSongClick = {}, onToggleStar = {}, onRetry = {})
        }
        assertSeeded(hero)
        rule.onNodeWithText(seed.subtitle!!, useUnmergedTree = true).assertExists()
    }

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_showTheCardsCoverAndTitle_when_anAlbumLoadsOnAPhone() {
        assertSeeded(
            show(393, 852) {
                AlbumDetailScreen(uiState = AlbumDetailUiState.Loading, onBackClick = {}, onSongClick = {}, onToggleStar = {}, onRetry = {})
            },
        )
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_showTheCardsPortraitAndName_when_anArtistLoads() {
        assertSeeded(
            show(800, 1280) {
                ArtistDetailScreen(uiState = ArtistDetailUiState.Loading, onBackClick = {}, onAlbumClick = {}, onRetry = {})
            },
        )
    }

    @Config(qualifiers = "w393dp-h852dp")
    @Test
    fun should_showTheCardsPortraitAndName_when_anArtistLoadsOnAPhone() {
        assertSeeded(
            show(393, 852) {
                ArtistDetailScreen(uiState = ArtistDetailUiState.Loading, onBackClick = {}, onAlbumClick = {}, onRetry = {})
            },
        )
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_showTheCardsCoverAndTitle_when_aPlaylistLoads() {
        assertSeeded(
            show(800, 1280) {
                PlaylistDetailScreen(
                    uiState = PlaylistDetailUiState.Loading,
                    onBackClick = {},
                    onPlayAllClick = {},
                    onSongClick = {},
                    onRetry = {},
                )
            },
        )
    }

    // ── The Loading → Content hand-over ─────────────────────────────────────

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
        artistName = "Sabrina Carpenter",
        heroCoverArtUrl = null,
        albums = listOf(ArtistAlbum("1", "Short n' Sweet", null, 2024, 12, ReleaseType.Album)),
    )

    private val playlistContent = PlaylistDetailUiState.Content(
        playlistId = "subsonic:pl-1",
        playlistName = "Short n' Sweet",
        owner = "Sabrina Carpenter",
        comment = null,
        isPublic = false,
        songCount = 0,
        totalDuration = 0,
        coverArtUrl = null,
        songs = emptyList(),
        canWrite = true,
    )

    /**
     * Device QA 2026-12-05 (Pixel Tablet, cold open of "Alien"): as the data arrived the stand-in cover
     * went and the real page came up from nothing — one frame showed only the page background. Frame by
     * frame through the swap, the cover's spot must always show a cover (the stand-in or the real one),
     * never the background.
     */
    private fun assertNoBlankFrameThroughTheSwap(page: @Composable (loaded: Boolean) -> Unit) {
        var loaded by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        val hero = DetailZoomHero(seed)
        rule.setContent {
            YoinTheme(darkTheme = true) {
                ProvidePreviewWindow(widthDp = 800, heightDp = 1280) {
                    CompositionLocalProvider(
                        LocalDetailZoomHero provides hero,
                        LocalDetailHostMode provides DetailHostMode.Nav3,
                    ) { page(loaded) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        val cover = rule.onNodeWithTag(DETAIL_ZOOM_SEED_COVER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val center = cover.center
        val loading = rule.onRoot().captureToImage().asAndroidBitmap()
        val coverColor = patch(loading, center.x, center.y)
        // The page background, beside the cover at its height.
        val background = patch(loading, (loading.width - 8).toFloat(), center.y)
        assertTrue("the probe needs a cover that stands out", distance(coverColor, background) > 6f)

        loaded = true
        repeat(40) { index ->
            rule.mainClock.advanceTimeByFrame()
            if (index * FrameMs < DetailZoomTokens.SeedHoldMs) {
                // The stand-in stays up (opaque, under the crossfade) until the real page is in.
                rule.onAllNodesWithTag(DETAIL_ZOOM_SEED_COVER_TAG, useUnmergedTree = true)
                    .fetchSemanticsNodes().let { assertTrue("frame $index: the stand-in is gone", it.isNotEmpty()) }
            }
            val frame = rule.onRoot().captureToImage().asAndroidBitmap()
            val here = patch(frame, center.x, center.y)
            assertTrue(
                "frame $index after the data arrived shows the background where the cover is",
                distance(here, coverColor) < distance(here, background),
            )
        }
        rule.mainClock.autoAdvance = true
    }

    private companion object {
        const val FrameMs = 16L
    }

    private fun patch(bitmap: android.graphics.Bitmap, x: Float, y: Float): FloatArray {
        val sum = FloatArray(3)
        var n = 0
        for (dx in -4..4) for (dy in -4..4) {
            val px = (x.toInt() + dx).coerceIn(0, bitmap.width - 1)
            val py = (y.toInt() + dy).coerceIn(0, bitmap.height - 1)
            val c = bitmap.getPixel(px, py)
            sum[0] += android.graphics.Color.red(c).toFloat()
            sum[1] += android.graphics.Color.green(c).toFloat()
            sum[2] += android.graphics.Color.blue(c).toFloat()
            n++
        }
        return floatArrayOf(sum[0] / n, sum[1] / n, sum[2] / n)
    }

    private fun distance(a: FloatArray, b: FloatArray): Float =
        kotlin.math.sqrt((a[0] - b[0]).let { it * it } + (a[1] - b[1]).let { it * it } + (a[2] - b[2]).let { it * it })

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_neverShowABlankCoverSpot_when_anAlbumsDataArrivesMidZoom() = assertNoBlankFrameThroughTheSwap { loaded ->
        AlbumDetailScreen(
            uiState = if (loaded) albumContent else AlbumDetailUiState.Loading,
            onBackClick = {},
            onSongClick = {},
            onToggleStar = {},
            onRetry = {},
        )
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_neverShowABlankCoverSpot_when_anArtistsDataArrivesMidZoom() = assertNoBlankFrameThroughTheSwap { loaded ->
        ArtistDetailScreen(
            uiState = if (loaded) artistContent else ArtistDetailUiState.Loading,
            onBackClick = {},
            onAlbumClick = {},
            onRetry = {},
        )
    }

    @Config(qualifiers = "w800dp-h1280dp")
    @Test
    fun should_neverShowABlankCoverSpot_when_aPlaylistsDataArrivesMidZoom() = assertNoBlankFrameThroughTheSwap { loaded ->
        PlaylistDetailScreen(
            uiState = if (loaded) playlistContent else PlaylistDetailUiState.Loading,
            onBackClick = {},
            onPlayAllClick = {},
            onSongClick = {},
            onRetry = {},
        )
    }
}
