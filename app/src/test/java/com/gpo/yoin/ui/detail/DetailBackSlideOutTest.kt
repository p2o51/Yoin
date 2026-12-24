package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A detail page closes by sliding out to the right, opaque (owner 2026-12-22: the fade it closed with showed its
 * cover and the one beneath at once). Frame by frame over the real back controller: the page is red, what it
 * covers is blue, and a mix of the two would be the page showing through.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h852dp-notnight-mdpi")
class DetailBackSlideOutTest {
    private var durationScale = 1f

    @get:Rule
    val rule = createComposeRule(
        effectContext = object : MotionDurationScale {
            override val scaleFactor: Float get() = durationScale
        },
    )

    private lateinit var dispatcher: OnBackPressedDispatcher
    private lateinit var back: DetailBackCollapseState
    private var finishes = 0

    @Test
    fun should_slideOutWhole_when_theBackKeyIsPressed() {
        open()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        val frames = framesUntilFinished()

        assertSlidOut(frames)
        frames.forEach { frame ->
            assertEquals("the page keeps its full height", Height, frame.pageHeight.takeIf { frame.left < Width } ?: Height)
        }
    }

    @Test
    fun should_slideOutTheSameWay_when_thePagesOwnArrowIsTapped() {
        open()
        rule.runOnUiThread { back.requestBack() }

        assertSlidOut(framesUntilFinished())
    }

    @Test
    fun should_carryOnFromTheFinger_when_aLeftEdgeGestureCommits() = commitsFrom(BackEventCompat.EDGE_LEFT)

    @Test
    fun should_carryOnFromTheFinger_when_aRightEdgeGestureCommits() = commitsFrom(BackEventCompat.EDGE_RIGHT)

    private fun commitsFrom(edge: Int) {
        open()
        drag(edge)
        val held = shot()
        assertTrue("the gesture shrinks the page: $held", held.pageHeight < Height)

        rule.runOnUiThread { dispatcher.onBackPressed() }
        val frames = framesUntilFinished()

        // The first frame after the release has not jumped, and the page leaves at the size it was let go at.
        assertTrue("jumped from $held to ${frames.first()}", frames.first().left - held.left in 0..Width / 8)
        frames.filter { it.left < Width - 40 }.forEach { frame ->
            assertTrue("resized from $held to $frame", abs(frame.pageHeight - held.pageHeight) <= 2)
        }
        assertSlidOut(frames)
    }

    @Test
    fun should_comeBackToRest_when_theGestureIsCancelled_andStillCloseAfterwards() {
        open()
        drag(BackEventCompat.EDGE_LEFT)
        assertTrue(shot().pageHeight < Height)
        rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        repeat(90) { rule.mainClock.advanceTimeByFrame() }

        assertEquals(Shot(left = 0, pageHeight = Height, mixed = 0), shot())
        assertEquals(0, finishes)
        assertFalse(back.committed)

        rule.runOnUiThread { dispatcher.onBackPressed() }
        assertSlidOut(framesUntilFinished())
    }

    @Test
    fun should_leaveAtOnce_when_animationsAreRemoved() {
        durationScale = 0f
        open()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        val frames = framesUntilFinished()

        assertTrue("took ${frames.size} frames", frames.size <= 4)
        frames.forEach { frame ->
            assertEquals("see-through: $frame", 0, frame.mixed)
            assertTrue("on its way: $frame", frame.left == 0 || frame.left == Width)
        }
    }

    private fun assertSlidOut(frames: List<Shot>) {
        frames.forEach { frame -> assertEquals("see-through: $frame in $frames", 0, frame.mixed) }
        frames.zipWithNext { a, b -> assertTrue("went back: $a, $b", b.left >= a.left) }
        assertTrue("no slide to see: $frames", frames.count { it.left in 1 until Width } >= 8)
        assertEquals("still in the window when it finished: $frames", Width, frames.last().left)
        repeat(30) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(1, finishes)
    }

    private fun drag(edge: Int) {
        rule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, edge))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(120f, 340f, 0.3f, edge))
        }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
    }

    private fun open() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                back = rememberDetailBackCollapse(onBack = { finishes++ })
                Box(Modifier.fillMaxSize().background(Color.Blue)) {
                    Box(Modifier.fillMaxSize().detailBackCollapseTransform(back).background(Color.Red)) {
                        // The album pager's other tab, waiting off the left edge. It must not come in as the page goes.
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -size.width }.background(Color.Green))
                    }
                }
            }
        }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
    }

    private fun framesUntilFinished(): List<Shot> = buildList {
        while (finishes == 0 && size < 120) {
            rule.mainClock.advanceTimeByFrame()
            add(shot())
        }
        assertEquals("never finished", 1, finishes)
    }

    /** One frame: where the page starts, how tall it stands, and the pixels that are neither page nor beneath. */
    private data class Shot(val left: Int, val pageHeight: Int, val mixed: Int)

    private fun shot(): Shot {
        val image = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val middle = IntArray(Width) { x -> image.getPixel(x, Height / 2) }
        val left = middle.indexOfFirst(::isPage).let { if (it < 0) Width else it }
        // Down the page's own middle, or as near the right edge as still shows it.
        val column = ((left + Width) / 2).coerceAtMost(Width - 1)
        val height = (0 until Height).count { y -> isPage(image.getPixel(column, y)) }
        // The edge itself may be blended across a pixel or two.
        val mixed = middle.count { !isPage(it) && it != Beneath }.let { if (it <= 2) 0 else it }
        return Shot(left, height, mixed)
    }

    private fun isPage(pixel: Int) = pixel == Page

    private companion object {
        const val Width = 393
        const val Height = 852
        const val Page = 0xFFFF0000.toInt()
        const val Beneath = 0xFF0000FF.toInt()
    }
}
