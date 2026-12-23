package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutRevealTest {
    @get:Rule
    val rule = createComposeRule()

    private var generating by mutableStateOf(true)

    private fun reveal(profile: MotionProfile = MotionProfile.Full, startGenerating: Boolean = true) {
        generating = startGenerating
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme(darkTheme = false) {
                    AboutReveal(
                        generating = generating,
                        placeholder = {
                            AboutPlaceholderLines(
                                lines = 3,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        },
                    ) { Text("The paragraph") }
                }
            }
        }
    }

    @Test
    fun should_holdTheTextsPlace_when_theAiIsWriting() {
        reveal()

        rule.onNodeWithContentDescription("Gemini is writing…").assertIsDisplayed()
        rule.onNodeWithText("The paragraph").assertDoesNotExist()
    }

    @Test
    fun should_handOverToTheText_when_itArrives() {
        reveal()

        generating = false
        rule.waitForIdle()

        rule.onNodeWithText("The paragraph").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gemini is writing…").assertDoesNotExist()
    }

    @Test
    fun should_bringThePlaceholderBack_when_regenerating() {
        reveal(startGenerating = false)
        rule.onNodeWithText("The paragraph").assertIsDisplayed()

        generating = true
        rule.waitForIdle()

        rule.onNodeWithContentDescription("Gemini is writing…").assertIsDisplayed()
        rule.onNodeWithText("The paragraph").assertDoesNotExist()
    }

    /** 300 dp of ink going to a 60 dp placeholder and back: wherever the block ends early, the ink has gone out by there. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_endInASoftEdge_when_theBlockIsShorterThanTheTextInIt() {
        generating = false
        rule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                AboutReveal(
                    generating = generating,
                    placeholder = { Box(modifier = Modifier.fillMaxWidth().height(60.dp)) },
                    modifier = Modifier.testTag("block"),
                ) { Box(modifier = Modifier.fillMaxWidth().height(300.dp).background(Color.Black)) }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun height() = rule.onNodeWithTag("block").getUnclippedBoundsInRoot().run { (bottom - top).value }

        fun check(frames: Int): Int = (0 until frames).count {
            rule.mainClock.advanceTimeByFrame()
            val height = height()
            val cut = height < 298f && height > 1f
            if (cut) {
                // One pixel per dp here: the last row of the block.
                val light = rule.rootBitmap().getPixel(200, height.toInt() - 1) and 0xFF
                assertTrue("cut at $height through ink of ${255 - light}", light > 190)
            }
            cut
        }
        generating = true
        rule.waitForIdle()
        assertTrue(check(frames = 9) >= 3)
        // Turned round on the way.
        generating = false
        rule.waitForIdle()
        check(frames = 60)
        assertEquals(300f, height(), 0f)
        assertEquals("whole again", 0, rule.rootBitmap().getPixel(200, 299) and 0xFF)
    }

    /** A tall text on the right taking over from a short placeholder on the left: row by row, one goes as the other comes. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_letTheLinesGoWhereTheTextComes_when_theTextIsMuchTaller() {
        rule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                AboutReveal(
                    generating = generating,
                    placeholder = { Box(modifier = Modifier.width(100.dp).height(60.dp).background(Color.Black)) },
                ) {
                    Box(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                        Box(modifier = Modifier.offset(x = 200.dp).width(100.dp).height(300.dp).background(Color.Black))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        /** Frames in which a row shows both sides in part. */
        fun check(frames: Int): Int = (0 until frames).count {
            rule.mainClock.advanceTimeByFrame()
            val frame = rule.rootBitmap()
            val rows = (8..52 step 4).map { y ->
                (255 - (frame.getPixel(50, y) and 0xFF)) to (255 - (frame.getPixel(250, y) and 0xFF))
            }
            rows.forEach { (line, text) -> assertTrue("line and text both there: $rows", line + text <= 255 + 25) }
            rows.any { (line, text) -> line in 40..215 && text in 40..215 }
        }
        generating = false
        rule.waitForIdle()
        assertTrue(check(frames = 40) >= 3)
        assertEquals("the text is all there", 255, 255 - (rule.rootBitmap().getPixel(250, 30) and 0xFF))
        generating = true
        rule.waitForIdle()
        check(frames = 40)
    }

    @Test
    fun should_crossfade_when_motionIsReduced() {
        reveal(profile = MotionProfile.AdaptiveReduced)

        generating = false
        rule.waitForIdle()

        rule.onNodeWithText("The paragraph").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gemini is writing…").assertDoesNotExist()
    }
}
