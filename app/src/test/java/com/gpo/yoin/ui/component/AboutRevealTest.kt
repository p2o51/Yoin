package com.gpo.yoin.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutRevealTest {
    @get:Rule
    val rule = createComposeRule()

    private var generating by mutableStateOf(true)

    private fun reveal(profile: MotionProfile = MotionProfile.Full, startGenerating: Boolean = true) {
        generating = startGenerating
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme(darkTheme = false) {
                    AboutReveal(
                        generating = generating,
                        placeholder = {
                            AboutPlaceholderLines(
                                lines = 3,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        },
                    ) { Text("The paragraph") }
                }
            }
        }
    }

    @Test
    fun should_holdTheTextsPlace_when_theAiIsWriting() {
        reveal()

        rule.onNodeWithContentDescription("Gemini is writing…").assertIsDisplayed()
        rule.onNodeWithText("The paragraph").assertDoesNotExist()
    }

    @Test
    fun should_handOverToTheText_when_itArrives() {
        reveal()

        generating = false
        rule.waitForIdle()

        rule.onNodeWithText("The paragraph").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gemini is writing…").assertDoesNotExist()
    }

    @Test
    fun should_bringThePlaceholderBack_when_regenerating() {
        reveal(startGenerating = false)
        rule.onNodeWithText("The paragraph").assertIsDisplayed()

        generating = true
        rule.waitForIdle()

        rule.onNodeWithContentDescription("Gemini is writing…").assertIsDisplayed()
        rule.onNodeWithText("The paragraph").assertDoesNotExist()
    }

    @Test
    fun should_crossfade_when_motionIsReduced() {
        reveal(profile = MotionProfile.AdaptiveReduced)

        generating = false
        rule.waitForIdle()

        rule.onNodeWithText("The paragraph").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gemini is writing…").assertDoesNotExist()
    }
}
