package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What an opening or closing room does to its content, without the fade that goes over it. One pixel per dp. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w200dp-h200dp-mdpi")
class OpeningRoomTest {

    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(false)
    private val room = OpeningRoom()

    private fun Bitmap.ink(x: Int, y: Int) = 255 - (getPixel(x, y) and 0xFF)

    private fun frames(count: Int = 60, look: (Bitmap) -> Unit) {
        rule.waitForIdle()
        repeat(count) {
            rule.mainClock.advanceTimeByFrame()
            rule.rootBitmap()
            look(rule.rootBitmap())
        }
    }

    @Test
    fun should_goOutAtTheRoomsEnd_when_itOpensDownwardAndCloses() {
        rule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                AnimatedVisibility(
                    visible = open,
                    modifier = Modifier.measuresRoom(room),
                    enter = YoinMotion.expandVertically(YoinMotionRole.Standard),
                    exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard),
                ) { Box(modifier = Modifier.endsSoftly(room).fillMaxWidth().height(100.dp).background(Color.Black)) }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        var cut = 0
        fun check(frame: Bitmap) {
            if (room.height !in 2..98) return
            cut++
            assertTrue("cut at ${room.height}", frame.ink(100, room.height - 1) < 65)
        }
        open = true
        frames { check(it) }
        assertTrue("frames on the way: $cut", cut >= 4)
        assertEquals("whole", 255, rule.rootBitmap().ink(100, 99))
        open = false
        frames { check(it) }
        assertTrue("frames on the way: $cut", cut >= 8)
    }

    @Test
    fun should_growWithItsRoom_when_itOpensSideways() = growsSideways(LayoutDirection.Ltr)

    @Test
    fun should_growWithItsRoom_when_itOpensSidewaysRightToLeft() = growsSideways(LayoutDirection.Rtl)

    /** A 24 dp piece with its 8 dp gap: always whole, so three quarters of the room are ink. */
    private fun growsSideways(direction: LayoutDirection) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(modifier = Modifier.fillMaxSize().background(Color.White), contentAlignment = AbsoluteAlignment.TopLeft) {
                    AnimatedVisibility(
                        visible = open,
                        modifier = Modifier.measuresRoom(room),
                        enter = YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start),
                        exit = YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start),
                    ) {
                        Row(modifier = Modifier.growsWithRoom(room)) {
                            Box(modifier = Modifier.size(24.dp).background(Color.Black))
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        var part = 0
        fun check(frame: Bitmap) {
            val ink = (0 until 40).sumOf { frame.ink(it, 12) } / 255f
            val shown = if (room.width == Int.MAX_VALUE) 0 else room.width
            assertEquals("ink in a room of $shown", shown * 0.75f, ink, 1f)
            if (shown in 4..28) part++
        }
        open = true
        frames { check(it) }
        assertTrue("frames on the way: $part", part >= 3)
        assertEquals(255, rule.rootBitmap().ink(if (direction == LayoutDirection.Ltr) 23 else 31, 0))
        open = false
        frames { check(it) }
        assertTrue("frames on the way: $part", part >= 6)
    }

    @Test
    fun should_goOutAtTheSpotsEnd_when_aSwapTakesItsWidthAlong() {
        var width = 0
        rule.setContent {
            YoinTheme {
                Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                    FoldSwap(target = open, modifier = Modifier.clipToBounds().onSizeChanged { width = it.width }, wide = true) { long ->
                        Box(Modifier.size(width = if (long) 160.dp else 60.dp, height = 40.dp).background(Color.Black))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        var cut = 0
        open = true
        frames { frame ->
            if (width !in 66..150) return@frames
            cut++
            assertTrue("cut at $width: ${frame.ink(width - 1, 20)}", frame.ink(width - 1, 20) < 65)
        }
        assertTrue("frames on the way: $cut", cut >= 3)
        assertEquals("whole", 255, rule.rootBitmap().ink(159, 20))
    }
}
