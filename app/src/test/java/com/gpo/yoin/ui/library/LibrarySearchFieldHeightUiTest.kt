package com.gpo.yoin.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-166: the open search's field takes the collapsed pill's height, so a placeholder that wrapped in the pill (narrow
 * once the avatar takes its corner) left the open field a line taller. It stays one line, however narrow.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths
@Config(qualifiers = "w412dp-h915dp")
class LibrarySearchFieldHeightUiTest(private val width: Int, private val fontScale: Float) {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepTheFieldOneLine_when_searchOpens() {
        var focusRequest by mutableStateOf(0L)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = width, heightDp = 780) {
                        Box(Modifier.size(width.dp, 780.dp)) {
                            LibraryContent(
                                uiState = LibraryUiState.Content(
                                    selectedTab = LibraryTab.All,
                                    artists = emptyList(),
                                    albums = emptyList(),
                                    songs = emptyList(),
                                    playlists = emptyList(),
                                    favorites = null,
                                    searchQuery = "",
                                    searchResults = null,
                                    isSearching = false,
                                    searchScope = LibrarySearchScope.AppleMusicGlobal,
                                    searchFocusRequestId = focusRequest,
                                ),
                                onTabSelected = {},
                                onSearchQueryChanged = {},
                                onClearSearch = {},
                                onNavigateToSettings = {},
                                onArtistClick = {},
                                onAlbumClick = {},
                                onPlaylistClick = {},
                                onSongClick = {},
                                onRetry = {},
                                coverArtUrlBuilder = null,
                                headerAction = { Box(it.size(48.dp)) },
                                searchHeaderAction = { Box(it.size(48.dp)) },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val closed = pillHeight()
        focusRequest = 1L
        rule.mainClock.advanceTimeBy(1_500L)
        rule.waitForIdle()

        // One line of the placeholder is 24sp; a second one would add as much again to the 56dp field.
        assertTrue("The pill is $closed dp tall before it opens", closed < 56f + 12f * fontScale)
        assertEquals("The pill grew as search opened", closed, pillHeight())
    }

    /** The collapsed pill's field: the open search takes its height. */
    private fun pillHeight(): Float = rule.onAllNodes(hasSetTextAction(), useUnmergedTree = true)
        .fetchSemanticsNodes().first().let { it.size.height / it.layoutInfo.density.density }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}dp, font {1}")
        fun sizes(): List<Array<Any>> = listOf(320, 360, 393, 412).flatMap { w -> listOf(1f, 1.15f, 1.3f).map { arrayOf<Any>(w, it) } }
    }
}
