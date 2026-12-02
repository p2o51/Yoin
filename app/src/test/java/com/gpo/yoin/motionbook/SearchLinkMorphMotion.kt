package com.gpo.yoin.motionbook

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performImeAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.library.SearchLinkRewrite
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book: a pasted music link turning into "song artist" on Enter. The phone's real Library search
 * field — [LibraryContent]'s own input field (one composable for the bar and the full-screen search),
 * the search opened by its focus request — with a link already in it. A scripted Enter (the IME action)
 * submits it; the state then does what LibrarySearchCoordinator does: the spinner while the link
 * resolves (0.35 s, a stand-in for the service's answer), then the query replaced by the song's keywords
 * with a [SearchLinkRewrite], which the field animates (SearchLinkRewriteText on its slow Expressive
 * effects spring). Only the field's row is kept, over Library's own page background (opaque): under
 * Robolectric the full-screen search surface (ExpandedFullScreenSearchBar) never opens a window of its
 * own, so the field is recorded where it is drawn here — on a device it sits atop that surface, and
 * that context needs a device recording. Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*SearchLinkMorphMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchLinkMorphMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun searchLight() = record("search/search_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun searchDark() = record("search/search_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        MotionSong.useLead()
        stage(File(root!!, name))
    }

    private fun stage(dir: File) {
        val scheme = MotionStage.coverScheme(MotionSong.cover())
        var state by mutableStateOf(
            LibraryUiState.Content(
                selectedTab = LibraryTab.Chips.first(),
                artists = emptyList(),
                albums = emptyList(),
                songs = emptyList(),
                playlists = emptyList(),
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                availableTabs = LibraryTab.Chips,
                allItems = emptyList(),
            ),
        )
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    LibraryContent(
                        uiState = state,
                        onTabSelected = {},
                        onSearchQueryChanged = { state = state.copy(searchQuery = it) },
                        onSearchSubmitted = { state = state.copy(searchQuery = it, isSearching = true) },
                        onClearSearch = { state = state.copy(searchQuery = "") },
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000L, ignoreFrameDuration = true)
        // Open the search (the Library long-press / a shortcut's focus request), then paste the link.
        state = state.copy(searchFocusRequestId = 1L)
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(1_500L, ignoreFrameDuration = true)
        val field = rule.onAllNodes(hasSetTextAction()).onLast()
        state = state.copy(searchQuery = Link)
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(1_500L, ignoreFrameDuration = true)

        // The field's row only: x 0–360 dp, y 28–96 dp (status bar under it; the Library header's
        // settings button to its right stays out).
        val px = rule.density.density
        val stage = MotionStage(
            rule,
            dir,
            crop = android.graphics.Rect(0, (28 * px).toInt(), (360 * px).toInt(), (96 * px).toInt()),
            node = { rule.onAllNodes(isRoot()).onLast() },
        )
        stage.frames(HoldFrames)
        // Enter.
        stage.frame { field.performImeAction() }
        stage.frames(ResolveFrames)
        // The link resolved: the coordinator's replaceSearchQueryIfCurrent.
        stage.frame {
            state = state.copy(
                searchQuery = Keywords,
                isSearching = false,
                searchLinkRewrite = SearchLinkRewrite(id = 1L, fromQuery = Link, toQuery = Keywords),
            )
        }
        stage.frames(MorphFrames)
        stage.frames(HoldFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; query '${state.searchQuery}'")
    }

    private val Link get() = MotionSong.current.link ?: "https://music.apple.com/us/album/glass-orchard/1740000001?i=1740000002"
    private val Keywords get() = "${MotionSong.Title} ${MotionSong.Artist}"

    private companion object {
        const val HoldFrames = 30
        const val ResolveFrames = 21
        const val MorphFrames = 60
    }
}
