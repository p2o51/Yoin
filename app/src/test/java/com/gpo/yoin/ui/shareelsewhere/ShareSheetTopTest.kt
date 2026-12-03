package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN-w412dp-h640dp-notnight")
class ShareSheetTopTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_clearStatusBarOnlyWhereSheetReachesIt() {
        assertEquals(0f, sheetTopClearancePx(statusBarPx = 96f, sheetTopPx = 400f))
        assertEquals(0f, sheetTopClearancePx(statusBarPx = 96f, sheetTopPx = 96f))
        assertEquals(56f, sheetTopClearancePx(statusBarPx = 96f, sheetTopPx = 40f))
        assertEquals(96f, sheetTopClearancePx(statusBarPx = 96f, sheetTopPx = 0f))
        assertEquals(0f, sheetTopClearancePx(statusBarPx = 96f, sheetTopPx = null))
    }

    /** The tiles scroll first; only when they are back at the top does a drag down move (and close) the sheet. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun should_scrollTilesBeforeDraggingSheet() {
        var dismissed = 0
        val state = ShareElsewhereFixtures { null }.state(ShareElsewhereFixtures.Scenario.Track)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 640) {
                    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    YoinModalBottomSheet(onDismissRequest = { dismissed++ }, sheetState = sheetState, dragHandle = null) {
                        ShareSheetTop(clearancePx = { 0f }, modifier = Modifier.fillMaxHeight(0.9f)) {
                            ShareElsewhereContent(state, ShareElsewhereActions())
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        // Scroll the tiles down: the last tile comes into view, the sheet stays.
        rule.onNodeWithText("QQ 音乐").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertEquals(0, dismissed)
        // A drag down first brings the tiles back to the top; the sheet is still there.
        rule.onNodeWithText("Amazon Music").performTouchInput { swipeDown(endY = centerY + 220f) }
        rule.waitForIdle()
        assertEquals(0, dismissed)
        // Now at the top: a long drag down closes the sheet.
        rule.onNodeWithText("QQ 音乐").performTouchInput { swipeDown(endY = bottom + 1200f, durationMillis = 300) }
        rule.waitForIdle()
        assertTrue(dismissed >= 1)
    }
}
