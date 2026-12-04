package com.gpo.yoin.ui.inbox

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

/** No payment UI ships (0.6.4): the capacity page only explains; an uncapped Inbox shows no count or full mark. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h900dp")
class InboxNoPurchaseTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    @Test
    fun should_explainTheRollingInbox_withoutPriceUnlockOrOption_when_cap10() {
        rule.setContent { YoinTheme { InboxCapacityPage(oldest = null, limit = 10, onBack = {}) } }
        rule.onNodeWithText(text(R.string.inbox_full_title)).assertExists()
        rule.onNodeWithText(context.resources.getQuantityString(R.plurals.inbox_full_body, 10, 10)).assertExists()
        rule.onNodeWithText(text(R.string.inbox_full_ok)).assertExists()
        rule.onNodeWithText(text(R.string.inbox_full_unlock)).assertDoesNotExist()
        rule.onNodeWithText(text(R.string.inbox_full_price)).assertDoesNotExist()
        rule.onNodeWithText(text(R.string.inbox_full_option)).assertDoesNotExist()
    }

    @Test
    fun should_showTheFullMark_onlyWithACap() {
        rule.setContent { YoinTheme { InboxChip(selected = true, full = InboxUiState(limit = null).full, onClick = {}, onFullClick = {}) } }
        rule.onNodeWithText(text(R.string.inbox_tab)).assertExists()
        rule.onNode(androidx.compose.ui.test.hasContentDescription(text(R.string.inbox_full_badge_cd))).assertDoesNotExist()
    }

    @Test
    fun should_showNoCountAndNoCapacityLink_when_unlimitedInARelease() {
        val rows = List(12) { i ->
            InboxRowUi(
                id = "e$i", kind = InboxKind.Song, title = "Song $i", artist = "A", album = null, coverUrl = null,
                origin = InboxOrigin.Searched, originService = null, listedAt = 0L, accounts = emptyList(),
            )
        }
        val state = InboxUiState(rows = rows, limit = null, loaded = true)
        rule.setContent {
            YoinTheme {
                InboxPane(
                    state = state,
                    onAddToLibrary = { _, _ -> },
                    onResearch = { _, _ -> },
                    onAddClick = {},
                    onCapacityClick = {},
                    now = 0L,
                    gridState = androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState(initialFirstVisibleItemIndex = 12),
                )
            }
        }
        rule.waitForIdle()
        org.junit.Assert.assertFalse(state.full)
        rule.onNodeWithText(text(R.string.inbox_footnote_learn)).assertDoesNotExist()
        rule.onNodeWithText("12/10").assertDoesNotExist()
    }
}
