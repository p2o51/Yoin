package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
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
}
