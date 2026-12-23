package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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

    private fun show(about: String? = null) = rule.setContent {
        YoinTheme(darkTheme = false) {
            Box(Modifier.requiredWidth(width)) {
                val book = buildAlbumScrapbook(content, data, nowMillis = 0L)
                val card = about?.let { ScrapPiece.AlbumAbout(text = it, pending = false, tilt = 0f) }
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
        assertTrue("more lines on a paper already there are simply longer", ticket(3).top.value > from)
        data = notes(1, 3)
        frames(90) { }
        data = notes(1, 2, 3)
        val tops = frames(90) { ticket(3).top.value }
        assertEquals("only down: $tops", tops.sorted(), tops)
        assertEquals("back where it was", from, tops.last(), 1f)
    }

    @Test
    fun sharing_from_the_about_sheet_lets_it_slide_down_first() {
        show(about = "Written about the album.")
        rule.waitForIdle()
        rule.onNodeWithTag(AlbumAboutCardTag).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Regenerate").assertCountEquals(1)
        val rest = rule.onNodeWithText("Regenerate").getUnclippedBoundsInRoot().top.value
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Share About as image").performClick()
        val tops = frames(6) { rule.onNodeWithText("Regenerate").getUnclippedBoundsInRoot().top.value }
        assertTrue("on its way down: $rest $tops", tops.last() > rest)
    }
}
