package com.gpo.yoin.ui.settings.ai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptActivity
import com.gpo.yoin.data.remote.chatgpt.ChatGptModel
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ChatGPT among the services: its six states on its own page and on the first page, the list, the two panes. */
@RunWith(RobolectricTestRunner::class)
class ChatGptPageTest {

    @get:Rule
    val rule = createComposeRule()

    private val state: MutableState<AiSettingsState> = mutableStateOf(AiSettingsState(AiProviderPrefs()))
    private val opened = mutableListOf<String>()
    private val links = AiSettingsLinks(
        openServices = { opened += "services" },
        openService = { opened += it.name },
        openUrl = { opened += it },
        signIn = { opened += it.name },
    )

    private fun account(
        account: ChatGptState,
        inUse: Boolean = true,
        activity: ChatGptActivity = ChatGptActivity(),
    ) {
        state.value = AiSettingsState(
            prefs = AiProviderPrefs(
                provider = if (inUse) AiProvider.ChatGpt else AiProvider.Gemini,
                chatGpt = if (account == ChatGptState.SignedOut) ChatGptPrefs() else SignedIn.copy(state = account),
            ),
            geminiKey = "k",
            chatGptActivity = activity,
        )
    }

    private fun tap(text: String) = rule.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()

    @Test
    fun should_offerOnlyOpenAisButton_when_signedOut() {
        account(ChatGptState.SignedOut, inUse = false)
        showAccount()

        rule.onNodeWithText("Not signed in").assertIsDisplayed()
        rule.onNodeWithText("Sign out").assertDoesNotExist()
        rule.onNodeWithText("Model").assertDoesNotExist()
        tap("Continue with ChatGPT")

        rule.runOnIdle { assertEquals(listOf("Account"), opened) }
    }

    @Test
    fun should_showPlanModelsAndAccount_when_signedInAndInUse() {
        account(ChatGptState.SignedIn)
        showAccount()

        rule.onNodeWithText("alex@example.com").assertIsDisplayed()
        rule.onNodeWithText("In use").assertIsDisplayed()
        rule.onNodeWithText("Using ChatGPT plan").assertIsDisplayed()
        rule.onNodeWithText("GPT-6.2 Sol").assertIsSelected()
        rule.onNodeWithText("GPT-6.1 Mini").performClick()
        rule.onNodeWithText("GPT-6.1 Mini").assertIsSelected()
        rule.onNodeWithText("GPT-6.2 Sol").assertIsNotSelected()
        tap("Manage usage")
        tap("Sign in again")

        rule.runOnIdle { assertEquals(listOf(USAGE, "Account"), opened) }
        tap("Sign out")
        rule.onNodeWithText("Continue with ChatGPT").assertIsDisplayed()
    }

    @Test
    fun should_offerToUseIt_when_anotherServiceIsInUse() {
        account(ChatGptState.SignedIn, inUse = false)
        showAccount()

        rule.onNodeWithText("Using ChatGPT plan").assertDoesNotExist()
        tap("Use this service")

        rule.runOnIdle { assertEquals(AiProvider.ChatGpt, state.value.prefs.provider) }
        rule.onNodeWithText("In use").assertIsDisplayed()
    }

    @Test
    fun should_askToSignInAgain_when_theLoginEnded() {
        account(ChatGptState.LoginEnded)
        showAccount()

        rule.onNodeWithText("Sign-in expired").assertIsDisplayed()
        rule.onNodeWithText("Model").assertDoesNotExist()
        rule.onNodeWithText("Manage usage").assertExists()
        tap("Continue with ChatGPT")

        rule.runOnIdle { assertEquals(listOf("Account"), opened) }
    }

    @Test
    fun should_leadToOtherServicesOrAccounts_when_notEligible() {
        account(ChatGptState.NotEligible)
        showAccount()

        rule.onNodeWithText("Continue with ChatGPT").assertDoesNotExist()
        tap("Use another AI service")
        tap("Switch account")

        rule.runOnIdle { assertEquals(listOf("services", "AnotherAccount"), opened) }
    }

    @Test
    fun should_putUsageFirst_when_theLimitIsReached() {
        account(ChatGptState.LimitReached)
        showAccount()

        rule.onNodeWithText("Usage limit reached").assertIsDisplayed()
        // The button, and no second row that does the same.
        assertEquals(1, rule.onAllNodesWithText("Manage usage").fetchSemanticsNodes().size)
        tap("Manage usage")
        tap("Use another AI service")
        rule.onNodeWithText("GPT-6.2 Sol").assertExists()

        rule.runOnIdle { assertEquals(listOf(USAGE, "services"), opened) }
    }

    @Test
    fun should_askForThePlanOnly_when_itsPermissionIsMissing() {
        account(ChatGptState.NoPlanPermission)
        showAccount()

        rule.onNodeWithText("Plan use not allowed").assertIsDisplayed()
        tap("Allow plan use")

        rule.runOnIdle { assertEquals(listOf("PlanPermission"), opened) }
    }

