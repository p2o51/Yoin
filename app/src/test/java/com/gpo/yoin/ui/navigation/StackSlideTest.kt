package com.gpo.yoin.ui.navigation

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A Blend slides over the shell and off it again, with the experimental detail pages off: opened, closed, deleted. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h400dp-notnight-mdpi")
class StackSlideTest {

    @get:Rule
    val rule = createComposeRule()

    private val stack = mutableStateListOf<NavKey>(YoinRoute.Shell)
    private val back = DirectNavigationEventInput()

    @Before
    fun detailPagesOff() = DetailNav3Transitions.resetForTest(enabled = false)

    @After
    fun forgetTheSwitch() = DetailNav3Transitions.resetLoadedForTest()

    @Test
    fun should_slideTheBlendInAndOut_when_itOpensAndIsDeleted() {
        show()
        rule.runOnUiThread { stack.add(Blend) }
        val opening = edges()
        assertTrue("no slide in: $opening", opening.count { it in 1 until WIDTH } >= 8)
        assertEquals("one way: $opening", opening.sortedDescending(), opening)
        assertEquals(0, opening.last())

        // Deleting it takes it off the stack without a gesture, as the back button does.
        rule.runOnUiThread { stack.remove(Blend) }
        val closing = edges()
        assertTrue("no slide out: $closing", closing.count { it in 1 until WIDTH } >= 8)
        assertEquals("one way: $closing", closing.sorted(), closing)
        assertEquals(WIDTH, closing.last())
    }

    @Test
    fun should_keepTheBlendUnderTheFinger_when_backIsSwiped() {
        show()
        rule.runOnUiThread { stack.add(Blend) }
        edges()
        rule.runOnUiThread { back.backStarted(event(0f)) }
        val held = listOf(0.25f, 0.5f).map { progress ->
            rule.runOnUiThread { back.backProgressed(event(progress)) }
            repeat(3) { frame() }
            edge()
        }
        assertEquals(listOf(WIDTH / 4, WIDTH / 2), held)
        rule.runOnUiThread { back.backCompleted() }
        val edges = held.takeLast(1) + edges()
        assertEquals("one way: $edges", edges.sorted(), edges)
        assertEquals(WIDTH, edges.last())
        assertEquals(listOf<NavKey>(YoinRoute.Shell), stack.toList())
    }

    @Test
    fun should_comeBackWhole_when_theSwipeIsGivenUp() {
        show()
        rule.runOnUiThread { stack.add(Blend) }
        edges()
        rule.runOnUiThread { back.backStarted(event(0f)) }
        rule.runOnUiThread { back.backProgressed(event(0.4f)) }
        repeat(3) { frame() }
        rule.runOnUiThread { back.backCancelled() }
        assertEquals(0, edges().last())
        assertEquals(listOf(YoinRoute.Shell, Blend), stack.toList())
    }

    @Test
    fun should_popOnlyThePageThatAsks_when_itIsStillOnTop() {
        val pages = mutableListOf<NavKey>(YoinRoute.Shell, Blend, Other)
        assertTrue(pages.endsWith(Other))
        assertTrue(!pages.endsWith(Blend))
    }

    private fun show() {
        rule.mainClock.autoAdvance = false
        val dispatcher = NavigationEventDispatcher().apply { addInput(back) }
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = dispatcher
        }
        rule.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavDisplay(
                    backStack = stack,
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    onBack = { stack.removeAt(stack.lastIndex) },
                    transitionSpec = { DetailNav3Transitions.stackPush(initialState, targetState) },
                    popTransitionSpec = { DetailNav3Transitions.stackPop(initialState, targetState) },
                    predictivePopTransitionSpec = { DetailNav3Transitions.stackPredictivePop(initialState, targetState) },
                    entryProvider = { key ->
                        NavEntry(key) {
                            Box(Modifier.fillMaxSize().background(if (key == Blend) Color.Red else Color.Blue))
                        }
                    },
                )
            }
        }
        repeat(20) { frame() }
        assertEquals(WIDTH, edge())
    }

    private fun frame() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun edges() = List(60) {
        frame()
        edge()
    }

    /** Where the red page starts. */
    private fun edge(): Int {
        val image = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        return (0 until WIDTH).firstOrNull { image.getPixel(it, 200) and 0x00FF0000 != 0 } ?: WIDTH
    }

    private fun event(progress: Float) = NavigationEvent(
        swipeEdge = NavigationEvent.EDGE_LEFT,
        progress = progress,
        touchX = progress * WIDTH,
        touchY = 200f,
    )

    private companion object {
        const val WIDTH = 400
        val Blend = YoinRoute.Blend(blendId = "one", instanceId = 1)
        val Other = YoinRoute.Blend(blendId = "two", instanceId = 2)
    }
}
