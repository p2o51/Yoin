package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Column
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.assertGlides
import com.gpo.yoin.ui.desktop.noteWriteBarSlot
import com.gpo.yoin.ui.framesOf
import com.gpo.yoin.ui.framesStillAskedForMs
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The write bar opening and closing in a slot that follows its height, and the stamp's realign glyph. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class NoteBarMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val song = NoteTarget(songId = "subsonic:m1", title = "Harbour Lights", artist = "Night QA Band")
    private lateinit var focus: FocusManager
    private var playhead by mutableStateOf(30_000L)
    private var compositions = 0

    private fun setBar(bar: NoteWriteBarState, inline: Boolean = false) {
        rule.setContent {
            focus = LocalFocusManager.current
            YoinTheme {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(modifier = Modifier.fillMaxWidth().noteWriteBarSlot(bar).testTag("slot")) {
                        SideEffect { compositions++ }
                        NoteWriteBar(
                            state = bar,
                            current = song,
                            positionMs = { playhead },
                            onSave = {},
                            filledAtRest = true,
                            inline = inline,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun slotHeight() = rule.onNodeWithTag("slot").getUnclippedBoundsInRoot().run { (bottom - top).value }

    private fun stamp(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun open(bar: NoteWriteBarState, inline: Boolean = false) {
        setBar(bar, inline)
        rule.onNode(hasSetTextAction()).performClick()
        rule.waitForIdle()
        assertTrue(bar.open)
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun should_growTheSlotInLayoutOnly_when_theBarOpens() {
        val bar = NoteWriteBarState(NoteDraftState())
        setBar(bar)
        rule.mainClock.autoAdvance = false
        rule.onNode(hasSetTextAction()).performClick()
        compositions = 0
        val heights = rule.framesOf(frames = 60) { slotHeight() }
        assertTrue("opens: $heights", heights.last() > 90f)
        assertGlides(heights, travel = heights.last() - heights.first())
        assertTrue("composed $compositions times", compositions <= 3)
    }

    @Test
    fun should_simplyStandOpen_when_wordsWereWaiting() {
        rule.mainClock.autoAdvance = false
        val bar = NoteWriteBarState(NoteDraftState(NoteDraft(text = "half a thought", anchorMs = 1L, target = song)))
        setBar(bar)
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        val heights = rule.framesOf(frames = 30) { slotHeight() }
        assertTrue(heights.first() > 90f)
        assertEquals(1, heights.distinct().size)
    }

    @Test
    fun should_keepTheMomentInPlaceAndLetTheKeysFade_when_theBarCloses() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar)
        val restTop = stamp("0:30").top.value
        val save = rule.onNodeWithText("Save").getUnclippedBoundsInRoot()

        rule.runOnUiThread { focus.clearFocus() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertFalse(bar.open)
        // Still drawn, out of TalkBack's reach, and a tap on it does nothing.
        rule.onNodeWithTag(NoteWriteBarKeysLeavingTag, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Save").assertDoesNotExist()
        rule.onRoot().performTouchInput {
            click(Offset(((save.left + save.right) / 2).toPx(), ((save.top + save.bottom) / 2).toPx() - 4.dp.toPx()))
        }
        rule.mainClock.advanceTimeByFrame()
        assertFalse(bar.open)

        val tops = rule.framesOf(frames = 60) { stamp("0:30").top.value }
        tops.forEach { assertEquals("the moment stays: $tops", restTop, it, 1f) }
        rule.onNodeWithTag(NoteWriteBarKeysLeavingTag, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(56f, slotHeight(), 0.5f)
        assertEquals("a frame is still asked for", 0L, rule.framesStillAskedForMs())
    }

    /** How far the darkest and the lightest pixel of an area lie apart: what is drawn on its one ground. */
    private fun contrast(frame: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Int {
        val px = rule.density.density
        val lights = ((top * px).toInt() until (bottom * px).toInt()).flatMap { y ->
            ((left * px).toInt() until (right * px).toInt()).map { x -> frame.getPixel(x, y) shr 8 and 0xFF }
        }
        return lights.max() - lights.min()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_letOneGoBeforeTheOtherComes_when_theInlineBarHandsSaveToThePencil() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar, inline = true)
        val pill = rule.onNodeWithText("Save").getUnclippedBoundsInRoot()
        val end = pill.right.value
        val middle = (pill.top.value + pill.bottom.value) / 2

        // Save's words, and the pencil where it lies in the pill's empty end.
        fun look(): Pair<Int, Int> {
            // Twice: a layer made in this very frame only shows in the second.
            rule.rootBitmap()
            val frame = rule.rootBitmap()
            return contrast(frame, pill.left.value + 16f, middle - 6f, end - 24f, middle + 6f) to
                contrast(frame, end - 15f, middle - 4f, end - 6f, middle + 4f)
        }
        fun frames(count: Int) = buildList {
            rule.waitForIdle()
            repeat(count) {
                rule.mainClock.advanceTimeByFrame()
                add(look())
            }
        }

        val (save, none) = look()
        assertTrue("Save is there alone: $save, $none", save > 40 && none <= 2)

        rule.runOnUiThread { focus.clearFocus() }
        val closing = frames(40)
        val pencil = closing.last().second
        assertTrue("the pencil is there alone: $closing", pencil > 40 && closing.last().first <= 2)
        val saves = closing.map { it.first }
        assertTrue("Save goes and stays gone: $saves", saves.zipWithNext { a, b -> b - a }.max() <= 2)
        assertTrue("Save fades over frames: $saves", saves.count { it > save * 0.05f && it < save * 0.95f } >= 2)
        fun neverBoth(frames: List<Pair<Int, Int>>) = frames.forEach { (s, p) ->
            assertTrue("both to be seen: $s of $save, $p of $pencil in $frames", minOf(s / save.toFloat(), p / pencil.toFloat()) < 0.1f)
        }
        neverBoth(closing)

        // Open, closed again and turned round after three frames.
        rule.onNode(hasSetTextAction()).performClick()
        neverBoth(frames(40))
        rule.runOnUiThread { focus.clearFocus() }
        val leaving = frames(3)
        rule.onNode(hasSetTextAction()).performClick()
        val back = frames(40)
        neverBoth(leaving + back)
        assertTrue("Save comes back from where it was: $leaving, $back", back.first().first < save * 0.9f)
        assertEquals("Save as before: $back", save.toFloat(), back.last().first.toFloat(), 2f)
        assertTrue(bar.open)
    }

    @Test
    fun should_letSaveFadeAtTheLinesEnd_when_theInlineBarCloses() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar, inline = true)
        val restTop = stamp("0:30").top.value
        rule.onNodeWithText("Save").assertExists()

        rule.runOnUiThread { focus.clearFocus() }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertFalse(bar.open)
        rule.onNodeWithTag(NoteWriteBarKeysLeavingTag, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Save").assertDoesNotExist()

        val tops = rule.framesOf(frames = 60) { stamp("0:30").top.value }
        tops.forEach { assertEquals("the moment stays: $tops", restTop, it, 1f) }
        rule.onNodeWithTag(NoteWriteBarKeysLeavingTag, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun should_handTheKeysBack_when_reopenedOnTheWay() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar)
        rule.runOnUiThread { focus.clearFocus() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasSetTextAction()).performClick()
        rule.mainClock.advanceTimeBy(800L)
        assertTrue(bar.open)
        rule.onNodeWithText("Save").assertExists()
        rule.onNodeWithTag(NoteWriteBarKeysLeavingTag, useUnmergedTree = true).assertDoesNotExist()
        assertTrue(slotHeight() > 90f)
    }

    @Test
    fun should_stayOpenAndFocused_when_saved() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar)
        rule.onNode(hasSetTextAction()).performTextInput("a line")
        repeat(20) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Save").performClick()
        repeat(20) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("", bar.draftState.draft.text)
        assertTrue(bar.open && bar.focused)
        rule.onNodeWithText("Save").assertExists()
    }

    @Test
    fun should_openTheGlyphsRoomOnce_when_theFirstLetterIsTypedAfterTheMomentWentBy() {
        val bar = NoteWriteBarState(NoteDraftState())
        open(bar)
        playhead = 34_000L
        repeat(5) { rule.mainClock.advanceTimeByFrame() }

        rule.onNode(hasSetTextAction()).performTextInput("a")
        var gap = Float.NaN
        val lefts = rule.framesOf(frames = 60) {
            val moment = stamp("0:30")
            // The words follow the moment, a constant way behind.
            val field = rule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot().left.value
            if (gap.isNaN()) gap = field - moment.right.value
            assertEquals(gap, field - moment.right.value, 1f)
            moment.left.value
        }
        assertGlides(lefts, travel = 22f)
    }

    @Test
    fun should_growFromWhereTheWordsBegin_when_theLayoutRunsRightToLeft() {
        var active by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                YoinTheme {
                    NoteLine(
                        stamp = "0:12",
                        text = "Bass walks up",
                        isActive = active,
                        emphasis = NoteLineEmphasis.Glance,
                        interactive = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        active = true
        val rights = rule.framesOf(frames = 60) { rule.onNodeWithText("Bass walks up").fetchSemanticsNode().boundsInRoot.right }
        // The row itself grows out to its full width; the words' first edge only ever goes with it.
        assertTrue("jumps inward: $rights", rights.zipWithNext { a, b -> b - a }.min() >= -1f)
        assertTrue("goes with the row: $rights", rights.last() > rights.first())
    }

    // Real text: the stand-in one is as wide in every size.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_growTheWordsInsteadOfJumping_when_aGlanceLineBecomesCurrent() {
        var active by mutableStateOf(false)
        rule.setContent {
            YoinTheme {
                NoteLine(
                    stamp = "0:12",
                    text = "Bass walks up",
                    isActive = active,
                    emphasis = NoteLineEmphasis.Glance,
                    interactive = false,
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun height() = rule.onNodeWithText("Bass walks up").fetchSemanticsNode().boundsInRoot.height
        val small = height()
        active = true
        val heights = rule.framesOf(frames = 60) { height() }
        // The larger style lands in one frame; what is drawn may only have begun to grow.
        assertTrue("jumps: $heights", heights.zipWithNext { a, b -> b - a }.max() <= small * 0.08f)
        assertTrue("grows: $heights", heights.last() > small * 1.2f)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun should_moveTheNotesBelowWithTheWords_when_theGlanceLineChanges() {
        var active by mutableStateOf(false)
        val words = "The harmony moves from left to right"
        rule.setContent {
            YoinTheme {
                Column {
                    NoteLine(stamp = "0:12", text = words, isActive = active, emphasis = NoteLineEmphasis.Glance, interactive = false)
                    NoteLine(stamp = "0:48", text = "below", isActive = false, emphasis = NoteLineEmphasis.Glance, interactive = false)
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun change(to: Boolean) {
            active = to
            val widths = mutableListOf<Float>()
            val tops = rule.framesOf(frames = 60) {
                widths += rule.onNodeWithText(words).fetchSemanticsNode().boundsInRoot.width
                rule.onNodeWithText("below").getUnclippedBoundsInRoot().top.value
            }
            val travel = tops.last() - tops.first()
            assertTrue("another line height: $tops", if (to) travel > 2f else travel < -2f)
            assertGlides(tops, travel = travel, maxStep = 0.35f)
            assertGlides(widths, travel = widths.last() - widths.first(), maxStep = 0.35f)
        }
        change(to = true)
        change(to = false)
    }
}
