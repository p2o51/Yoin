package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Features and appearance › Music links (docs/open-in-yoin.md). */
@RunWith(RobolectricTestRunner::class)
class MusicLinksPageTest {

    @get:Rule
    val rule = createComposeRule()

    private val toggleTitle = "Detect music links in clipboard"

    @Test
    fun should_exposeASwitchWithItsState_when_theClipboardToggleIsShown() {
        val changes = mutableListOf<Boolean>()
        showPage(changes)

        rule.onNode(hasText(toggleTitle, substring = false).and(isSwitch()), useUnmergedTree = false)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .performClick()

        rule.onNode(hasText(toggleTitle).and(isSwitch()))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        rule.runOnIdle { assertEquals(listOf(false), changes) }
    }

    @Test
    fun should_showTheToggleThenBothExplanations_when_thePageOpens() {
        showPage()
        listOf(
            toggleTitle,
            "Checks the clipboard only when you open Yoin. Only looks for music links; nothing else is uploaded or saved.",
            "Open in Yoin",
            "Choose \"Open in Yoin\" from the share menu in other apps to send a song or link straight to Yoin.",
            "Open or search across services",
            "Links open or search in your current service by default. You can switch to another account from the card's menu.",
        ).forEach { text -> rule.onNodeWithText(text).performScrollTo().assertIsDisplayed() }
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_showRebeccasChineseCopy_when_theAppUsesSimplifiedChinese() {
        showPage()
        listOf(
            "识别剪贴板中的音乐链接",
            "在 Yoin 中打开",
            "在其他应用的分享菜单里选择「在 Yoin 中打开」，即可直接传入歌曲或链接。",
            "跨服务打开与搜索",
            "默认在你当前使用的服务中打开或搜索链接，也可以通过卡片菜单切换其他账号。",
        ).forEach { text -> rule.onNodeWithText(text).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun should_listEveryAppOnByDefault_andTurnOneOff_when_itsRowIsTapped() {
        val changes = mutableListOf<Pair<String, Boolean>>()
        rule.setContent {
            YoinTheme {
                var off by remember { mutableStateOf(emptySet<String>()) }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    MusicLinksPageBody(
                        enabled = true,
                        onEnabledChange = {},
                        disabledServices = off,
                        onServiceChange = { name, on ->
                            changes += name to on
                            off = if (on) off - name else off + name
                        },
                    )
                }
            }
        }
        listOf("Spotify", "Apple Music", "TIDAL", "Qobuz", "QQ Music", "NetEase Cloud Music", "Amazon Music", "LINE MUSIC")
            .forEach { name ->
                rule.onNode(hasText(name).and(isSwitch())).performScrollTo()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            }

        rule.onNode(hasText("Apple Music").and(isSwitch())).performScrollTo().performClick()

        rule.onNode(hasText("Apple Music").and(isSwitch()))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        rule.runOnIdle { assertEquals(listOf("AppleMusic" to false), changes) }
    }

    private fun isSwitch() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private fun showPage(changes: MutableList<Boolean> = mutableListOf()) {
        rule.setContent {
            YoinTheme {
                var enabled by remember { mutableStateOf(true) }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    MusicLinksPageBody(
                        enabled = enabled,
                        onEnabledChange = {
                            changes += it
                            enabled = it
                        },
                    )
                }
            }
        }
    }
}
