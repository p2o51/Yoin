package com.gpo.yoin.ui.blend

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Blend page's rows move to where they go: under the finger, out of its way, and into the skipped songs. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h1600dp-mdpi")
class BlendDetailMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf<BlendDetailUiState>(BlendDetailUiState.Loading)
    private val moves = mutableListOf<Pair<String, Int>>()

    @Test
    fun a_block_keeps_its_key_in_reorder_mode_and_a_song_among_the_skipped_ones() {
        val blocks = listOf(song("a"), playlist("p", item("one"), item("two", hidden = true)))
        val list = blendDetailRows(blocks, reordering = false, expandedSkipped = setOf("p")).map { it.key }
        assertEquals(
            listOf("block:a", "block:p", "playlist-track:one", "playlist-hidden-toggle:p", "playlist-track:two"),
            list,
        )
        assertEquals(
            listOf("blend-reorder-hint", "block:a", "block:p"),
            blendDetailRows(blocks, reordering = true, expandedSkipped = setOf("p")).map { it.key },
        )
        val restored = listOf(song("a"), playlist("p", item("one"), item("two")))
        assertTrue(
            "playlist-track:two" in blendDetailRows(restored, reordering = false, expandedSkipped = emptySet())
                .map { it.key },
        )
        assertEquals(
            listOf("blend-empty"),
            blendDetailRows(emptyList(), reordering = false, expandedSkipped = emptySet()).map { it.key },
        )
    }

    @Test
    fun a_blend_being_deleted_keeps_its_page_until_it_is_gone() {
        val page = content(song("a"))
        assertEquals(page, blendShownWhileDeleting(BlendDetailUiState.NotFound, page))
        assertEquals(page, blendShownWhileDeleting(content(), page))
        assertEquals(BlendDetailUiState.NotFound, blendShownWhileDeleting(BlendDetailUiState.NotFound, null))
    }

    @Test
    fun a_held_card_stays_under_the_finger_and_the_move_is_saved_once() {
        open(content(song("a"), song("b"), song("c"), reordering = true))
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

        state = content(song("b"), song("a"), song("c"), reordering = true)
        rule.waitForIdle()
        assertEquals(b, top("a"), 1f)
    }

    @Test
    fun a_removed_song_fades_and_the_next_one_glides_up() {
        open(content(song("a"), song("b"), song("c")))
        val b = top("b")
        val c = top("c")
        rule.mainClock.autoAdvance = false
        state = content(song("a"), song("c"))
        rule.waitForIdle()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("c is on its way, not there yet: $b ${top("c")} $c", top("c") > b)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(b, top("c"), 1f)
        rule.onAllNodesWithText("b").assertCountEquals(0)
    }

    private fun top(title: String): Float = rule.onNodeWithText(title).getUnclippedBoundsInRoot().top.value

    private fun open(first: BlendDetailUiState) {
        state = first
        rule.setContent {
            YoinTheme {
                BlendDetailScreen(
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
                    onRemoveBlock = {},
                    onUnlinkPlaylistBlock = {},
                    onSetPlaylistTrackHidden = { _, _ -> },
                    onToggleHiddenTracksVisible = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun content(vararg blocks: BlendBlockDetail, reordering: Boolean = false) = BlendDetailUiState.Content(
        detail = BlendDetail("blend", "Night drive", blocks.toList(), 0L, 0L, 0L),
        playableEntries = emptyList(),
        playableIndexByEntryId = emptyMap(),
        coverRefs = emptyList(),
        providers = emptySet(),
        isReorderMode = reordering,
    )

    private fun song(id: String) = block(id, BlendBlockKind.TRACK, emptyList())

    private fun playlist(id: String, vararg items: BlendTrackItem) =
        block(id, BlendBlockKind.PLAYLIST, items.toList())

    private fun block(id: String, kind: BlendBlockKind, items: List<BlendTrackItem>) = BlendBlockDetail(
        id = id,
        blendId = "blend",
        position = 0,
        kind = kind,
        provider = MediaId.PROVIDER_SUBSONIC,
        accountKey = null,
        localProfileId = "home",
        resolvedProfileId = "home",
        accountDisplayName = "Home",
        sourceId = id,
        title = id,
        subtitle = "Artist",
        coverArt = null,
        durationSec = 180,
        track = track(id).takeIf { kind == BlendBlockKind.TRACK },
        tracks = items,
        lastSyncedAt = 0L,
        unavailableReason = null,
    )

    private fun item(id: String, hidden: Boolean = false) = BlendTrackItem(
        id = id,
        blockId = "p",
        position = 0,
        track = track(id),
        isHidden = hidden,
        resolvedProfileId = "home",
        provider = MediaId.PROVIDER_SUBSONIC,
        accountDisplayName = "Home",
        unavailableReason = null,
    )

    private fun track(id: String) = Track(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, id),
        title = id,
        artist = "Artist",
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = 180,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
