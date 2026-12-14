package com.gpo.yoin.ui.desktop

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Input that reaches the desktop shell from a desktop window (Pixel Tablet test, 2026-12-04):
 * - the title row lives in the window's caption bar, where Android takes every press (to drag the
 *   window) unless the app excludes the spot: each key reports a system gesture exclusion rect and the
 *   empty stretches between them don't;
 * - `adb shell input mouse` presses carry no button (buttonState 0): the score ring still holds and
 *   rates on them and the heart still likes, while a right click neither holds nor likes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-hdpi")
class DesktopCaptionInputTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var view: View
    private var holdRef: DesktopRateHoldState? = null

    @Test
    fun should_excludeEveryTitleKeyFromTheCaption_and_leaveTheGapsToTheWindowDrag() {
        rule.setContent {
            view = LocalView.current
            YoinTheme {
                Box(Modifier.width(1280.dp).height(DesktopShellMetrics.StripHeight).testTag(ROW)) {
                    DesktopTitleRow(
                        state = DesktopTitleRowState(
                            canGoBack = true,
                            canGoForward = false,
                            homeSelected = true,
                            librarySelected = false,
                            greeting = "Good evening",
                        ),
                        onBack = {},
                        onForward = {},
                        onHome = {},
                        onLibrary = {},
                        onSearch = {},
                        onShortcuts = {},
                        onSettings = {},
                        account = { Spacer(Modifier.size(32.dp).testTag(AVATAR)) },
                        captionControls = PaddingValues(0.dp),
                    )
                }
            }
        }
        rule.waitForIdle()
        val rects = rule.runOnIdle { view.systemGestureExclusionRects.map(::Rect) }
        fun DpRect.px(): Rect = with(rule.density) { Rect(left.roundToPx(), top.roundToPx(), right.roundToPx(), bottom.roundToPx()) }
        fun covered(bounds: Rect) = rects.any { it.contains(Rect(bounds).apply { inset(1, 1) }) }

        val keys = listOf("Back", "Forward", "Home", "Library", "Search songs, albums, notes", "Settings")
        for (key in keys) {
            val bounds = rule.onNodeWithContentDescription(key).getBoundsInRoot().px()
            assertTrue("$key at $bounds is not excluded from the caption: $rects", covered(bounds))
        }
        assertTrue("the account", covered(rule.onNodeWithTag(AVATAR).getBoundsInRoot().px()))
        // Between Forward and Home, and between search and the greeting: the window's to drag.
        val row = rule.onNodeWithTag(ROW).getBoundsInRoot().px()
        val forward = rule.onNodeWithContentDescription("Forward").getBoundsInRoot().px()
        val home = rule.onNodeWithContentDescription("Home").getBoundsInRoot().px()
        val gapX = (forward.right + home.left) / 2
        assertTrue(home.left - forward.right > 40)
        assertFalse("empty title-row space stays draggable", rects.any { it.contains(gapX, row.centerY()) })
    }

    @Test
    fun should_takeAPressWithNoButtonAsPrimary_but_notARightClick() {
        assertFalse(isSecondaryMousePress(PointerType.Mouse, PointerButtons(0)))
        assertFalse(isSecondaryMousePress(PointerType.Mouse, PointerButtons(MotionEvent.BUTTON_PRIMARY)))
        assertTrue(isSecondaryMousePress(PointerType.Mouse, PointerButtons(MotionEvent.BUTTON_SECONDARY)))
        assertTrue(isSecondaryMousePress(PointerType.Mouse, PointerButtons(MotionEvent.BUTTON_TERTIARY)))
        assertFalse(isSecondaryMousePress(PointerType.Touch, PointerButtons(0)))
    }

    @Test
    fun should_holdAndRate_when_anInjectedMousePressHasNoButton() {
        var rated by mutableStateOf<Float?>(null)
        var likes = 0
        var ringClicks = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            YoinTheme {
                Box(Modifier.size(400.dp)) {
                    // Room above the ring for the rising bar.
                    DesktopRateStack(
                        score = 9.2f,
                        liked = false,
                        hold = remember { DesktopRateHoldState() }.also { holdRef = it },
                        onToggleLike = { likes++ },
                        onRelease = { if (it is DesktopRateOutcome.Rated) rated = it.score },
                        onRingClick = { ringClicks++ },
                        modifier = Modifier.offset(200.dp, 300.dp),
                    )
                }
            }
        }
        frames(500L)
        val ring = rule.onNodeWithTag(DesktopBarTags.RING, useUnmergedTree = true).getBoundsInRoot()
        val origin = with(rule.density) { Offset(ring.left.toPx(), ring.top.toPx()) }
        fun at(x: Float, y: Float) = with(rule.density) { origin + Offset(x.dp.toPx(), y.dp.toPx()) }
        val g = DesktopRateGeometry

        // `adb shell input mouse motionevent DOWN / MOVE / UP`: a mouse, buttonState 0.
        val down = SystemClock.uptimeMillis()
        mouse(MotionEvent.ACTION_DOWN, down, at(14f, 14f), buttons = 0)
        frames(g.HOLD_MS + 150)
        assertTrue("the hold opened", runCatching { rule.onNodeWithTag(DesktopBarTags.RATE_BAR).fetchSemanticsNode() }.isSuccess)
        mouse(MotionEvent.ACTION_MOVE, down, at(30f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT), buttons = 0)
        frames(300L)
        mouse(MotionEvent.ACTION_UP, down, at(30f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT), buttons = 0)
        frames(600L)
        assertEquals(8.6f, rated)
        assertEquals(0, likes)

        assertFalse("the hold ended", holdRef?.open == true)
        assertFalse("the bar went away", runCatching { rule.onNodeWithTag(DesktopBarTags.RATE_BAR).fetchSemanticsNode() }.isSuccess)
        // A right click on the ring: no hold, no click; on the heart: no like.
        for (y in listOf(14f, g.HEART_TOP + 14f)) {
            val right = SystemClock.uptimeMillis()
            mouse(MotionEvent.ACTION_DOWN, right, at(14f, y), buttons = MotionEvent.BUTTON_SECONDARY)
            frames(g.HOLD_MS + 150)
            assertFalse(runCatching { rule.onNodeWithTag(DesktopBarTags.RATE_BAR).fetchSemanticsNode() }.isSuccess)
            mouse(MotionEvent.ACTION_UP, right, at(14f, y), buttons = 0)
            frames(600L)
        }
        assertEquals(0, likes)
        assertEquals(0, ringClicks)

        // A plain injected click on the heart likes; on the ring, it is the ring's click.
        val click = SystemClock.uptimeMillis()
        mouse(MotionEvent.ACTION_DOWN, click, at(14f, g.HEART_TOP + 14f), buttons = 0)
        frames(50L)
        mouse(MotionEvent.ACTION_UP, click, at(14f, g.HEART_TOP + 14f), buttons = 0)
        frames(600L)
        assertEquals(1, likes)
        val ringClick = SystemClock.uptimeMillis()
        mouse(MotionEvent.ACTION_DOWN, ringClick, at(14f, 14f), buttons = 0)
        frames(50L)
        mouse(MotionEvent.ACTION_UP, ringClick, at(14f, 14f), buttons = 0)
        frames(600L)
        assertEquals(1, ringClicks)
        assertEquals(8.6f, rated)
    }

    private fun frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            rule.mainClock.advanceTimeBy(50L)
            t += 50L
        }
    }

    /** Sends a mouse event the way `adb shell input mouse` does: TOOL_TYPE_MOUSE, SOURCE_MOUSE. */
    private fun mouse(action: Int, downTime: Long, at: Offset, buttons: Int) {
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val coords = MotionEvent.PointerCoords().apply {
            x = at.x
            y = at.y
            pressure = if (action == MotionEvent.ACTION_UP) 0f else 1f
            size = 1f
        }
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(props), arrayOf(coords),
            0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        rule.runOnUiThread {
            view.dispatchTouchEvent(event)
            // What the test's own input injection does: let the composition see the handler's writes.
            Snapshot.sendApplyNotifications()
        }
        event.recycle()
    }

    private companion object {
        const val ROW = "row"
        const val AVATAR = "avatar"
    }
}
