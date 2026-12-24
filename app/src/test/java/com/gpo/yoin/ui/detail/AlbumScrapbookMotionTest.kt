package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    private var firstTitle by mutableStateOf("Song 1")
    private var secondTitle by mutableStateOf("Song 2")
    private val edits = mutableListOf<ScrapEdit>()
    private val content get() = AlbumDetailUiState.Content(
        albumId = "subsonic:al-1",
        albumName = "Album",
        artistName = "Artist",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2020,
        songCount = 4,
        totalDuration = null,
        songs = (1..4).map { n ->
            val title = when (n) {
                1 -> firstTitle
                2 -> secondTitle
                else -> "Song $n"
            }
            AlbumSong("subsonic:t$n", title, "Artist", n, 200, isStarred = false)
        },
    )
    private var data by mutableStateOf(notes(1, 2, 3))
    private var width by mutableStateOf(400.dp)

    /** A note on each of [tracks]: a cluster each. */
    private fun notes(vararg tracks: Int) = AlbumScrapbookData(
        notes = tracks.associate { n ->
            MediaId(MediaId.PROVIDER_SUBSONIC, "t$n") to listOf(AlbumScrapbookNote("n$n", "note $n", 61_000L, 1L))
        },
    )

    private var card by mutableStateOf<ScrapPiece?>(null)

    private var open by mutableStateOf(true)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var settled by mutableStateOf(true)
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private fun show() = rule.setContent {
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        if (open) CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalLayoutDirection provides direction) { Page() }
    }

    @Composable
    private fun Page() {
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
                    onEdit = { edits += it },
                    settled = settled,
                    backlinks = emptyList(),
                )
            }
        }
    }

    private fun ticket(n: Int, title: String = "Song $n") =
        rule.onNode(hasContentDescription("Track $n, $title", substring = true)).getUnclippedBoundsInRoot()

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
        rule.onNodeWithTag(AlbumAboutCardTag, useUnmergedTree = true).assertExists("still there while it folds")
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
    fun a_ticket_leans_from_one_angle_to_the_other() {
        data = notes(1).copy(ratings = scores(2, 3, 4))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        // As it is drawn, degrees: its place on the sheet leans it, and so does the way there.
        fun lean(n: Int): Float {
            val at = rule.onNode(hasContentDescription("Track $n, Song $n", substring = true)).fetchSemanticsNode().layoutInfo.coordinates
            val edge = at.localToRoot(Offset(at.size.width.toFloat(), 0f)) - at.localToRoot(Offset.Zero)
            return Math.toDegrees(kotlin.math.atan2(edge.y, edge.x).toDouble()).toFloat()
        }
        val before = lean(3)
        data = notes(1).copy(ratings = scores(3, 4))
        val leans = frames(70) { lean(3) }
        assertTrue("it leaned, and leans another way: $before ${leans.last()}", abs(before) > 0.2f && abs(before - leans.last()) > 0.4f)
        val steps = (listOf(before) + leans).zipWithNext { a, b -> abs(b - a) }
        assertEquals("nothing on its first frame: $before $leans", 0f, steps.first(), 0.05f)
        assertTrue("no frame takes the most of it: $before $leans", steps.max() < abs(before - leans.last()) / 2)
    }

    @Test
    fun a_cleared_score_sends_the_tickets_after_it_on_to_their_new_places() =
        assertOneMove(follow(3, from = notes(1).copy(ratings = scores(2, 3, 4)), to = notes(1).copy(ratings = scores(3, 4))))

    @Test
    fun a_ticket_that_would_run_through_another_fades_from_one_place_to_the_other() {
        // 3 goes to the left of its sheet, 4 comes up to its right: across it.
        val way = follow(4, from = notes(1).copy(ratings = scores(2, 3, 4)), to = notes(1).copy(ratings = scores(3, 4)))
        val whole = (way.last() - way.first()).getDistance()
        assertTrue("it moved: $way", whole > 40f)
        assertTrue("never on the way between: $way", way.none { it.x > way.first().x + 40f && it.x < way.last().x - 40f })
    }

    @Test
    fun tickets_whose_ways_cross_do_not_both_travel() {
        fun at(column: Int, row: Int) = Rect(Offset(column * 190f, row * 84f), Size(176f, 56f))
        val along = at(1, 0) to at(0, 0)
        val wraps = at(0, 1) to at(1, 0)
        val below = at(1, 1) to at(0, 1)
        assertEquals(listOf(false, false, true), meeting(listOf(along, below, wraps)))
        // Out of a sheet on to a line of its own: the one that takes its place has it first.
        assertEquals(listOf(false, false), meeting(listOf(at(0, 0) to at(0, 2), at(1, 0) to at(1, 1))))
    }

    @Test
    fun an_answered_link_hint_folds_once_and_then_the_answer_goes() {
        card = ScrapPiece.LinkHint(AlbumLinkHint("subsonic:al-2", "Album", "Artist", 2021, notes = 3, ratings = 1, plays = 0))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        edits.clear()
        val from = ticket(1).top.value
        rule.onNodeWithText("Link them").performClick()
        rule.onNodeWithText("Link them").performClick()
        val tops = frames(90) { ticket(1).top.value }
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        val steps = (listOf(from) + tops).zipWithNext { a, b -> a - b }
        // The card and the gap over it are one move: once it slows down it never picks up again.
        val peak = steps.indexOf(steps.max())
        assertTrue("one landing: $steps", steps.drop(peak).zipWithNext { a, b -> b - a }.max() < 1.5f)
        assertEquals(listOf<ScrapEdit>(ScrapEdit.LinkAlbum("subsonic:al-2")), edits)
    }

    /** The hint is answered and three frames into its fold when [cut] happens; the answer goes out once. */
    private fun answered(cut: () -> Unit) {
        card = ScrapPiece.LinkHint(AlbumLinkHint("subsonic:al-2", "Album", "Artist", 2021, notes = 3, ratings = 1, plays = 0))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        edits.clear()
        rule.onNodeWithText("Link them").performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("not while it folds", emptyList<ScrapEdit>(), edits)
        rule.runOnUiThread(cut)
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val answer = listOf<ScrapEdit>(ScrapEdit.LinkAlbum("subsonic:al-2"))
        assertEquals(answer, edits)
        repeat(60) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("once", answer, edits)
    }

    @Test
    fun an_answer_is_kept_when_the_page_goes_before_the_hint_has_folded() = answered { open = false }

    @Test
    fun an_answer_is_kept_when_the_app_is_left_before_the_hint_has_folded() =
        answered { owner.lifecycle.currentState = Lifecycle.State.CREATED }

    @Test
    fun an_answer_is_kept_when_the_hint_goes_without_a_fold() {
        card = ScrapPiece.LinkHint(AlbumLinkHint("subsonic:al-2", "Album", "Artist", 2021, notes = 3, ratings = 1, plays = 0))
        settled = false
        show()
        rule.waitForIdle()
        edits.clear()
        rule.onNodeWithText("Link them").performClick()
        rule.waitForIdle()
        assertEquals(listOf<ScrapEdit>(ScrapEdit.LinkAlbum("subsonic:al-2")), edits)
    }

    @Test
    fun a_ticket_that_fades_is_gone_before_another_comes_and_back_once_its_score_is_clear() {
        fun at(column: Int, row: Int) = Rect(Offset(column * 190f, row * 84f), Size(176f, 56f))
        val still = at(1, 1) to at(1, 1)
        val up = at(0, 1) to at(1, 0)
        assertEquals("nobody in its way", 0.5f to 0.5f, fadeWindow(up, emptyList(), listOf(still)))
        val comes = at(1, 1) to at(0, 1)
        val leaves = at(1, 0) to at(0, 0)
        assertEquals("gone at once, back under the one that leaves", 0.8f to 0.5f, fadeWindow(up, listOf(leaves), listOf(comes)))
        val (_, back) = fadeWindow(up, emptyList(), listOf(leaves))
        assertEquals("not under it on another sheet", 0.1f, back, 0.03f)
        val down = at(1, 0) to at(0, 1)
        val across = at(0, 1) to at(1, 1)
        assertEquals("nor while it lies on the score", 0.1f, fadeWindow(down, listOf(across), emptyList()).second, 0.03f)
    }

    @Test
    fun a_saved_sticky_takes_its_editors_place() {
        show()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Write an album note")).performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("Side B first")
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val editor = rule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot().top.value
        val aside = rule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot().let { it.left.value.toInt() - 7 to it.top.value.toInt() + 14 }
        val blank = rule.onRoot().captureToImage().toPixelMap()[aside.first, aside.second]
        rule.onNodeWithText("Save").performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasSetTextAction()).assertExists("the editor waits for its sticky")
        assertTrue(edits.contains(ScrapEdit.NewAlbumNote("Side B first")))
        data = data.copy(albumNotes = listOf(AlbumScrapbookAlbumNote("an-1", "Side B first", 1L)))
        rule.waitForIdle() // the clock stands still: this only hands the change over
        // One paper through both: beside the words nothing shows through it on any frame.
        fun paper() = rule.onRoot().captureToImage().toPixelMap()[aside.first, aside.second]
        repeat(3) {
            assertEquals(blank, paper())
            rule.mainClock.advanceTimeByFrame()
        }
        val sticky = hasContentDescription("Album note: Side B first")
        assertEquals("in the editor's place", editor, rule.onNode(sticky).getUnclippedBoundsInRoot().top.value, 16f)
        val tops = frames(60) {
            assertEquals(blank, paper())
            rule.onNode(sticky).getUnclippedBoundsInRoot().top.value
        }
        // It straightens or leans a little as it goes from one to the other.
        assertEquals("and there it stays: $tops", tops.first(), tops.last(), 2f)
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun a_first_note_takes_the_ticket_out_of_its_sheet() =
        assertOneMove(follow(2, from = notes(1).copy(ratings = scores(2, 3)), to = notes(1, 2).copy(ratings = scores(2, 3))))

    @Test
    fun a_cleared_score_gives_its_room_back_to_the_title() {
        val note = notes(1, 2)
        val scored = note.copy(ratings = mapOf(MediaId(MediaId.PROVIDER_SUBSONIC, "t1") to 8.5f))
        // As long as it can be on one line without the score: with it, it needs another.
        fun rest(title: String, with: AlbumScrapbookData): Float {
            firstTitle = title
            data = with
            rule.waitForIdle()
            return ticket(2, "Song 2").top.value
        }
        show()
        val title = (10..60).map { "Song ".repeat(12).take(it).trim() }.firstOrNull { rest(it, scored) > rest(it, note) + 8f }
        assertNotNull("a title that wraps only with the score", title)
        val to = rest(title!!, note)
        val from = rest(title, scored)
        rule.mainClock.autoAdvance = false
        data = note
        val tops = frames(80) { ticket(2, "Song 2").top.value }
        assertEquals("only up: $tops", tops.sortedDescending(), tops)
        val steps = (listOf(from) + tops).zipWithNext { a, b -> a - b }
        assertTrue("it glides: $steps", steps.max() < (from - to) / 2)
        assertTrue("under way early: $tops", tops[9] < from - 1f)
        assertEquals(to, tops.last(), 0.6f)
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

    @Test
    fun a_ticket_that_gets_a_wider_place_is_set_once() {
        firstTitle = "Undertow at the end of the long pier"
        data = notes(2).copy(ratings = scores(1, 3))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun height() = rule.onNode(hasContentDescription("Track 1, $firstTitle", substring = true)).fetchSemanticsNode().size.height
        val from = height()
        data = notes(1, 2).copy(ratings = scores(1, 3))
        val heights = listOf(from) + frames(70) { height() }
        val way = heights.zipWithNext { a, b -> b - a }.filter { it != 0 }
        assertTrue("the two are not as tall: $heights", way.isNotEmpty())
        assertTrue("one way: $heights", way.all { it > 0 } || way.all { it < 0 })
    }

    @Test
    fun the_last_letters_of_a_wrapped_title_are_whole_when_its_ticket_stands() {
        // Here the title's first line is as long as its room.
        width = 393.dp
        secondTitle = "Undertow at the long pier"
        data = notes(1).copy(ratings = scores(2, 3, 4))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        data = notes(1, 2).copy(ratings = scores(2, 3, 4))
        val seen = frames(70) { rule.onRoot().captureToImage().toPixelMap() to ticket(2, secondTitle) }
        val rest = seen.last().second
        // How much is written at the end of its first line, once the ticket is within half a pixel of its place.
        val there = seen.dropWhile { (_, at) -> abs(at.left.value - rest.left.value) + abs(at.top.value - rest.top.value) > 0.5f }
        assertTrue("it is seen coming to rest: ${there.size}", there.size in 5..69)
        val written = there.map { (page, _) ->
            val greys = (rest.top.value.toInt() + 14..rest.top.value.toInt() + 34).flatMap { y ->
                (rest.right.value.toInt() - 68..rest.right.value.toInt() - 46).map { x -> page[x, y].luminance() }
            }
            greys.max().let { paper -> greys.sumOf { (paper - it).toDouble() } }
        }
        val steps = written.zipWithNext { a, b -> abs(b - a) / written.last() }
        assertTrue("no letter comes up at once: $steps", steps.max() < 0.1)
    }

    @Test
    fun from_right_to_left_a_ticket_fades_from_one_place_to_the_other() {
        direction = LayoutDirection.Rtl
        data = notes(1).copy(ratings = scores(2, 3))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        data = notes(1, 2).copy(ratings = scores(2, 3))
        val from = ticket(2).left.value
        val lefts = frames(90) {
            rule.onAllNodes(hasContentDescription("Track 2, Song 2", substring = true)).fetchSemanticsNodes().map { it.boundsInRoot.left }
        }.flatten()
        assertTrue("it has another place: $from $lefts", abs(from - lefts.last()) > 20f)
        assertTrue("never on the way between: $from $lefts", lefts.all { abs(it - from) < 4f || abs(it - lefts.last()) < 4f })
    }

    @Test
    fun a_score_taken_back_by_undo_is_back_on_the_open_sheet() {
        data = notes(2).copy(ratings = scores(1))
        show()
        rule.onNode(hasContentDescription("Track 1, Song 1", substring = true)).performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
        val pill = hasContentDescription("Score 7", substring = true)
        rule.onNode(pill).assertExists()
        data = notes(2)
        rule.waitForIdle()
        rule.onNode(pill).assertDoesNotExist()
        data = notes(2).copy(ratings = scores(1))
        rule.waitForIdle()
        rule.onNode(pill).assertExists("the score is back")
    }

    @Test
    fun a_deleted_sticky_never_shows_its_old_words_again() {
        data = data.copy(albumNotes = listOf(AlbumScrapbookAlbumNote("an-1", "Side B first", 1L)))
        show()
        val sticky = hasContentDescription("Album note: Side B first")
        rule.onNode(sticky).performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("")
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Save").performClick()
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            rule.onNode(sticky).assertDoesNotExist()
        }
        data = data.copy(albumNotes = emptyList())
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.onNode(sticky).assertDoesNotExist()
        }
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }
}
