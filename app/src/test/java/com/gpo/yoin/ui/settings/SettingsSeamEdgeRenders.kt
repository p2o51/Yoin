package com.gpo.yoin.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.ui.component.SeamTopPreference
import com.gpo.yoin.ui.component.SeamTopStyle
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.settings.ai.AiSettingsPageBody
import com.gpo.yoin.ui.settings.ai.AiSettingsState
import com.gpo.yoin.ui.settings.ai.AiSettingsStateActions
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders for YOI-91 (not a check: skipped unless YOIN_RENDER_OUT names a folder): Settings › Smart assist
 * and its Online AI page scrolled under the top bar, in each scroll edge style (Dots, Cookie wave, Tide line),
 * light and dark, so the seam can be seen to dissolve every piece of content instead of cutting it flat.
 * Each shot sets one element across the seam: the Smart assist header, the AI trade-off chart, the AI tiers.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*SettingsSeamEdgeRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSeamEdgeRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @After
    fun resetStyle() {
        SeamTopPreference.preview(null)
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun light() = shots("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun dark() = shots("dark")

    /** A page, and the element set across the seam: [fraction] of the way down it sits on the line. */
    private enum class Shot(val file: String, val page: Page, val target: String, val fraction: Float) {
        AssistHeader("assist-header", Page.Assist, AssistHeaderTag, .45f),
        AiChart("ai-chart", Page.OnlineAi, ChartAnchorTag, 2.8f),
        AiTiers("ai-tiers", Page.OnlineAi, TierTag, .45f),
    }

    private enum class Page { Assist, OnlineAi }

    private fun shots(theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        var page by mutableStateOf(Page.Assist)
        var generation by mutableStateOf(0)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    // A fresh page (scrolled to the top) for every shot.
                    androidx.compose.runtime.key(page, generation) { PageUnderTest(page) }
                }
            }
        }
        for (style in listOf(SeamTopStyle.Dots, SeamTopStyle.Cookie, SeamTopStyle.Tide)) {
            SeamTopPreference.preview(style)
            for (shot in Shot.entries) {
                rule.runOnIdle {
                    page = shot.page
                    generation++
                }
                settle(1_200L)
                val scroller = rule.onNode(hasScrollAction())
                val viewportTop = scroller.fetchSemanticsNode().boundsInRoot.top
                val target = rule.onNodeWithTag(shot.target, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val by = target.top + target.height * shot.fraction - viewportTop
                scroller.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }
                // Past the afterglow: the seam at rest, fully revealed.
                settle(3_000L)
                val name = "${shot.file}-${style.name.lowercase()}-$theme.png"
                save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, name))
            }
        }
    }

    private fun settle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    @Composable
    private fun PageUnderTest(page: Page) {
        val state = remember {
            SmartAssistState(
                aiPrefs = AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good),
                geminiKey = "AIza-sample",
                targetLanguage = "Simplified Chinese",
                clipboardOn = true,
                nano = NanoStatus.AVAILABLE,
                lyricCardsOn = true,
                greetingsOn = true,
            )
        }
        val actions = remember { object : SmartAssistActions {} }
        when (page) {
            Page.Assist -> SettingsFeaturePageFrame(title = stringResource(R.string.settings_assist_title), onBackClick = {}) {
                SmartAssistPageBody(state = state, actions = actions)
                RoomToScroll()
            }
            Page.OnlineAi -> SettingsFeaturePageFrame(
                title = stringResource(R.string.assist_ai_service_title),
                onBackClick = {},
            ) {
                val ai = remember {
                    mutableStateOf(AiSettingsState(state.aiPrefs, geminiKey = "AIzaSyD-sample-key-0000000000000", targetLanguage = "Simplified Chinese"))
                }
                AiSettingsPageBody(
                    state = ai.value,
                    actions = remember { AiSettingsStateActions(ai) },
                    onOpenTiers = {},
                    onOpenTry = {},
                    onOpenLink = {},
                    // The chart sits right under the service chips: its anchor is the last chip.
                    providerModifier = { if (it == AiProvider.Custom) Modifier.testTag(ChartAnchorTag) else Modifier },
                    tierModifier = { if (it == AiTier.Good) Modifier.testTag(TierTag) else Modifier },
                )
                RoomToScroll()
            }
        }
    }

    /** A page shorter than the window could not scroll its top elements under the bar. */
    @Composable
    private fun RoomToScroll() = Spacer(Modifier.height(1200.dp))

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val ChartAnchorTag = "seamRenderChartAnchor"
        const val TierTag = "seamRenderTier"
    }
}
