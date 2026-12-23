package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusLyricTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tap on a lyric line in Focus goes to that line and brings the controls up for 2 s (51); taps elsewhere,
 * on the controls and on the cover keep their own meaning. The stage's real modifiers over a stand-in player:
 * lines every 100 px from y = 300, the cover above them, the controls below.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class FocusLyricTapTest {

    @get:Rule
    val rule = createComposeRule()

    private val seeks = ArrayList<Long>()
    private var underneath = 0
    private var dragged = 0f
    private lateinit var idle: LyricToolsIdleState
    private val host = FocusInkHost()

    private fun setStage() {
        idle = LyricToolsIdleState(clock = { rule.mainClock.currentTime })
        host.poolActive = true
        host.stageProgress = 1f
        host.lyricsOwned = 1f
        host.lyricArea = Rect(0f, 260f, 360f, 760f)
        host.controlsRect = Rect(0f, 600f, 360f, 760f)
        host.onLyricTap = { idle.onPassingTap(0.5f) }
        // the third line runs onto the cover's foot; the fourth has faded
        host.lyricTapAt = { x, y ->
            val i = ((y - 300f) / 100f).toInt()
            if (y < 300f || i > 2) null else FocusLyricTap(i, i * 5_000L, x, y, onText = x < 200f)
        }
        val signal = NowPlayingTransportSignal().apply { focusCoverRoot = Rect(0f, 0f, 360f, 340f) }
        rule.setContent {
            LaunchedEffect(Unit) { idle.track(eligible = true, idleMs = 4_000L) }
            host.controlsShown = if (idle.idle) 0f else 1f
            CompositionLocalProvider(LocalNowPlayingTransportSignal provides signal) {
                Box(Modifier.size(360.dp, 760.dp).testTag("stage").focusInkTaps(host, { seeks += it }) { signal.focusCoverRoot }) {
                    Box(
                        Modifier.fillMaxSize()
                            .focusIdleWakeGuard(idle, inFocus = true)
                            .lyricToolsTouchTracker(idle, wakeOnTapOnly = true)
                            .draggable(rememberDraggableState { dragged += it }, Orientation.Vertical),
                    ) {
                        Box(Modifier.fillMaxSize().clickable { underneath++ })
                    }
                }
            }
        }
    }

    private fun stepAway() {
        rule.mainClock.advanceTimeBy(4_500L)
        rule.waitForIdle()
        assertTrue("precondition: the controls are away", idle.idle)
    }

    private fun tap(x: Float, y: Float) {
        rule.onNodeWithTag("stage").performTouchInput { click(Offset(x, y)) }
        rule.waitForIdle()
    }

    /** How long the controls stay from now on (ms, to 250). */
    private fun stay(): Long {
        val from = rule.mainClock.currentTime
        while (!idle.idle && rule.mainClock.currentTime - from < 8_000L) {
            rule.mainClock.advanceTimeBy(50L)
            rule.waitForIdle()
        }
        return rule.mainClock.currentTime - from
    }

    @Test
    fun should_goToTheLine_andShowTheControlsBriefly_when_theyWereAway() {
        setStage()
        stepAway()
        tap(80f, 450f)
        assertEquals(listOf(5_000L), seeks)
        assertEquals(1, host.seekRequest?.line)
        assertNull("the line's own motion, not the summons'", host.summonRequest)
        assertFalse(idle.idle)
        assertEquals("nothing under the lyrics takes the tap", 0, underneath)
        assertEquals(2_000f, stay().toFloat(), 300f)
    }

    @Test
    fun should_doTheSame_when_theControlsShow() {
        setStage()
        rule.mainClock.advanceTimeBy(500L)
        tap(80f, 550f)
        assertEquals(listOf(10_000L), seeks)
        assertEquals(0, underneath)
        assertEquals(2_000f, stay().toFloat(), 300f)
    }

    @Test
    fun should_stayTheFullTime_when_theControlsAreTouchedAfterwards() {
        setStage()
        tap(80f, 450f)
        rule.mainClock.advanceTimeBy(1_000L)
        tap(80f, 700f)
        assertEquals("a tap on the controls is theirs", listOf(5_000L), seeks)
        assertEquals(1, underneath)
        assertEquals(4_000f, stay().toFloat(), 300f)
    }

    @Test
    fun should_onlyBringTheControls_when_noLineIsUnderTheFinger() {
        setStage()
        stepAway()
        // where the controls stood, no line shows
        tap(80f, 700f)
        assertTrue(seeks.isEmpty())
        assertNull(host.seekRequest)
        assertEquals(0, underneath)
        assertEquals(4_000f, stay().toFloat(), 300f)
    }

    @Test
    fun should_leaveTheCoverItsTap_exceptOnTheWordsOverIt() {
        setStage()
        for (away in listOf(false, true)) {
            seeks.clear()
            underneath = 0
            if (away) stepAway()
            tap(300f, 320f)
            assertTrue(seeks.isEmpty())
            assertEquals("the cover's own tap, controls away: $away", 1, underneath)
            if (away) stepAway()
            tap(80f, 320f)
            assertEquals(listOf(0L), seeks)
            assertEquals(1, underneath)
            assertFalse(idle.idle)
        }
    }

    @Test
    fun should_notSeek_onADrag_orALongPress() {
        setStage()
        stepAway()
        rule.onNodeWithTag("stage").performTouchInput { swipeDown(startY = 420f, endY = 580f) }
        rule.waitForIdle()
        assertTrue("the pull goes through", dragged > 0f)
        assertTrue(idle.idle)
        rule.onNodeWithTag("stage").performTouchInput { longClick(Offset(80f, 450f)) }
        rule.waitForIdle()
        assertTrue(seeks.isEmpty())
    }
}
