package com.gpo.yoin.ui.settings.ai

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.data.remote.chatgpt.ChatGptActivity
import com.gpo.yoin.data.remote.chatgpt.ChatGptModel
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.settings.SettingsFeaturePageFrame
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Online AI's services (YOI-236; not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * the first page, the list of services, and ChatGPT's page in its six states, on a phone, in a tablet's right
 * pane and at a large font on a narrow phone. The account is made up.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AiServicesRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiServicesRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneZhLight() = render("phone-zh-light", 412, 915, phone + states)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneZhDark() = render("phone-zh-dark", 412, 915, phone + states)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneEnLight() = render("phone-en-light", 412, 915, phone + states)

    @Config(qualifiers = "zh-rCN-w860dp-h800dp-notnight-xhdpi")
    @Test fun tabletZhLight() = render("tablet-zh-light", 860, 800, tablet)

    @Config(qualifiers = "zh-rCN-w860dp-h800dp-night-xhdpi")
    @Test fun tabletZhDark() = render("tablet-zh-dark", 860, 800, tablet)

    @Config(qualifiers = "zh-rCN-w1180dp-h800dp-notnight-xhdpi")
    @Test fun wideZhLight() = render("wide-zh-light", 1180, 800, tablet.take(1))

    @Config(qualifiers = "zh-rCN-w360dp-h1500dp-notnight-xhdpi")
    @Test fun largeFontZh() = render("large-zh-light", 360, 1500, phone + states, fontScale = 1.75f)

    @Config(qualifiers = "en-w360dp-h1500dp-notnight-xhdpi")
    @Test fun largeFontEn() = render("large-en-light", 360, 1500, phone + states, fontScale = 1.75f)

    private class Shot(val name: String, val state: AiSettingsState, val page: Page, val dialog: Boolean = false)

    private enum class Page { Main, List, ChatGpt, Gemini, DeepSeek }

    private val phone = listOf(
        Shot("1-main-chatgpt", state(ChatGptState.SignedIn), Page.Main),
        Shot("1-main-gemini", state(ChatGptState.SignedIn, AiProvider.Gemini), Page.Main),
        Shot("1-main-limit", state(ChatGptState.LimitReached), Page.Main),
        Shot("1-main-login-ended", state(ChatGptState.LoginEnded), Page.Main),
        Shot("2-list", state(ChatGptState.SignedIn), Page.List),
        Shot("2-list-fresh", state(ChatGptState.SignedOut, AiProvider.Gemini), Page.List),
        Shot("4-gemini", state(ChatGptState.SignedIn, AiProvider.Gemini), Page.Gemini),
        Shot("5-welcome", state(ChatGptState.SignedIn), Page.ChatGpt, dialog = true),
    )

    private val states = listOf(
        Shot("3-chatgpt-1-signed-out", state(ChatGptState.SignedOut, AiProvider.Gemini), Page.ChatGpt),
        Shot(
            "3-chatgpt-1b-signing-in",
            state(ChatGptState.SignedOut, AiProvider.Gemini, ChatGptActivity.Phase.WaitingBrowser),
            Page.ChatGpt,
        ),
        Shot("3-chatgpt-2-signed-in", state(ChatGptState.SignedIn), Page.ChatGpt),
        Shot("3-chatgpt-2b-not-in-use", state(ChatGptState.SignedIn, AiProvider.Gemini), Page.ChatGpt),
        Shot("3-chatgpt-3-login-ended", state(ChatGptState.LoginEnded), Page.ChatGpt),
        Shot("3-chatgpt-4-not-eligible", state(ChatGptState.NotEligible), Page.ChatGpt),
        Shot("3-chatgpt-5-limit", state(ChatGptState.LimitReached), Page.ChatGpt),
        Shot("3-chatgpt-6-no-plan-permission", state(ChatGptState.NoPlanPermission), Page.ChatGpt),
    )

    private val tablet = listOf(
        Shot("1-chatgpt", state(ChatGptState.SignedIn), Page.Main),
        Shot("2-gemini", state(ChatGptState.SignedIn, AiProvider.Gemini), Page.Main),
        Shot("3-limit", state(ChatGptState.LimitReached), Page.Main),
    )

    private fun state(
        account: ChatGptState,
        inUse: AiProvider = AiProvider.ChatGpt,
        phase: ChatGptActivity.Phase = ChatGptActivity.Phase.Idle,
    ) = AiSettingsState(
        prefs = AiProviderPrefs(
            provider = inUse,
            tier = AiTier.Good,
            deepSeekKey = "sk-made-up",
            chatGpt = if (account == ChatGptState.SignedOut) {
                ChatGptPrefs()
            } else {
                ChatGptPrefs(
                    state = account,
                    email = "alex@example.com",
                    model = "gpt-6.2-sol",
                    models = listOf(
                        ChatGptModel("gpt-6.2-sol", "GPT-6.2 Sol"),
                        ChatGptModel("gpt-6.1", "GPT-6.1"),
                        ChatGptModel("gpt-6.1-mini", "GPT-6.1 Mini"),
                    ),
                    welcomed = true,
                )
            },
        ),
        geminiKey = "made-up-key",
        targetLanguage = "Simplified Chinese",
        chatGptActivity = ChatGptActivity(phase),
    )

    private fun render(device: String, width: Int, height: Int, shots: List<Shot>, fontScale: Float = 1f) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        val folder = File(root, device).apply { mkdirs() }
        rule.mainClock.autoAdvance = false
        val shot = mutableStateOf(shots.first())
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        key(shot.value.name) { PageUnderTest(shot.value) }
                    }
                }
            }
        }
        shots.forEach { next ->
            rule.runOnIdle { shot.value = next }
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(2_000L)
            val node = if (next.dialog) rule.onNode(isDialog()) else rule.onRoot()
            File(folder, "${next.name}.png").outputStream().use {
                node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Composable
    private fun PageUnderTest(shot: Shot) {
        val state = remember { mutableStateOf(shot.state) }
        val actions = remember { AiSettingsStateActions(state) }
        val links = AiSettingsLinks()
        val title = when (shot.page) {
            Page.Main -> stringResource(R.string.assist_ai_service_title)
            Page.List -> stringResource(R.string.ai_services_title)
            Page.ChatGpt -> providerName(AiProvider.ChatGpt)
            Page.Gemini -> providerName(AiProvider.Gemini)
            Page.DeepSeek -> providerName(AiProvider.DeepSeek)
        }
        SettingsFeaturePageFrame(title = title, onBackClick = {}) {
            when (shot.page) {
                Page.Main -> AiSettingsPageBody(state.value, actions, links)
                Page.List -> AiServicesPageBody(state.value, actions, links)
                Page.ChatGpt -> AiServicePageBody(AiProvider.ChatGpt, state.value, actions, links)
                Page.Gemini -> AiServicePageBody(AiProvider.Gemini, state.value, actions, links)
                Page.DeepSeek -> AiServicePageBody(AiProvider.DeepSeek, state.value, actions, links)
            }
        }
        if (shot.dialog) ChatGptWelcome(onDone = {})
    }
}
