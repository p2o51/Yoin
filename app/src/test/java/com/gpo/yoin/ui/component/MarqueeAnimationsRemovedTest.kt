package com.gpo.yoin.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.ui.nowplaying.NowPlayingMarqueeTitle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * With the system's "remove animations" a line too long for its place stays where it is and ends in "…", as under
 * iOS's Reduce Motion. basicMarquee by itself scrolls on: it runs at a duration scale of its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w600dp-h400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarqueeAnimationsRemovedTest {
    private val system = object : MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(0f)
    }

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>(effectContext = system)

    private val style = TextStyle(fontSize = 20.sp, fontFamily = FontFamily.Monospace)
    private val long = "MMMM WWWW IIII XXXX"

    @Test
    fun a_long_line_stays_and_ends_in_an_ellipsis() {
        show { MarqueeText(long, style, Color.Black) }
        assertTrue(ellipsized(long))
        assertFalse(movesWithin5s())
    }

    @Test
    fun a_text_with_the_modifier_alone_stays_too() {
        show {
            Text(
                long,
                style = style,
                color = Color.Black,
                maxLines = 1,
                softWrap = false,
                overflow = marqueeOverflow(),
                modifier = Modifier.fadingMarquee(),
            )
        }
        assertTrue(ellipsized(long))
        assertFalse(movesWithin5s())
    }

    @Test
    fun now_playings_title_stays_with_its_ellipsis_inside_the_stretched_room() {
        show { NowPlayingMarqueeTitle(long, style, Color.Black, stretchScale = { 1.25f }, overflowStretchScale = 1.25f) }
        assertTrue(ellipsized(long))
        val words = layoutOf(long).size.width * 1.25f
        assertTrue("the words end at $words of 100", words <= 100f)
        assertFalse(movesWithin5s())
    }

    @Test
    fun a_line_that_fits_is_whole() {
        show { MarqueeText("MM", style, Color.Black) }
        assertFalse(ellipsized("MM"))
    }

    @Test
    fun it_scrolls_again_once_animations_are_back() {
        show { MarqueeText(long, style, Color.Black) }
        rule.runOnIdle {
            system.scaleFactor = 1f
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(100)
        assertFalse(ellipsized(long))
        assertTrue(movesWithin5s())
    }

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                MaterialTheme {
                    Box(Modifier.width(100.dp).background(Color.White).testTag("line")) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun movesWithin5s(): Boolean {
        val first = image()
        return (1..10).any {
            rule.mainClock.advanceTimeBy(500)
            !same(first, image())
        }
    }

    private fun image(): ImageBitmap = rule.onNodeWithTag("line").captureToImage()

    private fun same(a: ImageBitmap, b: ImageBitmap): Boolean {
        val first = a.toPixelMap()
        val second = b.toPixelMap()
        return (0 until first.height).all { y -> (0 until first.width).all { x -> first[x, y] == second[x, y] } }
    }

    private fun ellipsized(text: String): Boolean = layoutOf(text).isLineEllipsized(0)

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.single()
    }
}
