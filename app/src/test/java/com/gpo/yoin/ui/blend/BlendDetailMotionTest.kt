package com.gpo.yoin.ui.blend

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.data.blend.BlendUnavailableReason
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
@Config(qualifiers = "w700dp-h1600dp-mdpi")
class BlendDetailMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf<BlendDetailUiState>(BlendDetailUiState.Loading)
    private val removed = mutableListOf<String>()
    private val unlinked = mutableListOf<String>()
    private val skipped = mutableListOf<Pair<String, Boolean>>()
    private val folded = mutableListOf<String>()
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
            listOf("block:a", "block:p"),
            blendDetailRows(blocks, reordering = true, expandedSkipped = setOf("p")).map { it.key },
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
        val handle = rule.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[0]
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
            rule.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[0].performTouchInput { moveBy(Offset(0f, 8f)) }
            moved += 8f
            rule.mainClock.advanceTimeByFrame()
            assertEquals("the card is under the finger", held + moved, top("a"), 1.5f)
        }
        assertTrue("b made way: $b ${top("b")}", top("b") < b)
        assertEquals("nothing is saved while it is held", emptyList<Pair<String, Int>>(), moves)

        val dropped = top("a")
        rule.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[0].performTouchInput { up() }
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
        val handle = { rule.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[0] }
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
    fun a_song_held_has_a_sheet_that_removes_it() {
        open(blendContent(blendSong("a"), blendSong("b")))
        rule.onNodeWithText("a").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("Remove from Blend").performClick()
        rule.waitForIdle()
        assertEquals(listOf("a"), removed)
    }

    @Test
    fun a_linked_playlist_opens_its_sheet_on_a_tap() {
        open(blendContent(blendSong("a"), blendPlaylist("p", blendItem("one"))))
        rule.onNodeWithText("p").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Split into standalone songs").performClick()
        rule.waitForIdle()
        assertEquals(listOf("p"), unlinked)
    }

    /** The rows have no ⋮: what it held is behind their long press, which a screen reader offers by name. */
    @Test
    fun every_row_offers_its_actions_to_a_screen_reader() {
        val gone = blendSong("gone").copy(resolvedProfileId = null, unavailableReason = BlendUnavailableReason.PROFILE_MISSING)
        open(
            blendContent(
                blendSong("a"),
                blendPlaylist("p", blendItem("one"), blendItem("two", hidden = true)),
                gone,
                expanded = setOf("p"),
            ),
        )
        fun hold(title: String, row: String) {
            val held = rule.onNodeWithText(title)
            assertEquals("More options", held.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
            held.performSemanticsAction(SemanticsActions.OnLongClick)
            rule.waitForIdle()
            rule.onNodeWithText(row).performClick()
            rule.waitForIdle()
        }
        hold("a", "Remove from Blend")
        hold("p", "Remove from Blend")
        hold("gone", "Remove from Blend")
        assertEquals(listOf("a", "p", "gone"), removed)
        hold("p", "Split into standalone songs")
        assertEquals(listOf("p"), unlinked)
        hold("one", "Skip in this Blend")
        rule.onNodeWithText("Restore").performClick()
        assertEquals(listOf("one" to true, "two" to false), skipped)
        rule.onNodeWithText("1 skipped").performSemanticsAction(SemanticsActions.Collapse)
        assertEquals(listOf("p"), folded)
    }

    @Test
    fun a_row_moves_by_its_actions_for_a_screen_reader() {
        open(blendContent(blendSong("a"), blendSong("b"), blendSong("c"), reordering = true))
        fun actions(title: String) =
            rule.onNodeWithText(title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move down"), actions("a").map { it.label })
        assertEquals(listOf("Move up", "Move down"), actions("b").map { it.label })
        rule.runOnIdle { actions("b").first().action() }
        assertEquals(listOf("b" to -1), moves)
    }

    @Test
    fun an_account_no_longer_here_is_marked_on_its_songs_but_is_no_source() {
        val gone = blendSong("b").copy(localProfileId = "old", resolvedProfileId = null)
        var sources = emptyList<BlendSource>()
        rule.setContent { YoinTheme { sources = rememberBlendSources(listOf(blendSong("a"), gone)) } }
        rule.waitForIdle()
        assertEquals(listOf(true, false), sources.map { it.here })
        assertEquals("one account of the service here: its mark is enough", listOf(false, false), sources.map { it.sharesMark })
        assertEquals("old", sources.markFor(gone)?.key?.substringAfterLast(':'))
    }

    @Test
    fun a_blend_that_is_gone_says_so_and_offers_no_retry() {
        open(BlendDetailUiState.NotFound)
        rule.onNodeWithText("This Blend is no longer available.").assertExists()
        rule.onAllNodesWithText("Retry").assertCountEquals(0)
    }

    @Test
    fun a_card_moved_by_its_action_passes_in_front() {
        val reorder = BlendReorderState(LazyListState(), CoroutineScope(Dispatchers.Unconfined))
        assertEquals(0f, reorder.zIndex("a"), 0f)
        reorder.passInFront("a")
        assertTrue(reorder.zIndex("a") > reorder.zIndex("b"))
        reorder.passInFront("b")
        assertTrue(reorder.zIndex("b") > reorder.zIndex("a"))
    }

    private fun top(title: String): Float = rule.onNodeWithText(title).getUnclippedBoundsInRoot().top.value

    private fun open(first: BlendDetailUiState) {
        state = first
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 700, heightDp = 1600) {
                    // In a host that brings the page in itself: there at once, without a window's entrance.
                    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) { Page() }
                }
            }
        }
        rule.waitForIdle()
    }

    @Composable
    private fun Page() = BlendDetailScreen(
        uiState = state,
        coverResolver = BlendCoverResolver { _, _, _ -> null },
        currentTrackId = null,
        nowMs = 0L,
        onBackClick = {},
        onPlayAll = {},
        onShufflePlay = {},
        onRefresh = {},
        onRename = {},
        onDelete = {},
        onToggleReorderMode = {},
        onMoveBlockByDelta = { id, delta -> moves += id to delta },
        onPlayTrackBlock = {},
        onPlayPlaylistTrack = { _, _ -> },
        onUnavailableClick = {},
        onRemoveBlock = { removed += it },
        onUnlinkPlaylistBlock = { unlinked += it },
        onSetPlaylistTrackHidden = { id, hidden -> skipped += id to hidden },
        onToggleHiddenTracksVisible = { folded += it },
    )
}
