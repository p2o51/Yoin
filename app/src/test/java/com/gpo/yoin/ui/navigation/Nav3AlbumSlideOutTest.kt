package com.gpo.yoin.ui.navigation

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "Slide page transitions" on: an album closed from its scrapbook tab takes its cover with it. The cover waits one
 * page off the left edge there, and used to ride in over the page beneath as the album slid out (2026-12-22).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Nav3AlbumSlideOutTest {

    @get:Rule
    val rule = createComposeRule()

    private val stack = mutableStateListOf(Shell, Album)

    @Config(qualifiers = "w800dp-h1280dp-notnight-mdpi")
    @Test
    fun should_uncoverOnlyThePageBeneath_when_anAlbumClosesFromItsScrapbookTab() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = Width, heightDp = 1280) {
                    NavDisplay(
                        backStack = stack,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        popTransitionSpec = { DetailNav3Transitions.popTransform(targetState.entries.size) },
                    ) { key ->
                        NavEntry(key) {
                            if (key == Shell) {
                                Box(Modifier.fillMaxSize().background(Color.Blue))
                            } else {
                                Box(Modifier.fillMaxSize().nav3SlideEdgeShadow()) { AlbumPage() }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(4_000L)
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeBy(3_000L)
        val scrolled = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.HorizontalScrollAxisRange].value() }
        assertTrue("the scrapbook tab is not showing: $scrolled", scrolled.any { it > 0f })

        rule.runOnUiThread { stack.removeAt(stack.lastIndex) }
        var slid = 0
        repeat(60) { frame ->
            rule.mainClock.advanceTimeByFrame()
            val image = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            var edge = Width
            for (y in 4 until image.height step 24) {
                val row = IntArray(Width) { x -> image.getPixel(x, y) }
                val page = row.indexOfFirst { !isBeneath(it) }.let { if (it < 0) Width else it }
                edge = minOf(edge, page)
                // Beneath, then the album up to the right edge: nothing of the album left of a strip of beneath.
                val strays = (page until Width).count { isBeneath(row[it]) }
                assertTrue("frame $frame, y=$y: something at x=$page left of $strays px of the page beneath", strays == 0)
            }
            if (edge in 1 until Width) slid++
        }
        assertTrue("no slide to see: $slid frames", slid >= 8)
    }

    /** Blue, or blue dimmed towards the black behind it: no theme colour is without red and green. */
    private fun isBeneath(pixel: Int) = pixel and 0x00FFFF00 == 0

    @Composable
    private fun AlbumPage() = AlbumDetailScreen(
        uiState = AlbumDetailUiState.Content(
            albumId = "subsonic:al-1",
            albumName = AlbumName,
            artistName = "Kiri Ono",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = 2021,
            songCount = 1,
            totalDuration = 180,
            songs = listOf(AlbumSong("1", "Night Ferry", "Kiri Ono", 1, 180, false)),
        ),
        onBackClick = {},
        onSongClick = {},
        onToggleStar = {},
        onRetry = {},
        scrapbook = AlbumScrapbookUiState.Loading,
    )

    private companion object {
        const val Shell = "shell"
        const val Album = "album"
        const val AlbumName = "Harbor Lights"
        const val Width = 800
    }
}