    @Test
    fun should_waitWithAWayOut_when_theBrowserIsOpen() {
        account(ChatGptState.SignedOut, activity = ChatGptActivity(ChatGptActivity.Phase.WaitingBrowser))
        showAccount()

        rule.onNodeWithText("Finish the sign-in in your browser").assertIsDisplayed()
        rule.onNode(hasText("Cancel") and hasClickAction()).assertIsDisplayed()
        rule.onNodeWithText("Continue with ChatGPT").assertDoesNotExist()
    }

    @Test
    fun should_sayWhatWentWrong_andOfferToSwitch_when_itIsAnotherAccount() {
        account(ChatGptState.SignedOut, activity = ChatGptActivity(problem = ChatGptProblem.OtherAccount))
        showAccount()

        rule.onNodeWithText("That's a different ChatGPT account. To use it, switch accounts.").assertIsDisplayed()
        tap("Switch account")

        rule.runOnIdle { assertEquals(listOf("AnotherAccount"), opened) }
    }

    @Test
    fun should_showTheProblemAndItsAnswerFirst_when_theServiceInUseHasOne() {
        account(ChatGptState.LoginEnded)
        show { AiSettingsPageBody(state.value, AiSettingsStateActions(state), links) }
        rule.onNode(hasText("Sign-in expired") and hasText("alex@example.com")).assertIsDisplayed()
        tap("Sign in again")
        rule.runOnIdle { account(ChatGptState.LimitReached) }
        rule.onNode(hasText("Usage limit reached") and hasText("Change")).assertIsDisplayed()
        tap("Manage usage")
        rule.runOnIdle { account(ChatGptState.NoPlanPermission) }
        tap("Allow plan use")
        rule.runOnIdle { account(ChatGptState.SignedIn) }
        rule.onNode(hasText("Account and model") and hasText("GPT-6.2 Sol")).performClick()

        rule.runOnIdle { assertEquals(listOf("Account", USAGE, "PlanPermission", "ChatGpt"), opened) }
        // No tier with ChatGPT: the model is picked by its name.
        rule.onNodeWithText("Best").assertDoesNotExist()
    }

    @Test
    fun should_chooseByTheRadioAndOpenByTheRow_when_inTheList() {
        account(ChatGptState.SignedIn, inUse = false)
        show { AiServicesPageBody(state.value, AiSettingsStateActions(state), links) }

        rule.onNodeWithContentDescription("Use Gemini").assertIsSelected()
        // No key, no radio.
        rule.onNodeWithContentDescription("Use DeepSeek").assertDoesNotExist()
        rule.onNodeWithContentDescription("Use ChatGPT").assertIsNotSelected().performClick()
        rule.onNodeWithContentDescription("Use ChatGPT").assertIsSelected()
        rule.runOnIdle {
            assertEquals(AiProvider.ChatGpt, state.value.prefs.provider)
            assertEquals(emptyList<String>(), opened)
        }
        tap("ChatGPT")
        tap("DeepSeek")

        rule.runOnIdle { assertEquals(listOf("ChatGpt", "DeepSeek"), opened) }
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp")
    fun should_openAServiceBesideTheList_when_thereIsRoom() {
        account(ChatGptState.SignedIn)
        show {
            Box(Modifier.width(860.dp)) { AiSettingsPageBody(state.value, AiSettingsStateActions(state), links) }
        }

        rule.onNodeWithText("Sign out").assertExists()
        rule.onNodeWithText("Change").assertDoesNotExist()
        rule.onNode(hasText("DeepSeek") and hasClickAction()).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Get a key on the DeepSeek platform").assertExists()
        rule.onNodeWithText("Sign out").assertDoesNotExist()
        // Looking isn't choosing.
        rule.runOnIdle { assertEquals(AiProvider.ChatGpt, state.value.prefs.provider) }
        rule.runOnIdle { assertEquals(emptyList<String>(), opened) }
    }

    private fun showAccount() = show { AiServicePageBody(AiProvider.ChatGpt, state.value, AiSettingsStateActions(state), links) }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            YoinTheme { Box(Modifier.verticalScroll(rememberScrollState())) { content() } }
        }
    }

    private companion object {
        const val USAGE = "https://chatgpt.com/settings/usage"
        val SignedIn = ChatGptPrefs(
            state = ChatGptState.SignedIn,
            email = "alex@example.com",
            models = listOf(
                ChatGptModel("gpt-6.2-sol", "GPT-6.2 Sol"),
                ChatGptModel("gpt-6.1-sol", "GPT-6.1 Sol"),
                ChatGptModel("gpt-6.1-mini", "GPT-6.1 Mini"),
            ),
            welcomed = true,
        )
    }
}
