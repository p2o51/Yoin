package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Smart assist (prototype 2026-12-02): the assists as rows, each into its own page. */
@RunWith(RobolectricTestRunner::class)
class SmartAssistPageTest {

    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<SettingsFeature>()

    private fun show(state: SmartAssistState) {
        rule.setContent {
            YoinTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SmartAssistPageBody(
                        state = state,
                        actions = object : SmartAssistActions {
                            override fun open(feature: SettingsFeature) {
                                opened += feature
                            }
                        },
                    )
                }
            }
        }
    }

    @Test
    fun should_showEveryAssistWithItsState_when_thePageOpens() {
        show(
            SmartAssistState(
                aiPrefs = AiProviderPrefs(provider = AiProvider.Gemini),
                geminiKey = "AIza-key",
                nano = NanoStatus.AVAILABLE,
                greetingsOn = true,
                disabledLinkServices = setOf("Qobuz"),
            ),
        )
        listOf(
            "Lyrics",
            "Translation by Gemini",
            "About and Ask",
            "Ask Gemini",
            "Home and Memories",
            "Home greeting on",
            "Magic links",
            "8 of 9 apps",
            "Gemini (Good)",
            "Online AI",
            "On-device models",
        ).forEach { rule.onNodeWithText(it, substring = true).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun should_openEachRowsOwnPage_when_itsRowIsTapped() {
        show(SmartAssistState(nano = NanoStatus.UNAVAILABLE))
        listOf("Lyrics", "About and Ask", "Home and Memories", "Magic links & sharing", "Online AI", "On-device models")
            .forEach { rule.onNodeWithText(it).performScrollTo().performClick() }
        rule.runOnIdle {
            assertEquals(
                listOf(
                    SettingsFeature.AssistLyrics,
                    SettingsFeature.AssistAbout,
                    SettingsFeature.AssistHome,
                    SettingsFeature.MusicLinks,
                    SettingsFeature.Gemini,
                    SettingsFeature.AssistOnDevice,
                ),
                opened,
            )
        }
    }

    @Test
    fun should_showWhatTheOnlineAiDoesAsPlainRows_when_aSubPageOpens() {
        val state = SmartAssistState(
            aiPrefs = AiProviderPrefs(provider = AiProvider.Gemini),
            geminiKey = "AIza-key",
            nano = NanoStatus.AVAILABLE,
        )
        rule.setContent {
            YoinTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val actions = object : SmartAssistActions {
                        override fun open(feature: SettingsFeature) {
                            opened += feature
                        }
                    }
                    AssistAboutPageBody(state = state, actions = actions)
                    AssistHomePageBody(state = state, actions = actions)
                }
            }
        }
        val notTappable = SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick)
        listOf(
            "Song and album About",
            "Gemini writes song and album background",
            "Ask Gemini",
            "Ask about the song you're playing",
            "Memories titles",
            "Gemini writes titles and lines for your album Memories",
        ).forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed().assert(notTappable) }
        assertEquals(2, rule.onAllNodesWithText("Powered by Gemini Nano").fetchSemanticsNodes().size)
        rule.runOnIdle { assertEquals(emptyList<SettingsFeature>(), opened) }
    }

    @Test
    fun should_switchAutoGenerateAbout_when_itsRowIsTapped() {
        val switched = mutableListOf<Boolean>()
        rule.setContent {
            YoinTheme {
                AssistAboutPageBody(
                    state = SmartAssistState(aiPrefs = AiProviderPrefs(aboutAutoGenerate = true)),
                    actions = object : SmartAssistActions {
                        override fun setAboutAutoGenerate(on: Boolean) {
                            switched += on
                        }
                    },
                )
            }
        }
        rule.onNodeWithText("Auto-generate About")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .performClick()
        rule.runOnIdle { assertEquals(listOf(false), switched) }
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_sayWhatNeedsGeminiNano_when_thisDeviceHasNone() {
        show(SmartAssistState(nano = NanoStatus.UNAVAILABLE))
        rule.onNodeWithText("智慧辅助", substring = true).assertDoesNotExist() // the title is the page frame's
        rule.onNodeWithText("首页与 Memories").performScrollTo().assertIsDisplayed()
        assertEquals(2, rule.onAllNodesWithText("需要 Gemini Nano", substring = true).fetchSemanticsNodes().size)
    }
}
