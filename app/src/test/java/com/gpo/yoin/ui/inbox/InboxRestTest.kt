package com.gpo.yoin.ui.inbox

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What keeps still in the Inbox while it needn't move, and its archive under a long wall. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h900dp-mdpi")
class InboxRestTest {

    @get:Rule
    val rule = createComposeRule()

    @Before
    fun moving() {
        // Other tests hold it still, in the same process.
        InboxInspection.still = false
    }

    /** Whether the empty Inbox's drawing looks the same a second later. */
    private fun drawingRests(covered: Boolean): Boolean {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalInboxCovered provides { covered }) {
                    InboxEmptyArt(shown = true, stage = rememberInboxStage(), springs = rememberInboxSprings(), modifier = Modifier.size(400.dp))
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        val before = rule.onNodeWithTag(InboxEmptyTag).captureToImage().asAndroidBitmap()
        rule.mainClock.advanceTimeBy(1_000)
        return before.sameAs(rule.onNodeWithTag(InboxEmptyTag).captureToImage().asAndroidBitmap())
    }

    @Test
    fun should_restTheEmptyDrawing_when_nowPlayingCoversIt() = assertTrue(drawingRests(covered = true))

    @Test
    fun should_moveTheEmptyDrawing_when_itIsSeen() = assertFalse(drawingRests(covered = false))

    @Test
    fun should_giveTheCameraOneShape_when_theKeyboardSlidesAway() {
        val given = mutableListOf<Float>()
        rule.setContent {
            var shape by remember { mutableFloatStateOf(1f) }
            LaunchedEffect(Unit) {
                repeat(12) {
                    withFrameNanos { }
                    shape -= 0.0625f
                }
            }
            rememberSettled(shape).let { if (given.lastOrNull() != it) given += it }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(listOf(1f, 0.25f), given)
    }

    @Test
    fun should_goToTheArchive_and_showItsRows_when_theWallIsLong() {
        fun row(id: String, title: String) = InboxRowUi(
            id = id, kind = InboxKind.Song, title = title, artist = "Ezra Collective", album = null, coverUrl = null,
            origin = InboxOrigin.Searched, originService = null, listedAt = 0L, accounts = emptyList(),
        )
        val state = InboxUiState(
            rows = List(24) { row("e$it", "Listed $it") },
            archived = List(6) { row("a$it", "Archived song $it") },
            limit = null,
            loaded = true,
        )
        rule.setContent {
            YoinTheme {
                InboxPane(state = state, onAddToLibrary = { _, _ -> }, onResearch = { _, _ -> }, onAddClick = {}, onCapacityClick = {}, now = 0L)
            }
        }
        val label = ApplicationProvider.getApplicationContext<Context>().getString(R.string.inbox_archived)
        rule.onAllNodesWithText(label, substring = true).onFirst().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Archived song 0", substring = true)).assertIsDisplayed()
    }
}
