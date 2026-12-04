package com.gpo.yoin.ui.detail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The song sheet's record row (owner 2026-12-03, c.png): the counts inside the rating bar, a part left out at 0 and
 * no words at 0 / 0; the note button is the way to the Scrapbook, and the bar rates instead of opening it.
 */
@RunWith(RobolectricTestRunner::class)
class TrackMenuRecordRowTest {
    @get:Rule
    val rule = createComposeRule()

    private val resources get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun should_joinBothCountsWithAComma_when_bothAreThere() {
        assertEquals("4 notes, 2 About", trackMenuRecordLine(4, 2, resources))
        assertEquals("1 note, 1 About", trackMenuRecordLine(1, 1, resources))
    }

    @Test
    fun should_leaveOutAPart_when_itsCountIsZero() {
        assertEquals("4 notes", trackMenuRecordLine(4, 0, resources))
        assertEquals("2 About", trackMenuRecordLine(0, 2, resources))
        assertNull(trackMenuRecordLine(0, 0, resources))
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_writeChineseCountsWithAFullWidthComma_when_localeIsChinese() {
        assertEquals("4 条笔记，2 条关于", trackMenuRecordLine(4, 2, resources))
        assertEquals("1 条笔记", trackMenuRecordLine(1, 0, resources))
        assertEquals("3 条关于", trackMenuRecordLine(0, 3, resources))
    }

    @Test
    fun should_openScrapbookFromTheNoteButton_and_rateFromTheBar() {
        var opened = 0
        val commits = mutableListOf<Float>()
        rule.setContent {
            YoinTheme {
                TrackMenuSheetBody(
                    track = null,
                    coverUrl = null,
                    groups = emptyList(),
                    onRowClick = {},
                    bottomPadding = 16.dp,
                    record = TrackMenuRecord(
                        songId = "subsonic:t1",
                        notes = 4,
                        about = 2,
                        rating = 9.2f,
                        onRatingCommit = { commits += it },
                        onOpenScrapbook = { opened++ },
                    ),
                )
            }
        }
        rule.onNodeWithText("4 notes, 2 About").assertIsDisplayed()
        rule.onNodeWithText("9.2").assertIsDisplayed()

        rule.onNodeWithContentDescription("View in Scrapbook").performClick()
        rule.waitForIdle()
        assertEquals(1, opened)
        assertEquals(emptyList<Float>(), commits)

        // A tap on the bar (its words included) rates; it never opens the Scrapbook.
        rule.onNodeWithTag(TrackMenuRecordBarTag).performClick()
        rule.waitForIdle()
        assertEquals(1, opened)
        assertEquals(1, commits.size)
    }

    @Test
    fun should_showNoWordsAndNoNumber_when_nothingIsLeftAndUnrated() {
        rule.setContent {
            YoinTheme {
                TrackMenuRecordRow(
                    TrackMenuRecord(songId = "subsonic:t2", notes = 0, about = 0, rating = null, onRatingCommit = {}),
                )
            }
        }
        rule.onNodeWithTag(TrackMenuRecordBarTag).assertIsDisplayed()
        rule.onAllNodesWithText("notes", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("About", substring = true).assertCountEquals(0)
        // No Scrapbook to go to: no note button.
        rule.onAllNodesWithContentDescription("View in Scrapbook").assertCountEquals(0)
    }

    @Test
    fun should_leaveTheRowOut_when_theSheetHasNoRecord() {
        rule.setContent {
            YoinTheme {
                TrackMenuSheetBody(track = null, coverUrl = null, groups = emptyList(), onRowClick = {}, bottomPadding = 16.dp)
            }
        }
        rule.onAllNodesWithContentDescription("View in Scrapbook").assertCountEquals(0)
        rule.onAllNodesWithText("notes", substring = true).assertCountEquals(0)
    }
}
