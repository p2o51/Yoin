package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The scrapbook's pieces come and go on the page rather than between two frames. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1000dp-h2000dp")
class AlbumScrapbookMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val content = AlbumDetailUiState.Content(
        albumId = "subsonic:al-1",
        albumName = "Album",
        artistName = "Artist",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2020,
        songCount = 4,
        totalDuration = null,
        songs = (1..4).map { n -> AlbumSong("subsonic:t$n", "Song $n", "Artist", n, 200, isStarred = false) },
    )
    private var data by mutableStateOf(notes(1, 2, 3))
    private var width by mutableStateOf(400.dp)

    /** A note on each of [tracks]: a cluster each. */
    private fun notes(vararg tracks: Int) = AlbumScrapbookData(
        notes = tracks.associate { n ->
            MediaId(MediaId.PROVIDER_SUBSONIC, "t$n") to listOf(AlbumScrapbookNote("n$n", "note $n", 61_000L, 1L))
        },
    )

    private var card by mutableStateOf<ScrapPiece.AlbumAbout?>(null)

    private fun show() = rule.setContent {
        YoinTheme(darkTheme = false) {
            Box(Modifier.requiredWidth(width)) {
                val book = buildAlbumScrapbook(content, data, nowMillis = 0L)
                AlbumScrapbookPage(
                    state = AlbumScrapbookUiState.Ready(AlbumScrapbook(book.pieces.take(1) + listOfNotNull(card) + book.pieces.drop(1))),
                    content = content,
                    colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                    currentTrackId = null,
                    pageOffset = { 0f },
                    onSongClick = {},
                    onNoteMomentClick = { _, _ -> },
                    onEditReview = {},
                    backlinks = emptyList(),
                )
            }
        }
    }

    private fun ticket(n: Int) =
        rule.onNode(hasContentDescription("Track $n, Song $n", substring = true)).getUnclippedBoundsInRoot()

    private fun <T> frames(count: Int, read: () -> T) = List(count) {
        rule.mainClock.advanceTimeByFrame()
        read()
    }

    @Test
    fun the_page_comes_up_at_rest() {
        rule.mainClock.autoAdvance = false
        show()
        rule.mainClock.advanceTimeByFrame()
        val first = ticket(3)
        assertEquals(List(6) { first }, frames(6) { ticket(3) })
    }

    @Test
    fun a_track_leaving_the_page_folds_and_those_below_follow() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val from = ticket(3)
        data = notes(1, 3)
        val moved = frames(90) { ticket(3) }
        val tops = moved.map { it.top.value }

        assertTrue("it rides up: ${from.top} $tops", tops.last() < from.top.value - 100f)
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        val steps = (listOf(from.top.value) + tops).zipWithNext { a, b -> a - b }
        assertTrue("no frame takes the whole way: $steps", steps.max() < steps.sum() / 3)
        // Every cluster after it changes sides: across the page, not from one side to the other at once.
        val lefts = moved.map { it.left.value }
        assertTrue("it crosses over: ${from.left} $lefts", lefts.distinct().size > 5)
    }

    @Test
    fun a_new_width_puts_every_piece_in_its_new_lane_at_once() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        width = 900.dp
        rule.waitForIdle() // the clock stands still: this only hands the change over
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val there = ticket(3)
        assertEquals(List(6) { there }, frames(6) { ticket(3) })
    }

    @Test
    fun a_first_note_unfolds_under_its_ticket() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val from = ticket(3).top.value
        data = data.copy(
            notes = data.notes + (
                MediaId(MediaId.PROVIDER_SUBSONIC, "t2") to
                    (1..3).map { AlbumScrapbookNote("m$it", "more $it", it * 1_000L, 1L) }
                ),
        )
        rule.mainClock.advanceTimeByFrame()
        val more = frames(90) { ticket(3).top.value }
        assertEquals("more lines open one by one: $more", more.sorted(), more)
        assertTrue("and not in the first frames: $more", more[2] < from + (more.last() - from) / 2)
        data = notes(1, 3)
        frames(90) { ticket(3) }
        data = notes(1, 2, 3)
        val tops = frames(90) { ticket(3).top.value }
        assertEquals("only down: $tops", tops.sorted(), tops)
        assertEquals("back where it was", from, tops.last(), 1f)
    }

    @Test
    fun an_about_card_that_came_to_nothing_folds_where_it_was() {
        card = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val from = ticket(1).top.value
        card = null
        val tops = frames(4) { ticket(1).top.value }
        rule.onNodeWithTag(AlbumAboutCardTag).assertExists("still there while it folds")
        assertTrue("what is below follows: $from $tops", tops.last() < from)
        // Asked for again half-way, it opens from where it is, on the same card.
        card = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)
        assertEquals("back where it was", from, frames(90) { ticket(1).top.value }.last(), 1f)
        card = null
        val gone = frames(90) { ticket(1).top.value }
        assertEquals("only up: $gone", gone.sortedDescending(), gone)
        rule.onNodeWithTag(AlbumAboutCardTag).assertDoesNotExist()
    }

    private fun scores(vararg tracks: Int) = tracks.associate { MediaId(MediaId.PROVIDER_SUBSONIC, "t$it") to 7f }

    /** Where track [n]'s ticket is, on every frame of a change: it is one ticket all the way, and none are skipped. */
    private fun follow(n: Int, from: AlbumScrapbookData, to: AlbumScrapbookData): List<Offset> {
        data = from
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun at() = ticket(n).let { Offset(it.left.value, it.top.value) }
        val start = at()
        data = to
        return listOf(start) + frames(70) { at() }
    }

    private fun assertOneMove(way: List<Offset>) {
        val whole = (way.last() - way.first()).getDistance()
        val steps = way.zipWithNext { a, b -> (b - a).getDistance() }
        assertTrue("it moved: $way", whole > 40f)
        assertTrue("no frame takes the most of it: $steps", steps.max() < whole / 2)
        assertEquals("at rest at the end: $steps", 0f, steps.takeLast(20).max(), 0.1f)
    }

    @Test
    fun a_cleared_score_sends_the_tickets_after_it_on_to_their_new_places() =
        assertOneMove(follow(3, from = notes(1).copy(ratings = scores(2, 3, 4)), to = notes(1).copy(ratings = scores(3, 4))))

    @Test
    fun a_ticket_goes_from_one_sheet_to_the_next() =
        assertOneMove(follow(4, from = notes(1).copy(ratings = scores(2, 3, 4)), to = notes(1).copy(ratings = scores(3, 4))))

    @Test
    fun a_first_note_takes_the_ticket_out_of_its_sheet() =
        assertOneMove(follow(2, from = notes(1).copy(ratings = scores(2, 3)), to = notes(1, 2).copy(ratings = scores(2, 3))))

    @Test
    fun a_cleared_score_gives_its_room_back_to_the_title() {
        val note = notes(1)
        val scored = note.copy(ratings = mapOf(MediaId(MediaId.PROVIDER_SUBSONIC, "t1") to 8.5f))
        data = scored
        show()
        rule.waitForIdle()
        val rest = ticket(1)
        rule.mainClock.autoAdvance = false
        data = note
        rule.mainClock.advanceTimeByFrame()
        assertEquals("the ticket stays itself", rest.top, ticket(1).top)
        frames(60) { }
        rule.onNode(hasContentDescription("rated 8.5", substring = true)).assertDoesNotExist()
    }

    @Test
    fun sharing_from_the_about_sheet_lets_it_slide_down_first() {
        card = ScrapPiece.AlbumAbout(text = "Written about the album.", pending = false, tilt = 0f)
        show()
        rule.waitForIdle()
        rule.onNodeWithTag(AlbumAboutCardTag).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Regenerate").assertCountEquals(1)
        val rest = rule.onNodeWithText("Regenerate").getUnclippedBoundsInRoot().top.value
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag(AlbumAboutSheetShareTag).performClick()
        val tops = frames(6) { rule.onNodeWithText("Regenerate").getUnclippedBoundsInRoot().top.value }
        assertTrue("on its way down: $rest $tops", tops.last() > rest)
    }
}
