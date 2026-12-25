package com.gpo.yoin.ui.blend

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Blend page's rows move to where they go: under the finger and out of its way, never across each other. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h1600dp-mdpi")
class BlendDetailMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf<BlendDetailUiState>(BlendDetailUiState.Loading)
    private var shown by mutableStateOf(true)
    private val removed = mutableListOf<String>()
    private val moves = mutableListOf<Pair<String, Int>>()

    @Test
    fun a_block_keeps_its_key_in_reorder_mode_and_a_skipped_song_is_a_row_of_its_own() {
        val blocks = listOf(blendSong("a"), blendPlaylist("p", blendItem("one"), blendItem("two", hidden = true)))
        val list = blendDetailRows(blocks, reordering = false, expandedSkipped = setOf("p")).map { it.key }
        assertEquals(
            listOf("block:a", "block:p", "playlist-track:one", "playlist-hidden-toggle:p", "playlist-skipped-track:two"),
            list,
        )
        assertEquals(
            listOf("blend-reorder-hint", "block:a", "block:p"),
            blendDetailRows(blocks, reordering = true, expandedSkipped = setOf("p")).map { it.key },
        )
        assertEquals(
            listOf("blend-empty"),
            blendDetailRows(emptyList(), reordering = false, expandedSkipped = emptySet()).map { it.key },
        )
    }

    @Test
    fun a_blend_being_deleted_keeps_its_page_until_it_is_gone() {
        val page = blendContent(blendSong("a"))
        assertEquals(page, blendShownWhileDeleting(BlendDetailUiState.NotFound, page))
        assertEquals(page, blendShownWhileDeleting(blendContent(), page))
        assertEquals(BlendDetailUiState.NotFound, blendShownWhileDeleting(BlendDetailUiState.NotFound, null))
    }

    @Test
    fun a_held_card_stays_under_the_finger_and_the_move_is_saved_once() {
        open(blendContent(blendSong("a"), blendSong("b"), blendSong("c"), reordering = true))
        rule.mainClock.autoAdvance = false
        val a = top("a")
        val b = top("b")
        val slot = b - a
        val handle = rule.onAllNodesWithContentDescription("Drag to reorder")[0]
        // Past the touch slop, then on in steps: each moves the card by just as much.
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, 40f))
        }
        rule.mainClock.advanceTimeByFrame()
        val held = top("a")
        var moved = 0f
        while (moved < slot) {
            // The card, and its handle, have moved with the finger: go on from the same pointer.
            rule.onAllNodesWithContentDescription("Drag to reorder")[0].performTouchInput { moveBy(Offset(0f, 8f)) }
            moved += 8f
            rule.mainClock.advanceTimeByFrame()
            assertEquals("the card is under the finger", held + moved, top("a"), 1.5f)
        }
        assertTrue("b made way: $b ${top("b")}", top("b") < b)
        assertEquals("nothing is saved while it is held", emptyList<Pair<String, Int>>(), moves)

        val dropped = top("a")
        rule.onAllNodesWithContentDescription("Drag to reorder")[0].performTouchInput { up() }
        rule.mainClock.advanceTimeByFrame()
        assertEquals("it leaves from where the finger left it", dropped, top("a"), 8f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf("a" to 1), moves)
        assertEquals("a lands in b's slot, held there until it is saved", b, top("a"), 1f)
        assertEquals(a, top("b"), 1f)

        state = blendContent(blendSong("b"), blendSong("a"), blendSong("c"), reordering = true)
        rule.waitForIdle()
        assertEquals(b, top("a"), 1f)
    }

    @Test
    fun a_card_let_go_on_the_move_carries_on_and_one_held_still_first_does_not() {
        open(blendContent(blendSong("a"), blendSong("b"), blendSong("c"), reordering = true))
        rule.mainClock.autoAdvance = false
        val (dropped, moving) = dragAndLetGo(stillMs = 0)
        assertTrue("it goes on: $dropped $moving", moving.max() > dropped + 1f)
        val (held, still) = dragAndLetGo(stillMs = 200)
        (listOf(held) + still).zipWithNext { from, to -> assertTrue("only back: $held $still", to <= from + 0.01f) }
    }

    /** Where "a" was let go after a quick drag and [stillMs] without a move, and where it is on the frames after. */
    private fun dragAndLetGo(stillMs: Long): Pair<Float, List<Float>> {
        val handle = { rule.onAllNodesWithContentDescription("Drag to reorder")[0] }
        handle().performTouchInput {
            down(center)
            moveBy(Offset(0f, 20f))
        }
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            handle().performTouchInput { moveBy(Offset(0f, 10f)) }
        }
        rule.mainClock.advanceTimeByFrame()
        val dropped = top("a")
        handle().performTouchInput {
            advanceEventTime(stillMs)
            up()
        }
        val after = List(60) {
            rule.mainClock.advanceTimeByFrame()
            top("a")
        }
        return dropped to after
    }

    @Test
    fun a_removed_song_fades_and_the_next_one_glides_up() {
        open(blendContent(blendSong("a"), blendSong("b"), blendSong("c")))
        val b = top("b")
        val c = top("c")
        rule.mainClock.autoAdvance = false
        state = blendContent(blendSong("a"), blendSong("c"))
        rule.waitForIdle()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("c is on its way, not there yet: $b ${top("c")} $c", top("c") > b)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(b, top("c"), 1f)
        rule.onAllNodesWithText("b").assertCountEquals(0)
    }

    @Test
    fun a_restored_song_comes_in_at_its_place_and_does_not_cross_the_others() {
        fun page(skipped: Boolean) = blendContent(
            blendPlaylist("p", blendItem("one"), blendItem("two", hidden = skipped), blendItem("three")),
            expanded = setOf("p"),
        )
        open(page(skipped = true))
        val from = top("two")
        val place = top("three")
        rule.mainClock.autoAdvance = false
        for (skipped in listOf(false, true)) {
            state = page(skipped)
            rule.waitForIdle()
            repeat(40) {
                rule.mainClock.advanceTimeByFrame()
                val nodes = rule.onAllNodesWithText("two")
                nodes.fetchSemanticsNodes().indices.forEach { i ->
                    val at = nodes[i].getUnclippedBoundsInRoot().top.value
                    assertTrue("frame $it: $at, not $from or $place", abs(at - from) < 1f || abs(at - place) < 1f)
                }
            }
        }
    }

    @Test
    fun a_quick_load_has_the_page_at_once_and_a_slow_one_shows_the_spinner() {
        rule.mainClock.autoAdvance = false
        open(BlendDetailUiState.Loading)
        repeat(6) { nextFrame() }
        spinner().assertCountEquals(0)
        state = blendContent(blendSong("a"))
        nextFrame()
        rule.onAllNodesWithText("a").assertCountEquals(1)
        repeat(30) {
            nextFrame()
            spinner().assertCountEquals(0)
        }

        state = BlendDetailUiState.Loading
        repeat(30) { nextFrame() }
        spinner().assertCountEquals(1)
        state = blendContent(blendSong("a"))
        repeat(30) { nextFrame() }
        spinner().assertCountEquals(0)
        rule.onAllNodesWithText("a").assertCountEquals(1)
    }

    @Test
    fun a_song_is_removed_once_when_its_menu_has_gone() {
        open(blendContent(blendSong("a"), blendSong("b")))
        openMenuAndRemove()
        nextFrame()
        assertEquals("the menu is still there", emptyList<String>(), removed)
        repeat(60) { nextFrame() }
        assertEquals(listOf("a"), removed)
    }

    @Test
    fun a_song_is_still_removed_when_the_page_goes_with_its_menu_open() {
        open(blendContent(blendSong("a"), blendSong("b")))
        openMenuAndRemove()
        shown = false
        repeat(3) { nextFrame() }
        assertEquals(listOf("a"), removed)
    }

    @Test
    fun a_card_moved_by_its_arrow_passes_in_front() {
        val reorder = BlendReorderState(LazyListState(), CoroutineScope(Dispatchers.Unconfined))
        assertEquals(0f, reorder.zIndex("a"), 0f)
        reorder.passInFront("a")
        assertTrue(reorder.zIndex("a") > reorder.zIndex("b"))
        reorder.passInFront("b")
        assertTrue(reorder.zIndex("b") > reorder.zIndex("a"))
    }

    private fun openMenuAndRemove() {
        rule.onAllNodesWithContentDescription("More options")[0].performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Remove from Blend").performClick()
    }

    private fun spinner() = rule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    private fun nextFrame() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun top(title: String): Float = rule.onNodeWithText(title).getUnclippedBoundsInRoot().top.value

    private fun open(first: BlendDetailUiState) {
        state = first
        rule.setContent {
            YoinTheme {
                if (shown) BlendDetailScreen(
                    uiState = state,
                    coverResolver = BlendCoverResolver { _, _, _ -> null },
                    currentTrackId = null,
                    nowMs = 0L,
                    onBackClick = {},
                    onPlayAll = {},
                    onShufflePlay = {},
                    onAddClick = {},
                    onRefresh = {},
                    onRename = {},
                    onDelete = {},
                    onToggleReorderMode = {},
                    onMoveBlockByDelta = { id, delta -> moves += id to delta },
                    onPlayTrackBlock = {},
                    onPlayPlaylistTrack = { _, _ -> },
                    onUnavailableClick = {},
                    onRemoveBlock = { removed += it },
                    onUnlinkPlaylistBlock = {},
                    onSetPlaylistTrackHidden = { _, _ -> },
                    onToggleHiddenTracksVisible = {},
                )
            }
        }
        rule.waitForIdle()
    }
}
