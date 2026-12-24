package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.unit.LayoutDirection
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

    /** The ground's column through the middle, edge to edge without the two blended rows; empty before it is drawn. */
    private fun PixelMap.groundColumn(): List<Color> =
        (0 until 400).map { this[206, it] }.filter { it.blue < 0.5f }.drop(2).dropLast(2)

    /** One colour from top to bottom: neither card's own edge shows inside the ground. */
    private fun assertOneColour(seen: List<PixelMap>) = seen.forEachIndexed { frame, map ->
        val column = map.groundColumn()
        fun spread(of: (Color) -> Float) = column.maxOf(of) - column.minOf(of)
        val spread = maxOf(spread { it.red }, spread { it.green }, spread { it.blue })
        assertTrue("frame $frame: no edge inside the ground, but $spread", spread < 0.02f)
    }

    @Test
    fun no_cards_own_edge_shows_inside_the_ground() {
        openCards()
        fun frames(count: Int) = List(count) {
            rule.mainClock.advanceTimeByFrame()
            shot().toPixelMap()
        }
        // The old card is smaller than the ground, then the new one is; then turned around half-way.
        tall = true
        val growing = frames(40)
        assertTrue("it was seen on the way", growing.any { it.cardHeight() in 160..320 })
        assertOneColour(growing)
        tall = false
        val shrinking = frames(40)
        assertTrue("it was seen on the way", shrinking.any { it.cardHeight() in 160..320 })
        assertOneColour(shrinking)
        tall = true
        assertOneColour(frames(6))
        tall = false
        assertOneColour(frames(40))
    }

    @Test
    fun a_card_larger_than_the_ground_goes_with_it_whole() {
        val pose = GroundPose(200f, 120f, 8f)
        assertEquals("a taller one", 1f / 3f, pose.fitOf(Size(200f, 360f)), 0.001f)
        assertEquals("a wider one", 0.5f, pose.fitOf(Size(400f, 120f)), 0.001f)
        assertEquals("a smaller one stays as it is", 1f, pose.fitOf(Size(100f, 60f)), 0f)
        assertEquals("not laid out yet", 1f, pose.fitOf(Size.Zero), 0f)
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
    fun another_tabs_thumbnails_come_with_their_own_ring() {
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
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithTag("${ShareThumbTagPrefix}${ShareLayout.NoteClipping.name}").assertCountEquals(0)
        assertEquals(below, rule.onNodeWithTag(SharePreviewBoxTag).getBoundsInRoot())
        rule.onNodeWithText("Save", useUnmergedTree = true).assertExists()
    }

    @Test
    fun a_thumbnail_on_its_way_out_takes_no_tap() {
        // Lyrics has four, a note three: over the fourth place there is only the one that leaves.
        val sheet = ShareSheetHarness(tab = ShareTab.Lyrics, layout = ShareLayout.LyricsClassic)
        rule.setContent { sheet.Content() }
        rule.waitForIdle()
        val last = sheet.lastThumb(ShareTab.Lyrics)
        val fourth = rule.onNodeWithTag("${ShareThumbTagPrefix}${last.name}")
        val bounds = fourth.getBoundsInRoot()
        fourth.performClick()
        rule.waitForIdle()
        assertEquals("at rest a tap there is a pick", listOf(last), sheet.picked)
        sheet.picked.clear()
        rule.mainClock.autoAdvance = false
        sheet.tab = ShareTab.Note
        sheet.layout = ShareLayout.NoteBig
        rule.waitForIdle()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("still there", bounds, fourth.getBoundsInRoot())
        val newest = rule.onNodeWithTag("${ShareThumbTagPrefix}${sheet.lastThumb(ShareTab.Note).name}").getBoundsInRoot()
        assertTrue("nothing over it: $newest", newest.right <= bounds.left)
        fourth.performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("on its way out it is none", emptyList<ShareLayout>(), sheet.picked)
    }

    @Test
    fun right_to_left_both_strips_keep_to_the_right() {
        val sheet = ShareSheetHarness(tab = ShareTab.Lyrics, layout = ShareLayout.LyricsClassic)
        rule.setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { sheet.Content() } }
        rule.waitForIdle()
        fun first(layout: ShareLayout) = rule.onNodeWithTag("${ShareThumbTagPrefix}${layout.name}").getBoundsInRoot()
        rule.mainClock.autoAdvance = false
        sheet.tab = ShareTab.Note
        sheet.layout = ShareLayout.NoteBig
        rule.waitForIdle()
        repeat(9) { rule.mainClock.advanceTimeByFrame() }
        val arriving = first(ShareLayout.NoteBig)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("it arrives where it stays", first(ShareLayout.NoteBig), arriving)
        assertTrue("at the right edge: $arriving", arriving.right > 380.dp)
    }

    @Test
    fun another_tone_leaves_the_thumbnails_as_sharp_as_they_were() {
        val sheet = ShareSheetHarness()
        sheet.format = LyricsShareFormat.Story
        rule.setContent { sheet.Content() }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        sheet.tone = ShareTone.Vivid
        rule.waitForIdle()
        val thumb = rule.onNodeWithTag("${ShareThumbTagPrefix}${ShareLayout.NoteBig.name}")
        val seen = List(30) {
            rule.mainClock.advanceTimeByFrame()
            thumb.captureToImage().toPixelMap().buffer.copyOf()
        }
        // When the copies below go, at most a blended pixel at the image's edge changes; coarse words would by over 200.
        val steps = seen.zipWithNext { a, b -> a.indices.maxOf { channelStep(a[it], b[it]) } }.filter { it > 0 }
        assertTrue("it faded: $steps", steps.size > 5)
        assertTrue("and did not snap at the end: $steps", steps.last() < 60)
    }

    private fun channelStep(a: Int, b: Int): Int =
        listOf(0, 8, 16).maxOf { abs(((a shr it) and 0xff) - ((b shr it) and 0xff)) }
}
