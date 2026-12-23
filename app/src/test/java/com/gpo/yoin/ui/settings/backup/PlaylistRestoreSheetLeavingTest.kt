package com.gpo.yoin.ui.settings.backup

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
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

/** The restore is put away as its sheet closes; the sheet still shows how it ended until it is down. */
@RunWith(RobolectricTestRunner::class)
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
}
