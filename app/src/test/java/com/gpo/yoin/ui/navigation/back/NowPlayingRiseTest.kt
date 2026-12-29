package com.gpo.yoin.ui.navigation.back

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.footStaysDown
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Now Playing coming up over the bar, and going back down: the bar moves with it, and nothing is seen under it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class NowPlayingRiseTest {
    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(false)
    private var barTop = 0f
    private var playerTop = 0f
    private var playerFoot = 2 * SCREEN

    @Test
    fun the_bar_goes_down_over_several_frames_and_comes_back_the_same_way() {
        show()
        assertEquals("the bar rests at the foot", SCREEN - BAR, barTop, 0.5f)
        val down = move(true) { barTop }
        assertTrue("on screen for ${down.count { it < SCREEN - 1f }} frames: $down", down.count { it < SCREEN - 1f } in 6..20)
        assertTrue("no jump: $down", down.zipWithNext { a, b -> b - a }.max() < BAR / 3)
        val back = move(false) { barTop }.dropWhile { it >= SCREEN }
        assertTrue("no jump: $back", back.zipWithNext { a, b -> a - b }.max() < BAR / 3)
        assertEquals(SCREEN - BAR, back.last(), 0.5f)
    }

    @Test
    fun once_up_the_players_foot_never_leaves_the_screens() {
        show()
        val tops = mutableListOf<Float>()
        val feet = move(true) {
            tops += playerTop
            playerFoot
        }
        assertTrue("the spring goes past its place: $tops", tops.min() < -2f)
        assertTrue("a strip shows under it: $feet", feet.all { it >= SCREEN - 0.5f })
        assertEquals("at rest it is not stretched", SCREEN, feet.last(), 0.1f)
    }

    private fun move(to: Boolean, read: () -> Float): List<Float> {
        rule.runOnIdle { open = to }
        return List(80) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            read()
        }
    }

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize()) {
                    var host: LayoutCoordinates? = null
                    OverlayPlayerVisibility(open, Modifier.fillMaxSize().onPlaced { host = it }) {
                        Box(
                            Modifier.fillMaxSize().footStaysDown { host }.onGloballyPositioned {
                                playerTop = it.positionInRoot().y
                                playerFoot = it.localToRoot(Offset(0f, it.size.height.toFloat())).y
                            },
                        )
                    }
                    // The shell's bar is held by a box as tall as the screen.
                    OverlayChromeVisibility(
                        expanded = open,
                        enter = barEnter(BarTravel { BAR.toInt() }),
                        exit = barExit(BarTravel { BAR.toInt() }),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().height(BAR.dp).onGloballyPositioned { barTop = it.positionInRoot().y })
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
    }

    private companion object {
        const val SCREEN = 800f
        const val BAR = 100f
    }
}
