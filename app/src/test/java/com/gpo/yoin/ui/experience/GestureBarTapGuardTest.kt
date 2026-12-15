package com.gpo.yoin.ui.experience

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * YOI-89: a page scrolled under the gesture handle took the touch meant for the
 * handle as a tap. The guard over the bottom navigation-bar inset takes those
 * touches; the page above it works as before.
 */
@RunWith(RobolectricTestRunner::class)
class GestureBarTapGuardTest {
    @get:Rule
    val rule = createComposeRule()

    /** Pixel Tablet portrait's gesture bar, measured (ImeInsetsTest). */
    private val gestureBar = WindowInsets(bottom = 32.dp)

    /** A window: [page] under the guard, as YoinActivityRoot stacks them. */
    private fun window(insets: WindowInsets = gestureBar, page: @Composable () -> Unit) {
        rule.setContent {
            Box(Modifier.size(width = 200.dp, height = 400.dp).testTag(Host)) {
                page()
                GestureBarTapGuard(insets)
            }
        }
    }

    @Test
    fun should_notClickThePage_when_tappedInTheGestureBarStrip() {
        var taps = 0
        window { Box(Modifier.fillMaxSize().clickable { taps++ }) }

        rule.onNodeWithTag(Host).performTouchInput { click(Offset(centerX, bottom - 4.dp.toPx())) }
        rule.onNodeWithTag(Host).performTouchInput { click(Offset(centerX, bottom - 30.dp.toPx())) }
        rule.waitForIdle()

        assertEquals(0, taps)
    }

    @Test
    fun should_clickThePage_when_tappedJustAboveTheStrip() {
        var taps = 0
        window { Box(Modifier.fillMaxSize().clickable { taps++ }) }

        rule.onNodeWithTag(Host).performTouchInput { click(Offset(centerX, bottom - 34.dp.toPx())) }
        rule.onNodeWithTag(Host).performTouchInput { click(Offset(centerX, centerY)) }
        rule.waitForIdle()

        assertEquals(2, taps)
    }

    @Test
    fun should_clickThePage_when_thereIsNoBottomInset() {
        // Side navigation bar, hidden bars, or a window clear of the bar: the strip is 0 tall.
        var taps = 0
        window(insets = WindowInsets(0.dp)) { Box(Modifier.fillMaxSize().clickable { taps++ }) }

        rule.onNodeWithTag(Host).performTouchInput { click(Offset(centerX, bottom - 4.dp.toPx())) }
        rule.waitForIdle()

        assertEquals(1, taps)
    }

    @Test
    fun should_keepScrolling_when_aDragFromAboveMovesIntoTheStrip() {
        lateinit var scroll: ScrollState
        window { scroll = scrollingPage(initial = 600) }

        // Drag down from the middle of the page to inside the strip: the list scrolls back.
        rule.onNodeWithTag(Host).performTouchInput {
            swipe(start = Offset(centerX, 100.dp.toPx()), end = Offset(centerX, bottom - 4.dp.toPx()))
        }
        rule.waitForIdle()

        assertTrue("scrolled back from 600, was ${scroll.value}", scroll.value < 600)
    }

    @Test
    fun should_notScroll_when_aDragStartsInTheStrip() {
        // The system takes a swipe up from the handle; the page under it must not move as well.
        lateinit var scroll: ScrollState
        window { scroll = scrollingPage(initial = 0) }

        rule.onNodeWithTag(Host).performTouchInput {
            swipe(start = Offset(centerX, bottom - 4.dp.toPx()), end = Offset(centerX, 50.dp.toPx()))
        }
        rule.waitForIdle()

        assertEquals(0, scroll.value)
    }

    @Test
    fun should_addNothingForAccessibility() {
        rule.setContent { Box(Modifier.size(200.dp).testTag(Host)) { GestureBarTapGuard(gestureBar) } }

        rule.onNodeWithTag(Host).onChildren().fetchSemanticsNodes().let { assertEquals(emptyList<Any>(), it) }
    }

    @Composable
    private fun scrollingPage(initial: Int): ScrollState {
        val state = rememberScrollState(initial)
        Column(Modifier.fillMaxSize().verticalScroll(state)) {
            Spacer(Modifier.fillMaxWidth().height(2000.dp))
        }
        return state
    }

    private companion object {
        const val Host = "host"
    }
}
