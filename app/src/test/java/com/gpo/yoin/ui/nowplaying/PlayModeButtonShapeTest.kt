package com.gpo.yoin.ui.nowplaying

import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The play-mode button's ends stay round from the circle to the pill and back: they never jump to another corner. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w200dp-h100dp-xhdpi")
class PlayModeButtonShapeTest {

    @get:Rule
    val rule = createComposeRule()

    private val split = mutableStateOf(false)

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.size(200.dp, 100.dp).background(androidx.compose.ui.graphics.Color.White)) {
                    PlayModeButton(
                        playMode = PlayMode.RepeatAll,
                        onSetPlayMode = {},
                        height = 56.dp,
                        splitWidth = playModeNaturalWidth(56.dp),
                        iconSize = 24.dp,
                        splitState = split,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
    }

    /** The pixel [share] of the height in from the button's top and start edges. */
    private fun corner(share: Float): Int {
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val at = (56 * 2 * share).toInt()
        return image.getPixel(at, at)
    }

    @Test
    fun should_leaveAsACircle_when_itSplits() {
        show()
        assertEquals("outside the circle at rest", Color.WHITE, corner(0.1f))
        split.value = true
        repeat(4) { frame ->
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertEquals("frame $frame has a corner outside the circle", Color.WHITE, corner(0.1f))
        }
    }

    @Test
    fun should_leaveAsThePill_when_itMerges() {
        split.value = true
        show()
        // Inside the pill's corners, outside a whole half circle's.
        assertNotEquals("inside the pill at rest", Color.WHITE, corner(0.13f))
        split.value = false
        repeat(2) { frame ->
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertNotEquals("frame $frame lost the pill's corner", Color.WHITE, corner(0.13f))
        }
    }
}
