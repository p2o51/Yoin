package com.gpo.yoin.ui.navigation

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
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

    @Test
    fun should_openOneBlend_when_theShellIsTappedTwice() {
        show()
        // Both taps in one frame, before anything has been drawn again.
        rule.runOnUiThread { repeat(2) { stack.pushOverShell(YoinRoute.Blend("one", instanceId = it + 1L)) } }
        assertEquals(listOf(YoinRoute.Shell, Blend), stack.toList())
    }

    @Test
    fun should_takeTapsOnlyOnTheTopPage_when_pagesSlide() {
        show()
        tap(10)
        assertEquals(listOf<NavKey>(YoinRoute.Shell), tapped)
        rule.runOnUiThread { stack.add(Blend) }
        slideTo { it in 100..300 }
        tap(10)
        assertEquals("the shell beneath", listOf<NavKey>(YoinRoute.Shell), tapped)
        tap(390)
        assertEquals("the page coming in", listOf(YoinRoute.Shell, Blend), tapped)
        edges()

        rule.runOnUiThread { stack.remove(Blend) }
        slideTo { it in 100..300 }
        tap(390)
        assertEquals("the page that was closed", listOf(YoinRoute.Shell, Blend), tapped)
        tap(10)
        assertEquals("the shell again", listOf(YoinRoute.Shell, Blend, YoinRoute.Shell), tapped)
    }

    @Test
    fun should_changePlacesWithoutASlide_when_motionIsReduced() {
        show(reduced = true)
        rule.runOnUiThread { stack.add(Blend) }
        val opening = edges()
        assertTrue("no slide in: $opening", opening.all { it == 0 || it == WIDTH })
        assertEquals(0, opening.last())
        rule.runOnUiThread { stack.remove(Blend) }
        val closing = edges()
        assertTrue("no slide out: $closing", closing.all { it == 0 || it == WIDTH })
        assertEquals(WIDTH, closing.last())
    }

    @Test
    fun should_castItsShadowOnTheShell_when_readingRightToLeft() {
        show(direction = LayoutDirection.Rtl)
        rule.runOnUiThread { stack.add(Blend) }
        val edge = slideTo { it in 100..300 }
        val image = image()
        fun blue(x: Int) = image.getPixel(x, 200) and 0xFF
        assertTrue("beside ${blue(edge - 2)}, further off ${blue(edge - 40)}", blue(edge - 2) < blue(edge - 40) - 20)
    }

    private val tapped = mutableListOf<NavKey>()

    private fun tap(x: Int) = rule.onRoot().performTouchInput { click(Offset(x.toFloat(), 200f)) }

    private fun slideTo(there: (Int) -> Boolean): Int {
        repeat(60) {
            frame()
            edge().let { if (there(it)) return it }
        }
        error("the page never got there")
    }

    private fun show(reduced: Boolean = false, direction: LayoutDirection = LayoutDirection.Ltr) {
        rule.mainClock.autoAdvance = false
        val dispatcher = NavigationEventDispatcher().apply { addInput(back) }
        val owner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = dispatcher
        }
        rule.setContent {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalLayoutDirection provides direction,
            ) {
                NavDisplay(
                    backStack = stack,
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    onBack = { stack.removeAt(stack.lastIndex) },
                    transitionSpec = { DetailNav3Transitions.stackPush(initialState, targetState, reduced) },
                    popTransitionSpec = { DetailNav3Transitions.stackPop(initialState, targetState, reduced) },
                    predictivePopTransitionSpec = {
                        DetailNav3Transitions.stackPredictivePop(initialState, targetState, reduced)
                    },
                    entryProvider = { key ->
                        NavEntry(key) {
                            StackPage(stack, key) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .nav3SlideEdgeShadow()
                                        .background(if (key == Blend) Color.Red else Color.Blue)
                                        .clickable(interactionSource = null, indication = null) { tapped += key },
                                )
                            }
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
        val image = image()
        return (0 until WIDTH).firstOrNull { image.getPixel(it, 200) and 0x00FF0000 != 0 } ?: WIDTH
    }

    private fun image() = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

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
