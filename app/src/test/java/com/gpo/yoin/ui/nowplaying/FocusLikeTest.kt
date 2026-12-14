package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** YOI-47: double tap on the Focus cover likes; a single tap exits once the double-tap window has passed. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h800dp")
class FocusLikeTest {

    @get:Rule
    val rule = createComposeRule()

    private var exits = 0
    private val likes = ArrayList<Offset>()

    private fun cover(withLike: Boolean = true) {
        rule.setContent {
            Box(
                modifier = Modifier
                    .size(300.dp)
                    .testTag("cover")
                    .nowPlayingCoverGestures(
                        interactionSource = remember { MutableInteractionSource() },
                        menu = rememberCoverMenuState(),
                        onClick = { exits++ },
                        onDoubleClick = if (withLike) ({ at: Offset -> likes += at }) else null,
                        likeLabel = "Like",
                    ),
            )
        }
    }

    @Test
    fun should_exitOnASingleTap_onlyAfterTheDoubleTapTimeout() {
        cover()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("cover").performTouchInput { click(Offset(120f, 140f)) }
        rule.mainClock.advanceTimeBy(150)
        assertEquals("not before the double-tap window has passed", 0, exits)
        rule.mainClock.advanceTimeBy(DoubleTapWindowMs)
        assertEquals(1, exits)
        assertTrue(likes.isEmpty())
    }

    @Test
    fun should_likeOnADoubleTap_andNeverExit() {
        cover()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("cover").performTouchInput { doubleClick(Offset(120f, 140f)) }
        rule.mainClock.advanceTimeBy(DoubleTapWindowMs * 2)
        assertEquals(1, likes.size)
        assertEquals(0, exits)
        // the heart goes where the second tap landed (root px; the cover sits at the root's origin here)
        assertEquals(120f, likes[0].x, 1f)
        assertEquals(140f, likes[0].y, 1f)
    }

    @Test
    fun should_exitAtOnce_whereTheCoverCannotLike() {
        cover(withLike = false)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("cover").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(50)
        assertEquals(1, exits)
    }

    @Test
    fun should_offerLikeAsATalkBackAction() {
        cover()
        val actions = rule.onNodeWithTag("cover").fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertNotNull(actions)
        val like = actions!!.single { it.label == "Like" }
        rule.runOnIdle { like.action() }
        assertEquals(1, likes.size)
        assertEquals(0, exits)
    }

    @Test
    fun should_neverUnlike_aSongAlreadyLiked() {
        val gate = FocusLikeGate(holdMs = 3_000L)
        // liked already: the heart plays again, the toggle is never called (it would unlike)
        assertFalse(gate.shouldLike("a", starred = true, nowMs = 0L))
        assertFalse(gate.shouldLike("a", starred = true, nowMs = 10_000L))
        // not liked: the first double tap likes; a second before the state answers doesn't toggle it back
        assertTrue(gate.shouldLike("b", starred = false, nowMs = 0L))
        assertFalse(gate.shouldLike("b", starred = false, nowMs = 400L))
        assertFalse(gate.shouldLike("b", starred = true, nowMs = 800L))
        // a like that never landed (the call failed) may be tried again later
        assertTrue(gate.shouldLike("b", starred = false, nowMs = 5_000L))
        // another song isn't held back
        assertTrue(gate.shouldLike("c", starred = false, nowMs = 5_100L))
    }

    private companion object {
        /** Past the system's double-tap timeout (300 ms) with margin. */
        const val DoubleTapWindowMs = 400L
    }
}
