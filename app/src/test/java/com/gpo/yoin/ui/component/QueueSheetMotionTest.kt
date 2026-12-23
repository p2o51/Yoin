package com.gpo.yoin.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.QueueEdit
import com.gpo.yoin.ui.nowplaying.QueueItem
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** A row let go in the queue glides from under the finger to its slot; a swipe takes a song out once. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class QueueSheetMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var queue by mutableStateOf(
        List(5) { QueueItem(songId = "s$it", title = "Song $it", artist = "A", coverArtUrl = null, entryId = "e$it") },
    )
    private val moves = mutableListOf<Pair<Int, Int>>()
    private val removed = mutableListOf<Int>()

    // Off: the player has not reported the drop yet.
    private var answers = true

    private fun open() {
        rule.setContent {
            YoinTheme {
                QueueSheet(
                    queue = queue,
                    currentIndex = 0,
                    upcoming = queue.indices.drop(1),
                    activityContext = ActivityContext.None,
                    isPlaying = false,
                    edit = QueueEdit.Full,
                    shuffling = false,
                    onItemClick = {},
                    editor = QueueEditActions(
                        onMove = { from, to ->
                            moves += from to to
                            if (answers) queue = queue.toMutableList().apply { add(to, removeAt(from)) }
                        },
                        onRemove = { index ->
                            removed += index
                            queue = queue.toMutableList().apply { removeAt(index) }
                        },
                        onClearQueued = {},
                    ),
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun top(song: Int): Dp = rule.onNodeWithText("Song $song").getUnclippedBoundsInRoot().top

    /** Picks [song] up by its handle and holds it [by] lower. */
    private fun hold(song: Int, by: Dp) {
        rule.onNodeWithContentDescription("Song $song", substring = true).performTouchInput {
            down(center)
            // Past the slop first; what follows moves the row one to one.
            repeat(20) { moveBy(Offset(0f, by.toPx() / 20)) }
        }
        rule.waitForIdle()
    }

    private fun letGo(song: Int) =
        rule.onNodeWithContentDescription("Song $song", substring = true).performTouchInput { up() }

    @Test
    fun a_dropped_row_glides_on_from_where_it_was_let_go() {
        open()
        val slots = (1..4).map(::top)
        hold(song = 1, by = 110.dp)
        val held = top(1)
        assertTrue("held between two slots: $held $slots", held > slots[1] && abs((held - slots[2]).value) > 4f)

        rule.mainClock.autoAdvance = false
        letGo(1)
        val frames = List(40) {
            rule.mainClock.advanceTimeByFrame()
            top(1)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertEquals(1, moves.size)
        val slot = slots[moves.single().second - 1]
        assertTrue("it starts where the finger left it: $held $frames", abs((frames.first() - held).value) < 8f)
        assertTrue(
            "every frame is a step, never a jump: $frames",
            frames.zipWithNext().all { (a, b) -> abs((b - a).value) < abs((slot - held).value) * 0.6f },
        )
        assertEquals("and it is home", slot.value, top(1).value, 0.6f)
    }

    @Test
    fun a_drop_the_player_has_not_answered_stays_where_it_was_put() {
        answers = false
        open()
        val slots = (1..4).map(::top)
        hold(song = 1, by = 90.dp)
        letGo(1)
        rule.waitForIdle()

        val (from, to) = moves.single()
        assertEquals(1, from)
        assertEquals(slots[to - 1].value, top(1).value, 0.6f)
        assertEquals("the ones it passed moved up", slots[0].value, top(2).value, 0.6f)
    }

    @Test
    fun a_swipe_takes_the_song_out_once() {
        open()
        rule.onNodeWithText("Song 2").performTouchInput { swipeLeft(startX = right, endX = left - 400f) }
        rule.waitForIdle()

        assertEquals(listOf(2), removed)
        rule.onNodeWithText("Song 2").assertDoesNotExist()
        rule.onNodeWithText("Song 3").assertExists()
    }
}
