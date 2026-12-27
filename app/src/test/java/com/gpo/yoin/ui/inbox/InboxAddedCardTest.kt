package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card that says it was added: its round check sits evenly in the card's round end. */
@RunWith(RobolectricTestRunner::class)
// Real text sizes: the card is as tall as its words and button make it.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h800dp")
class InboxAddedCardTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepTheRoundCheckAsFarFromTheStartAsFromTopAndBottom_when_shown() {
        rule.setContent {
            YoinTheme {
                InboxAddedCard(title = "Ajala", artist = "Ezra Collective", onUndo = {}, modifier = Modifier.width(360.dp).testTag(CARD))
            }
        }
        val card = rule.onNodeWithTag(CARD, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val check = rule.onNodeWithTag(InboxAddedCheckTag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val start = check.left - card.left
        assertEquals(check.top - card.top, start, 1f)
        assertEquals(card.bottom - check.bottom, start, 1f)
    }

    private companion object {
        const val CARD = "card"
    }
}
