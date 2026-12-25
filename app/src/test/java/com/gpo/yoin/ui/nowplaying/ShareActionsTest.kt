package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Save and Share while they work: no grey flash, and Save says it is saving only once that takes a while. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h200dp-mdpi")
class ShareActionsTest {

    @get:Rule
    val rule = createComposeRule()

    private var status by mutableStateOf(SaveStatus.Idle)
    private var sharing by mutableStateOf(false)

    private fun open() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.width(400.dp)) {
                    ShareActions(canSave = true, saveStatus = status, sharing = sharing, onSave = {}, onShare = {})
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun button(index: Int): SemanticsNodeInteraction = rule.onAllNodes(hasClickAction())[index]

    /** Inside Save's pill and inside Share's, clear of the words. */
    private fun colours(): Pair<Color, Color> = rule.onRoot().captureToImage().toPixelMap().let { it[24, 28] to it[230, 28] }

    /** Runs [frames] frames, the buttons' colour checked in each; what the Save button said. */
    private fun watch(frames: Int, rest: Pair<Color, Color>): Set<String> = buildSet {
        repeat(frames) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals("the buttons keep their colour, frame $it", rest, colours())
            listOf("Save", "Saving…", "Saved", "Try again").filterTo(this) { word ->
                rule.onAllNodesWithText(word, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun a_quick_save_goes_straight_to_saved() {
        open()
        val rest = colours()
        status = SaveStatus.Saving
        val saving = watch(6, rest)
        button(0).assertIsNotEnabled()
        status = SaveStatus.Saved
        val saved = watch(30, rest)
        assertTrue("never Saving: $saving $saved", "Saving…" !in saving + saved)
        assertTrue("$saved", "Saved" in saved)
        button(0).assertIsEnabled()
        assertEquals(0, rule.onAllNodesWithText("Save", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun a_slow_save_says_so() {
        open()
        val rest = colours()
        status = SaveStatus.Saving
        assertTrue("Saving…" !in watch(16, rest))
        assertTrue("Saving…" in watch(20, rest))
        status = SaveStatus.Failed
        assertTrue("Try again" in watch(30, rest))
        // Tried again: the word stays until the new save is slow or done.
        status = SaveStatus.Saving
        assertEquals(setOf("Try again"), watch(10, rest))
    }

    @Test
    fun share_keeps_its_colour_too() {
        open()
        val rest = colours()
        sharing = true
        watch(10, rest)
        button(1).assertIsNotEnabled()
        button(0).assertIsEnabled()
    }
}
