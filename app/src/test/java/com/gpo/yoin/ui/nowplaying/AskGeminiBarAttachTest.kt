package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.gpo.yoin.data.local.SongNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The open Ask card's @ button (YOI-94): what it offers, the chips, and what goes with the question. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AskGeminiBarAttachTest {

    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Pair<String, Set<AskAttachment>>>()

    private fun show(attachable: Set<AskAttachment>) {
        rule.setContent {
            AskGeminiBar(
                askState = AskBarState.Focused,
                onSubmit = { question, attached -> sent += question to attached },
                onFocus = {},
                onCollapseRequest = {},
                onDismissError = {},
                attachable = attachable,
            )
        }
    }

    @Test
    fun should_notOfferLyrics_when_theSongHasNone() {
        show(setOf(AskAttachment.Notes))

        rule.onNodeWithTag(AskAttachButtonTag).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Attach notes").assertExists()
        rule.onNodeWithText("Attach lyrics").assertDoesNotExist()
        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Lyrics)).assertDoesNotExist()
    }

    @Test
    fun should_hideTheAtButton_when_thereIsNothingToAttach() {
        show(emptySet())

        rule.onNodeWithTag(AskAttachButtonTag).assertDoesNotExist()
    }

    @Test
    fun should_sendWhatIsAttached_andDropAChipWhenTapped() {
        show(setOf(AskAttachment.Lyrics, AskAttachment.Notes))

        rule.onNodeWithTag(AskAttachButtonTag).performClick()
        rule.onNodeWithText("Attach lyrics").performClick()
        rule.onNodeWithTag(AskAttachButtonTag).performClick()
        rule.onNodeWithText("Attach notes").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(askAttachedChipTag(AskAttachment.Lyrics)).assertExists()
        rule.onNodeWithTag(askAttachedChipTag(AskAttachment.Notes)).assertExists()

        // A tap on a chip takes it off.
        rule.onNodeWithTag(askAttachedChipTag(AskAttachment.Notes)).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(askAttachedChipTag(AskAttachment.Notes)).assertDoesNotExist()

        rule.onNode(hasSetTextAction()).performTextInput("What is this line about?")
        rule.onNode(hasSetTextAction()).performImeAction()

        assertEquals(listOf("What is this line about?" to setOf(AskAttachment.Lyrics)), sent)
    }

    @Test
    fun should_offerOnlyWhatTheSongHas() {
        val lyrics = listOf(LyricLine(startMs = 0L, text = "la"))
        val blank = listOf(LyricLine(startMs = 0L, text = " "))
        val note = SongNote(
            id = "n",
            trackId = "t",
            content = "mine",
            createdAt = 1,
            updatedAt = 2,
            title = "Song",
            artist = "Artist",
            positionMs = 12_000L,
        )

        assertEquals(setOf(AskAttachment.Lyrics, AskAttachment.Notes), askAttachable(lyrics, listOf(note)))
        assertEquals(emptySet<AskAttachment>(), askAttachable(blank, emptyList()))

        val context = askContextOf(setOf(AskAttachment.Lyrics), lyrics, listOf(note), positionMs = 1_000L)
        assertEquals(1_000L, context.lyrics?.positionMs)
        assertTrue(context.notes.isEmpty())
        assertNull(askContextOf(setOf(AskAttachment.Notes), lyrics, listOf(note), 0L).lyrics)
        val notesOnly = askContextOf(setOf(AskAttachment.Notes), lyrics, listOf(note), 0L)
        assertEquals(12_000L, notesOnly.notes.single().positionMs)
    }
}
