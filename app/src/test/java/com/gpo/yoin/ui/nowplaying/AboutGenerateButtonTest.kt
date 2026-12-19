package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.component.SongInfoDisplay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** About set not to write itself (51, YOI-146): the expanded and compact About offer one generate button. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutGenerateButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private var generated = 0

    @Test
    fun should_generate_when_theExpandedAboutsButtonIsTapped() {
        rule.setContent {
            AboutFullscreenPane(aboutUiState = AboutUiState.OnRequest, onRetryCanonical = { generated++ })
        }

        rule.onNodeWithText("Generate with Gemini").assertIsDisplayed().performClick()

        rule.runOnIdle { assertEquals(1, generated) }
    }

    @Test
    fun should_generate_when_theCompactAboutsButtonIsTapped() {
        rule.setContent {
            SongInfoDisplay(aboutUiState = AboutUiState.OnRequest, onRetry = { generated++ })
        }

        rule.onNodeWithTag(AboutGenerateTag).assertIsDisplayed().performClick()

        rule.runOnIdle { assertEquals(1, generated) }
    }
}
