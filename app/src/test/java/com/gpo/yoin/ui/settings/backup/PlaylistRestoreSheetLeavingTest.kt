package com.gpo.yoin.ui.settings.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.ui.theme.YoinTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The restore is put away as its sheet closes; the sheet still shows how it ended until it is down. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class PlaylistRestoreSheetLeavingTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun done_slides_the_sheet_down_with_its_outcome_on_it() {
        val fixtures = RestoreReviewFixtures
        val store = mockk<PlaylistBackupStore>(relaxed = true)
        every { store.observe("b1") } returns MutableStateFlow(fixtures.backup)
        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(fixtures.target)),
            // A service that can't be reached: the shortest way to an outcome with a button on it.
            match = { _, _, _, _ -> error("unreachable") },
            create = { _, _, _ -> error("not expected") },
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val outcome = context.getString(R.string.playlist_restore_failed, fixtures.target.displayName)
        rule.setContent { YoinTheme { PlaylistBackupRoute(viewModel = viewModel, onBackClick = {}) } }
        rule.waitForIdle()
        rule.runOnIdle {
            viewModel.openRestore()
            viewModel.restoreTo(fixtures.target)
        }
        rule.waitForIdle()

        fun top() = rule.onNodeWithText(outcome, substring = true).getUnclippedBoundsInRoot().top
        val rest = top()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { viewModel.dismissSheet() }
        val tops = List(8) {
            rule.mainClock.advanceTimeByFrame()
            top()
        }
        assertEquals(RestoreUiState.Idle, viewModel.restore.value)
        assertTrue("it goes down with its outcome: $rest $tops", tops.last() > rest)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText(outcome, substring = true).assertCountEquals(0)
    }

    @Test
    fun a_song_picked_the_search_goes_down_while_the_keyboard_does() {
        val fixtures = RestoreReviewFixtures
        val song = fixtures.rows.first().candidates.first().copy(title = "Another take")
        var search by mutableStateOf<RestoreSearchState?>(RestoreSearchState(position = 8, query = "color", results = listOf(song)))
        rule.setContent {
            YoinTheme {
                PlaylistRestoreSheet(
                    state = fixtures.review,
                    backup = fixtures.backup,
                    targets = listOf(fixtures.target),
                    search = search,
                    onChooseTarget = {},
                    onCheck = { _, _ -> },
                    onChoose = { _, _ -> },
                    onOpenSearch = { _, _ -> },
                    onSearchQuery = {},
                    onPick = { search = null },
                    onCloseSearch = {},
                    onCreate = {},
                    onChangeTarget = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()
        fun top() = rule.onNodeWithText("Another take").getUnclippedBoundsInRoot().top
        val without = top()
        keyboard(KeyboardPx)
        rule.waitForIdle()
        val rest = top()
        assertTrue("the sheet hears the keyboard: $without $rest", rest != without)

        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Another take").performClick()
        // The keyboard is gone after 15 frames; the sheet is well on its way by then.
        val tops = List(12) { frame ->
            keyboard(KeyboardPx - KeyboardPx / 15 * (frame + 1))
            rule.mainClock.advanceTimeByFrame()
            top()
        }
        assertEquals("only down: $rest $tops", tops.sorted(), tops)
        assertTrue("with the keyboard, not after it: $rest $tops", (tops.last() - rest).value > 300f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText("Another take").assertCountEquals(0)
    }

    /** The keyboard's height, px, as the front sheet's window hears it. */
    private fun keyboard(px: Int) = rule.runOnUiThread {
        ViewCompat.dispatchApplyWindowInsets(
            ShadowDialog.getLatestDialog().window!!.decorView,
            WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px)).build(),
        )
    }

    private companion object {
        const val KeyboardPx = 300
    }
}
