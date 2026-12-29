package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A held piece's menu: what its pulls do, and 删除; TalkBack has the same, and a tap and a pull do what they did. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp-notnight-mdpi")
class InboxPieceMenuTest {

    @get:Rule
    val rule = createComposeRule()

    private val done = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val ahead = mutableListOf<String>()
    private var rows by mutableStateOf(listOf(song("Ajala", found = true), song("Image", found = false)))

    @Before
    fun still() {
        InboxInspection.still = true
    }

    @After
    fun moveAgain() {
        InboxInspection.still = false
    }

    private fun song(title: String, found: Boolean) = InboxRowUi(
        id = title, kind = InboxKind.Song, title = title, artist = "Someone", album = null, coverUrl = null,
        origin = InboxOrigin.Searched, originService = null, listedAt = 0L, page = InboxPage.Songs,
        accounts = listOf(
            InboxAccountUi(
                "sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true,
                state = if (found) InboxAccountState.Found(title, "Album", null, null, false) else InboxAccountState.NotFound,
            ),
        ),
    )

    private fun leave(id: String, how: String) {
        done += "$how $id"
        rows = rows.filterNot { it.id == id }
    }

    private fun show(deletes: Boolean = true) {
        rule.setContent {
            YoinTheme {
                val stage = rememberInboxStage()
                CompositionLocalProvider(LocalInboxStage provides stage) {
                    Box(Modifier.fillMaxSize()) {
                        InboxPane(
                            state = InboxUiState(rows, loaded = true),
                            onAddToLibrary = { id, _ -> leave(id, "add") },
                            onArchive = { leave(it, "archive") },
                            onDelete = if (deletes) ({ id: String -> leave(id, "delete") }) else null,
                            onOpenPage = { id, _ -> opened += id },
                            onPageAhead = { id, _ -> ahead += id },
                            onResearch = { _, _ -> },
                            onAddClick = {},
                            onCapacityClick = {},
                            now = 0L,
                        )
                        InboxStageLayer(stage)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun piece(title: String): SemanticsNodeInteraction = rule.onNodeWithContentDescription("$title, Someone")

    private fun hold(title: String) {
        piece(title).performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private fun actionsOf(title: String) =
        piece(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    @Test
    fun should_deleteThePiece_when_deleteIsPickedInItsMenu() {
        show()
        hold("Ajala")
        assertEquals("a hold is no tap", emptyList<String>(), opened)
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(listOf("delete Ajala"), done)
        rule.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun should_doWhatThePullsDo_when_theirRowsArePicked() {
        show()
        hold("Image")
        rule.onNodeWithText("Add to Library").assertDoesNotExist()
        rule.onNodeWithText("Archive").performClick()
        rule.waitForIdle()
        hold("Ajala")
        rule.onNodeWithText("Add to Library").performClick()
        rule.waitForIdle()
        assertEquals(listOf("archive Image", "add Ajala"), done)
    }

    @Test
    fun should_offerDeleteToTalkBack() {
        show()
        assertEquals(listOf("Add to Library", "Archive", "Delete"), actionsOf("Ajala").map { it.label })
        assertEquals("More options", piece("Ajala").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick)?.label)
        rule.runOnUiThread { actionsOf("Ajala").last().action() }
        rule.waitForIdle()
        assertEquals(listOf("delete Ajala"), done)
    }

    @Test
    fun should_openAndPullAsBefore() {
        show()
        piece("Ajala").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Ajala"), opened)

        // A slow pull, longer than a hold takes, is a pull.
        piece("Image").performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(width * 0.05f, 0f), delayMillis = 60) }
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf("archive Image"), done)
        rule.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun should_haveNoMenu_when_nothingCanBeDeleted() {
        show(deletes = false)
        assertTrue(actionsOf("Ajala").none { it.label == "Delete" })
        assertNull(piece("Ajala").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
    }

    @Test
    fun should_sayAPageIsComing_onceAndBeforeItOpens_when_aPieceIsTappedTwice() {
        show()
        rule.mainClock.autoAdvance = false
        piece("Ajala").performTouchInput { click() }
        rule.mainClock.advanceTimeByFrame()
        piece("Ajala").performTouchInput { click() }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(listOf("Ajala"), ahead)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf("Ajala"), ahead)
        assertEquals(listOf("Ajala"), opened)
    }
}
