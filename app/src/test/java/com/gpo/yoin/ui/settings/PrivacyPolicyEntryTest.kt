package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class PrivacyPolicyEntryTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_openThePublishedPolicy_when_thePrivacyRowIsTappedWithoutAnAccount() {
        val opened = mutableListOf<String>()
        showYoinPage(openUri = opened::add)

        rule.onNodeWithText("Privacy policy").performScrollTo().assertIsDisplayed().performClick()

        rule.runOnIdle {
            assertEquals(listOf("https://yoin.gojyuplus.com/privacy"), opened)
        }
    }

    @Test
    fun should_openTheIconLibrary_when_theYoinSymbolsRowIsTapped() {
        val opened = mutableListOf<String>()
        showYoinPage(openUri = opened::add)

        rule.onNodeWithText("Icons: Yoin Symbols").performScrollTo().assertIsDisplayed().performClick()

        rule.runOnIdle { assertEquals(listOf("https://github.com/p2o51/yoin-symbols"), opened) }
    }

    @Test
    fun should_showAnErrorWithoutCrashing_when_noAppCanOpenThePolicy() {
        val snackbar = SnackbarHostState()
        showYoinPage(snackbar) { throw IllegalArgumentException("No handler") }

        rule.onNodeWithText("Privacy policy").performScrollTo().performClick()

        rule.onNodeWithText("Couldn't open the privacy policy").assertIsDisplayed()
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_showTheChinesePolicyLabel_when_theAppUsesSimplifiedChinese() {
        val opened = mutableListOf<String>()
        showYoinPage(openUri = opened::add)

        rule.onNodeWithText("隐私政策").performScrollTo().assertIsDisplayed().performClick()

        rule.runOnIdle {
            assertEquals(listOf("https://yoin.gojyuplus.com/privacy"), opened)
        }
    }

    @Test
    fun should_openTheWebsite_when_itsRowIsTappedOnTheYoinPage() {
        val opened = mutableListOf<String>()
        showYoinPage(openUri = opened::add)
        rule.onNodeWithText("Website").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf("https://yoin.gojyuplus.com/"), opened) }
    }

    @Test
    fun should_openTheDocs_when_theDocsRowIsTapped() {
        val opened = mutableListOf<String>()
        showHelpPage(openUri = opened::add)
        rule.onNodeWithText("Docs").performScrollTo().assertIsDisplayed().performClick()

        rule.runOnIdle {
            assertEquals(listOf("https://yoin.gojyuplus.com/docs"), opened)
        }
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_openTheChineseWebsite_when_theAppUsesSimplifiedChinese() {
        val opened = mutableListOf<String>()
        showYoinPage(openUri = opened::add)
        rule.onNodeWithText("官网").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf("https://yoin.gojyuplus.com/zh/"), opened) }
    }

    @Config(qualifiers = "zh-rCN")
    @Test
    fun should_openTheChineseDocs_when_theAppUsesSimplifiedChinese() {
        val opened = mutableListOf<String>()
        showHelpPage(openUri = opened::add)
        rule.onNodeWithText("使用文档").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf("https://yoin.gojyuplus.com/zh/docs"), opened) }
    }

    @Test
    fun should_showThreeGroupsAndSixRows_when_rootSettingsOpened() {
        showSettings(openUri = {})
        listOf(
            "Features and appearance",
            "Smart assist",
            "Appearance",
            "Sync and storage",
            "Sync and backups",
            "Storage",
            "Help and about",
            "Help and feedback",
            "About Yoin",
        ).forEach { label ->
            rule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithText("Spotoolfy recap").assertDoesNotExist()
        // Magic links now lives inside Smart assist.
        rule.onNodeWithText("Magic links").assertDoesNotExist()
    }

    /** Settings › About Yoin (v4): version, website, privacy policy, and open source licenses. */
    private fun showYoinPage(
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
        openUri: (String) -> Unit,
    ) {
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) = openUri.invoke(uri)
        }
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                YoinTheme {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AboutYoinPageContent(snackbarHostState = snackbarHostState)
                        SnackbarHost(snackbarHostState)
                    }
                }
            }
        }
    }

    /** Settings › Help and feedback (v4): tips, welcome guide, docs, feedback, and export log. */
    private fun showHelpPage(
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
        openUri: (String) -> Unit,
    ) {
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) = openUri.invoke(uri)
        }
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                YoinTheme {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        HelpAndFeedbackPageContent(snackbarHostState = snackbarHostState)
                        SnackbarHost(snackbarHostState)
                    }
                }
            }
        }
    }

    private fun showSettings(
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
        openUri: (String) -> Unit,
    ) {
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) = openUri.invoke(uri)
        }
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                YoinTheme {
                    SettingsContent(
                        uiState = SettingsUiState.Content(
                            profileCards = emptyList(),
                            activeProfileId = null,
                            canAddProfile = true,
                        ),
                        switchingState = ProfileManager.SwitchState.Idle,
                        providerPickerVisible = false,
                        deleteConfirmState = DeleteConfirmState.Hidden,
                        onBackClick = {},
                        onSwitchToProfile = {},
                        onOpenService = {},
                        onRequestDeleteProfile = {},
                        onShowProviderPicker = {},
                        onHideProviderPicker = {},
                        onDismissSwitchError = {},
                        onDismissDeleteConfirm = {},
                        onConfirmDeleteProfile = {},
                        onClearCache = {},
                        snackbarHostState = snackbarHostState,
                    )
                }
            }
        }
    }
}
