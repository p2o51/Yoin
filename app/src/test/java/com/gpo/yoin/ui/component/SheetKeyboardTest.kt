package com.gpo.yoin.ui.component

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.ui.detail.AlbumAboutSheet
import com.gpo.yoin.ui.detail.ScrapPiece
import com.gpo.yoin.ui.detail.rememberScrapbookColors
import com.gpo.yoin.ui.inbox.InboxMotionScenes
import com.gpo.yoin.ui.inbox.InboxPlaylistReplaceSheet
import com.gpo.yoin.ui.notes.editor.MentionPickerTag
import com.gpo.yoin.ui.notes.editor.NoteEditorState
import com.gpo.yoin.ui.notes.editor.NoteMarkupField
import com.gpo.yoin.ui.nowplaying.NoteMenuSheet
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** A sheet closed with the keyboard up: both go down at once, unless the page under it goes on typing. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w400dp-h800dp-mdpi")
class SheetKeyboardTest {

    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(false)

    /** The keyboard's height, px, as the front sheet's window hears it. */
    private fun keyboard(px: Int) = rule.runOnUiThread {
        ViewCompat.dispatchApplyWindowInsets(
            ShadowDialog.getLatestDialog().window!!.decorView,
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), px > 0)
                .build(),
        )
    }

    /** The sheet's way down from its rest over the keyboard, with that staying up or [sinking]. */
    private fun wayDown(text: String, sinking: Boolean): List<Float> {
        fun top() = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top.value
        rule.mainClock.autoAdvance = true
        open = true
        rule.waitForIdle()
        val without = top()
        keyboard(KeyboardPx)
        rule.waitForIdle()
        val rest = top()
        assertTrue("the sheet stands on the keyboard: $without $rest", without - rest > 100f)
        rule.mainClock.autoAdvance = false
        open = false
        val tops = List(12) { frame ->
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            // The leaving sheet is what asks it to go, so it sets out after that has been composed.
            if (sinking && frame >= 2) keyboard(KeyboardPx - KeyboardPx / 10 * (frame - 1))
            rule.waitForIdle()
            top()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        return listOf(rest) + tops
    }

    private fun assertDownWithTheKeyboard(text: String, sheet: @Composable () -> Unit) {
        rule.setContent { YoinTheme { SheetPresence(open) { sheet() } } }
        val alone = wayDown(text, sinking = false)
        val along = wayDown(text, sinking = true)
        assertTrue("under way: $alone", alone.last() - alone.first() > 200f)
        assertEquals("as if the keyboard stayed", alone, along)
    }

    @Test
    fun the_note_menu_goes_down_while_the_keyboard_does() {
        val note = SongNote(
            id = "n1", trackId = "m1", content = "Clap along", createdAt = 1L, updatedAt = 1L,
            title = "Harbour Lights", artist = "The Meridians", positionMs = 12_000L,
        )
        assertDownWithTheKeyboard("Clap along") {
            NoteMenuSheet(
                note = note,
                target = NoteTarget(songId = "subsonic:m1", title = "Harbour Lights", artist = "The Meridians"),
                positionMs = { 0L },
                onSave = {},
                onDelete = {},
                onDismissRequest = { open = false },
            )
        }
    }

    @Test
    fun the_album_about_goes_down_while_the_keyboard_does() {
        assertDownWithTheKeyboard("Glass Orchard") {
            AlbumAboutSheet(
                albumName = "Glass Orchard",
                about = ScrapPiece.AlbumAbout(text = "A record made in one week.", pending = false, tilt = 0f),
                credits = emptyList(),
                colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                onEdit = {},
                onDismiss = { open = false },
            )
        }
    }

    @Test
    fun the_keyboard_stays_as_the_mention_picker_goes_back_to_the_note() {
        val state = NoteEditorState("")
        rule.setContent { YoinTheme { NoteMarkupField(state = state, modifier = Modifier.testTag("field")) } }
        rule.onNodeWithTag("field").performTextInput("@")
        rule.waitForIdle()
        rule.onNodeWithTag(MentionPickerTag).assertExists()
        keyboard(KeyboardPx)
        rule.waitForIdle()

        val input = ApplicationProvider.getApplicationContext<Context>().getSystemService(InputMethodManager::class.java)
        rule.runOnUiThread {
            @Suppress("DEPRECATION")
            input.showSoftInput(ShadowDialog.getLatestDialog().window!!.decorView, 0)
        }
        assertTrue(shadowOf(input).isSoftInputVisible)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { state.dismissPopup() }
        while (rule.onAllNodesWithTag(MentionPickerTag).fetchSemanticsNodes().isNotEmpty()) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue("the keyboard was asked to go", shadowOf(input).isSoftInputVisible)
        }
    }

    @Test
    fun a_song_picked_in_the_replace_sheet_takes_the_keyboard_with_it() {
        val search = InboxMotionScenes.replace(loading = false, results = 3)
        open = true
        rule.setContent {
            YoinTheme {
                SheetPresence(open) {
                    InboxPlaylistReplaceSheet(search, onQueryChange = {}, onPick = { open = false }, onDismiss = {})
                }
            }
        }
        rule.waitForIdle()
        keyboard(KeyboardPx)
        rule.waitForIdle()
        val input = ApplicationProvider.getApplicationContext<Context>().getSystemService(InputMethodManager::class.java)
        rule.runOnUiThread {
            @Suppress("DEPRECATION")
            input.showSoftInput(ShadowDialog.getLatestDialog().window!!.decorView, 0)
        }
        assertTrue(shadowOf(input).isSoftInputVisible)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Lantern 1").performTouchInput { click() }
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.onNodeWithText("Lantern 1").assertExists("on its way down")
        assertFalse("the keyboard goes with the tap", shadowOf(input).isSoftInputVisible)
    }

    private companion object {
        const val KeyboardPx = 300
    }
}
