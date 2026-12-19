package com.gpo.yoin.ui.notes.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.library.LibrarySearchPickerAccountTag
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * YOI-94: `@` in a real field opens the Library search as a picker; the words typed after the `@` start its
 * search, a tapped result becomes the mention (naming the account it came from), and any account on the device
 * can be searched.
 */
@RunWith(RobolectricTestRunner::class)
class NoteMarkupFieldTest {
    @get:Rule
    val rule = createComposeRule()

    private fun track(id: String, title: String, provider: String = MediaId.PROVIDER_SUBSONIC) = Track(
        id = MediaId(provider, id),
        title = title,
        artist = "Someone",
        artistId = null,
        album = "Somewhere",
        albumId = null,
        coverArt = null,
        durationSec = 200,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private val home = ProfileCard(id = "home", displayName = "Home", subtitle = null, provider = ProviderKind.SUBSONIC, isActive = true)
    private val studio = ProfileCard(id = "studio", displayName = "Studio", subtitle = null, provider = ProviderKind.SUBSONIC, isActive = false)

    /** Asked searches, as "profile:query". */
    private val asked = mutableListOf<String>()

    private val source = object : MentionPickerSource {
        override val accounts: Flow<List<ProfileCard>> = flowOf(listOf(home, studio))

        override suspend fun search(profileId: String, query: String): SearchResults {
            asked += "$profileId:$query"
            return when {
                query.isEmpty() -> SearchResults(tracks = listOf(track("$profileId-recent", "Recent $profileId")))
                else -> SearchResults(tracks = listOf(track("$profileId-ny", "New York $profileId")))
            }
        }

        override suspend fun accountKey(profileId: String) = "key-$profileId"
    }

    private fun show(state: NoteEditorState) {
        rule.setContent {
            YoinTheme {
                NoteMarkupField(state = state, picker = source, modifier = Modifier.testTag("field"))
            }
        }
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    @Test
    fun should_openTheLibraryPicker_onAt_andInsertTheTappedSong() {
        val state = NoteEditorState("")
        show(state)
        rule.onNodeWithTag("field").performTextInput("像 @")
        settle()

        assertTrue(state.pickerOpen)
        rule.onNodeWithTag(MentionPickerTag).assertExists()
        // a blank query lists what the account in use played lately
        rule.onNodeWithText("Recent home").assertExists()

        rule.onNodeWithTag(MentionPickerFieldTag).performTextInput("New")
        settle()
        assertEquals("home:New", asked.last())
        // Library's type chips: Songs lists the songs as Library's rows
        rule.onNode(hasText("Songs") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        settle()
        rule.onAllNodesWithText("New York home")[0].performClick()
        settle()

        val mention = NoteMarkup.mentions(state.text).single()
        assertEquals(NoteMention(MentionKind.Track, "subsonic", "home-ny", "New York home", "Someone", "Somewhere", "key-home"), mention)
        assertTrue(state.text.startsWith("像 [@New York home]("))
        assertTrue(state.text.endsWith(") "))
        assertFalse(state.pickerOpen)
        assertNull(state.trigger)
        // the caret after the mention and its space
        assertEquals(state.text.length, state.fieldState.selection.start)
        rule.onNodeWithTag(MentionPickerTag).assertDoesNotExist()
    }

    @Test
    fun should_startTheSearch_withTheWordsTypedAfterTheAt() {
        val state = NoteEditorState("")
        show(state)
        rule.onNodeWithTag("field").performTextInput("@Ne")
        settle()

        rule.onNode(hasText("Ne") and hasTestTag(MentionPickerFieldTag)).assertExists()
        assertTrue(asked.contains("home:Ne"))
    }

    @Test
    fun should_searchAnotherAccount_andNameItInTheMention() {
        val state = NoteEditorState("")
        show(state)
        rule.onNodeWithTag("field").performTextInput("@")
        settle()

        // Search's account avatar: its card, the other account picked there (YOI-146).
        rule.onNodeWithTag(LibrarySearchPickerAccountTag).performClick()
        settle()
        rule.onNodeWithText("Studio").performClick()
        settle()
        assertEquals("studio:", asked.last())
        rule.onNodeWithText("Recent studio").performClick()
        settle()

        val mention = NoteMarkup.mentions(state.text).single()
        assertEquals("studio-recent", mention.id)
        assertEquals("key-studio", mention.account)
        assertTrue(state.text.contains("acc=key-studio"))
    }

    @Test
    fun should_keepTheAt_andNotReopen_when_thePickerIsDismissed() {
        val state = NoteEditorState("")
        show(state)
        rule.onNodeWithTag("field").performTextInput("@")
        settle()
        assertTrue(state.pickerOpen)

        rule.runOnIdle { state.dismissPopup() }
        settle()

        assertEquals("@", state.text)
        assertFalse(state.pickerOpen)
        assertNull(state.trigger)
        rule.onNodeWithTag(MentionPickerTag).assertDoesNotExist()
    }

    @Test
    fun should_typeANewline_andOpenNoPicker_withoutAnAt() {
        val state = NoteEditorState("")
        show(state)
        rule.onNodeWithTag("field").performTextInput("plain")
        rule.onNodeWithTag("field").performTextInput("\n")
        settle()

        assertEquals("plain\n", state.text)
        assertFalse(state.pickerOpen)
    }

    @Test
    fun should_notOpen_whenANoteIsOpenedWithAnAtAtItsEnd() {
        val state = NoteEditorState("像 @")
        show(state)
        settle()

        assertFalse(state.pickerOpen)
    }
}
