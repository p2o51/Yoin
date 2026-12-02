package com.gpo.yoin.ui.detail

import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The track menu's top-row Share: a tap shares as before, a hold opens Share elsewhere (device bug 2026-12-02: the
 * hold fell through to the tap: the pressed toggle button widens, so the finger seemed to move in its coordinates).
 */
@RunWith(RobolectricTestRunner::class)
class TrackMenuShareHoldTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_openShareElsewhereNotShare_when_topRowShareIsHeld() {
        var shares = 0
        var holds = 0
        rule.setContent {
            YoinTheme {
                val share = TrackMenuQuickAction(
                    label = "Share",
                    icon = { rememberVectorPainter(YoinSymbols.Share) },
                    keepsOpen = false,
                    onLongClick = { holds++ },
                    longClickLabel = "Share from another app",
                    onClick = { shares++ },
                )
                val queue = TrackMenuQuickAction("Add to queue", { rememberVectorPainter(YoinSymbols.Queue) }, keepsOpen = true) {}
                TrackMenuSheetBody(
                    track = null,
                    coverUrl = null,
                    groups = emptyList(),
                    onRowClick = {},
                    bottomPadding = 16.dp,
                    quickActions = listOf(queue, share),
                    onQuickActionClick = { it.onClick() },
                )
            }
        }
        rule.onNodeWithText("Share").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(1, holds)
        assertEquals(0, shares)

        rule.onNodeWithText("Share").performClick()
        rule.waitForIdle()
        assertEquals(1, shares)
        assertEquals(1, holds)
    }
}
