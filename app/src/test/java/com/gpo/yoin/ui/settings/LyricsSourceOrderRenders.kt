package com.gpo.yoin.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.player.sing.SingModelDownloadStatus
import com.gpo.yoin.player.sing.SingModelOverview
import com.gpo.yoin.settingsSplitRatio
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * Review renders of Settings › Smart assist › Lyrics with the lyrics source order (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): phone, tablet portrait, and tablet landscape beside the Settings list as the
 * system splits them, light and dark, English and Chinese; each at rest and with the third source held mid-drag.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LyricsSourceOrderRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsSourceOrderRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneEnLight() = shots("phone", 412, 915, "en-light")

    @Config(qualifiers = "en-w412dp-h915dp-night-xhdpi")
    @Test fun phoneEnDark() = shots("phone", 412, 915, "en-dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneZhLight() = shots("phone", 412, 915, "zh-light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneZhDark() = shots("phone", 412, 915, "zh-dark")

    @Config(qualifiers = "en-w800dp-h1280dp-notnight-xhdpi")
    @Test fun portraitEnLight() = shots("tablet-portrait", 800, 1280, "en-light")

    @Config(qualifiers = "en-w800dp-h1280dp-night-xhdpi")
    @Test fun portraitEnDark() = shots("tablet-portrait", 800, 1280, "en-dark")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun portraitZhLight() = shots("tablet-portrait", 800, 1280, "zh-light")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun portraitZhDark() = shots("tablet-portrait", 800, 1280, "zh-dark")

    @Config(qualifiers = "en-w1280dp-h800dp-land-notnight-xhdpi")
    @Test fun landscapeEnLight() = shots("tablet-landscape", 1280, 800, "en-light")

    @Config(qualifiers = "en-w1280dp-h800dp-land-night-xhdpi")
    @Test fun landscapeEnDark() = shots("tablet-landscape", 1280, 800, "en-dark")

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight-xhdpi")
    @Test fun landscapeZhLight() = shots("tablet-landscape", 1280, 800, "zh-light")

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-xhdpi")
    @Test fun landscapeZhDark() = shots("tablet-landscape", 1280, 800, "zh-dark")

    private fun shots(device: String, widthDp: Int, heightDp: Int, variant: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                if (widthDp >= 840) SplitSettings(widthDp, heightDp) else LyricsPage(widthDp, heightDp)
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500L)
        save(File(root, "$device-$variant.png"))

        // LRCLIB by its handle, past NetEase, still in the hand.
        rule.onNodeWithText("LRCLIB").performTouchInput {
            down(Offset(36.dp.toPx(), centerY))
            repeat(10) { moveBy(Offset(0f, -height * 0.082f)) }
        }
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(1_500L)
        save(File(root, "$device-$variant-dragging.png"))
        rule.onNodeWithText("LRCLIB").performTouchInput { up() }
    }

    /** The Settings list and the page beside it, at the widths the system's split gives them. */
    @Composable
    private fun SplitSettings(widthDp: Int, heightDp: Int) {
        val listWidth = (widthDp * settingsSplitRatio(widthDp.toFloat())).toInt()
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(listWidth.dp).fillMaxHeight()) {
                ProvidePreviewWindow(widthDp = listWidth, heightDp = heightDp) { SettingsList() }
            }
            Box(Modifier.width((widthDp - listWidth).dp).fillMaxHeight()) {
                LyricsPage(widthDp - listWidth, heightDp)
            }
        }
    }

    @Composable
    private fun LyricsPage(widthDp: Int, heightDp: Int) {
        var sources by remember { mutableStateOf(listOf("qq", "netease", "lrclib")) }
        ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
            SettingsFeaturePageFrame(title = stringResource(R.string.assist_lyrics_title), onBackClick = {}) {
                AssistLyricsPageBody(
                    state = SmartAssistState(
                        aiPrefs = AiPrefs,
                        geminiKey = "AIza-sample",
                        targetLanguage = "Simplified Chinese",
                        nano = NanoStatus.AVAILABLE,
                        singModel = SingModelOverview(
                            status = SingModelDownloadStatus.NotDownloaded,
                            expectedDownloadBytes = 4_300_000L,
                        ),
                        lyricsSources = sources,
                    ),
                    actions = object : SmartAssistActions {
                        override fun setLyricsSources(names: List<String>) {
                            sources = names
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun SettingsList() {
        val card = ProfileCard(
            id = "am",
            displayName = "Apple Music",
            subtitle = null,
            provider = ProviderKind.APPLE_MUSIC,
            isActive = true,
        )
        SettingsContent(
            uiState = SettingsUiState.Content(
                profileCards = listOf(card),
                activeProfileId = card.id,
                canAddProfile = true,
                cacheSizeBytes = 10_700_000L,
                geminiApiKey = "AIza-sample",
                aiPrefs = AiPrefs,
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
            listDetail = true,
            openFeature = SettingsFeature.AssistLyrics,
        )
    }

    private fun save(file: File) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val AiPrefs = AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good)
    }
}
