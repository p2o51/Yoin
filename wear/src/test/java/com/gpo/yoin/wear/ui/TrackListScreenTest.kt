package com.gpo.yoin.wear.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.navigation.NavHostController
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackRow
import com.gpo.yoin.wear.data.BrowseProblem
import com.gpo.yoin.wear.data.BrowseState
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.home.HomeActions
import com.gpo.yoin.wear.ui.home.HomePages
import com.gpo.yoin.wear.ui.home.HomeScreen
import com.gpo.yoin.wear.ui.library.TrackListScreen
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class TrackListScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val album = WearContinue(WearEntity.ALBUM, "subsonic:al-1", "Glass Orchard", "The Meridians")

    private val list = WearTrackList(
        entity = WearEntity.ALBUM,
        id = "subsonic:al-1",
        title = "Glass Orchard",
        subtitle = "The Meridians",
        tracks = listOf(
            WearTrackRow("subsonic:1", "Satellites", durationMs = 214_000, number = 1, explicit = true, rating = 8.6f),
            WearTrackRow("subsonic:2", "Paper Moon", durationMs = 187_000, number = 2),
        ),
        total = 2,
    )

    private fun show(browse: BrowseState, onPlay: (String?, Boolean) -> Unit = { _, _ -> }, onRetry: () -> Unit = {}) {
        compose.setContent {
            YoinWearTheme(null) {
                TrackListScreen(browse = browse, starting = false, onPlay = onPlay, onRetry = onRetry)
            }
        }
    }

    @Test
    fun should_playFromTheTappedSong_and_offerPlayAndShuffle() {
        val plays = mutableListOf<Pair<String?, Boolean>>()
        show(BrowseState(album, null, list), onPlay = { id, shuffle -> plays += id to shuffle })
        compose.onNodeWithText("Satellites").assertExists()
        compose.onNodeWithText("3:34").assertExists()
        compose.onNodeWithText("8.6").assertExists()
        compose.onNodeWithContentDescription("Explicit").assertExists()
        compose.onNodeWithContentDescription("1. Satellites").performClick()
        compose.onNodeWithContentDescription("Shuffle").performClick()
        compose.onNodeWithText("Play").performClick()
        assertEquals(listOf<Pair<String?, Boolean>>("subsonic:1" to false, null to true, null to false), plays)
    }

    @Test
    fun should_offerRetry_when_theListFailed_but_waitForThePhoneByItself() {
        var retried = 0
        show(BrowseState(album, null, problem = BrowseProblem.FAILED), onRetry = { retried++ })
        compose.onNodeWithText("Couldn't load the songs").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retried)
    }

    @Test
    fun should_sayThePhoneIsAway_withoutARetry() {
        show(BrowseState(album, null, problem = BrowseProblem.PHONE_UNREACHABLE))
        compose.onNodeWithText("Waiting for your phone").assertExists()
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test
    fun should_comeBackToTheLibraryWhereItWas_when_theTrackListIsLeft() {
        // YoinWearApp's shape: Home's pager and Library list above the destinations.
        lateinit var nav: NavHostController
        lateinit var pager: PagerState
        lateinit var library: TransformingLazyColumnState
        val state = WearUiState(
            status = PhoneStatus.CONNECTED,
            library = List(8) { ContinueCard(album.copy(id = "subsonic:al-$it", title = "Album $it"), null) },
            profiles = listOf(WearProfile("p1", "gpo", null, "subsonic", active = true, watchPlayable = true)),
            readiness = WatchReadiness.READY,
            // The watch already plays: coming back must not jump to the player.
            playingOn = WearPlace.WATCH,
        )
        compose.setContent {
            nav = rememberSwipeDismissableNavController()
            pager = rememberPagerState(initialPage = HomePages.LIBRARY) { HomePages.COUNT }
            library = rememberTransformingLazyColumnState()
            AppScaffold {
                SwipeDismissableNavHost(navController = nav, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            state = state,
                            volume = null,
                            actions = HomeActions(),
                            pagerState = pager,
                            libraryState = library,
                            crownEnabled = false,
                        )
                    }
                    composable("tracks") {
                        YoinWearTheme(null) {
                            TrackListScreen(BrowseState(album, null, list), starting = false, onPlay = { _, _ -> }, onRetry = {})
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        runBlocking { library.scrollToItem(6) }
        compose.waitForIdle()
        val anchor = library.anchorItemIndex
        assertTrue("scrolled down the Library", anchor >= 5)
        compose.runOnUiThread { nav.navigate("tracks") }
        compose.waitForIdle()
        compose.onNodeWithText("Satellites").assertExists()
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(HomePages.LIBRARY, pager.currentPage)
        assertEquals(anchor, library.anchorItemIndex)
    }
}
