package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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

/** A row let go in the queue glides from under the finger to its slot, and the labels glide with the rows. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class QueueSheetMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var queue by mutableStateOf(
        List(5) { QueueItem(songId = "s$it", title = "Song $it", artist = "A", coverArtUrl = null, entryId = "e$it") },
    )
    private val moves = mutableListOf<Pair<Int, Int>>()
    private var current by mutableStateOf(0)

    // Off: the player has not reported the drop yet.
    private var answers = true
    private var shuffling by mutableStateOf(false)
    private val removed = mutableListOf<String>()

    private fun open() {
        rule.setContent {
            YoinTheme {
                QueueContent(
                    queue = queue,
                    currentIndex = current,
                    upcoming = emptyList(),
                    activityContext = ActivityContext.None,
                    isPlaying = false,
                    edit = QueueEdit.Full,
                    shuffling = shuffling,
                    onItemClick = {},
                    editor = QueueEditActions(
                        onMove = { from, to ->
                            moves += from to to
                            if (answers) queue = queue.toMutableList().apply { add(to, removeAt(from)) }
                        },
                        onRemove = { _, item -> removed += item.title },
                        onClearQueued = { queue = queue.filterNot { it.userQueued } },
                    ),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun top(song: Int): Dp = rule.onNodeWithText("Song $song").getUnclippedBoundsInRoot().top

    /** Picks [song] up by its handle and holds it [by] lower. */
    private fun hold(song: Int, by: Dp) {
        rule.onNodeWithText("Song $song").performTouchInput {
            // The handle, at the row's end.
            down(Offset(width - 32.dp.toPx(), centerY))
            moveBy(Offset(0f, viewConfiguration.touchSlop + 1f))
            repeat(20) { moveBy(Offset(0f, by.toPx() / 20)) }
        }
        rule.waitForIdle()
    }

    private fun letGo(song: Int) = rule.onNodeWithText("Song $song").performTouchInput { up() }

    /** Where [label] is, frame by frame. */
    private fun follow(label: String, frames: Int = 60) = List(frames) {
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(label).getUnclippedBoundsInRoot().top.value
    }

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
        assertTrue("it starts where the finger left it: $held $frames", abs((frames.first() - held).value) < 12f)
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
    fun a_label_glides_with_the_rows_when_the_queued_songs_are_cleared() {
        queue = queue.mapIndexed { i, item -> if (i in 1..2) item.copy(userQueued = true) else item }
        open()
        val label = "Next up"
        val before = rule.onNodeWithText(label).getUnclippedBoundsInRoot().top.value
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Clear").performClick()
        val tops = follow(label)

        val moved = before - tops.last()
        assertTrue("it moved up: $before $tops", moved > 100f)
        assertTrue(
            "every frame is a step, never a jump: $before $tops",
            (listOf(before) + tops).zipWithNext().all { (a, b) -> abs(a - b) < moved * 0.5f },
        )
    }

    @Test
    fun the_last_row_stays_in_view_while_the_list_gets_shorter() {
        queue = queue.mapIndexed { i, item -> if (i in 1..2) item.copy(userQueued = true) else item }
        open()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Clear").performClick()
        repeat(60) { frame ->
            rule.mainClock.advanceTimeByFrame()
            val list = rule.onNode(hasScrollAction()).getUnclippedBoundsInRoot()
            val row = rule.onNodeWithText("Song 4").getUnclippedBoundsInRoot()
            assertTrue("frame $frame: $row in $list", row.bottom <= list.bottom + 1.dp)
        }
        // And its room is the rows' own again, as when it opens.
        val list = rule.onNode(hasScrollAction()).getUnclippedBoundsInRoot()
        val row = rule.onNodeWithText("Song 4").getUnclippedBoundsInRoot()
        assertEquals(16f, (list.bottom - row.bottom).value, 1.5f)
    }

    @Test
    fun the_next_song_s_own_row_comes_up_to_now_playing() {
        open()
        val from = top(1).value
        val now = top(0).value
        rule.mainClock.autoAdvance = false
        current = 1
        val tops = follow("Song 1")
        assertTrue("one row, on its way up: $from $tops", tops.first() > now + (from - now) * 0.6f)
        assertEquals(now, tops.last(), 0.6f)
    }

    private var rows by mutableStateOf(6)
    private var room by mutableStateOf(700.dp)

    /** [rows] of 50 dp in a [room] of their own, over 10 dp of padding. */
    private fun showRows(onRow: () -> Unit = {}) {
        rule.setContent {
            YoinTheme {
                val list = rememberLazyListState()
                Column(Modifier.height(room)) {
                    LazyColumn(
                        Modifier.listHeightGlide(list, glides = true),
                        state = list,
                        contentPadding = PaddingValues(bottom = 10.dp),
                    ) {
                        items(rows, key = { it }) { row ->
                            Text("Row $row", Modifier.height(50.dp))
                            SideEffect(onRow)
                        }
                    }
                    Text("End")
                }
            }
        }
        rule.waitForIdle()
    }

    /** What the list takes up, whatever it holds. */
    private fun height() = rule.onNodeWithText("End").getUnclippedBoundsInRoot().top.value

    private fun heights(frames: Int) = List(frames) {
        rule.mainClock.advanceTimeByFrame()
        height()
    }

    @Test
    fun the_height_glides_without_recomposing_the_rows_and_then_rests() {
        var composed = 0
        showRows { composed++ }
        assertEquals(310f, height(), 1f)
        rule.mainClock.autoAdvance = false
        rows = 2
        Snapshot.sendApplyNotifications()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        val before = composed
        val heights = heights(60)
        assertEquals("the rows are not composed again as the height moves", before, composed)
        assertTrue("on its way: $heights", heights.first() in 120f..309f)
        assertEquals(110f, heights.last(), 1f)
        assertTrue("no more frames once it rests", Recomposer.runningRecomposers.value.none { it.hasPendingWork })
    }

    @Test
    fun a_row_held_as_the_next_song_starts_stays_under_the_finger() {
        open()
        hold(song = 3, by = 10.dp)
        val held = top(3)
        rule.mainClock.autoAdvance = false
        current = 1
        val tops = follow("Song 3", frames = 30)
        assertTrue("$held $tops", tops.all { abs(it - held.value) < 1f })
        rule.mainClock.autoAdvance = true
        letGo(3)
        rule.waitForIdle()
    }

    @Test
    fun a_height_changed_again_on_its_way_turns_without_a_jump() {
        showRows()
        rule.mainClock.autoAdvance = false
        rows = 2
        Snapshot.sendApplyNotifications()
        val down = heights(6)
        rows = 5
        Snapshot.sendApplyNotifications()
        val up = heights(60)

        val steps = (down + up).zipWithNext { a, b -> b - a }
        assertTrue("it was on its way: $down", down.last() in 115f..300f)
        assertTrue("no jump: $down $up", steps.all { abs(it) < 60f })
        assertTrue("the speed carries over: $steps", steps.zipWithNext().all { (a, b) -> abs(b - a) < 30f })
        assertEquals(260f, up.last(), 1f)
    }

    @Test
    fun a_list_given_another_room_fits_it_at_once() {
        rows = 30
        showRows()
        assertEquals(700f, height(), 1f)
        rule.mainClock.autoAdvance = false
        room = 400.dp
        Snapshot.sendApplyNotifications()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(400f, height(), 1f)
        room = 650.dp
        Snapshot.sendApplyNotifications()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(650f, height(), 1f)
    }

    @Test
    fun a_list_left_empty_goes_down_to_its_padding() {
        showRows()
        rows = 0
        rule.waitForIdle()
        assertEquals(10f, height(), 1f)
    }

    @Test
    fun a_row_held_as_shuffle_comes_on_goes_home_and_swipes_work_again() {
        open()
        hold(song = 1, by = 80.dp)
        shuffling = true
        rule.waitForIdle()
        // The hint shuffle brings moves the list: the row is right above the next one.
        assertEquals("back in its slot", 64f, (top(2) - top(1)).value, 0.6f)
        assertTrue("nothing was moved", moves.isEmpty())
        letGo(1)

        rule.onNodeWithText("Song 2").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-width * 0.06f, 0f), delayMillis = 40) }
            repeat(5) { move(delayMillis = 40) }
            up()
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        assertEquals(listOf("Song 2"), removed)
    }
}
