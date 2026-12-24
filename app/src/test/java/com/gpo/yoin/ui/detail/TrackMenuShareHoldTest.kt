package com.gpo.yoin.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.takesNoTaps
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

    /** From the hold on, the menu waits for the panel: no row opens a second thing, and the held button isn't tapped. */
    @Test
    fun should_ignoreTheRows_when_theShareHoldIsTaken() {
        var opening by mutableStateOf(false)
        var shares = 0
        var holds = 0
        var rows = 0
        rule.setContent {
            YoinTheme {
                val share = TrackMenuQuickAction(
                    label = "Share",
                    icon = { rememberVectorPainter(YoinSymbols.Share) },
                    keepsOpen = false,
                    onLongClick = {
                        holds++
                        opening = true
                    },
                    onClick = { shares++ },
                )
                val queue = TrackMenuQuickAction("Add to queue", { rememberVectorPainter(YoinSymbols.Queue) }, keepsOpen = true) {}
                TrackMenuSheetBody(
                    track = null,
                    coverUrl = null,
                    groups = listOf(listOf(TrackMenuRow("Go to album", YoinSymbols.Album) {})),
                    onRowClick = { rows++ },
                    bottomPadding = 16.dp,
                    quickActions = listOf(queue, share),
                    onQuickActionClick = { it.onClick() },
                    modifier = if (opening) Modifier.takesNoTaps() else Modifier,
                )
            }
        }
        // The finger is still down as the menu stops listening.
        rule.onNodeWithText("Share").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText("Share").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, holds)
        assertEquals("the hold is no tap", 0, shares)

        rule.onNodeWithText("Go to album").performTouchInput { click() }
        rule.onNodeWithText("Share").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(0, rows)
        assertEquals(0, shares)

        opening = false
        rule.waitForIdle()
        rule.onNodeWithText("Go to album").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals("it listens again", 1, rows)
    }
}
