package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.ui.component.SongInfoDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * About set not to write itself (51, YOI-146): the expanded and compact About offer one generate button, which a tap
 * gathers into the writing indicator in its own place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutGenerateButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private var generated = 0

    @Test
    fun should_generate_when_theExpandedAboutsButtonIsTapped() {
        rule.setContent {
            AboutFullscreenPane(aboutUiState = AboutUiState.OnRequest, onRetryCanonical = { generated++ })
        }

        rule.onNodeWithText("Generate with Gemini").assertIsDisplayed().performClick()

        rule.runOnIdle { assertEquals(1, generated) }
    }

    @Test
    fun should_generate_when_theCompactAboutsButtonIsTapped() {
        rule.setContent {
            SongInfoDisplay(aboutUiState = AboutUiState.OnRequest, onRetry = { generated++ })
        }

        rule.onNodeWithTag(AboutGenerateTag).assertIsDisplayed().performClick()

        rule.runOnIdle { assertEquals(1, generated) }
    }

    @Test
    fun should_readAsWriting_when_theExpandedAboutsButtonGathersIntoTheIndicator() {
        var state: AboutUiState by mutableStateOf(AboutUiState.OnRequest)
        rule.setContent {
            AboutFullscreenPane(aboutUiState = state, onRetryCanonical = { state = AboutUiState.Loading })
        }

        rule.onNodeWithText("Generate with Gemini").performClick()

        rule.onNodeWithContentDescription("Gemini is writing…").assertExists()
        rule.onNodeWithTag(AboutGenerateTag).assertDoesNotExist()
    }

    @Test
    fun should_readAsWriting_when_theCompactAboutsButtonGathersIntoTheIndicator() {
        var state: AboutUiState by mutableStateOf(AboutUiState.OnRequest)
        rule.setContent {
            SongInfoDisplay(aboutUiState = state, onRetry = { state = AboutUiState.Loading })
        }

        rule.onNodeWithTag(AboutGenerateTag).performClick()

        rule.onNodeWithContentDescription("Gemini is writing…").assertExists()
        rule.onNodeWithTag(AboutGenerateTag).assertDoesNotExist()
    }

    @Test
    fun should_handTheIndicatorOverToTheText_when_theAnswerLands() {
        var state: AboutUiState by mutableStateOf(AboutUiState.OnRequest)
        rule.setContent {
            AboutFullscreenPane(aboutUiState = state, onRetryCanonical = { state = AboutUiState.Loading })
        }

        rule.onNodeWithText("Generate with Gemini").performClick()
        rule.onNodeWithContentDescription("Gemini is writing…").assertExists()
        state = AboutUiState.Ready(listOf(review("A quiet record made in an old seaside inn.")))

        rule.onNodeWithText("A quiet record made in an old seaside inn.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gemini is writing…").assertDoesNotExist()
    }

    /** The status line leaves over some frames now; the Retry on it must not start the writing a second time. */
    @Test
    fun should_retryOnce_when_retryIsTappedAgainWhileItsLineLeaves() =
        retryTwice(LyricCredits(roles = listOf(LyricCredit("Composer", "Mira Kade", LyricCreditRole.Composer))))

    /** With nothing to list, the line is the whole page and crossfades with the writing. */
    @Test
    fun should_retryOnce_when_retryIsTappedAgainWhileThePageChanges() = retryTwice(credits = null)

    private fun retryTwice(credits: LyricCredits?) {
        var state: AboutUiState by mutableStateOf(AboutUiState.Error("No connection"))
        rule.setContent {
            SongInfoDisplay(
                aboutUiState = state,
                onRetry = {
                    generated++
                    state = AboutUiState.Loading
                },
                credits = credits,
            )
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        rule.onNodeWithText("Retry").performClick()
        repeat(3) {
            // The new state reaches composition first, then its frame.
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        // Still there, on its way out: for a finger and for an accessibility service.
        rule.onNodeWithText("Retry").performClick()
        assertEquals("a finger", 1, generated)
        rule.onNodeWithText("Retry").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("an accessibility service", 1, generated)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithText("Retry").assertDoesNotExist()
    }

    private fun review(text: String) = SongAboutEntry(
        titleKey = "t",
        artistKey = "a",
        albumKey = "",
        titleDisplay = "T",
        artistDisplay = "A",
        albumDisplay = "",
        kind = SongAboutEntry.KIND_CANONICAL,
        entryKey = SongAboutEntry.CANON_REVIEW,
        promptText = null,
        titleText = null,
        answerText = text,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun should_keepOneOffer_from_theTapThroughTheWritingToTheAnswer() {
        val flow = AboutRequestFlow()
        assertTrue(flow.track(AboutUiState.OnRequest))
        val offer = flow.id
        flow.onGenerate()

        assertTrue(flow.track(AboutUiState.Loading))
        assertTrue(flow.track(AboutUiState.Ready(emptyList())))
        assertEquals(offer, flow.id)
    }

    @Test
    fun should_leaveTheOffer_when_aboutChangesWithoutATap() {
        val flow = AboutRequestFlow()
        flow.track(AboutUiState.OnRequest)

        // Another song, already written: not this offer's answer.
        assertFalse(flow.track(AboutUiState.Ready(emptyList())))
        // A new offer is a new piece.
        val before = flow.id
        assertTrue(flow.track(AboutUiState.OnRequest))
        assertTrue(flow.id != before)
        // Writing nobody asked for here (auto-generate turned back on) is the usual placeholder.
        assertFalse(flow.track(AboutUiState.Loading))
    }

    @Test
    fun should_leaveTheOffer_when_theTapEndsInNoKeyOrAnError() {
        val flow = AboutRequestFlow()
        flow.track(AboutUiState.OnRequest)
        flow.onGenerate()
        flow.track(AboutUiState.Loading)

        assertFalse(flow.track(AboutUiState.ApiKeyMissing))
        assertFalse(flow.track(AboutUiState.Loading))
    }
}
