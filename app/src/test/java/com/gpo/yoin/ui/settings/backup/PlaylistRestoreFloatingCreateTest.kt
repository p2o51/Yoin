package com.gpo.yoin.ui.settings.backup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-54: the restore review's Create floats in the bar's pill over the songs, with no Cancel beside it (back,
 * drag and the scrim put the sheet away); its way to another account is in the header.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class PlaylistRestoreFloatingCreateTest {
    @get:Rule
    val rule = createComposeRule()

    private var created = 0
    private var changedTarget = 0

    @Test
    fun should_floatCreateWithItsCount_when_reviewing() {
        show(RestoreReviewFixtures.review)

        // The button carries the count of songs it will write.
        rule.onNode(hasText("Create playlist") and hasText("10")).assertIsDisplayed()
        rule.onNodeWithText("Cancel").assertDoesNotExist()
        rule.onNodeWithText("Create playlist").performClick()
        assertEquals(1, created)
    }

    @Test
    fun should_letTheSongsRunUnderThePill_when_theListIsLong() {
        show(RestoreReviewFixtures.review)

        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val create = rule.onNodeWithText("Create playlist").getUnclippedBoundsInRoot()
        // The pill floats a margin above the window's edge, not docked to it.
        assertTrue("the pill sits off the bottom edge", create.bottom < root.bottom - 8.dp)
        // The song list runs on to the window's bottom edge, under the pill, instead of ending above a bar.
        val list = rule.onNode(hasScrollAction()).getUnclippedBoundsInRoot()
        assertEquals(root.bottom.value, list.bottom.value, 1f)
        assertTrue("the pill floats over the list", create.top < list.bottom - 40.dp)
    }

    @Test
    fun should_goBackToTheAccounts_when_changeAccountIsTapped() {
        show(RestoreReviewFixtures.review)

        rule.onNodeWithText("Change account").performClick()
        assertEquals(1, changedTarget)
        assertEquals(0, created)
    }

    @Test
    fun should_holdBothActions_when_writing() {
        show(RestoreUiState.Writing(RestoreReviewFixtures.target, RestoreReviewFixtures.review))

        rule.onNodeWithText("Creating").assertIsDisplayed()
        rule.onNodeWithText("Change account").assertIsNotEnabled()
    }

    private fun show(state: RestoreUiState) {
        rule.setContent {
            YoinTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PlaylistRestoreSheetContent(
                        state = state,
                        backup = RestoreReviewFixtures.backup,
                        targets = previewTargets,
                        onChooseTarget = {},
                        onCheck = { _, _ -> },
                        onChoose = { _, _ -> },
                        onOpenSearch = { _, _ -> },
                        onCreate = { created++ },
                        onChangeTarget = { changedTarget++ },
                        onDone = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }
}
