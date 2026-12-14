package com.gpo.yoin.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-78: a song cover on Home holds the rounded triangle while that song plays (Library's since YOI-72), and
 * only that one. Read from the pixel at the cover's middle-left edge: the Circle fills it, the Triangle (narrow
 * at mid-height) leaves it to the page. YOIN_RENDER_OUT=<dir> also writes each state as a PNG.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h400dp-xxhdpi")
class HomeSongPlayingShapeTest {

    @get:Rule
    val rule = createComposeRule()

    private var playing by mutableStateOf<String?>(null)

    private var shot = 0

    private fun edgePixel(): Int {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        val bmp = rule.onNodeWithTag("cover").captureToImage().asAndroidBitmap()
        System.getenv("YOIN_RENDER_OUT")?.let { dir ->
            java.io.File(dir).mkdirs()
            java.io.File(dir, "home-playing-shape-${shot++}.png").outputStream().use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val x = (bmp.width * 0.05f).toInt()
        val y = bmp.height / 2
        return bmp.getPixel(x, y)
    }

    @Test
    fun theSongPlayingNowHoldsTheTriangle_andOtherSongsKeepTheCircle() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalActiveSongId provides playing) {
                    Box(Modifier.size(160.dp).testTag("cover")) {
                        WidgetBackdropArtwork(
                            model = null,
                            kind = WidgetShapeKind.Song,
                            contentDescription = "So My Darling",
                            extractBackdropColors = false,
                            songId = "subsonic:s1",
                        )
                    }
                }
            }
        }
        // The Circle's colour at the edge, with nothing playing.
        val circle = edgePixel()

        playing = "subsonic:other"
        assertEquals("another song playing: still the Circle", circle, edgePixel())

        playing = "subsonic:s1"
        assertNotEquals("this song playing: the Triangle leaves the edge to the page", circle, edgePixel())

        playing = null
        assertEquals("stopped: back to the Circle", circle, edgePixel())
    }
}
