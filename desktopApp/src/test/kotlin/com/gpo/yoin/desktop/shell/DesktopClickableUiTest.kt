package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.theme.DesktopStateLayer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YOI-61: [desktopClickable] acts on the press, tells a double-click by the click count without holding the first
 * click back, keeps commits on the release, leaves the secondary button to the menu, and takes the keyboard.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopClickableUiTest {
    private val tag = "key"

    private fun clickTest(block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(200, 200) { block() }

    /** Composes, then stops the clock: whatever happens next happens without a frame or a timeout passing. */
    private fun DesktopComposeUiTest.frozen() {
        waitForIdle()
        mainClock.autoAdvance = false
    }

    @Test
    fun thePressActsAtOnce_beforeTheReleaseAndWithoutTheClockMoving() = clickTest {
        var clicks = 0
        setContent { Box(Modifier.size(80.dp).testTag(tag).desktopClickable { clicks++ }) }
        frozen()
        val t0 = mainClock.currentTime
        onNodeWithTag(tag).performMouseInput { moveTo(center); press() }
        assertEquals(1, clicks, "acted on the press")
        assertTrue(mainClock.currentTime - t0 < 100, "no timeout waited for (the injector's own frame only)")
        onNodeWithTag(tag).performMouseInput { release() }
        assertEquals(1, clicks, "the release adds nothing")
    }

    @Test
    fun aDoubleClickIsToldByTheClickCount_theFirstClickIsNeverDelayed() = clickTest {
        var single = 0
        var double = 0
        setContent { Box(Modifier.size(80.dp).testTag(tag).desktopClickable(onDoubleClick = { double++ }) { single++ }) }
        frozen()
        val t0 = mainClock.currentTime
        onNodeWithTag(tag).performMouseInput { moveTo(center); press() }
        // combinedClickable would hold this click for doubleTapTimeoutMillis (300 ms on desktop) before calling it.
        assertEquals(1, single, "click 1 acts at once although a double-click is possible")
        assertEquals(0, double)
        assertTrue(mainClock.currentTime - t0 < 100, "nothing waited for a second click (doubleTapTimeoutMillis is 300)")
        onNodeWithTag(tag).performMouseInput { release(); advanceEventTime(80); press() }
        assertEquals(1, double, "click 2 of the run is the double-click, on its press")
        assertEquals(1, single, "click 2 isn't also a click")
        onNodeWithTag(tag).performMouseInput { release(); advanceEventTime(1_000); press(); release() }
        assertEquals(2, single, "a press long after starts a new run: a single click again")
        assertEquals(1, double)
    }

    @Test
    fun aCommitActsOnTheRelease_andNotWhenDraggedOff() = clickTest {
        var clicks = 0
        setContent { Box(Modifier.size(80.dp).testTag(tag).desktopClickable(fire = ClickFire.Release) { clicks++ }) }
        frozen()
        onNodeWithTag(tag).performMouseInput { moveTo(center); press() }
        assertEquals(0, clicks, "nothing on the press")
        onNodeWithTag(tag).performMouseInput { release() }
        assertEquals(1, clicks, "acted on the release")
        onNodeWithTag(tag).performMouseInput { moveTo(center); press(); moveTo(Offset(width * 3f, height * 3f)); release() }
        assertEquals(1, clicks, "a release off the control cancels, as an NSButton")
    }

    @Test
    fun theSecondaryButtonIsLeftToTheMenu() = clickTest {
        var clicks = 0
        setContent { Box(Modifier.size(80.dp).testTag(tag).desktopClickable { clicks++ }) }
        frozen()
        onNodeWithTag(tag).performMouseInput { moveTo(center); press(MouseButton.Secondary); release(MouseButton.Secondary) }
        assertEquals(0, clicks)
    }

    @Test
    fun itIsAButtonForVoiceOverAndTakesReturn() = clickTest {
        var clicks = 0
        setContent { Box(Modifier.size(80.dp).testTag(tag).desktopClickable { clicks++ }) }
        waitForIdle()
        val node = onNodeWithTag(tag)
        assertEquals(Role.Button, node.fetchSemanticsNode().config[SemanticsProperties.Role])
        node.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, clicks, "VoiceOver's press")
        node.requestFocus()
        node.performKeyInput { pressKey(Key.Enter) }
        assertEquals(2, clicks, "Return on the focused control")
    }

    @Test
    fun hoverAndPressTintAtOnce_eightThenTwelvePercent() = clickTest {
        setContent {
            CompositionLocalProvider(LocalContentColor provides Color.Black) {
                Box(Modifier.size(80.dp).testTag(tag).background(Color.White).desktopClickable(indication = DesktopStateLayer) {})
            }
        }
        waitForIdle()
        fun DesktopComposeUiTest.grey(): Int {
            val img = onNodeWithTag(tag).captureToImage().toAwtImage()
            return img.getRGB(img.width / 2, img.height / 2) and 0xFF
        }
        assertEquals(255, grey(), "no layer at rest")
        onNodeWithTag(tag).performMouseInput { moveTo(center) }
        mainClock.advanceTimeByFrame()
        val hovered = grey()
        assertTrue(abs(hovered - (255 * (1 - DesktopStateLayer.HOVER_ALPHA)).toInt()) <= 2, "hover: the content colour at 8 % in the next frame ($hovered)")
        onNodeWithTag(tag).performMouseInput { press() }
        mainClock.advanceTimeByFrame()
        val pressed = grey()
        assertTrue(abs(pressed - (255 * (1 - DesktopStateLayer.PRESS_ALPHA)).toInt()) <= 2, "press: 12 % in the next frame ($pressed)")
        onNodeWithTag(tag).performMouseInput { release() }
        mainClock.advanceTimeByFrame()
        assertEquals(hovered, grey(), "back to the hover layer in the next frame, no fade")
    }
}
