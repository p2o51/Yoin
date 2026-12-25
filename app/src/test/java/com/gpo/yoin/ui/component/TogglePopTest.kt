package com.gpo.yoin.ui.component

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The hearts' and the follow star's pop: one movement up and back, none with reduced motion. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TogglePopTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var pop: TogglePop

    private fun show(profile: MotionProfile? = null) {
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides (profile ?: LocalMotionProfile.current)) {
                    pop = rememberTogglePop()
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun frames(count: Int) = List(count) {
        rule.mainClock.advanceTimeByFrame()
        pop.scale
    }

    @Test
    fun it_goes_up_and_comes_back_without_stopping_at_the_top() {
        show()
        rule.runOnUiThread { pop.pop(filling = true) }
        val scales = frames(80)

        val top = scales.indexOf(scales.max())
        assertTrue("a visible pop: $scales", scales.max() in 1.15f..1.35f)
        assertEquals("up all the way to the top: $scales", scales.take(top + 1).sorted(), scales.take(top + 1))
        assertTrue("no rest at the top: $scales", scales.drop(top).take(4).zipWithNext().all { (a, b) -> b < a })
        assertEquals(1f, scales.last(), 0.002f)
    }

    @Test
    fun a_second_tap_goes_on_from_where_it_is() {
        show()
        rule.runOnUiThread { pop.pop(filling = true) }
        val before = frames(3).last()
        rule.runOnUiThread { pop.pop(filling = false) }
        val after = frames(80)

        assertTrue("no jump: $before $after", kotlin.math.abs(after.first() - before) < 0.1f)
        assertEquals(1f, after.last(), 0.002f)
    }

    @Test
    fun reduced_motion_keeps_it_still() {
        show(MotionProfile.AdaptiveReduced)
        rule.runOnUiThread { pop.pop(filling = true) }

        assertTrue(frames(20).all { it == 1f })
    }

    @Test
    fun a_star_turned_off_again_in_mid_beat_rests_as_it_did() {
        var on by mutableStateOf(false)
        rule.setContent {
            YoinTheme {
                StarGlyphIcon(filled = on, quiet = false, contentDescription = "Follow", tint = MaterialTheme.colorScheme.primary)
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun picture() = rule.onRoot().captureToImage().asAndroidBitmap()
        fun flip(to: Boolean, frames: Int) {
            on = to
            Snapshot.sendApplyNotifications()
            repeat(frames) { rule.mainClock.advanceTimeByFrame() }
        }
        val rest = picture()
        flip(to = true, frames = 3)
        assertTrue("it is on its way", !picture().sameAs(rest))
        flip(to = false, frames = 90)
        assertTrue("the outline is its full size again", picture().sameAs(rest))
    }
}
