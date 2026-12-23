package com.gpo.yoin.ui.tips

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.nowplaying.AskAttachment
import com.gpo.yoin.ui.nowplaying.askAttachOptionTag
import com.gpo.yoin.ui.nowplaying.askAttachedChipTag
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Ask card's tip is the real card, pressable: its @ menu opens on the demo phone, not in a window of its own. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h900dp")
class TipAskAttachSceneTest {
    @get:Rule
    val rule = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun should_attachTheLyrics_when_pickedFromTheMenuOnThePhone() {
        rule.setContent { YoinTheme { AskAttachDemo(playing = false) } }
        rule.waitForIdle()

        rule.onNodeWithText("Gemini", substring = true, useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(resources.getString(R.string.np_ask_attach_cd), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Notes), useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodes(isRoot()).assertCountEquals(1)

        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Lyrics), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(askAttachedChipTag(AskAttachment.Lyrics), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(askAttachOptionTag(AskAttachment.Notes), useUnmergedTree = true).assertDoesNotExist()
    }
}
