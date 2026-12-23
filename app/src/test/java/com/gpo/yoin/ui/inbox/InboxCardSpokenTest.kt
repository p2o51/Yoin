package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What TalkBack finds on an opened piece. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h900dp")
class InboxCardSpokenTest {

    @get:Rule
    val rule = createComposeRule()

    private val row = InboxRowUi(
        id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective", album = null, coverUrl = null,
        origin = InboxOrigin.Searched, originService = null, listedAt = 0L, accounts = emptyList(),
    )

    @Test
    fun should_readTheTitle_andNoNamelessButton_when_aPieceIsOpen() {
        rule.setContent {
            YoinTheme {
                val stage = rememberInboxStage()
                CompositionLocalProvider(LocalInboxStage provides stage) {
                    Box(Modifier.fillMaxSize()) {
                        InboxPane(
                            state = InboxUiState(rows = listOf(row), loaded = true),
                            onAddToLibrary = { _, _ -> },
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
        rule.onNodeWithContentDescription("Ajala", substring = true).performClick()
        rule.waitForIdle()

        val title = rule.onNode(hasText("Ajala") and isHeading()).fetchSemanticsNode()
        assertTrue("the title has a place: ${title.size}", title.size.width > 0 && title.size.height > 0)
        val nameless = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().filter { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() &&
                node.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty()
        }
        assertTrue("clicks with no name: ${nameless.map { it.boundsInRoot }}", nameless.isEmpty())
    }
}
