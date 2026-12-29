package com.gpo.yoin.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.navigation.back.OverlayChromeVisibility
import com.gpo.yoin.ui.navigation.back.OverlayPlayerVisibility
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cover between the mini player and Now Playing: its two copies are one, whichever way it goes and wherever it turns. */
@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class PillFlightTest {
    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(false)
    private var pill: Rect? = null
    private var hero: Rect? = null

    @Test
    fun opening_and_closing_the_two_covers_are_one() {
        show()
        flip(true)
        assertTogether("opening", frames(OPEN_FRAMES))
        flip(false)
        assertTogether("closing", frames(CLOSE_FRAMES))
    }

    @Test
    fun turned_back_half_way_they_stay_one_and_fall_as_quickly_as_from_the_top() {
        show()
        flip(true)
        frames(OPEN_FRAMES)
        flip(false)
        val fromTheTop = landing(frames(CLOSE_FRAMES))
        listOf(4, 9, 16).forEach { turnAt ->
            rule.mainClock.advanceTimeBy(2_000)
            flip(true)
            frames(turnAt)
            flip(false)
            val back = frames(CLOSE_FRAMES)
            assertTogether("closed after $turnAt frames of opening", back)
            assertTrue("closed after $turnAt frames: ${landing(back)} frames to land, $fromTheTop from the top", landing(back) <= fromTheTop)
        }
    }

    @Test
    fun opened_again_while_closing_they_stay_one() {
        show()
        flip(true)
        frames(OPEN_FRAMES)
        flip(false)
        frames(5)
        flip(true)
        val again = frames(OPEN_FRAMES)
        assertTogether("opened again", again)
        assertEquals("the cover is home", HERO.value, hero!!.width, 1f)
    }

    /** The first frame still shows the state before; both ends are on screen from the second. */
    private fun frames(count: Int): List<Pair<Rect?, Rect?>> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        pill to hero
    }

    /** The frame from which the pill's copy stays within 2 px of its place. */
    private fun landing(frames: List<Pair<Rect?, Rect?>>): Int {
        val home = checkNotNull(frames.last().first)
        return frames.indexOfLast { (pill, _) -> pill != null && apart(pill, home) > 2f } + 1
    }

    private fun assertTogether(what: String, frames: List<Pair<Rect?, Rect?>>) {
        val both = frames.drop(2).mapIndexedNotNull { i, (pill, hero) ->
            // Landed, the player's goes back to its page, which is below the screen by then.
            if (pill == null || hero == null || hero.top >= SCREEN) null else Triple(i + 2, pill, hero)
        }
        assertTrue("$what: both copies are seen for only ${both.size} frames", both.size >= 5)
        both.forEach { (i, pill, hero) ->
            assertTrue("$what, frame $i: the pill's cover at $pill, the player's at $hero", apart(pill, hero) <= 1.5f)
        }
    }

    private fun apart(a: Rect, b: Rect): Float =
        maxOf(abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom))

    private fun flip(to: Boolean) {
        rule.runOnIdle { open = to }
    }

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                SharedTransitionLayout(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        OverlayPlayerVisibility(open, Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().padding(top = 80.dp, start = 20.dp)) {
                                Cover(this@OverlayPlayerVisibility, HERO) { hero = it }
                            }
                        }
                        OverlayChromeVisibility(
                            expanded = open,
                            modifier = Modifier.align(Alignment.BottomStart),
                            enter = YoinMotion.fadeIn(YoinMotionRole.Standard) + YoinMotion.slideInVertically(YoinMotionRole.Standard) { it },
                            exit = YoinMotion.fadeOut(YoinMotionRole.Standard) + YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
                        ) {
                            Box(Modifier.padding(24.dp)) { Cover(this@OverlayChromeVisibility, 34.dp) { pill = it } }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
    }

    @Composable
    private fun SharedTransitionScope.Cover(visibility: AnimatedVisibilityScope, size: Dp, at: (Rect?) -> Unit) {
        DisposableEffect(Unit) { onDispose { at(null) } }
        Box(
            Modifier
                .size(size)
                .sharedBounds(
                    sharedContentState = rememberSharedContentState("cover", rememberActiveOnlySharedContentConfig(visibility)),
                    animatedVisibilityScope = rememberPillFlight(visibility),
                    boundsTransform = rememberPillBoundsTransform(),
                )
                // As drawn: the shared bounds scale what is in them.
                .onGloballyPositioned {
                    at(Rect(it.localToRoot(Offset.Zero), it.localToRoot(Offset(it.size.width.toFloat(), it.size.height.toFloat()))))
                },
        )
    }

    private companion object {
        val HERO = 300.dp
        const val SCREEN = 800f
        const val OPEN_FRAMES = 70
        const val CLOSE_FRAMES = 60
    }
}
