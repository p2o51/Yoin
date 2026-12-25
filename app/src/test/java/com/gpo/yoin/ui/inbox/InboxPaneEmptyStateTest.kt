package com.gpo.yoin.ui.inbox

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The empty Inbox shows its drawing whichever way its last entry left, the one-time archive note above it when shown. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h900dp")
class InboxPaneEmptyStateTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val noteLine get() = context.getString(R.string.inbox_archive_note)

    private val row = InboxRowUi(
        id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective", album = null, coverUrl = null,
        origin = InboxOrigin.Searched, originService = null, listedAt = 0L, accounts = emptyList(),
    )

    private var state by mutableStateOf(InboxUiState(rows = listOf(row), loaded = true))

    private fun show() = rule.setContent {
        YoinTheme {
            InboxPane(
                state = state,
                onAddToLibrary = { _, _ -> },
                onResearch = { _, _ -> },
                onAddClick = {},
                onCapacityClick = {},
                now = 0L,
            )
        }
    }

    @Test
    fun should_showTheEmptyStateUnderTheNote_when_theOnlyEntryIsArchivedOnTheFreeInbox() {
        show()
        rule.onNodeWithText("Ajala").assertExists()

        state = InboxUiState(rows = emptyList(), loaded = true, archiveNote = true)
        rule.waitForIdle()

        rule.onNodeWithText(noteLine).assertExists()
        rule.onNodeWithTag(InboxEmptyTag).assertExists()

        // The note read: the empty state stays.
        state = state.copy(archiveNote = false)
        rule.waitForIdle()
        rule.onNodeWithText(noteLine).assertDoesNotExist()
        rule.onNodeWithTag(InboxEmptyTag).assertExists()
    }

    @Test
    fun should_showTheEmptyState_when_theLastEntryGoesToTheLibrary() {
        show()
        state = InboxUiState(rows = emptyList(), loaded = true)
        rule.waitForIdle()
        rule.onNodeWithTag(InboxEmptyTag).assertExists()
        // The drawing has no words on it: a screen reader is told.
        rule.onNodeWithTag(InboxEmptyTag).assertContentDescriptionEquals(context.getString(R.string.inbox_empty))
    }

    @Test
    fun should_showTheEmptyState_when_theUndoWindowPassesWithoutUndo() {
        // An archive whose Undo was never tapped changes nothing more: the state is the same empty one.
        state = InboxUiState(rows = emptyList(), loaded = true)
        show()
        rule.onNodeWithTag(InboxEmptyTag).assertExists()
        rule.mainClock.advanceTimeBy(10_000)
        rule.onNodeWithTag(InboxEmptyTag).assertExists()
    }

    @Test
    fun should_listTheArchive_notTheEmptyState_when_onlyArchivedEntriesRemain() {
        state = InboxUiState(rows = emptyList(), loaded = true, limit = null, archived = listOf(row))
        show()
        rule.onNodeWithTag(InboxEmptyTag).assertDoesNotExist()
        // The archive's folded header at the list's end, and 已归档 on the tools line above (YOI-92).
        rule.onAllNodesWithText(context.getString(R.string.inbox_archived), substring = true).assertCountEquals(2)
    }
}
