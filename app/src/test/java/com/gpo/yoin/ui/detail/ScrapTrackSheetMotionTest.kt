package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.AlbumScrapbookAsk
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The track sheet's rows change in place: no height jumps, and saved words are there once. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1500dp")
class ScrapTrackSheetMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var question by mutableStateOf("Who plays the organ?")
    private val gemini = MutableStateFlow(ScrapGemini())
    private var asks by mutableStateOf(emptyList<AlbumScrapbookAsk>())
    private var notes by mutableStateOf(emptyList<ScrapNoteLine>())
    private val edits = mutableListOf<ScrapEdit>()

    private fun answered(answer: String) = AlbumScrapbookAsk(
        question,
        "The organist",
        answer,
        ref = AlbumScrapbookAboutRef("song 3", "artist", "album", SongAboutEntry.KIND_ASK, SongAboutEntry.normalize(question)),
    )

    private fun show(tab: ScrapSheetTab = ScrapSheetTab.About) = rule.setContent {
        YoinTheme(darkTheme = false) {
            // The question as the waiting card has always set it: the card's whole inner width.
            Column {
                val style = userTextStyle().copy(fontSize = 13.5.sp)
                Text(question, Modifier.width(336.dp).testTag("whole"), style = style)
                Text(question, Modifier.width(304.dp).testTag("beside"), style = style)
            }
            ScrapTrackSheet(
                target = ScrapTrackSheetTarget(
                    track = ScrapTrack("subsonic:t3", "t3", 3, "Song 3", 200, 0, 8.5f, starred = false, heartTilt = 0f),
                    about = ScrapAboutSheet(3, "Song 3", asks, facts = emptyList()),
                    notes = notes,
                ),
                colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                onEdit = { edits += it },
                onDismiss = {},
                initialTab = tab,
                feeds = ScrapSheetFeeds(lyrics = { flowOf(ScrapLyrics.None) }, gemini = gemini, events = emptyFlow()),
            )
        }
    }

    private fun height(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.bottom - it.top }.value

    /** The question on the card, not the two beside the sheet. */
    private fun questionHeight() = rule.onAllNodesWithText(question, useUnmergedTree = true)[2].getUnclippedBoundsInRoot().let { it.bottom - it.top }.value

    /** From the question's top to the byline: the sheet itself grows upwards. */
    private fun bylineTop() = rule.onNodeWithText("Gemini", useUnmergedTree = true).getUnclippedBoundsInRoot().top.value -
        rule.onAllNodesWithText(question, useUnmergedTree = true)[2].getUnclippedBoundsInRoot().top.value

    private fun frames(count: Int, read: () -> Float) = List(count) {
        rule.mainClock.advanceTimeByFrame()
        read()
    }

    @Test
    fun a_waiting_question_has_the_whole_card() {
        show()
        val long = "Who plays the long organ part at the very end of the song and which organ is it "
        // One that needs a line more once the pen is beside it.
        val told = (20..long.length).firstOrNull {
            question = long.take(it).trim()
            rule.waitForIdle()
            height("beside") > height("whole")
        }
        assertNotNull("the text tells the two apart", told)
        rule.mainClock.autoAdvance = false
        gemini.value = ScrapGemini(asking = listOf(ScrapAsking("subsonic:t3", question)))
        repeat(60) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(height("whole"), questionHeight(), 0.6f)
        asks = listOf(answered("One sentence."))
        gemini.value = ScrapGemini()
        frames(90) { 0f }
        assertEquals("beside the pen once answered", height("beside"), questionHeight(), 0.6f)
    }

    @Test
    fun an_answer_replaced_in_place_glides_to_its_new_height() {
        asks = listOf(answered("One sentence."))
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val from = bylineTop()
        asks = listOf(answered(List(12) { "Another sentence about it." }.joinToString(" ")))
        val tops = frames(80, ::bylineTop)
        val whole = tops.last() - from
        val steps = (listOf(from) + tops).zipWithNext { a, b -> b - a }
        assertTrue("it grew: $from $tops", whole > 60f)
        assertTrue("no frame takes the most of it: $steps", steps.max() < whole / 2)
    }

    @Test
    fun a_saved_note_takes_its_editors_place() {
        show(ScrapSheetTab.Notes)
        rule.waitForIdle()
        rule.onNodeWithText("New note").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("The organ comes in")
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Done").performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasSetTextAction()).assertExists("the editor waits for its note")
        val new = edits.filterIsInstance<ScrapEdit.NewNote>().single()
        notes = listOf(ScrapNoteLine("n1", "subsonic:t3", null, new.text))
        repeat(80) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onAllNodesWithText("The organ comes in").assertCountEquals(1)
    }
}
