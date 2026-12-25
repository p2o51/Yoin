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

    private var playhead by mutableStateOf(0L)

    private fun note(index: Int, atMs: Long = index * 10_000L) =
        first.copy(id = "n$index", content = "line $index", positionMs = atMs)

    private fun topOf(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top.value

    private fun setPane(draftAtMs: Long = 30_000L) {
        val draft = NoteDraftState(NoteDraft(anchorMs = draftAtMs, target = song))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                NoteFullscreenPane(
                    notes = notes,
                    sortMode = NoteSortMode.Timeline,
                    onSortModeChange = {},
                    positionMs = { playhead },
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
        // Both there: one fades as the other comes, and only the one that stays is read out.
        rule.onNodeWithText(EMPTY).assertDoesNotExist()
        rule.onNodeWithText(EMPTY, useUnmergedTree = true).assertExists()
        rule.onNodeWithText(WRITING).assertExists()

        // Turned round half-way, and back once more.
        writing = false
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText(WRITING, useUnmergedTree = true).assertExists()
        writing = true
        rule.mainClock.advanceTimeBy(1_000L)
        rule.onNodeWithText(EMPTY, useUnmergedTree = true).assertDoesNotExist()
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

    @Test
    fun should_glideTheRowsBelow_when_aNoteGoesWhileWriting() {
        notes = listOf(note(1), note(2))
        writing = true
        setPane()
        rule.mainClock.advanceTimeBy(1_000L)
        val step = topOf("line 2") - topOf("line 1")
        notes = notes.drop(1)
        val draft = mutableListOf<Float>()
        val second = rule.framesOf {
            draft += topOf(WRITING)
            topOf("line 2")
        }
        assertGlides(second, travel = -step)
        assertGlides(draft, travel = -step)
    }

    @Test
    fun should_glideTheRowsBelow_when_aNoteGoesWhileOnePlays() {
        notes = List(3) { note(it + 1) }
        playhead = 21_000L
        setPane()
        rule.mainClock.advanceTimeBy(1_000L)
        val step = topOf("line 2") - topOf("line 1")
        notes = notes.drop(1)
        assertGlides(rule.framesOf { topOf("line 3") }, travel = -step)
    }

    @Test
    fun should_glideTheRowsBelow_when_theDraftComesAndGoes() {
        notes = listOf(note(1), note(5))
        setPane()
        rule.mainClock.advanceTimeBy(1_000L)
        val rest = topOf("line 5")
        writing = true
        val down = rule.framesOf { topOf("line 5") }
        assertTrue("makes room: $down", down.last() - rest > 15f)
        assertGlides(down, travel = down.last() - rest)
        writing = false
        assertGlides(rule.framesOf { topOf("line 5") }, travel = rest - down.last())
    }

    @Test
    fun should_glideTheRowsBelow_when_aNoteGoesInAListThatScrolls() {
        notes = List(40) { note(it + 1) }
        playhead = 191_000L
        setPane()
        rule.mainClock.advanceTimeBy(2_000L)
        playhead = 201_000L
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000L)
        val step = topOf("line 22") - topOf("line 21")
        val seat = topOf("line 20")
        notes = notes.filterNot { it.id == "n21" }
        val playing = mutableListOf<Float>()
        val below = rule.framesOf {
            playing += topOf("line 20")
            topOf("line 23")
        }
        assertGlides(below, travel = -step)
        assertTrue("the line playing stays: $seat $playing", playing.all { it == seat })
    }

    @Test
    fun should_bringTheDraftToItsSeat_when_writingStartsInALongList() {
        notes = List(40) { note(it + 1) }
        setPane(draftAtMs = 125_000L)
        rule.mainClock.advanceTimeBy(1_000L)
        writing = true
        val tops = rule.framesOf(frames = 80) { topOf("line 12") }
        val travel = tops.last() - tops.first()
        assertTrue("scrolls up: $tops", travel < -40f)
        assertGlides(tops, travel = travel)
    }

    private companion object {
        const val EMPTY = "No notes yet"
        const val WRITING = "Writing…"
        const val COUNT = "1 note"
    }
}
