package com.gpo.yoin.ui.navigation.pane

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.navigation.DetailNav3Transitions
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Going back from an album to the artist beneath it in the detail column: the album slides out whole by the right
 * edge, as it does where it is a window of its own (owner 2026-12-24). It used to shrink and dissolve, so two pages
 * showed through each other.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w560dp-h800dp-notnight-mdpi")
class DetailPaneSlideOutTest {

    @get:Rule
    val rule = createComposeRule()

    private val stack = mutableStateListOf<NavKey>(Beneath, OnTop)
    private val back = DirectNavigationEventInput()

    @Before
    fun slidePageTransitionsOff() = DetailNav3Transitions.resetForTest(enabled = false)

    @After
    fun forgetTheSwitch() = DetailNav3Transitions.resetLoadedForTest()

    @Test
    fun should_slideTheAlbumOutWhole_when_backIsPressed() {
        showColumn()
        rule.runOnUiThread { stack.removeAt(stack.lastIndex) }

        val edges = List(FRAMES) { frame ->
            rule.mainClock.advanceTimeByFrame()
            albumEdge("frame $frame")
        }

        assertTrue("no slide to see: $edges", edges.count { it in 1 until WIDTH } >= 8)
        assertEquals("the album moved back: $edges", edges.sorted(), edges)
        assertEquals("the album is still there: $edges", WIDTH, edges.last())
    }

    @Test
    fun should_keepTheAlbumUnderTheFinger_when_backIsSwiped() {
        showColumn()
        rule.runOnUiThread { back.backStarted(event(0f)) }
        val held = listOf(0.25f, 0.5f, 0.75f).map { progress ->
            rule.runOnUiThread { back.backProgressed(event(progress)) }
            repeat(3) {
                rule.waitForIdle()
                rule.mainClock.advanceTimeByFrame()
            }
            albumEdge("at $progress")
        }
        assertEquals(listOf(140, 280, 420), held)

        rule.runOnUiThread { back.backCompleted() }
        val edges = held.takeLast(1) + List(FRAMES) { frame ->
            rule.mainClock.advanceTimeByFrame()
            albumEdge("released, frame $frame")
        }

        assertEquals("the album moved back: $edges", edges.sorted(), edges)
        assertEquals("the album is still there: $edges", WIDTH, edges.last())
        assertEquals(listOf<NavKey>(Beneath), stack.toList())
    }

    private fun showColumn() {
        rule.mainClock.autoAdvance = false
        val dispatcher = NavigationEventDispatcher().apply { addInput(back) }
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = dispatcher
        }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = WIDTH, heightDp = 800) {
                    CompositionLocalProvider(
                        LocalDetailHostMode provides DetailHostMode.Pane,
                        LocalNavigationEventDispatcherOwner provides owner,
                    ) {
                        DetailPaneDisplay(
                            backStack = stack,
                            onBack = { stack.removeAt(stack.lastIndex) },
                            modifier = Modifier.fillMaxSize().clipToBounds(),
                        ) { key ->
                            NavEntry(key) {
                                if (key == Beneath) {
                                    Box(Modifier.fillMaxSize().background(Color.Blue))
                                } else {
                                    AlbumDetailScreen(
                                        uiState = album,
                                        onBackClick = {},
                                        onSongClick = {},
                                        onToggleStar = {},
                                        onRetry = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(4_000L)
        assertEquals("the album does not fill the column at rest", 0, albumEdge("at rest"))
    }

    /** Where the album starts: a straight line, with the page beneath left of it and nothing of it to the right. */
    private fun albumEdge(moment: String): Int {
        val image = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val starts = (4 until image.height step 24).map { y ->
            val row = IntArray(WIDTH) { x -> image.getPixel(x, y) }
            val start = row.indexOfFirst { !isBeneath(it) }.let { if (it < 0) WIDTH else it }
            val through = (start until WIDTH).count { isBeneath(row[it]) }
            assertEquals("$moment, y=$y: the page beneath shows inside the album from x=$start", 0, through)
            start
        }
        assertTrue("$moment: the album starts between ${starts.min()} and ${starts.max()}", starts.max() - starts.min() <= 1)
        return starts.min()
    }

    /** Blue, or blue under the album's shadow: no theme colour is without red and green. */
    private fun isBeneath(pixel: Int) = pixel and 0x00FFFF00 == 0

    private fun event(progress: Float) = NavigationEvent(
        swipeEdge = NavigationEvent.EDGE_LEFT,
        progress = progress,
        touchX = progress * WIDTH,
        touchY = 400f,
    )

    private val album = AlbumDetailUiState.Content(
        albumId = "subsonic:al-1",
        albumName = "Harbor Lights",
        artistName = "Kiri Ono",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2021,
        songCount = 1,
        totalDuration = 180,
        songs = listOf(AlbumSong("1", "Night Ferry", "Kiri Ono", 1, 180, false)),
    )

    private companion object {
        const val WIDTH = 560
        const val FRAMES = 60
        val Beneath = DetailPaneRoute.Artist("subsonic:ar-1")
        val OnTop = DetailPaneRoute.Album("subsonic:al-1")
    }
}
