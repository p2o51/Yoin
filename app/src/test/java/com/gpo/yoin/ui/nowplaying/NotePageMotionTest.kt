package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.ui.assertGlides
import com.gpo.yoin.ui.component.NoteDraft
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteSortMode
import com.gpo.yoin.ui.component.NoteTarget
import com.gpo.yoin.ui.compositionsOf
import com.gpo.yoin.ui.framesOf
import com.gpo.yoin.ui.framesStillAskedForMs
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Note page's own changes of state: doodle to lines, and the count row over the first note. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class NotePageMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val song = NoteTarget(songId = "subsonic:m1", title = "Harbour Lights", artist = "Night QA Band")
    private val first = SongNote(
        id = "n1", trackId = "m1", content = "placeholder line one", createdAt = 1L, updatedAt = 1L,
        title = song.title, artist = song.artist, positionMs = 12_000L,
    )

    private var notes by mutableStateOf(emptyList<SongNote>())
    private var writing by mutableStateOf(false)

    private fun setPane() {
        val draft = NoteDraftState(NoteDraft(anchorMs = 30_000L, target = song))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                NoteFullscreenPane(
                    notes = notes,
                    sortMode = NoteSortMode.Timeline,
                    onSortModeChange = {},
                    positionMs = { 0L },
                    onSeekToMs = {},
                    draftState = draft,
                    current = song,
                    writing = writing,
                    onDelete = {},
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    @Test
    fun should_letTheDoodleGo_when_writingStartsOnASongWithoutNotes() {
        setPane()
        rule.onNodeWithText(EMPTY).assertExists()

        writing = true
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        // Both there: one fades as the other comes.
        rule.onNodeWithText(EMPTY).assertExists()
        rule.onNodeWithText(WRITING).assertExists()

        // Turned round half-way, and back once more.
        writing = false
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText(WRITING).assertExists()
        writing = true
        rule.mainClock.advanceTimeBy(1_000L)
        rule.onNodeWithText(EMPTY).assertDoesNotExist()
        rule.onNodeWithText(WRITING).assertExists()
    }

    @Test
    fun should_openTheCountRowWithoutAStep_when_theFirstNoteIsSaved() {
        writing = true
        setPane()
        rule.mainClock.advanceTimeBy(500L)
        val listTop = rule.onNodeWithText(WRITING).getUnclippedBoundsInRoot().top.value

        notes = listOf(first)
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        val tops = rule.framesOf(frames = 60) {
            rule.onNodeWithText("placeholder line one").getUnclippedBoundsInRoot().top.value
        }
        assertTrue("starts at the list's top: $tops, $listTop", tops.first() - listTop < 10f)
        val travel = tops.last() - tops.first()
        assertTrue("makes room for the row: $tops", travel > 15f)
        assertGlides(tops, travel = travel)
        rule.onNodeWithText(COUNT).assertExists()
    }

    @Test
    fun should_composeTheListOnlyAsItChanges_when_theFirstNoteIsSaved() {
        writing = true
        setPane()
        rule.mainClock.advanceTimeBy(500L)
        notes = listOf(first)
        val composed = compositionsOf("NoteRowsList") { rule.framesOf(frames = 90) { 0f } }
        assertTrue("composed $composed times", composed in 1..6)
        assertEquals("a frame is still asked for", 0L, rule.framesStillAskedForMs())
    }

    @Test
    fun should_standStill_when_theSongAlreadyHasNotes() {
        notes = listOf(first)
        setPane()
        val tops = rule.framesOf(frames = 30) { rule.onNodeWithText(COUNT).getUnclippedBoundsInRoot().top.value }
        assertEquals(1, tops.distinct().size)
        val rows = rule.framesOf(frames = 30) {
            rule.onNodeWithText("placeholder line one").getUnclippedBoundsInRoot().top.value
        }
        assertEquals(1, rows.distinct().size)
    }

    private companion object {
        const val EMPTY = "No notes yet"
        const val WRITING = "Writing…"
        const val COUNT = "1 note"
    }
}
