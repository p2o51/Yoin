package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The share preview from one card to another: one card all the way, nothing of the sheet through it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-mdpi")
class SharePreviewSwapTest {

    @get:Rule
    val rule = createComposeRule()

    /** Two plain cards on a blue sheet; no card has any blue. */
    private var tall by mutableStateOf(false)

    private fun openCards() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().background(Color.Blue)) {
                    SharePreviewSwap(
                        target = tall,
                        tone = ShareTone.Soft,
                        ground = if (tall) Color.Green else Color.Red,
                        format = { if (it) LyricsShareFormat.Story else LyricsShareFormat.Card },
                        layers = mutableMapOf(),
                        maxHeight = 400.dp,
                        maxScale = 1f,
                        label = "test",
                    ) { shown, _, _, modifier ->
                        Box(modifier.size(200.dp, if (shown) 360.dp else 120.dp).background(if (shown) Color.Green else Color.Red))
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun shot(): ImageBitmap = rule.onRoot().captureToImage()

    /** The card's height through the preview's middle. */
    private fun PixelMap.cardHeight(): Int = (0 until 400).count { this[206, it].blue < 0.5f }

    @Test
    fun the_card_grows_in_one_go_and_never_shows_the_sheet() {
        openCards()
        tall = true
        val seen = List(40) {
            rule.mainClock.advanceTimeByFrame()
            shot().toPixelMap()
        }
        val middle = seen.map { it[206, 200] }
        assertTrue("the sheet never shows through the card: $middle", middle.all { it.blue < 0.15f })
        val heights = seen.map { it.cardHeight() }
        assertEquals("one way, no overshoot: $heights", heights.sorted(), heights)
        assertTrue("it starts at the old card: $heights", heights.first() in 118..180)
        assertEquals(360, heights.last())
        // It moves from the first frames on.
        assertTrue("no dead frames: $heights", heights[4] > 125)
    }

    @Test
    fun picked_back_half_way_it_turns_around_without_a_jump() {
        openCards()
        tall = true
        val heights = mutableListOf(120)
        repeat(6) {
            rule.mainClock.advanceTimeByFrame()
            heights += shot().toPixelMap().cardHeight()
        }
        tall = false
        repeat(40) {
            rule.mainClock.advanceTimeByFrame()
            heights += shot().toPixelMap().cardHeight()
        }
        heights.zipWithNext { a, b -> assertTrue("no jump: $heights", abs(a - b) < 60) }
        assertTrue("it had grown: $heights", heights.max() > 200)
        assertEquals(120, heights.last())
        rule.onAllNodesWithTag(SharePreviewTag, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun once_landed_it_is_the_plain_card_and_asks_for_no_more_frames() {
        val sheet = ShareSheetHarness()
        var fresh by mutableIntStateOf(0)
        rule.setContent { key(fresh) { sheet.Content() } }
        rule.waitForIdle()
        val start = rule.mainClock.currentTime
        sheet.layout = ShareLayout.NoteTimeline
        sheet.format = LyricsShareFormat.Story
        rule.waitForIdle()
        val took = rule.mainClock.currentTime - start
        assertTrue("it is done in time: $took ms", took < 900)
        val landed = rule.onNodeWithTag(SharePreviewBoxTag).captureToImage().toPixelMap()
        fresh++
        rule.waitForIdle()
        val plain = rule.onNodeWithTag(SharePreviewBoxTag).captureToImage().toPixelMap()
        assertTrue("the same picture as a sheet that just opened", landed.buffer.contentEquals(plain.buffer))
    }

    @Test
    fun saved_in_the_middle_of_it_the_image_is_the_whole_new_card() {
        val sheet = ShareSheetHarness()
        rule.setContent { sheet.Content() }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        sheet.layout = ShareLayout.NoteTimeline
        rule.waitForIdle()
        // While the new card is still invisible in the preview.
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        shot()
        val layer = sheet.layers[ShareLayout.NoteTimeline to LyricsShareFormat.Card]
        val image = runBlocking { layer?.exportImage() }
        assertNotNull("there is an image to save", image)
        val early = image!!.toPixelMap()
        assertEquals("opaque", 1f, early[early.width / 2, 4].alpha)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        shot()
        val late = runBlocking { layer!!.exportImage() }!!.toPixelMap()
        assertTrue("and it is the one saved at rest", early.buffer.contentEquals(late.buffer))
    }

    @Test
    fun the_card_that_leaves_keeps_its_own_tone() {
        // The note opens on Soft, About on Mist: nothing was picked by hand.
        val sheet = ShareSheetHarness()
        rule.setContent { sheet.Content() }
        rule.waitForIdle()
        fun ground(layout: ShareLayout) = runBlocking {
            sheet.layers.getValue(layout to LyricsShareFormat.Card).exportImage()
        }!!.toPixelMap()[8, 8]
        shot()
        val before = ground(ShareLayout.NoteBig)
        rule.mainClock.autoAdvance = false
        sheet.tab = ShareTab.About
        sheet.layout = ShareLayout.AboutReceipt
        repeat(5) {
            rule.mainClock.advanceTimeByFrame()
            shot()
            assertEquals("frame $it", before, ground(ShareLayout.NoteBig))
        }
    }

    @Test
    fun another_tabs_thumbnails_come_with_their_own_ring_and_the_old_ones_take_no_taps() {
        val sheet = ShareSheetHarness(layout = ShareLayout.NoteClipping)
        rule.setContent { sheet.Content() }
        rule.waitForIdle()
        val below = rule.onNodeWithTag(SharePreviewBoxTag).getBoundsInRoot()
        rule.mainClock.autoAdvance = false
        sheet.tab = ShareTab.Lyrics
        sheet.layout = ShareLayout.LyricsClassic
        rule.waitForIdle()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithTag("${ShareThumbTagPrefix}${ShareLayout.NoteClipping.name}").assertIsSelected()
        rule.onNodeWithTag("${ShareThumbTagPrefix}${ShareLayout.LyricsClassic.name}").assertIsSelected()
        assertEquals("nothing below moves", below, rule.onNodeWithTag(SharePreviewBoxTag).getBoundsInRoot())
        rule.onNodeWithTag("${ShareThumbTagPrefix}${ShareLayout.NoteTimeline.name}").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("a leaving thumbnail is not a pick: ${sheet.picked}", sheet.picked.none { it.tab == ShareTab.Note })
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithTag("${ShareThumbTagPrefix}${ShareLayout.NoteClipping.name}").assertCountEquals(0)
        assertEquals(below, rule.onNodeWithTag(SharePreviewBoxTag).getBoundsInRoot())
        rule.onNodeWithText("Save", useUnmergedTree = true).assertExists()
    }
}
